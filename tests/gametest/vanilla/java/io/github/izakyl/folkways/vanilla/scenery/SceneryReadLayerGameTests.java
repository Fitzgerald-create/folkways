package io.github.izakyl.folkways.vanilla.scenery;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
import io.github.izakyl.folkways.core.scenery.api.SceneryValue;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class SceneryReadLayerGameTests {

    private static final Set<String> FARM_MECHANISMS = Set.of("M01", "M03", "M16", "M21");
    private static final Set<String> PASTURE_MECHANISMS =
        Set.of("M01", "M04", "M05", "M06", "M07", "M08", "M16", "M21");
    private static final Set<String> FORESTRY_MECHANISMS =
        Set.of("M01", "M09", "M10", "M11", "M12", "M16", "M17", "M21");
    private static final Set<String> MINE_MECHANISMS = Set.of("M13", "M14", "M15", "M16", "M21");
    private static final Set<String> FISH_MECHANISMS = Set.of("M14", "M16", "M21");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SceneryReadLayerGameTests.class);
    }

    private static BuildingEvaluation evaluate(ResourceLocation profileId, int grade, Set<String> mechanisms,
            BuildingMetrics metrics) {
        BuildingInput input = BuildingInput.builder(grade).self(metrics).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(BuildingProfiles.required(profileId), input);
    }

    private static BuildingEvaluation farm() {
        return evaluate(FarmingContent.PLOT, 1, FARM_MECHANISMS, BuildingMetrics.builder()
            .metric("sheltered_cells", 1)
            .metric("workstations", 1)
            .metric("containers", 1)
            .metric("signs_or_lamps", 1)
            .build());
    }

    private static BuildingEvaluation pasture() {
        return evaluate(PastureContent.PASTURE, 1, PASTURE_MECHANISMS, BuildingMetrics.builder()
            .metric("sheltered_cells", 1)
            .metric("workstations", 1)
            .metric("signs_or_lamps", 1)
            .build());
    }

    private static BuildingEvaluation mine() {
        return evaluate(MineContent.ID, 1, MINE_MECHANISMS, BuildingMetrics.builder()
            .metric("roofed_cells", 1)
            .metric("workstations", 1)
            .metric("signs_or_lamps", 1)
            .build());
    }

    private static BuildingEvaluation forestry() {
        return evaluate(ForestryContent.FORESTRY, 1, FORESTRY_MECHANISMS, BuildingMetrics.builder()
            .metric("intensity_ratio", 0.25D)
            .metric("tree_count", 1)
            .metric("species_kinds", 3)
            .metric("species_min_count", 1)
            .metric("canopy_layers", 2)
            .metric("understory_kinds", 2)
            .metric("light_gap_cells", 1)
            .metric("trail_run", 4)
            .metric("trail_amenities", 1)
            .build());
    }

    private static BuildingEvaluation fish() {
        return evaluate(FishingContent.FISHERY, 1, FISH_MECHANISMS, BuildingMetrics.builder()
            .metric("spots", 0)
            .metric("processing_marks", 0)
            .metric("seat_blocks", 1)
            .metric("decoration_kinds", 2)
            .metric("water_cells", 1)
            .metric("water_openness", 0.5D)
            .metric("roofed_cells", 1)
            .metric("lamp_blocks", 1)
            .build());
    }

    private static long sceneryContributions(BuildingEvaluation evaluation) {
        return evaluation.contributions().stream()
            .filter(contribution -> FacilityEffectKeys.SCENERY.equals(contribution.effect().stat()))
            .count();
    }

    private static void assertClose(GameTestHelper helper, double expected, double actual, String message) {
        helper.assertTrue(Math.abs(expected - actual) <= 1.0E-9D,
            message + " (expected " + expected + ", got " + actual + ")");
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void fiveFacilitySourcesReadOnceAcrossLocalAndRegion(GameTestHelper helper) {
        SceneryField.clear();
        try {
            ServerLevel level = helper.getLevel();
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            BuildingEvaluation farm = farm();
            BuildingEvaluation pasture = pasture();
            BuildingEvaluation forestry = forestry();
            BuildingEvaluation mine = mine();
            BuildingEvaluation fish = fish();

            assertClose(helper, 1.0D, farm.scenery(), "farm beauty scenery");
            assertClose(helper, 1.0D, ScenerySource.scoreOf(farm), "farm counts its scenery key once");
            assertClose(helper, 1.0D, pasture.scenery(), "pasture beauty scenery");
            assertClose(helper, 1.0D, ScenerySource.scoreOf(pasture), "pasture counts its scenery key once");
            assertClose(helper, 1.0D, mine.scenery(), "mine beauty scenery");
            assertClose(helper, 1.0D, ScenerySource.scoreOf(mine), "mine counts its scenery key once");
            assertClose(helper, 1.0D, forestry.scenery(), "forestry beauty scenery");
            assertClose(helper, 3.0D, ScenerySource.scoreOf(forestry),
                "forestry counts its three scenery keys instead of adding the beauty attribute");
            assertClose(helper, 1.0D, fish.scenery(), "fish beauty scenery only");
            assertClose(helper, 1.0D, FacilityEffects.atFacility(fish).scenery(),
                "the facility-scope ledger misses the work-scoped clear-fishing view");
            assertClose(helper, 2.0D, ScenerySource.scoreOf(fish),
                "fish counts the work-scoped clear-fishing view and its beauty once");

            UUID farmId = new UUID(1L, 1L);
            UUID pastureId = new UUID(1L, 2L);
            UUID forestryId = new UUID(1L, 3L);
            UUID mineId = new UUID(1L, 4L);
            UUID fishId = new UUID(1L, 5L);
            BlockPos farmAnchor = origin;
            BlockPos pastureAnchor = origin.offset(2, 0, 0);
            BlockPos forestryAnchor = origin.offset(4, 0, 0);
            BlockPos mineAnchor = origin.offset(6, 0, 0);
            BlockPos fishAnchor = origin.offset(8, 0, 0);
            ScenerySource farmSource = FacilityScenerySources.publish(FarmingContent.PLOT, farmId,
                level.dimension(), List.of(farmAnchor), farm);
            ScenerySource pastureSource = FacilityScenerySources.publish(PastureContent.PASTURE, pastureId,
                level.dimension(), List.of(pastureAnchor), pasture);
            ScenerySource forestrySource = FacilityScenerySources.publish(ForestryContent.FORESTRY, forestryId,
                level.dimension(), List.of(forestryAnchor), forestry);
            ScenerySource mineSource = FacilityScenerySources.publish(MineContent.ID, mineId,
                level.dimension(), List.of(mineAnchor), mine);
            ScenerySource fishSource = FacilityScenerySources.publish(FishingContent.FISHERY, fishId,
                level.dimension(), List.of(fishAnchor), fish);
            helper.assertTrue(farmSource != null && pastureSource != null && forestrySource != null
                && mineSource != null && fishSource != null, "all five facilities publish a scenery source");
            helper.assertTrue(SceneryField.sources().size() == 5,
                "one aggregated source per facility is registered");
            helper.assertTrue(sceneryContributions(fish) == 2L,
                "the fixture fish evaluation exposes one work-scoped plus one beauty scenery key");

            SceneryValue atFarm = SceneryField.local(level.dimension(), farmAnchor);
            assertClose(helper, 0.01D, atFarm.value(), "farm local 0-1 value");
            assertClose(helper, 1.0D, atFarm.display(), "farm local 0-100 display value");
            SceneryValue atForestry = SceneryField.local(level.dimension(), forestryAnchor);
            assertClose(helper, 0.03D, atForestry.value(), "forestry local 0-1 value");
            assertClose(helper, 3.0D, atForestry.display(), "forestry local 0-100 display value");
            SceneryValue atFish = SceneryField.local(level.dimension(), fishAnchor);
            assertClose(helper, 0.02D, atFish.value(), "fish local 0-1 value includes the work scope");
            assertClose(helper, 2.0D, atFish.display(), "fish local 0-100 display value");
            assertClose(helper, 0.0D, SceneryField.localValue(level.dimension(), origin.offset(1, 0, 0)),
                "default local radius only matches the same anchor");

            SceneryValue region = SceneryField.region(level.dimension());
            helper.assertTrue(region.contributions().size() == 5,
                "the regional index reads every facility family once");
            assertClose(helper, 0.08D, region.value(), "regional index 0-1 value");
            assertClose(helper, 8.0D, region.display(), "regional index 0-100 display value");
            double effective = region.contributions().stream()
                .mapToDouble(SceneryValue.Contribution::effective).sum();
            assertClose(helper, 8.0D, effective, "regional contributions sum to the raw index once");

            FacilityScenerySources.remove(FishingContent.FISHERY, fishId);
            helper.assertTrue(SceneryField.source(fishSource.id()).isEmpty(),
                "removing a facility drops its scenery source");
            helper.assertTrue(SceneryField.region(level.dimension()).contributions().size() == 4,
                "the regional index drops the removed facility");
            FacilityScenerySources.clearFamily(ForestryContent.FORESTRY);
            helper.assertTrue(SceneryField.region(level.dimension()).contributions().size() == 3,
                "clearing a family drops every source of that facility type");
        } finally {
            SceneryField.clear();
        }
        helper.succeed();
    }
}