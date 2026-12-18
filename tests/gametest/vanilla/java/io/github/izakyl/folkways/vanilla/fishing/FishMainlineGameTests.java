package io.github.izakyl.folkways.vanilla.fishing;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.output.api.FacilityOutput;
import io.github.izakyl.folkways.core.output.api.OutputBatch;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.OutputProfile;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.Fields;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.RoomUses;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FishMainlineGameTests {

    private static final ResourceLocation FISHING_WORK =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fishing");
    private static final ResourceLocation OTHER_WORK =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fish_sorting");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FishMainlineGameTests.class);
    }

    private static void clearArea(ServerLevel level, BlockPos origin, int radiusX, int radiusZ, int below, int height) {
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-radiusX, 0, -radiusZ),
                origin.offset(radiusX, 0, radiusZ))) {
            for (int dy = -below; dy <= height; dy++) {
                level.setBlockAndUpdate(floor.above(dy), Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(floor.below(), Blocks.STONE.defaultBlockState());
        }
    }

    private static void walk(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys);
        }
    }

    private static List<String> keys(List<Line> lines) {
        List<String> keys = new ArrayList<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys);
            }
        }
        return keys;
    }

    private static ZoneView viewOf(ColonyFront front, ServerLevel level, UUID zone) {
        return front.zonesIn(level).stream().filter(found -> found.id().equals(zone)).findFirst().orElseThrow();
    }

    private static final class FishMetrics {
        private final Map<String, double[]> values = new LinkedHashMap<>();

        FishMetrics() {
            put("fish_cells", 20, 20);
            put("roofed_cells", 0, 20);
            put("spots", 0, 20);
            put("open_water_spots", 0, 20);
            put("continuous_spots", 0, 20);
            put("shaded_spots", 0, 20);
            put("seat_blocks", 0, 20);
            put("rail_blocks", 0, 20);
            put("storage_blocks", 0, 20);
            put("sorting_stations", 0, 20);
            put("preserving_stations", 0, 20);
            put("processing_marks", 0, 20);
            put("decoration_kinds", 0, 20);
            put("decoration_blocks", 0, 20);
            put("shore_decor_run", 0, 20);
            put("lamp_blocks", 0, 20);
            put("sign_blocks", 0, 20);
            put("lamp_run", 0, 20);
            put("lit_spots", 0, 20);
            put("water_cells", 12, 12);
            put("open_water_cells", 12, 12);
            put("water_openness", 1.0D, 12);
            put("deep_water_depth", 0, 12);
            put("deep_water_area", 0, 12);
            put("living_water_cells", 0, 12);
            put("night_time", 0, 20);
            put("night_reachable", 0, 20);
        }

        private void put(String name, double value, int samples) {
            values.put(name, new double[] {value, samples});
        }

        FishMetrics metric(String name, double value, int samples) {
            put(name, value, samples);
            return this;
        }

        BuildingMetrics build() {
            BuildingMetrics.Builder builder = BuildingMetrics.builder();
            values.forEach((name, pair) -> builder.metric(name, pair[0], (int) pair[1]));
            return builder.build();
        }
    }

    private static FishMetrics base() {
        return new FishMetrics();
    }

    private static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics metrics, int grade,
            Collection<String> mechanisms) {
        return FishStyles.evaluate(profile, metrics, grade, mechanisms);
    }

    private static boolean hasContribution(BuildingEvaluation evaluation, String source, ResourceLocation stat) {
        return evaluation.contributions().stream().anyMatch(contribution ->
            contribution.sourceId().equals(source) && contribution.effect().stat().equals(stat));
    }

    private static double metric(BuildingMetrics metrics, String name) {
        return metrics.of(name).orElseThrow().value();
    }

    private static void assertClose(GameTestHelper helper, double actual, double expected, String message) {
        helper.assertTrue(Math.abs(actual - expected) < 1.0E-9D, message + ": " + actual + " vs " + expected);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void styleTreeCraftBeautyRespectThresholdsGradeAndMechanisms(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FishingContent.PROFILE);
        helper.assertTrue(BuildingProfiles.staticConflicts(profile).isEmpty(),
            "the fish profile has no static root conflicts: " + BuildingProfiles.staticConflicts(profile));
        helper.assertTrue(FishStyles.MECHANISMS.containsAll(Set.of("M14", "M16", "M21")),
            "the fishery mechanisms include M14, M16 and M21: " + FishStyles.MECHANISMS);

        // Style axis: clear fishing (<=2 spots, shade or seat, no sorting/preserving) vs fishery work.
        BuildingMetrics shade = base().metric("spots", 2, 20).metric("shaded_spots", 1, 20).build();
        BuildingEvaluation clearShade = evaluate(profile, shade, 1, FishStyles.MECHANISMS);
        helper.assertValueEqual(clearShade.style().status(), BuildingEvaluation.AxisStatus.MATCHED,
            "two shaded spots match the clear-fishing style");
        helper.assertValueEqual(clearShade.style().matched().orElseThrow(), "clear_fishing",
            "the clear-fishing style is matched");

        BuildingMetrics seat = base().metric("spots", 2, 20).metric("seat_blocks", 1, 20).build();
        helper.assertValueEqual(evaluate(profile, seat, 1, FishStyles.MECHANISMS).style().matched().orElseThrow(),
            "clear_fishing", "a seat without shade also matches clear fishing");

        BuildingMetrics bare = base().metric("spots", 2, 20).build();
        helper.assertValueEqual(evaluate(profile, bare, 1, FishStyles.MECHANISMS).style().status(),
            BuildingEvaluation.AxisStatus.UNDETERMINED, "two spots without shade or seat stay undetermined");

        BuildingMetrics workSpots = base().metric("spots", 3, 20).build();
        BuildingEvaluation work = evaluate(profile, workSpots, 1, FishStyles.MECHANISMS);
        helper.assertValueEqual(work.style().matched().orElseThrow(), "fishery_work",
            "three spots match fishery work");

        BuildingMetrics workProcessing = base().metric("spots", 2, 20).metric("shaded_spots", 1, 20)
            .metric("processing_marks", 1, 20).build();
        helper.assertValueEqual(evaluate(profile, workProcessing, 1, FishStyles.MECHANISMS).style()
                .matched().orElseThrow(), "fishery_work",
            "a sorting or preserving mark makes even two shaded spots fishery work");
        BuildingMetrics empty = base().build();
        helper.assertValueEqual(evaluate(profile, empty, 1, FishStyles.MECHANISMS).style().status(),
            BuildingEvaluation.AxisStatus.UNDETERMINED, "no spots and no processing leaves the style undetermined");

        // Scenic node: clear fishing only, grade one, two decoration kinds, open water.
        BuildingMetrics scenicMetrics = base().metric("spots", 2, 20).metric("shaded_spots", 1, 20)
            .metric("decoration_kinds", 2, 20).build();
        BuildingEvaluation scenic = evaluate(profile, scenicMetrics, 1, FishStyles.MECHANISMS);
        helper.assertValueEqual(scenic.entry("scenic").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "scenic activates under clear fishing at grade one");
        helper.assertTrue(hasContribution(scenic, "scenic", FacilityEffectKeys.SCENERY),
            "scenic contributes scenery: " + scenic.contributions());
        helper.assertValueEqual(FacilityEffects.atWork(scenic, FISHING_WORK.toString()).scenery(), 1.0D,
            "scenic scenery applies to the fishing work scope");
        helper.assertValueEqual(FacilityEffects.atWork(scenic, OTHER_WORK.toString()).scenery(), 0.0D,
            "scenic scenery does not leak into another work scope");
        helper.assertValueEqual(FacilityEffects.atFacility(scenic).scenery(), 0.0D,
            "scenic scenery does not leak into the facility query");
        helper.assertValueEqual(evaluate(profile, scenicMetrics, 0, FishStyles.MECHANISMS)
            .entry("scenic").orElseThrow().status(), BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            "scenic needs grade one");
        BuildingMetrics scenicDark = base().metric("spots", 2, 20).metric("shaded_spots", 1, 20).build();
        helper.assertValueEqual(evaluate(profile, scenicDark, 1, FishStyles.MECHANISMS)
            .entry("scenic").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "scenic needs two decoration kinds");
        BuildingMetrics scenicClosed = base().metric("spots", 2, 20).metric("shaded_spots", 1, 20)
            .metric("decoration_kinds", 2, 20).metric("water_openness", 0.4D, 12).build();
        helper.assertValueEqual(evaluate(profile, scenicClosed, 1, FishStyles.MECHANISMS)
            .entry("scenic").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "scenic needs open water");
        helper.assertValueEqual(evaluate(profile, base().metric("spots", 3, 20)
            .metric("decoration_kinds", 2, 20).build(), 1, FishStyles.MECHANISMS)
            .entry("scenic").orElseThrow().status(), BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            "scenic is unavailable under fishery work");

        // Continuous spots node: fishery work, grade one, four open spots and a rail.
        BuildingMetrics continuousMetrics = base().metric("spots", 3, 20)
            .metric("continuous_spots", 4, 20).metric("rail_blocks", 1, 20).build();
        BuildingEvaluation continuous = evaluate(profile, continuousMetrics, 1, FishStyles.MECHANISMS);
        helper.assertValueEqual(continuous.entry("continuous_spots").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "continuous spots activates at grade one");
        helper.assertTrue(hasContribution(continuous, "continuous_spots", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "continuous spots raises the main output count: " + continuous.contributions());
        FacilityEffectLedger continuousLedger = FacilityEffects.query(continuous, 0,
            EffectContext.builder().work(FISHING_WORK.toString()).build(), FacilityEffects.settings());
        assertClose(helper, continuousLedger.primaryOutputBonus(), 0.05D,
            "continuous spots adds five percent count to fishing work");
        helper.assertValueEqual(evaluate(profile, base().metric("spots", 3, 20)
            .metric("continuous_spots", 4, 20).build(), 1, FishStyles.MECHANISMS)
            .entry("continuous_spots").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "continuous spots needs a rail");
        helper.assertValueEqual(evaluate(profile, continuousMetrics, 0, FishStyles.MECHANISMS)
            .entry("continuous_spots").orElseThrow().status(), BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            "continuous spots needs grade one");

        // Sorting node: grade one, one sorting station and two stores, M14/M16/M21.
        BuildingMetrics sortingMetrics = base().metric("spots", 3, 20).metric("sorting_stations", 1, 20)
            .metric("storage_blocks", 2, 20).build();
        BuildingEvaluation sorting = evaluate(profile, sortingMetrics, 1, FishStyles.MECHANISMS);
        helper.assertValueEqual(sorting.entry("sorting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "sorting activates with a station and two stores");
        helper.assertTrue(hasContribution(sorting, "sorting", FacilityEffectKeys.PREMIUM_CHANCE),
            "sorting raises the premium chance: " + sorting.contributions());
        helper.assertValueEqual(FacilityEffects.atWork(sorting, FISHING_WORK.toString()).premiumChanceBonus(),
            0.03D, "sorting adds three percent premium chance to fishing work");
        BuildingEvaluation sortingNoM14 = evaluate(profile, sortingMetrics, 1, Set.of("M16", "M21"));
        helper.assertValueEqual(sortingNoM14.entry("sorting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "sorting waits for M14 from W30");
        helper.assertTrue(sortingNoM14.entry("sorting").orElseThrow().missingMechanisms().contains("M14"),
            "sorting names the missing M14 mechanism: " + sortingNoM14.entry("sorting").orElseThrow());
        helper.assertValueEqual(evaluate(profile, sortingMetrics, 0, FishStyles.MECHANISMS)
            .entry("sorting").orElseThrow().status(), BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            "sorting needs grade one");

        // Preserving node: parent sorting, grade two, a preserving station and two stores.
        BuildingMetrics preservingMetrics = base().metric("spots", 3, 20)
            .metric("sorting_stations", 1, 20).metric("preserving_stations", 1, 20)
            .metric("storage_blocks", 2, 20).build();
        BuildingEvaluation preserving = evaluate(profile, preservingMetrics, 2, FishStyles.MECHANISMS);
        helper.assertValueEqual(preserving.entry("sorting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "sorting is active before preserving");
        helper.assertValueEqual(preserving.entry("preserving").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "preserving activates at grade two");
        helper.assertTrue(hasContribution(preserving, "preserving", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "preserving raises the main output count: " + preserving.contributions());
        helper.assertValueEqual(evaluate(profile, preservingMetrics, 1, FishStyles.MECHANISMS)
            .entry("preserving").orElseThrow().status(), BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            "preserving needs grade two");
        BuildingMetrics orphanPreserving = base().metric("spots", 3, 20)
            .metric("preserving_stations", 1, 20).metric("storage_blocks", 2, 20).build();
        BuildingEvaluation orphaned = evaluate(profile, orphanPreserving, 2, FishStyles.MECHANISMS);
        helper.assertValueEqual(orphaned.entry("sorting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "sorting needs a sorting station");
        helper.assertValueEqual(orphaned.entry("preserving").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.PARENT_INACTIVE, "preserving stays inactive while sorting is inactive");
        BuildingEvaluation preservingNoM14 = evaluate(profile, preservingMetrics, 2, Set.of("M16", "M21"));
        helper.assertValueEqual(preservingNoM14.entry("sorting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "sorting waits for M14");
        helper.assertValueEqual(preservingNoM14.entry("preserving").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.PARENT_INACTIVE, "preserving waits while sorting is not ready");

        // Craft entries, each tested alone: no other craft condition holds in the base metrics.
        BuildingMetrics deepMetrics = base().metric("deep_water_depth", 3, 12)
            .metric("deep_water_area", 9, 12).build();
        BuildingEvaluation deep = evaluate(profile, deepMetrics, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(deep.entry("deep_water").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "deep water activates at depth three with nine deep cells");
        helper.assertTrue(hasContribution(deep, "deep_water", FacilityEffectKeys.HIGH_TIER_CHANCE),
            "deep water raises the high-tier chance: " + deep.contributions());
        helper.assertValueEqual(FacilityEffects.atWork(deep, FISHING_WORK.toString()).highTierChanceBonus(),
            0.05D, "deep water adds five points of high-tier chance to fishing work");
        helper.assertValueEqual(evaluate(profile, base().metric("deep_water_depth", 2, 12)
            .metric("deep_water_area", 9, 12).build(), 0, FishStyles.MECHANISMS)
            .entry("deep_water").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "deep water needs depth three");
        helper.assertValueEqual(evaluate(profile, base().metric("deep_water_depth", 3, 12)
            .metric("deep_water_area", 8, 12).build(), 0, FishStyles.MECHANISMS)
            .entry("deep_water").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "deep water needs nine deep cells");
        helper.assertValueEqual(evaluate(profile, base().metric("deep_water_depth", 3, 12)
            .metric("deep_water_area", 9, 12).metric("water_openness", 0.4D, 12).build(), 0,
            FishStyles.MECHANISMS).entry("deep_water").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "deep water needs open water");

        BuildingMetrics flowingMetrics = base().metric("living_water_cells", 4, 12).build();
        BuildingEvaluation flowing = evaluate(profile, flowingMetrics, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(flowing.entry("flowing").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "flowing water activates with four living-water cells");
        helper.assertTrue(hasContribution(flowing, "flowing", FacilityEffectKeys.PREMIUM_CHANCE),
            "flowing water raises the premium chance: " + flowing.contributions());
        helper.assertValueEqual(evaluate(profile, base().metric("living_water_cells", 3, 12).build(), 0,
            FishStyles.MECHANISMS).entry("flowing").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "flowing water needs four living-water cells");

        BuildingMetrics nightMetrics = base().metric("lit_spots", 1, 20)
            .metric("night_reachable", 1, 20).metric("night_time", 1, 20).build();
        BuildingEvaluation night = evaluate(profile, nightMetrics, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(night.entry("night_fishing").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "night fishing activates with a lit reachable spot at night");
        helper.assertTrue(hasContribution(night, "night_fishing", FacilityEffectKeys.HIGH_TIER_CHANCE),
            "night fishing raises the high-tier chance: " + night.contributions());
        helper.assertValueEqual(evaluate(profile, base().metric("lit_spots", 1, 20)
            .metric("night_reachable", 1, 20).metric("night_time", 0, 20).build(), 0, FishStyles.MECHANISMS)
            .entry("night_fishing").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "night fishing needs night time");
        helper.assertValueEqual(evaluate(profile, base().metric("lit_spots", 1, 20)
            .metric("night_reachable", 0, 20).metric("night_time", 1, 20).build(), 0, FishStyles.MECHANISMS)
            .entry("night_fishing").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "night fishing needs a reachable spot");
        helper.assertValueEqual(evaluate(profile, base().metric("lit_spots", 0, 20)
            .metric("night_reachable", 1, 20).metric("night_time", 1, 20).build(), 0, FishStyles.MECHANISMS)
            .entry("night_fishing").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "night fishing needs a lit spot");

        BuildingMetrics lampMetrics = base().metric("lamp_run", 3, 20).build();
        BuildingEvaluation lamp = evaluate(profile, lampMetrics, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(lamp.entry("lamp_shadow").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "lamp shadow activates with a run of three lamps");
        helper.assertTrue(hasContribution(lamp, "lamp_shadow", FacilityEffectKeys.SCENERY),
            "lamp shadow contributes scenery: " + lamp.contributions());
        helper.assertValueEqual(evaluate(profile, base().metric("lamp_run", 2, 20).build(), 0,
            FishStyles.MECHANISMS).entry("lamp_shadow").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "lamp shadow needs three lamps in a row");

        // Craft slots: four craft conditions hold, only the first two are active and the rest are over limit.
        BuildingMetrics allCraft = base()
            .metric("deep_water_depth", 3, 12).metric("deep_water_area", 9, 12)
            .metric("living_water_cells", 4, 12)
            .metric("lit_spots", 1, 20).metric("night_reachable", 1, 20).metric("night_time", 1, 20)
            .metric("lamp_run", 3, 20)
            .build();
        BuildingEvaluation slots = evaluate(profile, allCraft, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(slots.activeCraft(), List.of("deep_water", "flowing"),
            "only two craft entries fill the two craft slots: " + slots.activeCraft());
        helper.assertValueEqual(slots.entry("night_fishing").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.OVER_LIMIT, "the third ready craft entry is over the slot limit");
        helper.assertValueEqual(slots.entry("lamp_shadow").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.OVER_LIMIT, "the fourth ready craft entry is over the slot limit");
        helper.assertTrue(!hasContribution(slots, "night_fishing", FacilityEffectKeys.HIGH_TIER_CHANCE)
                && !hasContribution(slots, "lamp_shadow", FacilityEffectKeys.SCENERY),
            "over-limit craft entries contribute no effects: " + slots.contributions());

        // Beauty entries: one slot, two scenery points in total before limiting.
        BuildingMetrics pavilionMetrics = base().metric("roofed_cells", 1, 20).metric("seat_blocks", 1, 20)
            .metric("lamp_blocks", 1, 20).metric("decoration_kinds", 2, 20).build();
        BuildingEvaluation pavilion = evaluate(profile, pavilionMetrics, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(pavilion.entry("water_pavilion").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "water pavilion activates with roof, seat, lamp and decorations");
        helper.assertTrue(hasContribution(pavilion, "water_pavilion", FacilityEffectKeys.SCENERY),
            "water pavilion contributes scenery: " + pavilion.contributions());
        helper.assertValueEqual(pavilion.scenery(), 1.0D, "the water pavilion adds one scenery point");
        helper.assertValueEqual(FacilityEffects.atFacility(pavilion).scenery(), 1.0D,
            "beauty scenery applies facility-wide");

        BuildingMetrics bankMetrics = base().metric("shore_decor_run", 3, 20).metric("lamp_blocks", 1, 20)
            .metric("sign_blocks", 1, 20).build();
        BuildingEvaluation bank = evaluate(profile, bankMetrics, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(bank.entry("curved_bank").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "curved bank activates with a decor run, lamp, sign and water");
        helper.assertValueEqual(bank.scenery(), 1.0D, "the curved bank adds one scenery point");
        helper.assertValueEqual(evaluate(profile, base().metric("shore_decor_run", 2, 20)
            .metric("lamp_blocks", 1, 20).metric("sign_blocks", 1, 20).build(), 0, FishStyles.MECHANISMS)
            .entry("curved_bank").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "curved bank needs a run of three decorations");
        helper.assertValueEqual(evaluate(profile, base().metric("shore_decor_run", 3, 20)
            .metric("lamp_blocks", 1, 20).build(), 0, FishStyles.MECHANISMS)
            .entry("curved_bank").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "curved bank needs a sign");

        BuildingMetrics bothBeauty = base().metric("roofed_cells", 1, 20).metric("seat_blocks", 1, 20)
            .metric("lamp_blocks", 1, 20).metric("decoration_kinds", 2, 20)
            .metric("shore_decor_run", 3, 20).metric("sign_blocks", 1, 20).build();
        BuildingEvaluation limited = evaluate(profile, bothBeauty, 0, FishStyles.MECHANISMS);
        helper.assertValueEqual(limited.activeBeauty(), List.of("water_pavilion"),
            "only one beauty entry fills the single beauty slot: " + limited.activeBeauty());
        helper.assertValueEqual(limited.entry("curved_bank").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.OVER_LIMIT, "the second ready beauty entry is over the slot limit");
        helper.assertValueEqual(limited.scenery(), 1.0D, "the over-limit beauty adds no scenery");
        helper.assertValueEqual(evaluate(profile, pavilionMetrics, 0, Set.of("M14", "M21"))
            .entry("water_pavilion").orElseThrow().status(), BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY,
            "beauty entries wait for M16");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void realBankSamplingMeasuresPondDecorationsNightAndHysteresis(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long savedDayTime = level.getDayTime();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 10, 2));
        int gy = ground.getY();
        int gx = ground.getX();
        int gz = ground.getZ();
        clearArea(level, ground, 5, 6, 5, 6);
        try {
            level.setDayTime(6000L);
            // Stone platform with a 4x4 pond three deep (x 1..4, z 1..4) and coral blocks on the pond floor.
            for (int x = -5; x <= 6; x++) {
                for (int z = -2; z <= 6; z++) {
                    boolean pond = x >= 1 && x <= 4 && z >= 1 && z <= 4;
                    if (pond) {
                        boolean living = z == 1;
                        level.setBlockAndUpdate(new BlockPos(gx + x, gy - 3, gz + z),
                            living ? Blocks.TUBE_CORAL_BLOCK.defaultBlockState() : Blocks.STONE.defaultBlockState());
                        for (int dy = 0; dy >= -2; dy--) {
                            level.setBlockAndUpdate(new BlockPos(gx + x, gy + dy, gz + z),
                                Blocks.WATER.defaultBlockState());
                        }
                    } else {
                        for (int dy = 0; dy >= -3; dy--) {
                            level.setBlockAndUpdate(new BlockPos(gx + x, gy + dy, gz + z),
                                Blocks.STONE.defaultBlockState());
                        }
                    }
                    for (int dy = 1; dy <= 6; dy++) {
                        level.setBlockAndUpdate(new BlockPos(gx + x, gy + dy, gz + z),
                            Blocks.AIR.defaultBlockState());
                    }
                }
            }
            Set<BlockPos> cells = new LinkedHashSet<>();
            cells.add(new BlockPos(gx, gy, gz + 1));
            cells.add(new BlockPos(gx, gy, gz + 2));
            // Roof over the first bank cell, a seat, two flower blocks and three sea lanterns in a row.
            level.setBlockAndUpdate(new BlockPos(gx, gy + 3, gz + 1), Blocks.OAK_PLANKS.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx, gy + 1, gz), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy, gz + 1), Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy, gz + 2), Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy + 1, gz + 1), Blocks.POPPY.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy + 1, gz + 2), Blocks.POPPY.defaultBlockState());
            for (int z = 1; z <= 3; z++) {
                level.setBlockAndUpdate(new BlockPos(gx - 1, gy + 1, gz + z),
                    Blocks.SEA_LANTERN.defaultBlockState());
            }
            // Two separate chests give two storage anchors.
            level.setBlockAndUpdate(new BlockPos(gx + 5, gy + 1, gz), Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx + 5, gy + 1, gz + 2), Blocks.CHEST.defaultBlockState());

            Colony colony = Colonies.mint(level.getServer());
            FishStyles styles = new FishStyles();
            try {
                ColonyFront front = ColonyFront.of(colony);
                ColonyZone zone = front.addZone(level, FishingContent.FISHERY, cells, ColonySettings.empty())
                    .orElseThrow(() -> new AssertionError("the fishing zone is added"));
                ZoneView view = viewOf(front, level, zone.id());

                FishStyles.Reading first = styles.observe(level, view);
                helper.assertTrue(first != null, "the first observation samples the fishery");
                BuildingMetrics measured = first.metrics().self();
                helper.assertValueEqual(metric(measured, "spots"), 2.0D,
                    "the two marked bank cells give two dry fishing spots");
                helper.assertValueEqual(metric(measured, "open_water_spots"), 2.0D,
                    "both spots cast onto open water");
                helper.assertValueEqual(metric(measured, "continuous_spots"), 2.0D,
                    "the two adjacent spots form one run of two");
                helper.assertValueEqual(metric(measured, "shaded_spots"), 1.0D,
                    "the roof shades one spot");
                helper.assertValueEqual(metric(measured, "roofed_cells"), 1.0D,
                    "the roof covers one marked cell");
                helper.assertValueEqual(metric(measured, "seat_blocks"), 1.0D, "the stairs count as a seat");
                helper.assertValueEqual(metric(measured, "storage_blocks"), 2.0D,
                    "two separate chests give two storage blocks");
                helper.assertValueEqual(metric(measured, "processing_marks"), 0.0D,
                    "no sorting or preserving station is present yet");
                helper.assertValueEqual(metric(measured, "decoration_kinds"), 2.0D,
                    "flowers and lamps give two decoration kinds");
                helper.assertValueEqual(metric(measured, "lamp_blocks"), 3.0D, "three sea lanterns are counted");
                helper.assertValueEqual(metric(measured, "lamp_run"), 3.0D, "the three lanterns form a run of three");
                helper.assertValueEqual(metric(measured, "lit_spots"), 2.0D, "both spots lie within lamp range");
                helper.assertValueEqual(metric(measured, "water_cells"), 16.0D,
                    "the 4x4 pond surface has sixteen water cells");
                helper.assertValueEqual(metric(measured, "open_water_cells"), 16.0D,
                    "the whole pond is open to the sky");
                assertClose(helper, metric(measured, "water_openness"), 1.0D, "the pond is fully open");
                helper.assertValueEqual(metric(measured, "deep_water_depth"), 3.0D,
                    "the pond is three blocks deep");
                helper.assertValueEqual(metric(measured, "deep_water_area"), 16.0D,
                    "all sixteen pond cells reach depth three");
                helper.assertValueEqual(metric(measured, "living_water_cells"), 4.0D,
                    "four coral blocks count as living water");
                helper.assertValueEqual(metric(measured, "night_time"), 0.0D, "daytime is not night");
                helper.assertValueEqual(first.evaluation().style().matched().orElseThrow(), "clear_fishing",
                    "two shaded spots without processing match clear fishing");
                helper.assertValueEqual(first.evaluation().entry("deep_water").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "deep water activates from the sampled pond");
                helper.assertValueEqual(first.evaluation().entry("flowing").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "flowing water activates from the coral");
                helper.assertValueEqual(first.evaluation().entry("lamp_shadow").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.OVER_LIMIT,
                    "lamp shadow is ready but over the two craft slots");
                helper.assertValueEqual(first.evaluation().entry("water_pavilion").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "the roof, seat, lamp and decorations form a water pavilion");
                helper.assertValueEqual(first.evaluation().entry("night_fishing").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.UNSATISFIED, "night fishing is unsatisfied during the day");
                helper.assertValueEqual(first.evaluation().entry("curved_bank").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.UNSATISFIED, "curved bank needs a sign");
                helper.assertValueEqual(first.evaluation().grade(), 0, "the zone alone gives facility grade zero");
                helper.assertValueEqual(first.evaluation().entry("scenic").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "scenic waits for grade one");

                FishStyles.Reading graded = FishStyles.read(level, view, 1, FishStyles.MECHANISMS);
                helper.assertValueEqual(graded.evaluation().entry("scenic").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "scenic activates at grade one");
                helper.assertTrue(hasContribution(graded.evaluation(), "scenic", FacilityEffectKeys.SCENERY),
                    "scenic contributes scenery at grade one: " + graded.evaluation().contributions());

                level.setDayTime(14000L);
                FishStyles.Reading night = FishStyles.read(level, view, 1, FishStyles.MECHANISMS);
                helper.assertValueEqual(metric(night.metrics().self(), "night_time"), 1.0D,
                    "the night reading reports night time");
                helper.assertTrue(metric(night.metrics().self(), "lit_spots") >= 1.0D,
                    "night reading still finds lit spots");
                helper.assertValueEqual(metric(night.metrics().self(), "night_reachable"), 1.0D,
                    "the spots stay reachable at night");
                helper.assertValueEqual(night.evaluation().entry("night_fishing").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.OVER_LIMIT,
                    "night fishing becomes ready at night and waits for a craft slot");
                helper.assertValueEqual(night.evaluation().style().matched().orElseThrow(), "clear_fishing",
                    "night time does not change the main style");
                level.setDayTime(6000L);

                // Adding a sorting station flips the style only after the second changed sample.
                level.setBlockAndUpdate(new BlockPos(gx + 5, gy + 1, gz + 4),
                    Blocks.CRAFTING_TABLE.defaultBlockState());
                styles.markDirty(zone.id());
                FishStyles.Reading pending = styles.observe(level, view);
                helper.assertValueEqual(pending.evaluation().style().matched().orElseThrow(), "clear_fishing",
                    "the first changed sample keeps the confirmed clear-fishing style");
                FishStyles.Reading switched = styles.observe(level, view);
                helper.assertValueEqual(switched.evaluation().style().matched().orElseThrow(), "fishery_work",
                    "the second changed sample confirms the fishery-work style");
                helper.assertValueEqual(metric(switched.metrics().self(), "processing_marks"), 1.0D,
                    "the crafting table counts as one processing mark");
                helper.assertValueEqual(metric(switched.metrics().self(), "sorting_stations"), 1.0D,
                    "the crafting table counts as a sorting station");
                helper.assertValueEqual(metric(switched.metrics().self(), "storage_blocks"), 2.0D,
                    "the two chests remain counted as storage");
                helper.assertValueEqual(metric(switched.metrics().self(), "spots"), 2.0D,
                    "the fishing spots remain unchanged after the style switch");
            } finally {
                styles.close();
                ColonyFront.forget(colony.id());
                colony.raze();
            }
        } finally {
            level.setDayTime(savedDayTime);
            FishStyles.clearPublished();
            clearArea(level, ground, 5, 6, 5, 6);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void cardShowsStyleEntryCraftBeautyAndMechanismStates(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FishingContent.PROFILE);

        BuildingMetrics activeMetrics = base().metric("spots", 2, 20).metric("shaded_spots", 1, 20)
            .metric("decoration_kinds", 2, 20).build();
        BuildingEvaluation active = evaluate(profile, activeMetrics, 1, FishStyles.MECHANISMS);
        List<String> activeKeys = keys(FishCardLines.lines(profile, active, activeMetrics, 1));
        helper.assertTrue(activeKeys.contains("folkways.fish.card.style_active"),
            "the card shows the matched style badge: " + activeKeys);
        helper.assertTrue(activeKeys.contains("folkways.fish.card.entry_active"),
            "the card shows active entries: " + activeKeys);
        helper.assertTrue(activeKeys.contains("folkways.fish.metric.living_water_cells"),
            "unmet conditions name known metrics: " + activeKeys);
        helper.assertTrue(activeKeys.contains("folkways.fish.op.at_least"),
            "unmet conditions show the operator: " + activeKeys);

        BuildingMetrics undeterminedMetrics = base().metric("spots", 2, 20).build();
        BuildingEvaluation undetermined = evaluate(profile, undeterminedMetrics, 1, FishStyles.MECHANISMS);
        List<String> undeterminedKeys = keys(FishCardLines.lines(profile, undetermined,
            undeterminedMetrics, 1));
        helper.assertTrue(undeterminedKeys.contains("folkways.fish.card.style_undetermined"),
            "the card shows an undetermined style: " + undeterminedKeys);
        helper.assertTrue(undeterminedKeys.contains("folkways.fish.card.root_failed"),
            "the card shows the failed style roots: " + undeterminedKeys);

        BuildingMetrics gradeMetrics = base().metric("spots", 2, 20).metric("shaded_spots", 1, 20)
            .metric("decoration_kinds", 2, 20).build();
        BuildingEvaluation graded = evaluate(profile, gradeMetrics, 0, FishStyles.MECHANISMS);
        List<String> gradedKeys = keys(FishCardLines.lines(profile, graded, gradeMetrics, 0));
        helper.assertTrue(gradedKeys.contains("folkways.fish.card.entry_grade"),
            "the card shows a node below its grade: " + gradedKeys);

        BuildingMetrics orphanMetrics = base().metric("spots", 3, 20).metric("preserving_stations", 1, 20)
            .metric("storage_blocks", 2, 20).build();
        BuildingEvaluation orphan = evaluate(profile, orphanMetrics, 2, FishStyles.MECHANISMS);
        List<String> orphanKeys = keys(FishCardLines.lines(profile, orphan, orphanMetrics, 2));
        helper.assertTrue(orphanKeys.contains("folkways.fish.card.entry_parent"),
            "the card shows a node whose parent is inactive: " + orphanKeys);
        helper.assertTrue(orphanKeys.contains("folkways.fish.card.entry_unsatisfied"),
            "the card shows an unmet node: " + orphanKeys);

        BuildingMetrics sortingMetrics = base().metric("spots", 3, 20).metric("sorting_stations", 1, 20)
            .metric("storage_blocks", 2, 20).build();
        BuildingEvaluation notReady = evaluate(profile, sortingMetrics, 1, Set.of("M16", "M21"));
        List<String> notReadyKeys = keys(FishCardLines.lines(profile, notReady, sortingMetrics, 1));
        helper.assertTrue(notReadyKeys.contains("folkways.fish.card.entry_not_ready"),
            "the card shows sorting as mechanism not ready without M14: " + notReadyKeys);

        BuildingMetrics limitedMetrics = base().metric("spots", 3, 20).metric("continuous_spots", 4, 20)
            .metric("rail_blocks", 1, 20).metric("sorting_stations", 1, 20).metric("preserving_stations", 1, 20)
            .metric("storage_blocks", 2, 20).metric("deep_water_depth", 3, 12)
            .metric("deep_water_area", 9, 12).metric("living_water_cells", 4, 12)
            .metric("lit_spots", 1, 20).metric("night_reachable", 1, 20).metric("night_time", 1, 20)
            .metric("lamp_run", 3, 20).metric("roofed_cells", 1, 20).metric("seat_blocks", 1, 20)
            .metric("lamp_blocks", 1, 20).metric("decoration_kinds", 2, 20)
            .metric("shore_decor_run", 3, 20).metric("sign_blocks", 1, 20).build();
        BuildingEvaluation limited = evaluate(profile, limitedMetrics, 2, FishStyles.MECHANISMS);
        List<String> limitedKeys = keys(FishCardLines.lines(profile, limited, limitedMetrics, 2));
        helper.assertTrue(limitedKeys.contains("folkways.fish.card.entry_over_limit"),
            "the card marks extra craft and beauty entries over the slot limit: " + limitedKeys);
        helper.assertTrue(limitedKeys.contains("folkways.fish.card.style_active"),
            "the card shows the matched fishery-work style: " + limitedKeys);
        helper.assertTrue(limitedKeys.contains("folkways.card.scenery"),
            "the card shows the beauty scenery total: " + limitedKeys);
        helper.assertTrue(limitedKeys.contains("folkways.card.scenery_sources"),
            "the card breaks down active beauty sources: " + limitedKeys);
        helper.assertTrue(limitedKeys.contains("folkways.card.effects"),
            "the card shows the clamped facility effect totals: " + limitedKeys);
        helper.assertTrue(limitedKeys.contains("folkways.card.effect_value"),
            "the card shows each facility effect against its configured cap: " + limitedKeys);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void rareFishAreMainOutputHighTierAndScopedEffectsReachFishingWork(GameTestHelper helper) {
        OutputProfile output = OutputProfiles.required(FishingContent.PROFILE);
        helper.assertValueEqual(output.rolls(), 1, "the fish output makes one roll per catch");
        assertClose(helper, output.highTierChance(), 0.05D, "the base high-tier chance is five percent");
        Set<net.minecraft.world.item.Item> ordinary = new LinkedHashSet<>();
        Set<net.minecraft.world.item.Item> highTier = new LinkedHashSet<>();
        for (OutputProfile.Entry entry : output.entries()) {
            helper.assertTrue(WaterLoot.fish(new ItemStack(entry.item())),
                "every main output entry is a fish: " + entry.item());
            if (entry.highTier()) {
                highTier.add(entry.item());
            } else {
                ordinary.add(entry.item());
            }
        }
        helper.assertValueEqual(ordinary, Set.of(Items.COD, Items.SALMON),
            "cod and salmon are the ordinary entries");
        helper.assertValueEqual(highTier, Set.of(Items.PUFFERFISH, Items.TROPICAL_FISH),
            "the rare fish are the high-tier entries of the main output table");

        WorkContext context = new WorkContext(new UUID(0L, 0x31A1L), FishingContent.FISHERY,
            Optional.empty(), Optional.of(FishingContent.FISHING), new OutputCycle(0),
            Optional.empty(), Optional.empty());
        OutputModifier alwaysHigh = OutputModifier.add(FishingContent.MODIFIER_SOURCE,
            OutputModifier.Target.HIGH_TIER_CHANCE, 1.0D, OutputModifier.Scope.ALL);
        for (long seed = 0; seed < 16; seed++) {
            OutputBatch batch = FacilityOutput.settle(output, context, List.of(alwaysHigh),
                RandomSource.create(0x31D00L + seed));
            helper.assertValueEqual(batch.totalUnits(), 1, "one fish is drawn per catch");
            OutputBatch.Unit unit = batch.units().getFirst();
            helper.assertTrue(unit.highTier(), "a certain high-tier roll yields a rare fish");
            helper.assertTrue(highTier.contains(unit.item()), "the high-tier roll yields a high-tier entry");
        }

        BuildingMetrics worked = base().metric("spots", 3, 20).metric("continuous_spots", 4, 20)
            .metric("rail_blocks", 1, 20).metric("sorting_stations", 1, 20)
            .metric("preserving_stations", 1, 20).metric("storage_blocks", 2, 20)
            .metric("deep_water_depth", 3, 12).metric("deep_water_area", 9, 12)
            .metric("living_water_cells", 4, 12).metric("lit_spots", 1, 20)
            .metric("night_reachable", 1, 20).metric("night_time", 1, 20)
            .metric("lamp_run", 3, 20).metric("roofed_cells", 1, 20).metric("seat_blocks", 1, 20)
            .metric("lamp_blocks", 1, 20).metric("decoration_kinds", 2, 20)
            .metric("shore_decor_run", 3, 20).metric("sign_blocks", 1, 20).build();
        BuildingEvaluation evaluation = evaluate(profile(), worked, 2, FishStyles.MECHANISMS);
        helper.assertValueEqual(evaluation.style().matched().orElseThrow(), "fishery_work",
            "the worked fishery sample matches fishery work");
        helper.assertValueEqual(evaluation.activeCraft(), List.of("deep_water", "flowing"),
            "deep water and flowing fill the craft slots: " + evaluation.activeCraft());
        helper.assertValueEqual(evaluation.activeBeauty(), List.of("water_pavilion"),
            "water pavilion fills the beauty slot: " + evaluation.activeBeauty());
        helper.assertTrue(hasContribution(evaluation, "continuous_spots", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT)
                && hasContribution(evaluation, "sorting", FacilityEffectKeys.PREMIUM_CHANCE)
                && hasContribution(evaluation, "preserving", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "corresponding work nodes contribute blind effects: " + evaluation.contributions());

        FacilityEffectLedger fishing = FacilityEffects.query(evaluation, 0,
            EffectContext.builder().work(FISHING_WORK.toString()).build(), FacilityEffects.settings());
        assertClose(helper, fishing.primaryOutputBonus(), 0.10D,
            "continuous spots and preserving add ten percent count to fishing work");
        assertClose(helper, fishing.highTierChanceBonus(), 0.05D,
            "deep water adds five points of high-tier chance");
        assertClose(helper, fishing.premiumChanceBonus(), 0.06D,
            "sorting and flowing each add three points of premium chance");
        assertClose(helper, fishing.scenery(), 1.0D, "the water pavilion scenery applies on the fishing work");

        FacilityEffectLedger otherWork = FacilityEffects.query(evaluation, 0,
            EffectContext.builder().work(OTHER_WORK.toString()).build(), FacilityEffects.settings());
        assertClose(helper, otherWork.primaryOutputBonus(), 0.0D,
            "work-scoped count bonuses do not leak into another work");
        assertClose(helper, otherWork.highTierChanceBonus(), 0.0D,
            "work-scoped high-tier bonuses do not leak into another work");
        assertClose(helper, otherWork.premiumChanceBonus(), 0.0D,
            "work-scoped premium bonuses do not leak into another work");
        assertClose(helper, otherWork.scenery(), 1.0D,
            "facility-scoped beauty scenery still applies to a narrower work context");

        FacilityEffectLedger facility = FacilityEffects.query(evaluation, 0,
            EffectContext.facility(), FacilityEffects.settings());
        assertClose(helper, facility.primaryOutputBonus(), 0.0D,
            "work-scoped count bonuses do not leak into the facility query");
        assertClose(helper, facility.highTierChanceBonus(), 0.0D,
            "work-scoped high-tier bonuses do not leak into the facility query");
        assertClose(helper, facility.premiumChanceBonus(), 0.0D,
            "work-scoped premium bonuses do not leak into the facility query");
        assertClose(helper, facility.scenery(), 1.0D,
            "beauty scenery is facility-wide");

        UUID zone = new UUID(0L, 0x31A2L);
        FishStyles.installSource();
        FishStyles.publish(zone, evaluation);
        try {
            WorkContext publishedFishing = new WorkContext(zone, FishingContent.FISHERY,
                Optional.empty(), Optional.of(FishingContent.FISHING), new OutputCycle(0),
                Optional.empty(), Optional.empty());
            List<OutputModifier> modifiers = FacilityEffects.outputModifiers(
                FacilityEffects.MODIFIER_SOURCE, publishedFishing, 0);
            helper.assertTrue(modifiers.stream().anyMatch(modifier ->
                    modifier.target() == OutputModifier.Target.COUNT
                        && modifier.operation() == OutputModifier.Operation.MULTIPLY
                        && Math.abs(modifier.value() - 1.10D) < 1.0E-9D),
                "the published fishery evaluation converts the count bonus into a settlement modifier: "
                    + modifiers);
            helper.assertTrue(modifiers.stream().anyMatch(modifier ->
                    modifier.target() == OutputModifier.Target.HIGH_TIER_CHANCE
                        && modifier.operation() == OutputModifier.Operation.ADD
                        && Math.abs(modifier.value() - 0.05D) < 1.0E-9D),
                "the published fishery evaluation converts deep water into a high-tier modifier: " + modifiers);
            WorkContext publishedOther = new WorkContext(zone, FishingContent.FISHERY,
                Optional.empty(), Optional.of(OTHER_WORK), new OutputCycle(0),
                Optional.empty(), Optional.empty());
            List<OutputModifier> other = FacilityEffects.outputModifiers(
                FacilityEffects.MODIFIER_SOURCE, publishedOther, 0);
            helper.assertTrue(other.isEmpty(),
                "the published work-scoped modifiers do not reach another fishing work: " + other);
        } finally {
            FishStyles.unpublish(zone);
            FishStyles.clearPublished();
        }
        helper.succeed();
    }

    @SuppressWarnings("unchecked")
    private static void forgetRoomsNear(ServerLevel level, BlockPos ground) {
        try {
            var field = Fields.class.getDeclaredField("ROOMS");
            field.setAccessible(true);
            var rooms = (Map<ServerLevel, Map<BlockPos, Set<BlockPos>>>) field.get(null);
            var byCell = rooms.get(level);
            if (byCell == null) {
                return;
            }
            int minX = ground.getX() - 4;
            int maxX = ground.getX() + 1;
            int minY = ground.getY() - 3;
            int maxY = ground.getY() + 2;
            int minZ = ground.getZ();
            int maxZ = ground.getZ() + 5;
            byCell.keySet().removeIf(at -> at.getX() >= minX && at.getX() <= maxX
                && at.getY() >= minY && at.getY() <= maxY
                && at.getZ() >= minZ && at.getZ() <= maxZ);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("the fields room cache is readable", failure);
        }
    }

    private static void tickSurveys(HousingRooms spaces) {
        for (int i = 0; i < 100; i++) {
            spaces.tick();
        }
    }

    private static RoomUses.Use fishSpace(GameTestHelper helper) {
        RoomUses.Use fish = RoomUses.spaces().stream().filter(use -> use.id().getPath().equals("fish"))
            .findFirst().orElseThrow(() -> new AssertionError("the fish space data is loaded"));
        helper.assertValueEqual(fish.region(), "facility", "the fish space is a facility");
        helper.assertValueEqual(fish.delegation(), FishingContent.FISHERY.toString(),
            "the fish space delegates to the fishery");
        helper.assertTrue(fish.serves().contains(FishingContent.ID.toString()),
            "the fish space serves fishing: " + fish.serves());
        helper.assertValueEqual(fish.criteria(), List.of("water", "light", "comfort"),
            "the fish space criteria keep the data's order");
        helper.assertValueEqual(RoomUses.parameter(fish, "light", "minimum", 8), 8,
            "the fish space requires light eight");
        return fish;
    }

    private static void pondAndPlatform(ServerLevel level, BlockPos ground) {
        int gx = ground.getX();
        int gy = ground.getY();
        int gz = ground.getZ();
        for (int x = -5; x <= 5; x++) {
            for (int z = -2; z <= 6; z++) {
                boolean pond = x >= 1 && x <= 4 && z >= 1 && z <= 4;
                if (pond) {
                    boolean living = z == 1;
                    level.setBlockAndUpdate(new BlockPos(gx + x, gy - 3, gz + z),
                        living ? Blocks.TUBE_CORAL_BLOCK.defaultBlockState() : Blocks.STONE.defaultBlockState());
                    for (int dy = 0; dy >= -2; dy--) {
                        level.setBlockAndUpdate(new BlockPos(gx + x, gy + dy, gz + z),
                            Blocks.WATER.defaultBlockState());
                    }
                } else {
                    for (int dy = 0; dy >= -3; dy--) {
                        level.setBlockAndUpdate(new BlockPos(gx + x, gy + dy, gz + z),
                            Blocks.STONE.defaultBlockState());
                    }
                }
                for (int dy = 1; dy <= 6; dy++) {
                    level.setBlockAndUpdate(new BlockPos(gx + x, gy + dy, gz + z),
                        Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void fishSpaceScenicGradeUnlocksScenicNode(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long savedDayTime = level.getDayTime();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 10, 2));
        int gx = ground.getX();
        int gy = ground.getY();
        int gz = ground.getZ();
        clearArea(level, ground, 5, 6, 5, 6);
        try {
            level.setDayTime(6000L);
            forgetRoomsNear(level, ground);
            pondAndPlatform(level, ground);
            Set<BlockPos> cells = new LinkedHashSet<>();
            for (int z = 1; z <= 2; z++) {
                cells.add(new BlockPos(gx, gy, gz + z));
            }
            // Roof over one bank cell, a seat, a sign and three lamps (two decoration kinds), and two chests.
            level.setBlockAndUpdate(new BlockPos(gx, gy + 3, gz + 1), Blocks.OAK_PLANKS.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx, gy + 1, gz), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy, gz + 1), Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy + 1, gz + 1), Blocks.OAK_SIGN.defaultBlockState());
            for (int z = 1; z <= 3; z++) {
                level.setBlockAndUpdate(new BlockPos(gx - 1, gy + 1, gz + z),
                    Blocks.SEA_LANTERN.defaultBlockState());
            }
            level.setBlockAndUpdate(new BlockPos(gx + 5, gy + 1, gz), Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx + 5, gy + 1, gz + 2), Blocks.CHEST.defaultBlockState());
            BlockWatch.flush(level.getServer());
            long now = level.getGameTime();
            Fields.event(level, new Object(), new Fields.Source(Fields.COMFORT,
                new BlockPos(gx, gy + 1, gz + 1), 2.8D, 8.0D, now, now + 1, false));

            FishStyles styles = new FishStyles();
            HousingRooms spaces = new HousingRooms();
            Colony colony = Colonies.mint(level.getServer());
            try {
                RoomUses.Use fish = fishSpace(helper);
                spaces.refreshSpaces(level, Map.of(fish, List.of(cells)), Set.of());
                tickSurveys(spaces);
                HousingRooms.register(UUID.randomUUID(), spaces);
                var survey = spaces.spacesAt(level, new BlockPos(gx, gy + 1, gz + 1)).getFirst();
                helper.assertValueEqual(survey.criteria().get("water"), 4, "the pond gives full water");
                helper.assertValueEqual(survey.criteria().get("light"), 4, "the open sky gives full light");
                helper.assertValueEqual(survey.criteria().get("comfort"), 3,
                    "the temporary comfort source gives partial comfort");
                helper.assertValueEqual(survey.room().grade().tier, 3, "water, light and comfort reach tier three");
                helper.assertValueEqual(HousingRooms.facilityLevel(level, new BlockPos(gx, gy + 1, gz + 1),
                    FishingContent.FISHERY), 1, "the fish space gives the fishery facility level one");

                ColonyFront front = ColonyFront.of(colony);
                ColonyZone zone = front.addZone(level, FishingContent.FISHERY, cells, ColonySettings.empty())
                    .orElseThrow(() -> new AssertionError("the fishing zone is added"));
                ZoneView view = viewOf(front, level, zone.id());
                FishStyles.Reading reading = styles.observe(level, view);
                helper.assertTrue(reading != null, "the fishery is observed");
                BuildingEvaluation evaluation = reading.evaluation();
                helper.assertValueEqual(evaluation.grade(), 1,
                    "the fish space raises the observed fishery grade to one");
                helper.assertValueEqual(metric(reading.metrics().self(), "spots"), 2.0D,
                    "the two bank cells make two fishing spots");
                helper.assertValueEqual(evaluation.style().matched().orElseThrow(), "clear_fishing",
                    "two shaded spots match clear fishing");
                helper.assertValueEqual(evaluation.entry("scenic").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "the fish space level one unlocks the scenic node");
                helper.assertTrue(hasContribution(evaluation, "scenic", FacilityEffectKeys.SCENERY),
                    "scenic contributes scenery once unlocked: " + evaluation.contributions());
            } finally {
                spaces.clear();
                forgetRoomsNear(level, ground);
                styles.close();
                ColonyFront.forget(colony.id());
                colony.raze();
            }
        } finally {
            level.setDayTime(savedDayTime);
            FishStyles.clearPublished();
            clearArea(level, ground, 5, 6, 5, 6);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void fishSpaceWorkGradeUnlocksContinuousSortingAndPreserving(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long savedDayTime = level.getDayTime();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 10, 2));
        int gx = ground.getX();
        int gy = ground.getY();
        int gz = ground.getZ();
        clearArea(level, ground, 5, 6, 5, 6);
        try {
            level.setDayTime(6000L);
            forgetRoomsNear(level, ground);
            pondAndPlatform(level, ground);
            Set<BlockPos> cells = new LinkedHashSet<>();
            for (int z = 1; z <= 4; z++) {
                cells.add(new BlockPos(gx, gy, gz + z));
            }
            // Four bookshelves behind the bank give full comfort; fence rails, two separate chests,
            // a crafting table and a smoker turn the bank into a worked fishery.
            for (int z = 1; z <= 4; z++) {
                level.setBlockAndUpdate(new BlockPos(gx - 1, gy + 1, gz + z),
                    Blocks.BOOKSHELF.defaultBlockState());
            }
            level.setBlockAndUpdate(new BlockPos(gx, gy + 1, gz), Blocks.OAK_FENCE.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx, gy + 1, gz + 5), Blocks.OAK_FENCE.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 3, gy + 1, gz + 1), Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 3, gy + 1, gz + 3), Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy + 1, gz + 1),
                Blocks.CRAFTING_TABLE.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(gx - 2, gy + 1, gz + 3), Blocks.SMOKER.defaultBlockState());
            BlockWatch.flush(level.getServer());
            long now = level.getGameTime();
            Fields.event(level, new Object(), new Fields.Source(Fields.COMFORT,
                new BlockPos(gx, gy + 1, gz + 2), 4.0D, 8.0D, now, now + 1, false));

            FishStyles styles = new FishStyles();
            HousingRooms spaces = new HousingRooms();
            Colony colony = Colonies.mint(level.getServer());
            try {
                RoomUses.Use fish = fishSpace(helper);
                spaces.refreshSpaces(level, Map.of(fish, List.of(cells)), Set.of());
                tickSurveys(spaces);
                HousingRooms.register(UUID.randomUUID(), spaces);
                var survey = spaces.spacesAt(level, new BlockPos(gx, gy + 1, gz + 1)).getFirst();
                helper.assertValueEqual(survey.criteria().get("water"), 4, "the pond gives full water");
                helper.assertValueEqual(survey.criteria().get("light"), 4, "the open sky gives full light");
                helper.assertValueEqual(survey.criteria().get("comfort"), 4,
                    "the bookshelves and comfort source give full comfort");
                helper.assertValueEqual(survey.room().grade().tier, 4, "all three criteria at four reach tier four");
                helper.assertValueEqual(HousingRooms.facilityLevel(level, new BlockPos(gx, gy + 1, gz + 1),
                    FishingContent.FISHERY), 2, "a full fish space gives facility level two");

                ColonyFront front = ColonyFront.of(colony);
                ColonyZone zone = front.addZone(level, FishingContent.FISHERY, cells, ColonySettings.empty())
                    .orElseThrow(() -> new AssertionError("the fishing zone is added"));
                ZoneView view = viewOf(front, level, zone.id());
                FishStyles.Reading reading = styles.observe(level, view);
                helper.assertTrue(reading != null, "the fishery is observed");
                BuildingEvaluation evaluation = reading.evaluation();
                helper.assertValueEqual(evaluation.grade(), 2,
                    "the fish space raises the observed fishery grade to two");
                helper.assertValueEqual(evaluation.style().matched().orElseThrow(), "fishery_work",
                    "four spots with sorting and preserving match fishery work");
                helper.assertValueEqual(metric(reading.metrics().self(), "spots"), 4.0D,
                    "four bank cells make four fishing spots");
                helper.assertValueEqual(metric(reading.metrics().self(), "continuous_spots"), 4.0D,
                    "the four adjacent spots form one run of four");
                helper.assertTrue(metric(reading.metrics().self(), "rail_blocks") >= 1.0D,
                    "fences count as rails: " + metric(reading.metrics().self(), "rail_blocks"));
                helper.assertTrue(metric(reading.metrics().self(), "storage_blocks") >= 2.0D,
                    "the two chests and the smoker give at least two storage blocks: "
                        + metric(reading.metrics().self(), "storage_blocks"));
                helper.assertValueEqual(metric(reading.metrics().self(), "sorting_stations"), 1.0D,
                    "the crafting table counts as a sorting station");
                helper.assertValueEqual(metric(reading.metrics().self(), "preserving_stations"), 1.0D,
                    "the smoker counts as a preserving station");
                helper.assertValueEqual(evaluation.entry("continuous_spots").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "facility level one unlocks continuous spots");
                helper.assertValueEqual(evaluation.entry("sorting").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "facility level one unlocks sorting");
                helper.assertValueEqual(evaluation.entry("preserving").orElseThrow().status(),
                    BuildingEvaluation.EntryStatus.ACTIVE, "facility level two unlocks preserving");
                helper.assertTrue(hasContribution(evaluation, "continuous_spots",
                        FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
                    "continuous spots contribute the count bonus: " + evaluation.contributions());
                helper.assertTrue(hasContribution(evaluation, "sorting", FacilityEffectKeys.PREMIUM_CHANCE),
                    "sorting contributes the premium bonus: " + evaluation.contributions());
                helper.assertTrue(hasContribution(evaluation, "preserving",
                        FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
                    "preserving contributes the count bonus: " + evaluation.contributions());
            } finally {
                spaces.clear();
                forgetRoomsNear(level, ground);
                styles.close();
                ColonyFront.forget(colony.id());
                colony.raze();
            }
        } finally {
            level.setDayTime(savedDayTime);
            FishStyles.clearPublished();
            clearArea(level, ground, 5, 6, 5, 6);
        }
        helper.succeed();
    }

    private static BuildingProfile profile() {
        return BuildingProfiles.required(FishingContent.PROFILE);
    }
}
