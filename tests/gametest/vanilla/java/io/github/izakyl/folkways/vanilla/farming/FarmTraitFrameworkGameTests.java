package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import io.github.izakyl.folkways.core.base.persist.upgrade.Upgrades;
import io.github.izakyl.folkways.core.building.api.BuildingCondition;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The farm trait framework: every one of the thirty-five shipped tiers can be constructed ACTIVE from its own
 * declared condition tree and stays inactive without those metrics; subarea evaluations stay independent per
 * subarea; the day counters behind the time-based traits (growing streak, the fifteen-day warm greenhouse streak
 * with its forty-eight game-hour buffer, a subarea's age) settle once per game day; and a save upgraded to V36
 * loads a fresh trait store whose counters start from zero.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmTraitFrameworkGameTests {

    private static final long DAY_TICKS = 24000L;

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmTraitFrameworkGameTests.class);
    }

    private static final class MetricNeed {
        Double lower;
        Double upper;
        Double exact;
        int minSample;
    }

    private static boolean mentionsLinked(BuildingCondition condition) {
        if (condition instanceof BuildingCondition.Compare compare) {
            return compare.scope() != BuildingCondition.ConditionScope.SELF;
        }
        if (condition instanceof BuildingCondition.All all) {
            return all.conditions().stream().anyMatch(FarmTraitFrameworkGameTests::mentionsLinked);
        }
        if (condition instanceof BuildingCondition.Any any) {
            return any.conditions().stream().anyMatch(FarmTraitFrameworkGameTests::mentionsLinked);
        }
        if (condition instanceof BuildingCondition.None none) {
            return none.conditions().stream().anyMatch(FarmTraitFrameworkGameTests::mentionsLinked);
        }
        return false;
    }

    private static void collectNeeds(BuildingCondition condition, Map<String, MetricNeed> needs) {
        if (condition instanceof BuildingCondition.Compare compare) {
            if (compare.scope() != BuildingCondition.ConditionScope.SELF) {
                throw new IllegalArgumentException("linked condition needs a linked metric: " + compare.metric());
            }
            MetricNeed need = needs.computeIfAbsent(compare.metric(), key -> new MetricNeed());
            need.minSample = Math.max(need.minSample, compare.minSample());
            double value = compare.value();
            switch (compare.operator()) {
                case AT_LEAST -> need.lower = need.lower == null ? value : Math.max(need.lower, value);
                case ABOVE -> {
                    double bound = value + 0.001D;
                    need.lower = need.lower == null ? bound : Math.max(need.lower, bound);
                }
                case AT_MOST -> need.upper = need.upper == null ? value : Math.min(need.upper, value);
                case BELOW -> {
                    double bound = value - 0.001D;
                    need.upper = need.upper == null ? bound : Math.min(need.upper, bound);
                }
                case EQUALS -> need.exact = value;
            }
        } else if (condition instanceof BuildingCondition.All all) {
            for (BuildingCondition child : all.conditions()) {
                collectNeeds(child, needs);
            }
        } else if (condition instanceof BuildingCondition.Any any) {
            BuildingCondition chosen = null;
            for (BuildingCondition child : any.conditions()) {
                if (!mentionsLinked(child)) {
                    chosen = child;
                    break;
                }
            }
            if (chosen == null) {
                chosen = any.conditions().getFirst();
            }
            collectNeeds(chosen, needs);
        } else if (condition instanceof BuildingCondition.None) {
            // No shipped trait uses a negated condition; leave its metrics absent.
        } else {
            throw new IllegalArgumentException("unsupported condition " + condition);
        }
    }

    private static void collectNodeNeeds(BuildingProfile profile, BuildingProfile.Node node,
            Map<String, MetricNeed> needs, Set<String> seen) {
        if (!seen.add(node.id())) {
            return;
        }
        collectNeeds(node.condition(), needs);
        if (node.layer() == BuildingProfile.Node.Layer.STYLE) {
            for (BuildingProfile.Root root : profile.styles()) {
                if (root.id().equals(node.axisId())) {
                    collectNeeds(root.when(), needs);
                }
            }
        }
        for (String parentId : node.parents()) {
            if (parentId.equals(node.axisId())) {
                continue;
            }
            BuildingProfile.Node parent = profile.node(parentId).orElseThrow(
                () -> new IllegalArgumentException("missing parent node " + parentId));
            collectNodeNeeds(profile, parent, needs, seen);
        }
    }

    private static int requiredGrade(BuildingProfile profile, BuildingProfile.Node node, Set<String> seen) {
        if (!seen.add(node.id())) {
            return node.minGrade();
        }
        int grade = node.minGrade();
        for (String parentId : node.parents()) {
            if (parentId.equals(node.axisId())) {
                continue;
            }
            BuildingProfile.Node parent = profile.node(parentId).orElseThrow(
                () -> new IllegalArgumentException("missing parent node " + parentId));
            grade = Math.max(grade, requiredGrade(profile, parent, seen));
        }
        return grade;
    }

    private static BuildingMetrics metrics(Map<String, MetricNeed> needs) {
        BuildingMetrics.Builder builder = BuildingMetrics.builder();
        for (Map.Entry<String, MetricNeed> entry : needs.entrySet()) {
            MetricNeed need = entry.getValue();
            double value;
            if (need.exact != null) {
                value = need.exact;
            } else if (need.lower != null && need.upper != null) {
                value = (need.lower + need.upper) / 2.0D;
            } else if (need.lower != null) {
                value = need.lower;
            } else if (need.upper != null) {
                value = need.upper;
            } else {
                value = 0.0D;
            }
            builder.metric(entry.getKey(), value, Math.max(1, need.minSample));
        }
        return builder.build();
    }

    private static BuildingEvaluation evaluateNode(BuildingProfile profile, BuildingProfile.Node node, int grade,
            BuildingMetrics self, Set<String> mechanisms) {
        BuildingInput input = BuildingInput.builder(grade).self(self).mechanisms(mechanisms).build();
        return node.layer() == BuildingProfile.Node.Layer.STYLE
            ? BuildingEvaluator.evaluateSubarea(profile, input)
            : BuildingEvaluator.evaluate(profile, input);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void everyShippedTraitTierReachesActiveAndStaysUnmetWithoutItsMetrics(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        helper.assertValueEqual(profile.nodes().size(), 36, "the farm ships thirty-six trait tiers");
        helper.assertValueEqual(profile.chains().size(), 14, "the farm ships fourteen trait chains");
        Set<String> mechanisms = new LinkedHashSet<>();
        for (BuildingProfile.Node node : profile.nodes()) {
            mechanisms.addAll(node.requiresMechanism());
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            mechanisms.addAll(craft.requiresMechanism());
        }
        List<String> notActive = new ArrayList<>();
        List<String> activeWithoutMetrics = new ArrayList<>();
        BuildingMetrics empty = BuildingMetrics.builder().build();
        for (BuildingProfile.Node node : profile.nodes()) {
            Map<String, MetricNeed> needs = new LinkedHashMap<>();
            collectNodeNeeds(profile, node, needs, new HashSet<>());
            int grade = requiredGrade(profile, node, new HashSet<>());
            BuildingEvaluation satisfied = evaluateNode(profile, node, grade, metrics(needs), mechanisms);
            BuildingEvaluation.EntryResult active = satisfied.entry(node.id()).orElse(null);
            if (active == null || active.status() != BuildingEvaluation.EntryStatus.ACTIVE) {
                notActive.add(node.id() + "=" + (active == null ? "missing" : active.status().name()));
            }
            if (node.layer() == BuildingProfile.Node.Layer.STYLE
                    && !satisfied.entries().stream().allMatch(entry -> entry.layer() == BuildingEvaluation.Layer.STYLE)) {
                notActive.add(node.id() + "=non-style-entry");
            }
            BuildingEvaluation unmet = evaluateNode(profile, node, grade, empty, mechanisms);
            if (unmet.entry(node.id()).map(entry -> entry.status() == BuildingEvaluation.EntryStatus.ACTIVE)
                    .orElse(false)) {
                activeWithoutMetrics.add(node.id());
            }
        }
        helper.assertTrue(notActive.isEmpty(),
            "every trait tier reaches ACTIVE from its own declared conditions: " + notActive);
        helper.assertTrue(activeWithoutMetrics.isEmpty(),
            "no trait tier is ACTIVE without its metrics: " + activeWithoutMetrics);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void subareaEvaluationsReadOnlyTheirOwnMetrics(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        BuildingMetrics open = BuildingMetrics.builder()
            .metric("canopy_ratio", 0.1D, 9)
            .metric("crop_cells", 9, 9)
            .metric("subarea_cells", 9, 1)
            .metric("edged_sides", 4, 1)
            .build();
        BuildingMetrics walled = BuildingMetrics.builder()
            .metric("canopy_ratio", 0.1D, 9)
            .metric("crop_cells", 9, 9)
            .metric("subarea_cells", 9, 1)
            .metric("edged_sides", 4, 1)
            .metric("enclosure_ratio", 0.9D, 9)
            .metric("has_entry", 1, 1)
            .build();
        BuildingEvaluation first = BuildingEvaluator.evaluateSubarea(profile,
            BuildingInput.builder(0).self(open).mechanisms(FarmStyles.MECHANISMS).build());
        BuildingEvaluation second = BuildingEvaluator.evaluateSubarea(profile,
            BuildingInput.builder(0).self(walled).mechanisms(FarmStyles.MECHANISMS).build());
        helper.assertValueEqual(first.style().matched().orElseThrow(), "garden",
            "the open garden subarea reads as a garden");
        helper.assertValueEqual(first.entry("small_garden").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "nine edged subarea cells earn the small garden tier");
        helper.assertValueEqual(first.entry("walled_garden").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED,
            "the open garden does not borrow another subarea's enclosure");
        helper.assertValueEqual(second.entry("small_garden").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "the enclosed subarea still earns its small garden tier");
        helper.assertValueEqual(second.entry("walled_garden").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "the enclosed subarea earns the walled garden tier");
        helper.assertTrue(second.contributions().stream()
                .allMatch(contribution -> contribution.layer() == BuildingEvaluation.Layer.STYLE),
            "a subarea evaluation only contributes style-layer effects: " + second.contributions());
        helper.assertTrue(second.entry("bountiful").isEmpty(),
            "a subarea evaluation produces no area node entries");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void warmGreenhouseStreakEarnsTheFortyEightHourBuffer(GameTestHelper helper) {
        FarmTraitState state = new FarmTraitState();
        state.ensureSubarea("shed", 0L);
        for (int day = 1; day <= 14; day++) {
            state.settleDay(day, day * DAY_TICKS, true, Map.of("shed", true));
        }
        helper.assertTrue(!state.warmSteady("shed", 14L * DAY_TICKS, false),
            "fourteen warm days do not earn the steady warm buffer yet");
        state.settleDay(15L, 15L * DAY_TICKS, true, Map.of("shed", true));
        helper.assertTrue(state.warmSteady("shed", 15L * DAY_TICKS, false),
            "fifteen consecutive warm days activate steady warm");
        long hold = 15L * DAY_TICKS + FarmTraitState.WARM_HOLD_TICKS;
        helper.assertTrue(state.warmSteady("shed", hold, false),
            "the buffer holds through forty-eight game hours after the condition lapses");
        state.settleDay(16L, 16L * DAY_TICKS, true, Map.of("shed", false));
        helper.assertTrue(state.warmSteady("shed", 16L * DAY_TICKS, false),
            "a lapsed day inside the buffer keeps the warmth");
        state.settleDay(17L, 17L * DAY_TICKS, true, Map.of("shed", false));
        helper.assertTrue(state.warmSteady("shed", hold, false),
            "the edge of the buffer still keeps the warmth");
        state.settleDay(18L, 18L * DAY_TICKS, true, Map.of("shed", false));
        helper.assertTrue(!state.warmSteady("shed", 18L * DAY_TICKS, false),
            "past the buffer the lapsed condition clears the warmth");
        state.settleDay(19L, 19L * DAY_TICKS, true, Map.of("shed", true));
        helper.assertTrue(!state.warmSteady("shed", 19L * DAY_TICKS, false),
            "warming again needs a fresh fifteen-day streak for the buffer");
        helper.assertTrue(state.warmSteady("shed", 19L * DAY_TICKS, true),
            "while the condition holds the warmth reads true");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void growingStreakAndLastingGardenCountWholeDaysAndReset(GameTestHelper helper) {
        FarmTraitState state = new FarmTraitState();
        state.ensureSubarea("garden-a", 100L);
        state.ensureSubarea("garden-a", 500L);
        helper.assertValueEqual(state.ageDays("garden-a", 129L), 29,
            "the first record day anchors the subarea age");
        helper.assertValueEqual(state.ageDays("garden-a", 130L), 30,
            "thirty days after the first record the garden is lasting");
        state.retain(Set.of());
        state.ensureSubarea("garden-a", 200L);
        helper.assertValueEqual(state.ageDays("garden-a", 205L), 5,
            "a redrawn subarea starts counting its age afresh");

        state.settleDay(1L, 1L * DAY_TICKS, true, Map.of());
        state.settleDay(2L, 2L * DAY_TICKS, true, Map.of());
        state.settleDay(3L, 3L * DAY_TICKS, true, Map.of());
        helper.assertValueEqual(state.growStreak(), 3, "three growing days count a streak of three");
        state.settleDay(3L, 3L * DAY_TICKS + 100L, true, Map.of());
        helper.assertValueEqual(state.growStreak(), 3, "a second sweep on the same day changes nothing");
        state.settleDay(4L, 4L * DAY_TICKS, false, Map.of());
        helper.assertValueEqual(state.growStreak(), 0, "a day without crops resets the growing streak");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void traitStateRoundTripsThroughNbtWithDailyLimits(GameTestHelper helper) {
        FarmTraitState state = new FarmTraitState();
        state.ensureSubarea("field-a", 10L);
        state.settleDay(1L, 1L * DAY_TICKS, true, Map.of("field-a", true));
        state.settleDay(2L, 2L * DAY_TICKS, true, Map.of("field-a", true));
        helper.assertValueEqual(state.takeSeeds("field-a", 20L, 2, 2), 2,
            "the first harvest takes both extra seeds of the day");
        helper.assertValueEqual(state.takeSeeds("field-a", 20L, 1, 2), 0,
            "the same day grants no more seeds beyond the daily cap");
        helper.assertValueEqual(state.takeSeeds("field-a", 21L, 1, 2), 1,
            "a new day resets the seed allowance");
        helper.assertTrue(state.takeSubareaFirst("field-a", 20L),
            "the first harvest of the day earns the subarea deposit");
        helper.assertTrue(!state.takeSubareaFirst("field-a", 20L),
            "a second harvest on the same day earns nothing more");
        helper.assertTrue(state.takeSubareaFirst("field-a", 21L),
            "the subarea deposit returns on the next day");
        helper.assertTrue(state.takeAreaFirst(20L), "the area deposit is earned once per day");
        helper.assertTrue(!state.takeAreaFirst(20L), "the area deposit is not repeated on the same day");
        helper.assertTrue(state.takeAreaFirst(21L), "the area deposit returns on the next day");
        FarmTraitState loaded = FarmTraitState.load(state.save());
        helper.assertValueEqual(loaded.growStreak(), 2, "the growing streak survives a save and load");
        helper.assertValueEqual(loaded.ageDays("field-a", 12L), 2, "the subarea age survives a save and load");
        helper.assertValueEqual(loaded.takeSeeds("field-a", 21L, 2, 2), 1,
            "the daily seed count survives a save and load, leaving one portion of the day");
        helper.assertTrue(!loaded.takeAreaFirst(21L), "the daily area deposit flag survives a save and load");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void v36TraitsLoadIntoAFreshZeroedStore(GameTestHelper helper) {
        CompoundTag raw = new CompoundTag();
        ListTag colonies = new ListTag();
        CompoundTag colony = new CompoundTag();
        CompoundTag keeps = new CompoundTag();
        CompoundTag farming = new CompoundTag();
        CompoundTag made = new CompoundTag();
        made.putInt("marker", 3);
        farming.put("made", made);
        keeps.put("folkways_vanilla:farming", farming);
        colony.put("keeps", keeps);
        colonies.add(colony);
        raw.put("colonies", colonies);

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 35);
        CompoundTag stored = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0)
            .getCompound("keeps").getCompound("folkways_vanilla:farming");
        helper.assertTrue(stored.contains("traits", Tag.TAG_COMPOUND), "the upgrade writes the traits keep");
        helper.assertTrue(stored.getCompound("made").getInt("marker") == 3,
            "the upgrade leaves the existing farm state untouched");
        FarmTraitState state = FarmTraitState.load(stored.getCompound("traits"));
        helper.assertValueEqual(state.growStreak(), 0, "an upgraded farm starts its growing streak from zero");
        state.ensureSubarea("fresh", 40L);
        helper.assertValueEqual(state.ageDays("fresh", 40L), 0,
            "a subarea first seen on the upgrade day starts at age zero");
        helper.assertTrue(!state.warmSteady("fresh", 40L * DAY_TICKS, false),
            "an upgraded farm is granted no warm buffer");
        helper.succeed();
    }

    private static void collectCardKeys(List<Line> lines, List<String> keys, List<String> texts) {
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walkCard(text.component(), keys, texts);
            }
        }
    }

    private static void walkCard(Component component, List<String> keys, List<String> texts) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walkCard(child, keys, texts);
                } else if (arg != null) {
                    texts.add(arg.toString());
                }
            }
        } else {
            texts.add(component.getString());
        }
        for (Component sibling : component.getSiblings()) {
            walkCard(sibling, keys, texts);
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void areaPanelShowsOneRowPerUnlockedChainAndSummarizesLockedChains(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        Set<String> mechanisms = new LinkedHashSet<>();
        for (BuildingProfile.Node node : profile.nodes()) {
            mechanisms.addAll(node.requiresMechanism());
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            mechanisms.addAll(craft.requiresMechanism());
        }
        Map<String, MetricNeed> needs = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (BuildingProfile.Chain chain : profile.chains()) {
            if (!"area".equals(chain.panel())) {
                continue;
            }
            BuildingProfile.Node first = profile.node(chain.steps().getFirst()).orElseThrow();
            collectNodeNeeds(profile, first, needs, seen);
        }
        collectNodeNeeds(profile, profile.node("by_water").orElseThrow(), needs, seen);
        BuildingMetrics metrics = metrics(needs);
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile,
            BuildingInput.builder(2).self(metrics).mechanisms(mechanisms).build());
        List<Line> lines = FarmCardLines.lines(profile, evaluation, metrics, 2);
        List<String> keys = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        collectCardKeys(lines, keys, texts);
        helper.assertValueEqual(keys.stream().filter(key -> key.equals("folkways.farm.card.trait_line")).count(), 5L,
            "five unlocked area chains show five trait rows: " + keys);
        helper.assertValueEqual(keys.stream()
                .filter(key -> key.equals("folkways.farm.card.traits_locked")).count(), 0L,
            "no locked summary appears while every area chain is unlocked: " + keys);
        helper.assertTrue(keys.contains("folkways.farm.node.by_water"),
            "the highest active tier of the water chain is named: " + keys);
        helper.assertFalse(keys.contains("folkways.farm.node.bountiful"),
            "lower tiers of an unlocked chain are not listed: " + keys);
        helper.assertFalse(keys.contains("folkways.farm.node.ever_green"),
            "a locked next tier is not listed as a row: " + keys);

        List<Line> panel = FarmCardLines.panelLines(profile, evaluation);
        List<String> panelKeys = new ArrayList<>();
        collectCardKeys(panel, panelKeys, new ArrayList<>());
        helper.assertValueEqual(panelKeys.stream()
                .filter(key -> key.equals("folkways.farm.card.trait_line")).count(), 5L,
            "the facility panel keeps the unlocked trait rows: " + panelKeys);
        helper.assertTrue(panelKeys.stream().noneMatch(key -> key.equals("folkways.farm.card.grade")
                || key.startsWith("folkways.farm.card.style_") || key.startsWith("folkways.farm.card.root_")
                || key.startsWith("folkways.farm.card.entry_") || key.equals("folkways.farm.card.traits_locked")
                || key.equals("folkways.farm.card.locked_tier")),
            "the facility panel drops grading, gaps and locked tiers: " + panelKeys);
        if (!evaluation.contributions().isEmpty()) {
            helper.assertTrue(panelKeys.contains("folkways.farm.card.trait_effects")
                    && panelKeys.contains("folkways.farm.card.trait_effect"),
                "the panel lists the merged effects: " + panelKeys);
        }
        List<Line> kept = FacilityPanel.keep(panel, key -> FacilityPanel.cardKey("folkways.farm", key));
        List<String> keptKeys = new ArrayList<>();
        collectCardKeys(kept, keptKeys, new ArrayList<>());
        helper.assertValueEqual(keptKeys.stream()
                .filter(key -> key.equals("folkways.farm.card.trait_line")).count(), 5L,
            "the facility panel keeps the new trait rows: " + keptKeys);

        BuildingMetrics empty = BuildingMetrics.builder().build();
        BuildingEvaluation lockedOnly = BuildingEvaluator.evaluate(profile,
            BuildingInput.builder(0).self(empty).mechanisms(mechanisms).build());
        List<String> lockedKeys = new ArrayList<>();
        List<String> lockedTexts = new ArrayList<>();
        collectCardKeys(FarmCardLines.lines(profile, lockedOnly, empty, 0), lockedKeys, lockedTexts);
        helper.assertValueEqual(lockedKeys.stream()
                .filter(key -> key.equals("folkways.farm.card.trait_line")).count(), 0L,
            "locked area chains produce no trait rows: " + lockedKeys);
        helper.assertValueEqual(lockedKeys.stream()
                .filter(key -> key.equals("folkways.farm.card.traits_locked")).count(), 1L,
            "locked area chains are summarized in one line: " + lockedKeys);
        helper.assertTrue(lockedTexts.contains("5"),
            "the summary counts the five locked chains: " + lockedTexts);
        helper.assertTrue(lockedKeys.contains("folkways.farm.node.bountiful"),
            "the summary names the first locked chain's next tier: " + lockedKeys);
        helper.succeed();
    }
}
