package io.github.izakyl.folkways.core.testing;

import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import java.util.List;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

/**
 * Asks every batch, when it ends, whether it left shared state behind.
 *
 * <p>One method per batch, because the framework names the batch on the annotation. {@code checkSharedState} fails
 * the build when a test names a batch this class does not watch, so a new batch cannot quietly escape the guard.
 *
 * <p>The failure is loud on purpose: a batch that ends with the life tier, the street crowd settings, the metric
 * settings, the metric mood settings, the world's own day-clock rule or a held day clock still moved has been
 * read by its neighbours, and the tests that passed beside it proved nothing.
 */
@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.MOD)
public final class SharedStateGuard {

    private SharedStateGuard() {
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SharedStateGuard.class);
    }

    /**
     * The guard for a batch that already has an {@code @AfterBatch} of its own. The framework allows only one
     * method per batch, so such a batch calls this from the method it already has, once it has put its own
     * state back.
     */
    public static void check(ServerLevel level, String batch) {
        end(level, batch);
    }

    private static void end(ServerLevel level, String batch) {
        List<String> left = SharedState.leftBehind(level.getServer());
        if (left.isEmpty()) {
            return;
        }
        String message = "Batch '" + batch + "' ended with shared state it did not put back: "
            + String.join("; ", left);
        LogUtils.getLogger().error(message);
        throw new IllegalStateException(message);
    }

    @AfterBatch(batch = "airline_parallel")
    public static void afterAirlineParallel(ServerLevel level) {
        end(level, "airline_parallel");
    }

    @AfterBatch(batch = "airline_parallel_towers_0")
    public static void afterAirlineParallelTowers0(ServerLevel level) {
        end(level, "airline_parallel_towers_0");
    }

    @AfterBatch(batch = "airline_parallel_towers_1")
    public static void afterAirlineParallelTowers1(ServerLevel level) {
        end(level, "airline_parallel_towers_1");
    }

    @AfterBatch(batch = "airline_parallel_towers_2")
    public static void afterAirlineParallelTowers2(ServerLevel level) {
        end(level, "airline_parallel_towers_2");
    }

    @AfterBatch(batch = "airline_parallel_towers_3")
    public static void afterAirlineParallelTowers3(ServerLevel level) {
        end(level, "airline_parallel_towers_3");
    }

    @AfterBatch(batch = "airline_patterns_0")
    public static void afterAirlinePatterns0(ServerLevel level) {
        end(level, "airline_patterns_0");
    }

    @AfterBatch(batch = "airline_patterns_1")
    public static void afterAirlinePatterns1(ServerLevel level) {
        end(level, "airline_patterns_1");
    }

    @AfterBatch(batch = "airline_patterns_2")
    public static void afterAirlinePatterns2(ServerLevel level) {
        end(level, "airline_patterns_2");
    }

    @AfterBatch(batch = "airline_patterns_3")
    public static void afterAirlinePatterns3(ServerLevel level) {
        end(level, "airline_patterns_3");
    }

    @AfterBatch(batch = "airline_patterns_4")
    public static void afterAirlinePatterns4(ServerLevel level) {
        end(level, "airline_patterns_4");
    }

    @AfterBatch(batch = "airport_boundary")
    public static void afterAirportBoundary(ServerLevel level) {
        end(level, "airport_boundary");
    }

    @AfterBatch(batch = "airport_rescan")
    public static void afterAirportRescan(ServerLevel level) {
        end(level, "airport_rescan");
    }

    @AfterBatch(batch = "airport_scan")
    public static void afterAirportScan(ServerLevel level) {
        end(level, "airport_scan");
    }

    @AfterBatch(batch = "airport_unloaded")
    public static void afterAirportUnloaded(ServerLevel level) {
        end(level, "airport_unloaded");
    }

    @AfterBatch(batch = "airport_watch_accessory")
    public static void afterAirportWatchAccessory(ServerLevel level) {
        end(level, "airport_watch_accessory");
    }

    @AfterBatch(batch = "airport_watch_unload")
    public static void afterAirportWatchUnload(ServerLevel level) {
        end(level, "airport_watch_unload");
    }

    @AfterBatch(batch = "assistant_cold_environment")
    public static void afterAssistantColdEnvironment(ServerLevel level) {
        end(level, "assistant_cold_environment");
    }

    @AfterBatch(batch = "assistant_draft")
    public static void afterAssistantDraft(ServerLevel level) {
        end(level, "assistant_draft");
    }

    @AfterBatch(batch = "assistant_plan_script")
    public static void afterAssistantPlanScript(ServerLevel level) {
        end(level, "assistant_plan_script");
    }

    @AfterBatch(batch = "assistant_probe_cannon")
    public static void afterAssistantProbeCannon(ServerLevel level) {
        end(level, "assistant_probe_cannon");
    }

    @AfterBatch(batch = "assistant_probe_walker")
    public static void afterAssistantProbeWalker(ServerLevel level) {
        end(level, "assistant_probe_walker");
    }

    @AfterBatch(batch = "assistant_script_reads")
    public static void afterAssistantScriptReads(ServerLevel level) {
        end(level, "assistant_script_reads");
    }

    @AfterBatch(batch = "backlog_exploration")
    public static void afterBacklogExploration(ServerLevel level) {
        end(level, "backlog_exploration");
    }

    @AfterBatch(batch = "calibrated_land_cannon")
    public static void afterCalibratedLandCannon(ServerLevel level) {
        end(level, "calibrated_land_cannon");
    }

    @AfterBatch(batch = "calibrated_walker_cannon")
    public static void afterCalibratedWalkerCannon(ServerLevel level) {
        end(level, "calibrated_walker_cannon");
    }

    @AfterBatch(batch = "cart_corner")
    public static void afterCartCorner(ServerLevel level) {
        end(level, "cart_corner");
    }

    @AfterBatch(batch = "cart_gateway")
    public static void afterCartGateway(ServerLevel level) {
        end(level, "cart_gateway");
    }

    @AfterBatch(batch = "cart_navigation")
    public static void afterCartNavigation(ServerLevel level) {
        end(level, "cart_navigation");
    }

    @AfterBatch(batch = "cart_rest_departure")
    public static void afterCartRestDeparture(ServerLevel level) {
        end(level, "cart_rest_departure");
    }

    @AfterBatch(batch = "cart_rest_drowning")
    public static void afterCartRestDrowning(ServerLevel level) {
        end(level, "cart_rest_drowning");
    }

    @AfterBatch(batch = "cart_rest_drowning_order")
    public static void afterCartRestDrowningOrder(ServerLevel level) {
        end(level, "cart_rest_drowning_order");
    }

    @AfterBatch(batch = "cart_rest_fixed")
    public static void afterCartRestFixed(ServerLevel level) {
        end(level, "cart_rest_fixed");
    }

    @AfterBatch(batch = "cart_rest_flexible")
    public static void afterCartRestFlexible(ServerLevel level) {
        end(level, "cart_rest_flexible");
    }

    @AfterBatch(batch = "cart_rest_meal")
    public static void afterCartRestMeal(ServerLevel level) {
        end(level, "cart_rest_meal");
    }

    @AfterBatch(batch = "cart_rest_order")
    public static void afterCartRestOrder(ServerLevel level) {
        end(level, "cart_rest_order");
    }

    @AfterBatch(batch = "cart_rest_reload")
    public static void afterCartRestReload(ServerLevel level) {
        end(level, "cart_rest_reload");
    }

    @AfterBatch(batch = "cart_rest_return")
    public static void afterCartRestReturn(ServerLevel level) {
        end(level, "cart_rest_return");
    }

    @AfterBatch(batch = "cart_rest_shift")
    public static void afterCartRestShift(ServerLevel level) {
        end(level, "cart_rest_shift");
    }

    @AfterBatch(batch = "colony_pets")
    public static void afterColonyPets(ServerLevel level) {
        end(level, "colony_pets");
    }

    @AfterBatch(batch = "creative_print")
    public static void afterCreativePrint(ServerLevel level) {
        end(level, "creative_print");
    }

    @AfterBatch(batch = "diagonal_patterns_0")
    public static void afterDiagonalPatterns0(ServerLevel level) {
        end(level, "diagonal_patterns_0");
    }

    @AfterBatch(batch = "diagonal_patterns_1")
    public static void afterDiagonalPatterns1(ServerLevel level) {
        end(level, "diagonal_patterns_1");
    }

    @AfterBatch(batch = "diagonal_patterns_2")
    public static void afterDiagonalPatterns2(ServerLevel level) {
        end(level, "diagonal_patterns_2");
    }

    @AfterBatch(batch = "diagonal_patterns_3")
    public static void afterDiagonalPatterns3(ServerLevel level) {
        end(level, "diagonal_patterns_3");
    }

    @AfterBatch(batch = "diagonal_patterns_4")
    public static void afterDiagonalPatterns4(ServerLevel level) {
        end(level, "diagonal_patterns_4");
    }

    @AfterBatch(batch = "dining_venue")
    public static void afterDiningVenue(ServerLevel level) {
        end(level, "dining_venue");
    }

    @AfterBatch(batch = "district_large_hillside")
    public static void afterDistrictLargeHillside(ServerLevel level) {
        end(level, "district_large_hillside");
    }

    @AfterBatch(batch = "district_overlap_demolition")
    public static void afterDistrictOverlapDemolition(ServerLevel level) {
        end(level, "district_overlap_demolition");
    }

    @AfterBatch(batch = "district_overlap_house_approaches")
    public static void afterDistrictOverlapHouseApproaches(ServerLevel level) {
        end(level, "district_overlap_house_approaches");
    }

    @AfterBatch(batch = "district_overlap_organic")
    public static void afterDistrictOverlapOrganic(ServerLevel level) {
        end(level, "district_overlap_organic");
    }

    @AfterBatch(batch = "district_overlap_railway")
    public static void afterDistrictOverlapRailway(ServerLevel level) {
        end(level, "district_overlap_railway");
    }

    @AfterBatch(batch = "district_overlap_road")
    public static void afterDistrictOverlapRoad(ServerLevel level) {
        end(level, "district_overlap_road");
    }

    @AfterBatch(batch = "district_overlap_wall")
    public static void afterDistrictOverlapWall(ServerLevel level) {
        end(level, "district_overlap_wall");
    }

    @AfterBatch(batch = "district_railway_rollingTerrain")
    public static void afterDistrictRailwayRollingTerrain(ServerLevel level) {
        end(level, "district_railway_rollingTerrain");
    }

    @AfterBatch(batch = "district_residential_plan")
    public static void afterDistrictResidentialPlan(ServerLevel level) {
        end(level, "district_residential_plan");
    }

    @AfterBatch(batch = "district_road_bentWallIgnoresShortSpur")
    public static void afterDistrictRoadBentWallIgnoresShortSpur(ServerLevel level) {
        end(level, "district_road_bentWallIgnoresShortSpur");
    }

    @AfterBatch(batch = "district_road_lakeside")
    public static void afterDistrictRoadLakeside(ServerLevel level) {
        end(level, "district_road_lakeside");
    }

    @AfterBatch(batch = "district_road_longWallIsContinuous")
    public static void afterDistrictRoadLongWallIsContinuous(ServerLevel level) {
        end(level, "district_road_longWallIsContinuous");
    }

    @AfterBatch(batch = "district_road_roadAcrossStandingWallKeepsHeight")
    public static void afterDistrictRoadRoadAcrossStandingWallKeepsHeight(ServerLevel level) {
        end(level, "district_road_roadAcrossStandingWallKeepsHeight");
    }

    @AfterBatch(batch = "district_road_roadBridgesGap")
    public static void afterDistrictRoadRoadBridgesGap(ServerLevel level) {
        end(level, "district_road_roadBridgesGap");
    }

    @AfterBatch(batch = "district_road_roadBridgesNarrowBanks")
    public static void afterDistrictRoadRoadBridgesNarrowBanks(ServerLevel level) {
        end(level, "district_road_roadBridgesNarrowBanks");
    }

    @AfterBatch(batch = "district_road_roadBridgesRiver")
    public static void afterDistrictRoadRoadBridgesRiver(ServerLevel level) {
        end(level, "district_road_roadBridgesRiver");
    }

    @AfterBatch(batch = "district_road_roadBridgesRiverBelowItsBanks")
    public static void afterDistrictRoadRoadBridgesRiverBelowItsBanks(ServerLevel level) {
        end(level, "district_road_roadBridgesRiverBelowItsBanks");
    }

    @AfterBatch(batch = "district_road_roadClimbsHillInWalkableSteps")
    public static void afterDistrictRoadRoadClimbsHillInWalkableSteps(ServerLevel level) {
        end(level, "district_road_roadClimbsHillInWalkableSteps");
    }

    @AfterBatch(batch = "district_road_roadHasKerbsAndLights")
    public static void afterDistrictRoadRoadHasKerbsAndLights(ServerLevel level) {
        end(level, "district_road_roadHasKerbsAndLights");
    }

    @AfterBatch(batch = "district_road_roadPatternSettings")
    public static void afterDistrictRoadRoadPatternSettings(ServerLevel level) {
        end(level, "district_road_roadPatternSettings");
    }

    @AfterBatch(batch = "district_road_shortRoad")
    public static void afterDistrictRoadShortRoad(ServerLevel level) {
        end(level, "district_road_shortRoad");
    }

    @AfterBatch(batch = "district_road_snapshot")
    public static void afterDistrictRoadSnapshot(ServerLevel level) {
        end(level, "district_road_snapshot");
    }

    @AfterBatch(batch = "district_road_steep")
    public static void afterDistrictRoadSteep(ServerLevel level) {
        end(level, "district_road_steep");
    }

    @AfterBatch(batch = "district_road_wallKeepsNearRightAngle")
    public static void afterDistrictRoadWallKeepsNearRightAngle(ServerLevel level) {
        end(level, "district_road_wallKeepsNearRightAngle");
    }

    @AfterBatch(batch = "district_road_wallPatternSettings")
    public static void afterDistrictRoadWallPatternSettings(ServerLevel level) {
        end(level, "district_road_wallPatternSettings");
    }

    @AfterBatch(batch = "district_road_wallRaisesGateWhereRoadCrosses")
    public static void afterDistrictRoadWallRaisesGateWhereRoadCrosses(ServerLevel level) {
        end(level, "district_road_wallRaisesGateWhereRoadCrosses");
    }

    @AfterBatch(batch = "district_sloped_road")
    public static void afterDistrictSlopedRoad(ServerLevel level) {
        end(level, "district_sloped_road");
    }

    @AfterBatch(batch = "district_sloped_streets")
    public static void afterDistrictSlopedStreets(ServerLevel level) {
        end(level, "district_sloped_streets");
    }

    @AfterBatch(batch = "district_survival_cliff")
    public static void afterDistrictSurvivalCliff(ServerLevel level) {
        end(level, "district_survival_cliff");
    }

    @AfterBatch(batch = "facilityScriptBenchmark")
    public static void afterFacilityScriptBenchmark(ServerLevel level) {
        end(level, "facilityScriptBenchmark");
    }

    @AfterBatch(batch = "horse_line_corner")
    public static void afterHorseLineCorner(ServerLevel level) {
        end(level, "horse_line_corner");
    }

    @AfterBatch(batch = "horse_line_straight")
    public static void afterHorseLineStraight(ServerLevel level) {
        end(level, "horse_line_straight");
    }

    @AfterBatch(batch = "idle_world_cost")
    public static void afterIdleWorldCost(ServerLevel level) {
        end(level, "idle_world_cost");
    }

    @AfterBatch(batch = "immigration_averages")
    public static void afterImmigrationAverages(ServerLevel level) {
        end(level, "immigration_averages");
    }

    @AfterBatch(batch = "long_travel")
    public static void afterLongTravel(ServerLevel level) {
        end(level, "long_travel");
    }

    @AfterBatch(batch = "mechanism_probe_door")
    public static void afterMechanismProbeDoor(ServerLevel level) {
        end(level, "mechanism_probe_door");
    }

    @AfterBatch(batch = "mechanism_probe_failed_cleanup")
    public static void afterMechanismProbeFailedCleanup(ServerLevel level) {
        end(level, "mechanism_probe_failed_cleanup");
    }

    @AfterBatch(batch = "mechanism_probe_gantry")
    public static void afterMechanismProbeGantry(ServerLevel level) {
        end(level, "mechanism_probe_gantry");
    }

    @AfterBatch(batch = "mechanism_probe_lever")
    public static void afterMechanismProbeLever(ServerLevel level) {
        end(level, "mechanism_probe_lever");
    }

    @AfterBatch(batch = "mechanism_probe_routine")
    public static void afterMechanismProbeRoutine(ServerLevel level) {
        end(level, "mechanism_probe_routine");
    }

    @AfterBatch(batch = "mount_parking")
    public static void afterMountParking(ServerLevel level) {
        end(level, "mount_parking");
    }

    @AfterBatch(batch = "mount_parking_fallback")
    public static void afterMountParkingFallback(ServerLevel level) {
        end(level, "mount_parking_fallback");
    }

    @AfterBatch(batch = "moving_catapult")
    public static void afterMovingCatapult(ServerLevel level) {
        end(level, "moving_catapult");
    }

    @AfterBatch(batch = "moving_runway")
    public static void afterMovingRunway(ServerLevel level) {
        end(level, "moving_runway");
    }

    @AfterBatch(batch = "pasture_twins_current_settings")
    public static void afterPastureTwinsCurrentSettings(ServerLevel level) {
        end(level, "pasture_twins_current_settings");
    }

    @AfterBatch(batch = "patrol_pursuit")
    public static void afterPatrolPursuit(ServerLevel level) {
        end(level, "patrol_pursuit");
    }

    @AfterBatch(batch = "pattern_scale")
    public static void afterPatternScale(ServerLevel level) {
        end(level, "pattern_scale");
    }

    @AfterBatch(batch = "rail_clipping")
    public static void afterRailClipping(ServerLevel level) {
        end(level, "rail_clipping");
    }

    @AfterBatch(batch = "rail_curves")
    public static void afterRailCurves(ServerLevel level) {
        end(level, "rail_curves");
    }

    @AfterBatch(batch = "rail_reads")
    public static void afterRailReads(ServerLevel level) {
        end(level, "rail_reads");
    }

    @AfterBatch(batch = "resident_valve_door")
    public static void afterResidentValveDoor(ServerLevel level) {
        end(level, "resident_valve_door");
    }

    @AfterBatch(batch = "resident_walker_cannon")
    public static void afterResidentWalkerCannon(ServerLevel level) {
        end(level, "resident_walker_cannon");
    }

    @AfterBatch(batch = "rts_command_handoff")
    public static void afterRtsCommandHandoff(ServerLevel level) {
        end(level, "rts_command_handoff");
    }

    @AfterBatch(batch = "slot_reload")
    public static void afterSlotReload(ServerLevel level) {
        end(level, "slot_reload");
    }

    @AfterBatch(batch = "subarea_construction")
    public static void afterSubareaConstruction(ServerLevel level) {
        end(level, "subarea_construction");
    }

    @AfterBatch(batch = "tower_maximum")
    public static void afterTowerMaximum(ServerLevel level) {
        end(level, "tower_maximum");
    }

    @AfterBatch(batch = "tower_unloaded_cache")
    public static void afterTowerUnloadedCache(ServerLevel level) {
        end(level, "tower_unloaded_cache");
    }

    @AfterBatch(batch = "vehicle_commands")
    public static void afterVehicleCommands(ServerLevel level) {
        end(level, "vehicle_commands");
    }

    @AfterBatch(batch = "walker_arm_dig")
    public static void afterWalkerArmDig(ServerLevel level) {
        end(level, "walker_arm_dig");
    }

    @AfterBatch(batch = "walker_arm_dig_long_ridge")
    public static void afterWalkerArmDigLongRidge(ServerLevel level) {
        end(level, "walker_arm_dig_long_ridge");
    }

    @AfterBatch(batch = "walker_arm_dig_misaligned")
    public static void afterWalkerArmDigMisaligned(ServerLevel level) {
        end(level, "walker_arm_dig_misaligned");
    }

    @AfterBatch(batch = "walker_arm_dig_near")
    public static void afterWalkerArmDigNear(ServerLevel level) {
        end(level, "walker_arm_dig_near");
    }

    @AfterBatch(batch = "walker_arm_dig_trial")
    public static void afterWalkerArmDigTrial(ServerLevel level) {
        end(level, "walker_arm_dig_trial");
    }

    @AfterBatch(batch = "walker_arm_dig_walking")
    public static void afterWalkerArmDigWalking(ServerLevel level) {
        end(level, "walker_arm_dig_walking");
    }

    @AfterBatch(batch = "warfare_vehicles")
    public static void afterWarfareVehicles(ServerLevel level) {
        end(level, "warfare_vehicles");
    }

}
