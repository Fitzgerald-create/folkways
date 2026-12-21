package io.github.izakyl.folkways.vanilla;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Marks;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.street.api.FacilityInfluences;
import io.github.izakyl.folkways.core.street.api.FootfallSource;
import io.github.izakyl.folkways.core.street.api.RoadEnvironment;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlan;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.core.street.api.StreetScenerySource;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W74: the shared road read layer. The road register's surface columns and the unified district road judgement are
 * compared before sharing their checks; the street crowd plan and the road influence report read the same road
 * environment samples, footfall buildings, environment factor and grade factor.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class RoadReadSharedGameTests {

    private static final ResourceLocation SCENERY_FAMILY =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "road_read_shared_test_scenery");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(RoadReadSharedGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void roadSurfaceAndUnifiedJudgementAreComparedBeforeSharing(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 16, 8);
        Cleanup.on(helper, () -> {
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        District planned = fixture.paint("road", fixture.rect(2, 2, 8, 1));
        Set<Cell> plannedRoads = planned.plan().roads();
        helper.assertFalse(plannedRoads.isEmpty(), "a planned road district has planned road cells");
        Set<Cell> judged = Districts.roads(fixture.colony, fixture.level);
        helper.assertTrue(judged.containsAll(plannedRoads),
            "the unified road judgement includes the district's planned road cells before they are built");
        Set<Cell> registeredSurface = new HashSet<>();
        for (Roads.Road road : Roads.of(fixture.colony)) {
            registeredSurface.addAll(Roads.columns(road));
        }
        Cell plannedOnly = plannedRoads.iterator().next();
        helper.assertTrue(judged.contains(plannedOnly) && !registeredSurface.contains(plannedOnly),
            "the planned road cell is in the unified judgement but not in any road register surface yet");
        helper.assertTrue(Roads.cells(fixture.colony, fixture.level.dimension()).isEmpty(),
            "no road building has written surface columns yet");

        Set<Cell> marked = cells(fixture, 2, 4, 4, 1);
        RoadMarks.Outcome painted = RoadMarks.paint(fixture.level, fixture.colony, marked, false);
        helper.assertTrue(painted.applied(), "marking the roadside cells applies: " + painted.reason());
        UUID roadId = painted.road().orElseThrow();
        Roads.Road road = Roads.find(fixture.colony, roadId).orElseThrow();
        Set<Cell> roadColumns = Roads.columns(road);
        helper.assertValueEqual(roadColumns, marked, "a road's columns are its marked surface columns");
        Set<Cell> judgedAfter = Districts.roads(fixture.colony, fixture.level);
        helper.assertTrue(judgedAfter.containsAll(roadColumns),
            "every road surface column is in the unified road judgement");
        helper.assertTrue(judgedAfter.containsAll(plannedRoads),
            "the planned district road cells stay in the unified judgement beside the marked road");
        helper.assertTrue(Roads.cells(fixture.colony, fixture.level.dimension()).containsAll(roadColumns),
            "the road register's column set is the unified judgement's road surface contribution");
        helper.assertTrue(!Roads.columns(road).contains(plannedOnly),
            "an unbuilt planned road cell is not part of the marked road's surface");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void streetPlanAndInfluenceReadTheSharedRoadEnvironment(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 6);
        Cleanup.on(helper, () -> {
            FacilityMetricField.removeFamily(FacilityMetric.SCENERY, SCENERY_FAMILY);
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        ServerLevel level = fixture.level;
        RoadMarks.Outcome painted = RoadMarks.paint(level, fixture.colony, cells(fixture, 2, 2, 5, 1), false);
        helper.assertTrue(painted.applied(), "marking the road cells applies: " + painted.reason());
        UUID roadId = painted.road().orElseThrow(() -> new AssertionError("the marked stroke registers a road"));
        Optional<RoadMarks.Point> samplePoint = RoadMarks.all(fixture.colony).getFirst().cells().stream()
            .filter(point -> point.x() == fixture.origin.getX() + 3 && point.z() == fixture.origin.getZ() + 2)
            .findFirst();
        helper.assertTrue(samplePoint.isPresent(), "the marked road has its sample point");
        RoadMarks.Point sample = samplePoint.get();
        BlockPos anchor = new BlockPos(sample.x(), sample.y(), sample.z());
        Building house = new Building(UUID.randomUUID(), "building:road_read_shared_test_house", new CompoundTag(),
            "Nearby house", WorldPos.of(level, anchor), Direction.NORTH, List.of(anchor),
            new Marks(Map.of("part:surface", List.of(anchor))), level.getGameTime(), Optional.empty());
        Building recorded = Buildings.completed(fixture.colony, house);
        ResourceLocation sourceId = FacilityMetricSource.facilityId(SCENERY_FAMILY, recorded.id());
        FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(sourceId, SCENERY_FAMILY,
            Set.of(), FacilityMetric.SCENERY, 4.0D, level.dimension(), anchor));

        StreetCrowdSettings settings = StreetCrowdSettings.parse("test", JsonParser.parseString("""
            {"base_density": 1.0, "max_density": 1.0, "segment_length": 16,
             "scenery_weight": 1.0, "footfall_weight": 1.0}
            """).getAsJsonObject());
        Vec3 point = Vec3.atCenterOf(anchor);
        double sharedScenery = RoadEnvironment.sceneryValue(level, point, point, 1);
        helper.assertTrue(Math.abs(sharedScenery
            - StreetScenerySource.shared().value(level, point, point, 1)) < 1.0E-9D,
            "the shared scenery source delegates to the road environment sample read");
        double sharedFootfall = RoadEnvironment.footfallValue(level, fixture.colony, anchor, settings);
        helper.assertTrue(Math.abs(sharedFootfall
            - FootfallSource.nearbyBuildings().value(level, fixture.colony, anchor, settings)) < 1.0E-9D,
            "the shared footfall source delegates to the road environment building count");

        Optional<Roads.Road> foundRoad = Roads.find(fixture.colony, roadId);
        helper.assertTrue(foundRoad.isPresent(), "the marked road is in the road register");
        Roads.Road road = foundRoad.get();
        Optional<StreetCrowdPlan> foundPlan = StreetCrowdPlans.plan(level, fixture.colony, settings,
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(found -> found.owner().equals(roadId)).findFirst();
        helper.assertTrue(foundPlan.isPresent(), "the street crowd plan has an entry for the marked road");
        StreetCrowdPlan plan = foundPlan.get();
        helper.assertFalse(plan.segments().isEmpty(), "the marked road has crowd segments");
        for (StreetCrowdPlan.SegmentPlan segment : plan.segments()) {
            Roads.Segment source = road.segments().get(segment.index());
            helper.assertTrue(Math.abs(segment.scenery()
                - RoadEnvironment.scenery(level, source, settings, StreetScenerySource.shared())) < 1.0E-9D,
                "the street plan reads its segment scenery through the shared road environment");
            helper.assertTrue(Math.abs(segment.footfall()
                - RoadEnvironment.footfall(level, fixture.colony, source, settings,
                    FootfallSource.nearbyBuildings())) < 1.0E-9D,
                "the street plan reads its segment footfall through the shared road environment");
            helper.assertTrue(Math.abs(segment.environment()
                - RoadEnvironment.environment(level, source, settings)) < 1.0E-9D,
                "the street plan reads its environment factor through the shared road environment");
        }

        FacilityInfluences.Report report = FacilityInfluences.of(level, fixture.colony, roadId);
        Optional<FacilityInfluences.Influence> foundScenery = report
            .incomingFrom(recorded.id(), FacilityInfluences.Mechanism.SCENERY);
        helper.assertTrue(foundScenery.isPresent(), "the road influence report names the scenery source");
        FacilityInfluences.Influence scenery = foundScenery.get();
        helper.assertTrue(scenery.strength() > 0.0D, "the road influence report reads the same scenery metric");
        // Other suites reload the shared settings while their own batches run concurrently (for example
        // StreetCrowdGameTests turning footfall off for its environment check), so read the active settings once and
        // expect the report to follow them through the same shared road environment.
        StreetCrowdSettings active = StreetCrowdSettings.current();
        Optional<FacilityInfluences.Influence> foundFootfall = report
            .incomingFrom(recorded.id(), FacilityInfluences.Mechanism.FOOTFALL);
        if (active.footfallEnabled()) {
            helper.assertTrue(foundFootfall.isPresent(), "the road influence report names the footfall building");
            helper.assertTrue(Math.abs(foundFootfall.get().strength()
                - RoadEnvironment.footfallStrength(active)) < 1.0E-9D,
                "the road influence report uses the shared footfall strength");
        } else {
            helper.assertTrue(foundFootfall.isEmpty(),
                "the road influence report follows the shared footfall switch when it is off");
        }
        helper.succeed();
    }

    private static Set<Cell> cells(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width, int depth) {
        Set<Cell> cells = new HashSet<>();
        for (int a = 0; a < width; a++) {
            for (int b = 0; b < depth; b++) {
                cells.add(new Cell(fixture.origin.getX() + x + a, fixture.origin.getZ() + z + b));
            }
        }
        return cells;
    }
}
