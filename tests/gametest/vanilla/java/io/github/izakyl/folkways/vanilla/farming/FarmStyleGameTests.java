package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmStyleGameTests {

    private static final ResourceLocation CONFLICT_PROFILE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w13_conflict");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmStyleGameTests.class);
    }

    private static Set<BlockPos> placeCrops(GameTestHelper helper, ServerLevel level, int width, int depth,
            int covered, int startX, int startZ) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        BlockPos origin = helper.absolutePos(new BlockPos(startX, 1, startZ));
        int index = 0;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                BlockPos ground = origin.offset(x, 0, z);
                level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.WHEAT.defaultBlockState()
                    .setValue(CropBlock.AGE, 7));
                if (index++ < covered) {
                    level.setBlockAndUpdate(ground.above(2), Blocks.GLASS.defaultBlockState());
                }
                cells.add(ground.immutable());
            }
        }
        return cells;
    }

    private static void cover(GameTestHelper helper, ServerLevel level, Set<BlockPos> cells, int count, boolean glass) {
        int index = 0;
        for (BlockPos ground : cells) {
            if (index++ >= count) {
                break;
            }
            level.setBlockAndUpdate(ground.above(2),
                glass ? Blocks.GLASS.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
    }

    private static void collectKeys(List<Line> lines, List<String> keys, List<String> texts) {
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys, texts);
            }
        }
    }

    private static void walk(Component component, List<String> keys, List<String> texts) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys, texts);
                } else if (arg != null) {
                    texts.add(arg.toString());
                }
            }
        } else {
            texts.add(component.getString());
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys, texts);
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void gardenMatchesAtNineCropsAndIsUndeterminedBelow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<BlockPos> cells = placeCrops(helper, level, 3, 3, 0, 1, 1);
        BlockPos last = cells.stream().reduce((first, second) -> second).orElseThrow();
        level.setBlockAndUpdate(last.above(), Blocks.AIR.defaultBlockState());
        Set<BlockPos> eight = new LinkedHashSet<>(cells);
        ZoneView eightZone = FieldChoresGameTests.zone(level, eight);
        FarmStyles.Reading below = FarmStyles.read(level, eightZone, 0, FarmStyles.MECHANISMS);
        helper.assertValueEqual(below.metrics().cropCells(), 8, "eight standing crops are counted");
        helper.assertValueEqual(below.evaluation().style().status(),
            BuildingEvaluation.AxisStatus.UNDETERMINED, "eight crops leave the style undetermined");
        helper.assertTrue(below.evaluation().contributions().isEmpty(), "undetermined style contributes no effects");
        List<String> belowKeys = new ArrayList<>();
        List<String> belowTexts = new ArrayList<>();
        collectKeys(FarmCardLines.lines(below.profile(), below.evaluation(), below.metrics().self(), below.grade()),
            belowKeys, belowTexts);
        helper.assertTrue(belowKeys.contains("folkways.farm.card.style_undetermined"),
            "undetermined style is written on the card: " + belowKeys);
        helper.assertTrue(belowKeys.contains("folkways.farm.card.root_failed"),
            "unmet roots show their conditions: " + belowKeys);
        helper.assertTrue(belowKeys.contains("folkways.farm.card.sampled"),
            "too few canopy samples show the sample count: " + belowKeys);
        helper.assertTrue(belowTexts.contains("8"), "the current crop count is shown: " + belowTexts);
        helper.assertTrue(belowTexts.contains("9"), "the required crop count is shown: " + belowTexts);

        level.setBlockAndUpdate(last.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        ZoneView nineZone = FieldChoresGameTests.zone(level, cells);
        FarmStyles.Reading nine = FarmStyles.read(level, nineZone, 0, FarmStyles.MECHANISMS);
        helper.assertValueEqual(nine.metrics().cropCells(), 9, "nine standing crops are counted");
        helper.assertValueEqual(nine.evaluation().style().matched().orElseThrow(), "garden",
            "nine open crops match the garden style");
        helper.assertTrue(Math.abs(nine.metrics().self().of("canopy_ratio").orElseThrow().value()) < 1.0E-9D,
            "open crops have no canopy cover");
        helper.assertTrue(nine.evaluation().contributions().isEmpty(),
            "grade zero nodes and unmet craft contribute no effects");
        List<String> nineKeys = new ArrayList<>();
        List<String> nineTexts = new ArrayList<>();
        collectKeys(FarmCardLines.lines(nine.profile(), nine.evaluation(), nine.metrics().self(), nine.grade()),
            nineKeys, nineTexts);
        helper.assertTrue(nineKeys.contains("folkways.farm.card.style_active"),
            "active style is written on the card: " + nineKeys);
        helper.assertTrue(nineKeys.contains("folkways.farm.card.root_active"),
            "the matched root is active: " + nineKeys);
        helper.assertTrue(nineKeys.contains("folkways.farm.card.entry_grade"),
            "nodes below their grade show the grade requirement: " + nineKeys);
        helper.assertTrue(nineKeys.contains("folkways.farm.card.entry_not_ready"),
            "beauty placeholders show mechanism not ready: " + nineKeys);
        helper.assertTrue(nineKeys.contains("folkways.farm.card.entry_unsatisfied"),
            "unmet craft shows its current values: " + nineKeys);
        helper.assertTrue(nineKeys.contains("folkways.farm.card.condition"), "condition lines are rendered");
        helper.assertValueEqual(nine.evaluation().entry("bee_pollination").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "bee pollination needs hives and flowers");
        helper.assertValueEqual(nine.evaluation().entry("farmhouse").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "farmhouse needs its shelter, stations and decorations");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void fieldMatchesAtNinetySixCropsAndGardenAtNinetyFive(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<BlockPos> cells = placeCrops(helper, level, 12, 8, 0, 1, 1);
        ZoneView zone = FieldChoresGameTests.zone(level, cells);
        FarmStyles.Reading field = FarmStyles.read(level, zone, 0, FarmStyles.MECHANISMS);
        helper.assertValueEqual(field.metrics().cropCells(), 96, "ninety-six crops are counted");
        helper.assertValueEqual(field.evaluation().style().matched().orElseThrow(), "field",
            "ninety-six open crops match the field style");
        List<String> fieldKeys = new ArrayList<>();
        collectKeys(FarmCardLines.lines(field.profile(), field.evaluation(), field.metrics().self(), field.grade()),
            fieldKeys, new ArrayList<>());
        helper.assertTrue(fieldKeys.contains("folkways.farm.style.field"),
            "the field root name is shown: " + fieldKeys);

        BlockPos removed = cells.iterator().next();
        level.setBlockAndUpdate(removed.above(), Blocks.AIR.defaultBlockState());
        FarmStyles.Reading garden = FarmStyles.read(level, zone, 0, FarmStyles.MECHANISMS);
        helper.assertValueEqual(garden.metrics().cropCells(), 95, "ninety-five standing crops are counted");
        helper.assertValueEqual(garden.evaluation().style().matched().orElseThrow(), "garden",
            "ninety-five crops fall back to the garden style");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void canopySplitSwitchesAtHalfCover(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<BlockPos> cells = placeCrops(helper, level, 5, 2, 5, 1, 1);
        ZoneView zone = FieldChoresGameTests.zone(level, cells);
        FarmStyles.Reading covered = FarmStyles.read(level, zone, 0, FarmStyles.MECHANISMS);
        double ratio = covered.metrics().self().of("canopy_ratio").orElseThrow().value();
        helper.assertTrue(Math.abs(ratio - 0.5D) < 1.0E-9D, "five of ten crops covered is exactly half: " + ratio);
        helper.assertValueEqual(covered.evaluation().style().matched().orElseThrow(), "greenhouse",
            "half cover matches the greenhouse style");

        cover(helper, level, cells, 1, false);
        FarmStyles.Reading open = FarmStyles.read(level, zone, 0, FarmStyles.MECHANISMS);
        double openRatio = open.metrics().self().of("canopy_ratio").orElseThrow().value();
        helper.assertTrue(Math.abs(openRatio - 0.4D) < 1.0E-9D, "four of ten covered is open: " + openRatio);
        helper.assertValueEqual(open.evaluation().style().matched().orElseThrow(), "garden",
            "less than half cover matches the garden style");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void hysteresisKeepsConfirmedStyleUntilStableSamples(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<BlockPos> cells = placeCrops(helper, level, 3, 3, 0, 1, 1);
        ZoneView zone = FieldChoresGameTests.zone(level, cells);
        FarmStyles styles = new FarmStyles();
        try {
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(zone.id()).style().matched().orElseThrow(), "garden",
                "the first sample confirms the garden style immediately");
            cover(helper, level, cells, 5, true);
            styles.markDirty(zone.id());
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(zone.id()).style().matched().orElseThrow(), "garden",
                "one greenhouse sample keeps the confirmed garden style");
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(zone.id()).style().matched().orElseThrow(), "greenhouse",
                "a second consecutive greenhouse sample switches the style");

            cover(helper, level, cells, 5, false);
            styles.markDirty(zone.id());
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(zone.id()).style().matched().orElseThrow(), "greenhouse",
                "one open sample does not switch back immediately");
            cover(helper, level, cells, 5, true);
            styles.markDirty(zone.id());
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(zone.id()).style().matched().orElseThrow(), "greenhouse",
                "returning to the confirmed style drops the pending switch");
            cover(helper, level, cells, 5, false);
            styles.markDirty(zone.id());
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(zone.id()).style().matched().orElseThrow(), "greenhouse",
                "a single toggled sample still does not switch");
        } finally {
            styles.close();
            FarmStyles.unpublish(zone.id());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void beeCraftActivatesPublishesAndNodesWaitForMechanism(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<BlockPos> cells = placeCrops(helper, level, 3, 3, 0, 1, 1);
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(origin.offset(-1, 0, 0), Blocks.BEEHIVE.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(-2, 0, 0), Blocks.BEE_NEST.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(0, 0, -1), Blocks.POPPY.defaultBlockState());
        ZoneView zone = FieldChoresGameTests.zone(level, cells);
        FarmStyles styles = new FarmStyles();
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FarmStyles.installSource();
            styles.observe(level, zone);
            Optional<BuildingEvaluation> published = FacilityEffects.evaluation(zone.id(), FarmingContent.PLOT);
            helper.assertTrue(published.isPresent(), "the farm evaluation is published to FacilityEffects");
            BuildingEvaluation evaluation = published.get();
            helper.assertValueEqual(evaluation.style().matched().orElseThrow(), "garden",
                "nine crops with hives keep the garden style");
            helper.assertValueEqual(evaluation.entry("bee_pollination").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "two hives and one flower activate bee pollination");
            helper.assertValueEqual(evaluation.contributions().size(), 1,
                "only the bee craft contributes at grade zero: " + evaluation.contributions());
            helper.assertValueEqual(evaluation.contributions().getFirst().sourceId(), "bee_pollination",
                "the bee craft is the source of the active effect");
            FacilityEffectLedger ledger = FacilityEffects.atFacility(evaluation);
            helper.assertTrue(Math.abs(ledger.premiumChanceBonus() - 0.05D) < 1.0E-9D,
                "bee pollination contributes premium chance: " + ledger.premiumChanceBonus());
            helper.assertTrue(Math.abs(ledger.primaryOutputBonus()) < 1.0E-9D,
                "no output-count entry applied at grade zero: " + ledger.primaryOutputBonus());

            FarmStyles.Reading graded = FarmStyles.read(level, zone, 1, FarmStyles.MECHANISMS);
            helper.assertValueEqual(graded.evaluation().entry("water_fertilizer").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.UNSATISFIED, "water and fertilizer need water and compost first");
            helper.assertValueEqual(graded.evaluation().entry("seed_keeping").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.UNSATISFIED, "seed keeping needs crop variety and storage first");
            helper.assertValueEqual(graded.evaluation().entry("rotation").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "rotation waits for its grade first");
            helper.assertTrue(graded.evaluation().contributions().stream()
                    .noneMatch(contribution -> contribution.layer() == BuildingEvaluation.Layer.STYLE),
                "mechanism-not-ready nodes contribute no effects");
            FarmStyles.Reading higher = FarmStyles.read(level, zone, 2, FarmStyles.MECHANISMS);
            helper.assertValueEqual(higher.evaluation().entry("rotation").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.PARENT_INACTIVE, "rotation waits for its parent at grade two");
            helper.assertTrue(higher.evaluation().contributions().stream()
                    .noneMatch(contribution -> contribution.layer() == BuildingEvaluation.Layer.STYLE),
                "a child of a mechanism-not-ready parent contributes no effects");
            List<String> keys = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            collectKeys(FarmCardLines.lines(higher.profile(), higher.evaluation(), higher.metrics().self(),
                higher.grade()), keys, texts);
            helper.assertTrue(keys.contains("folkways.farm.card.entry_not_ready"),
                "mechanism-not-ready entries are labelled: " + keys);
            helper.assertTrue(texts.contains("M10"), "missing mechanisms are named: " + texts);
            helper.assertTrue(keys.contains("folkways.farm.card.entry_parent"),
                "the child of an inactive node names its prerequisite: " + keys);
        } finally {
            styles.close();
            FarmStyles.unpublish(zone.id());
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void conflictProfileShowsConflictAndContributesNothing(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(CONFLICT_PROFILE);
        helper.assertTrue(BuildingProfiles.diagnostics().stream().anyMatch(item ->
                item.code().equals("static_style_conflict") && item.source().equals(CONFLICT_PROFILE.toString())),
            "the overlapping test roots are reported as a static conflict");
        BuildingMetrics metrics = BuildingMetrics.builder().metric("crop_cells", 1, 1).build();
        BuildingEvaluation evaluation = FarmStyles.evaluate(profile, metrics, 0, FarmStyles.MECHANISMS);
        helper.assertValueEqual(evaluation.style().status(), BuildingEvaluation.AxisStatus.CONFLICT,
            "two matching roots conflict");
        helper.assertValueEqual(evaluation.style().candidates(), List.of("alpha", "beta"),
            "both matching roots are listed");
        helper.assertValueEqual(evaluation.entry("alpha_node").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "style nodes do not activate on a conflicted axis");
        helper.assertTrue(evaluation.contributions().isEmpty(), "a conflicted style contributes no effects");
        helper.assertTrue(evaluation.diagnostics().stream().anyMatch(item -> item.code().equals("style_conflict")),
            "runtime conflict is reported to diagnostics");
        List<String> keys = new ArrayList<>();
        collectKeys(FarmCardLines.lines(profile, evaluation, metrics, 0), keys, new ArrayList<>());
        helper.assertTrue(keys.contains("folkways.farm.card.style_conflict"), "the card shows style conflict: " + keys);
        helper.assertTrue(keys.contains("folkways.farm.card.root_conflict"), "conflicting roots are marked: " + keys);
        helper.succeed();
    }
}
