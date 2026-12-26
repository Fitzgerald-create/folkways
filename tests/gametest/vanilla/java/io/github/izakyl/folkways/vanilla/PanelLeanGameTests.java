package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.DistrictGrowth;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.card.api.notice.Notice;
import io.github.izakyl.folkways.core.card.api.notice.Sentence;
import io.github.izakyl.folkways.core.card.net.CardStatus;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.street.api.FacilityInfluences;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.testing.AsyncWait;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryPresence;
import io.github.izakyl.folkways.vanilla.leisure.LeisureContent;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W70/W71: facility panels show what a facility is for. A road keeps only its grade, influence and leads-to chips; a
 * production facility keeps its grade, style, entries, gaps and blocked lines and drops output ledgers and day-to-day
 * operation details; a leisure facility shows evidence, traits, scenery and leisure, never an operating state.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class PanelLeanGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PanelLeanGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void markedRoadPanelKeepsOnlyFunctionChips(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 6);
        Cleanup.on(helper, () -> {
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        UUID roadId = RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 2, 2, 5, 1), false).road()
            .orElseThrow();
        Operating road = Operations.find(fixture.colony, roadId).orElseThrow();
        helper.assertValueEqual(road.role(), Operating.Role.ROAD, "a marked road is a road");
        helper.assertFalse(road.showsState(), "a road shows no idle, running or last-run state");
        helper.assertFalse(road.operatorAssignment(), "a road is not worked by residents");

        List<Line> panel = road.panelLines(fixture.level, Map.of());
        helper.assertTrue(chips(panel, "folkways.road.grade.chip")
            && chips(panel, "folkways.road.influence.chip") && chips(panel, "folkways.road.leads.chip"),
            "the road panel carries the grade, influence and leads-to chips: " + panel);
        helper.assertTrue(panel.stream().allMatch(Line.Chips.class::isInstance),
            "a road panel keeps only effect chips: " + panel);
        helper.assertTrue(panel.equals(road.facility().lines(fixture.level, Map.of())),
            "the road card line is already its function");

        CardStatus status = CardStatus.of(fixture.level.getServer(), fixture.colony, road);
        helper.assertFalse(status.showsState(), "the road card status hides operating state");
        helper.assertTrue(status.lines().equals(panel), "the road card sends the panel lines");
        assertNoOperatingSections(helper, status.card(), "a road card");
        CardStatus decoded = roundTrip(helper, status);
        helper.assertFalse(decoded.showsState(), "showsState survives the wire");
        helper.assertTrue(decoded.lines().equals(panel), "road panel lines survive the wire");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2000)
    public static void roadDistrictPanelShowsOnlyRoadFunctionAndNoLotLines(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 8);
        Cleanup.on(helper, () -> {
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        District district = fixture.paint(UUID.randomUUID(), "road", fixture.rect(0, 0, 12, 1), new CompoundTag(),
            "print");
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> {
                fixture.advance();
                return !DistrictGrowth.generating(fixture.colony, district.id())
                    && Roads.of(fixture.colony).stream()
                        .anyMatch(road -> road.district().filter(district.id()::equals).isPresent());
            }, "road district printed and registered"))
            .thenExecute(() -> {
                Operating roadDistrict = Operations.find(fixture.colony, district.id()).orElseThrow();
                helper.assertTrue(roadDistrict instanceof DistrictFacilities.DistrictFacility,
                    "a road district is a district facility");
                helper.assertValueEqual(roadDistrict.role(), Operating.Role.ROAD, "a road district is a road");
                helper.assertFalse(roadDistrict.showsState(), "a road district shows no operating state");
                helper.assertFalse(roadDistrict.operatorAssignment(), "a road district is not worked by residents");

                List<Line> raw = roadDistrict.facility().lines(fixture.level, Map.of());
                helper.assertTrue(keys(raw).contains("folkways.district.tool.status.lots"),
                    "the raw road district lines carry the lot count: " + keys(raw));
                List<Line> panel = roadDistrict.panelLines(fixture.level, Map.of());
                List<String> panelKeys = keys(panel);
                helper.assertFalse(panelKeys.contains("folkways.district.tool.status.lots"),
                    "a road district panel drops the lot count: " + panelKeys);
                helper.assertFalse(panelKeys.contains("folkways.district.realize.paused"),
                    "a road district panel drops the realization state: " + panelKeys);
                helper.assertTrue(chips(panel, "folkways.road.grade.chip")
                    && chips(panel, "folkways.road.influence.chip") && chips(panel, "folkways.road.leads.chip"),
                    "the road district panel carries the road effect chips: " + panel);
                List<Roads.Road> roads = Roads.of(fixture.colony).stream()
                    .filter(road -> road.district().filter(district.id()::equals).isPresent()).toList();
                helper.assertTrue(panel.equals(FacilityPanel.roadLines(fixture.colony, fixture.level, roads)),
                    "the road district panel renders only its registered roads' function chips");
            })
            .thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1000)
    public static void workedFarmDistrictPanelKeepsCardKeysAndDropsOutputLedgers(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 18, 18);
        Cleanup.on(helper, fixture::close);
        CompoundTag knobs = new CompoundTag();
        knobs.putString("crop", "minecraft:carrots");
        District district = fixture.paint("farm", fixture.rect(1, 1, 8, 8), knobs);
        Operating farm = Operations.find(fixture.colony, district.id()).orElseThrow();
        helper.assertValueEqual(farm.role(), Operating.Role.PRODUCTION, "a farm is production");
        helper.assertTrue(farm.showsState(), "a production facility keeps its operating state");
        helper.assertTrue(farm.operatorAssignment(), "a production field district assigns operators");
        var farmCategories = FacilityCatalog.categories(farm);
        helper.assertTrue(farmCategories.contains(FacilityCatalog.Category.PRODUCTION)
                && !farmCategories.contains(FacilityCatalog.Category.LEISURE),
            "a production facility with a scenery ledger stays production: " + farmCategories);

        List<Line> raw = farm.facility().lines(fixture.level, Map.of());
        List<String> rawKeys = keys(raw);
        helper.assertTrue(rawKeys.contains("folkways.card.effects") && rawKeys.contains("folkways.card.scenery"),
            "the raw farm lines carry the production and scenery ledgers: " + rawKeys);
        helper.assertTrue(raw.stream().anyMatch(Line.Told.class::isInstance),
            "the raw farm lines carry the past-day goods sentence");
        List<Line> panel = farm.panelLines(fixture.level, Map.of());
        List<String> panelKeys = keys(panel);
        helper.assertFalse(panelKeys.contains("folkways.farm.card.grade"),
            "the farm panel drops its grade line: " + panelKeys);
        helper.assertTrue(panelKeys.stream().filter(key -> key.equals("folkways.card.scenery")).count() == 1,
            "the farm panel shows exactly one compact scenery line: " + panelKeys);
        helper.assertTrue(panelKeys.stream().noneMatch(key -> key.startsWith("folkways.card.")
                && !key.equals("folkways.card.scenery")),
            "the farm panel drops output ledgers and the scenery breakdown: " + panelKeys);
        helper.assertTrue(panelKeys.stream().noneMatch(key -> key.startsWith("folkways.farm.card.entry_")
                || key.startsWith("folkways.farm.card.root_") || key.startsWith("folkways.farm.card.style_")
                || key.equals("folkways.farm.card.traits_locked") || key.equals("folkways.farm.card.locked_tier")),
            "the farm panel keeps only unlocked traits, effects and scenery: " + panelKeys);
        helper.assertFalse(panel.stream().anyMatch(Line.Told.class::isInstance),
            "the farm panel drops the past-day goods sentence: " + panel);
        List<Line> detail = farm.detailLines(fixture.level, Map.of());
        List<String> detailKeys = keys(detail);
        helper.assertTrue(detailKeys.contains("folkways.farm.card.grade")
                || detailKeys.contains("folkways.farm.card.style_active")
                || detailKeys.contains("folkways.farm.card.traits_locked"),
            "the colony book detail keeps the moved trait and grading lines: " + detailKeys);
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 400)
    public static void smallWorkedDistrictPanelExplainsWhyItHasNoLots(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 12);
        Cleanup.on(helper, fixture::close);
        District district = fixture.paint("residential", fixture.rect(1, 1, 8, 8));
        Operating residential = Operations.find(fixture.colony, district.id()).orElseThrow();
        helper.assertValueEqual(residential.role(), Operating.Role.PRODUCTION, "a residential district is production");
        helper.assertTrue(residential.showsState(), "a production district keeps its operating state");
        List<Line> raw = residential.facility().lines(fixture.level, Map.of());
        helper.assertTrue(keys(raw).contains("folkways.district.tool.status.lots"),
            "the raw lines only state the lot count: " + keys(raw));
        List<Line> panel = residential.panelLines(fixture.level, Map.of());
        List<String> panelKeys = keys(panel);
        helper.assertFalse(panelKeys.contains("folkways.district.tool.status.lots"),
            "the panel replaces the bare lot count with the gap: " + panelKeys);
        helper.assertTrue(panelKeys.contains("folkways.district.card.no_lots"),
            "the panel explains that it has no lots: " + panelKeys);
        helper.assertTrue(panelKeys.contains("folkways.district.card.lot_rule"),
            "the panel states the lot requirement: " + panelKeys);
        helper.assertTrue(panelKeys.stream().anyMatch(key -> key.startsWith("folkways.district.lot_gap.")),
            "the panel names the reason no lot fits: " + panelKeys);
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 600)
    public static void venueDistrictPanelShowsEvidenceAndTraitsWithoutStateOrOutput(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 18, 18);
        Cleanup.on(helper, fixture::close);
        District zoo = fixture.paint("zoo", fixture.rect(1, 1, 8, 8));
        Operating venue = Operations.find(fixture.colony, zoo.id()).orElseThrow();
        helper.assertValueEqual(venue.role(), Operating.Role.LEISURE, "a zoo is a leisure facility");
        helper.assertFalse(venue.showsState(), "a leisure facility shows no idle, running or last-run state");
        helper.assertFalse(venue.operatorAssignment(), "a leisure facility is not worked by residents");
        var venueCategories = FacilityCatalog.categories(venue);
        helper.assertTrue(venueCategories.contains(FacilityCatalog.Category.LEISURE)
                && !venueCategories.contains(FacilityCatalog.Category.PRODUCTION),
            "a zoo is listed as leisure, not production: " + venueCategories);
        List<Line> raw = venue.facility().lines(fixture.level, Map.of());
        helper.assertTrue(keys(raw).contains("folkways.district.tool.status.lots"),
            "the raw venue lines still carry the production lot count: " + keys(raw));
        List<Line> panel = venue.panelLines(fixture.level, Map.of());
        List<String> panelKeys = keys(panel);
        helper.assertTrue(panelKeys.contains("folkways.venue.zoo.name"),
            "the leisure zoo panel keeps its family and evidence lines: " + panelKeys);
        helper.assertFalse(panelKeys.contains("folkways.district.tool.status.lots"),
            "the leisure zoo panel drops the lot count: " + panelKeys);
        helper.assertTrue(panelKeys.stream().filter(key -> key.equals("folkways.card.scenery")).count() == 1,
            "the leisure zoo panel shows exactly one compact scenery line: " + panelKeys);
        helper.assertTrue(panelKeys.stream().noneMatch(key ->
                (key.startsWith("folkways.card.") && !key.equals("folkways.card.scenery"))
                    || key.startsWith("folkways.district.card.no_lots")),
            "the leisure zoo panel drops output ledgers and missing-lot gaps: " + panelKeys);
        CardStatus status = CardStatus.of(fixture.level.getServer(), fixture.colony, venue);
        helper.assertFalse(status.showsState(), "the leisure zoo card status hides operating state");
        assertNoOperatingSections(helper, status.card(), "a leisure zoo card");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void leisurePanelShowsLeisureAndTraitsWithoutStateOrOutput(GameTestHelper helper) {
        FacilityMetricField.clear();
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(4, 3, 4));
            Set<BlockPos> cells = new HashSet<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos cell = center.offset(dx, 0, dz);
                    level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(cell.above(), Blocks.AIR.defaultBlockState());
                    cells.add(cell);
                }
            }
            level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0), Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 1, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 1, -1), Blocks.SMOKER.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 1, -1), Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 1, 0), Blocks.DANDELION.defaultBlockState());
            ColonyZone restaurant = front.addZone(level, LeisureContent.RESTAURANT, cells, ColonySettings.empty())
                .orElseThrow();
            HeldFacilities.Held held = HeldFacilities.find(colony, restaurant.id()).orElseThrow();
            helper.assertValueEqual(held.role(), Operating.Role.LEISURE, "a restaurant is a leisure venue");
            helper.assertFalse(held.showsState(), "a leisure venue shows no idle, running or last-run state");
            helper.assertFalse(held.operatorAssignment(), "a leisure venue is not worked by residents");
            List<Line> raw = held.facility().lines(level, Map.of());
            List<Line> panel = held.panelLines(level, Map.of());
            helper.assertTrue(keys(panel).contains("folkways.leisure.card.leisure"),
                "the leisure panel keeps its leisure value: " + keys(panel));
            helper.assertTrue(keys(panel).contains("folkways.venue.card.recognized"),
                "the leisure panel keeps its evidence: " + keys(panel));
            helper.assertTrue(panel.equals(raw), "a leisure venue's raw lines are already free of production detail");
            helper.assertTrue(keys(panel).stream()
                    .filter(key -> key.equals("folkways.card.scenery")).count() == 1,
                "the leisure panel shows exactly one compact scenery line: " + keys(panel));
            helper.assertTrue(keys(panel).stream().noneMatch(key ->
                    (key.startsWith("folkways.card.") && !key.equals("folkways.card.scenery"))
                        || key.startsWith("folkways.processing.card.")),
                "the leisure panel carries no output ledgers: " + keys(panel));
            CardStatus status = CardStatus.of(level.getServer(), colony, held);
            helper.assertFalse(status.showsState(), "the leisure card status hides operating state");
            assertNoOperatingSections(helper, status.card(), "a leisure card");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void forestryPanelKeepsPlanRenewalAndWorkLimitReasons(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        ResourceLocation oak = ResourceLocation.withDefaultNamespace("oak_sapling");
        Set<BlockPos> renewCells = new HashSet<>();
        for (int z = 0; z < 2; z++) {
            BlockPos ground = origin.offset(0, 0, z);
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
            renewCells.add(ground);
        }
        BlockPos offGround = origin.offset(2, 0, 0);
        level.setBlockAndUpdate(offGround, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(offGround.above(), Blocks.AIR.defaultBlockState());
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone renew = front.addZone(level, ForestryContent.FORESTRY, renewCells,
                ColonySettings.empty()
                    .with(ForestryContent.CROP, new ColonySettings.Value.Choice(oak))
                    .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(100))
                    .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true))).orElseThrow();
            ColonyZone stopped = front.addZone(level, ForestryContent.FORESTRY, Set.of(offGround),
                ColonySettings.empty()
                    .with(ForestryContent.CROP, new ColonySettings.Value.Choice(oak))
                    .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(0))
                    .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(false))).orElseThrow();
            ForestryPresence presence = colony.service(ForestryContent.ID, ForestryPresence.class).orElseThrow();
            presence.tick(level.getServer());
            ZoneView renewView = front.zonesIn(level).stream().filter(zone -> zone.id().equals(renew.id()))
                .findFirst().orElseThrow();
            ZoneView stoppedView = front.zonesIn(level).stream().filter(zone -> zone.id().equals(stopped.id()))
                .findFirst().orElseThrow();
            HoldingKind.Held renewHeld = held(colony, level, renewView);
            HoldingKind.Held stoppedHeld = held(colony, level, stoppedView);

            List<String> rawKeys = keys(presence.lines(renewHeld, colony.view(level)));
            helper.assertTrue(rawKeys.contains("folkways.forestry.card.stand")
                && rawKeys.contains("folkways.forestry.card.work")
                && rawKeys.contains("folkways.forestry.card.harvest_plan")
                && rawKeys.contains("folkways.forestry.card.plan_progress")
                && rawKeys.contains("folkways.forestry.card.atmosphere"),
                "the raw forestry lines still carry the operation ledgers: " + rawKeys);

            List<String> renewKeys = keys(presence.panelLines(renewHeld, colony.view(level)));
            helper.assertTrue(renewKeys.contains("folkways.forestry.card.plan"),
                "the forestry panel keeps its management plan: " + renewKeys);
            helper.assertTrue(renewKeys.contains("folkways.forestry.card.renew_on"),
                "the forestry panel keeps renewal on: " + renewKeys);
            helper.assertTrue(renewKeys.contains("folkways.forestry.card.why_harvest")
                && renewKeys.stream().anyMatch(key -> key.startsWith("folkways.forestry.reason.harvest.")),
                "the forestry panel keeps why harvesting is stopped: " + renewKeys);
            helper.assertTrue(renewKeys.contains("folkways.forestry.card.why_replant")
                && renewKeys.stream().anyMatch(key -> key.startsWith("folkways.forestry.reason.replant.")),
                "the forestry panel keeps why replanting is stopped: " + renewKeys);
            helper.assertTrue(renewKeys.stream().noneMatch(key ->
                    key.equals("folkways.forestry.card.stand")
                        || key.equals("folkways.forestry.card.work")
                        || key.equals("folkways.forestry.card.harvest_plan")
                        || key.equals("folkways.forestry.card.standing_percent")
                        || key.equals("folkways.forestry.card.health")
                        || key.equals("folkways.forestry.card.plan_progress")
                        || key.equals("folkways.forestry.card.current_work")
                        || key.equals("folkways.forestry.card.atmosphere")),
                "the forestry panel still drops output and operation ledgers: " + renewKeys);

            List<String> stoppedKeys = keys(presence.panelLines(stoppedHeld, colony.view(level)));
            helper.assertTrue(stoppedKeys.contains("folkways.forestry.card.plan")
                && stoppedKeys.contains("folkways.forestry.card.renew_off")
                && stoppedKeys.contains("folkways.forestry.card.why_harvest")
                && stoppedKeys.contains("folkways.forestry.card.why_replant"),
                "a stopped forest keeps its plan, renewal off and work limits: " + stoppedKeys);
            helper.assertTrue(stoppedKeys.contains("folkways.forestry.reason.harvest.intensity_zero"),
                "a zero intensity forest keeps its harvest explanation: " + stoppedKeys);
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
    }

    private static HoldingKind.Held held(Colony colony, ServerLevel level, ZoneView zone) {
        return new HoldingKind.Held(colony, zone.id(), zone.delegation(),
            WorldPos.of(level, zone.cells().iterator().next()), Optional.of(zone), Optional.empty(),
            ColonyFront.of(colony).drawn(zone.id()).orElseGet(ColonySettings::empty));
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void panelProjectionKeepsRoleKeysAndDropsOutputLines(GameTestHelper helper) {
        List<Line> raw = List.of(
            Line.chip(Component.translatable("folkways.panel_test.chip"), Line.Tone.NEUTRAL),
            Line.blocked(new Notice("folkways.panel_test.blocked", List.of())),
            Line.text(Component.translatable("folkways.mine.card.grade", 1)),
            Line.text(Component.translatable("folkways.mine.card.style_active", Component.literal("x"))),
            Line.text(Component.translatable("folkways.mine.card.root_failed", Component.literal("x"),
                Component.literal("y"))),
            Line.text(Component.translatable("folkways.mine.card.entry_not_ready", Component.literal("x"),
                Component.literal("y"))),
            Line.text(Component.translatable("folkways.mine.card.mode_active", Component.literal("x"))),
            Line.text(Component.translatable("folkways.mine.card.unavailable")),
            Line.text(Component.translatable("folkways.mine.card.status.storage")),
            Line.text(Component.translatable("folkways.processing.card.running", Component.literal("x"), 1, 2)),
            Line.text(Component.translatable("folkways.processing.card.completed", Component.literal("x"),
                Component.literal("y"))),
            Line.text(Component.translatable("folkways.mine.card.cycle", 1, 20)),
            Line.text(Component.literal("plain detail")),
            Line.told(Sentence.EMPTY),
            Line.goods(List.of()));
        List<Line> kept = FacilityPanel.keep(raw, key ->
            FacilityPanel.cardKey("folkways.mine", key)
                || key.startsWith("folkways.mine.card.status.")
                || FacilityPanel.processingKey(key));
        List<String> keptKeys = keys(kept);
        helper.assertTrue(kept.get(0) instanceof Line.Chips, "chips are kept");
        helper.assertTrue(kept.get(1) instanceof Line.Blocked, "blocked lines are kept");
        helper.assertTrue(keptKeys.contains("folkways.mine.card.grade")
            && keptKeys.contains("folkways.mine.card.style_active")
            && keptKeys.contains("folkways.mine.card.root_failed")
            && keptKeys.contains("folkways.mine.card.entry_not_ready")
            && keptKeys.contains("folkways.mine.card.mode_active")
            && keptKeys.contains("folkways.mine.card.unavailable"),
            "grade, style, root, entry and unavailable lines are kept: " + keptKeys);
        helper.assertTrue(keptKeys.contains("folkways.mine.card.status.storage"),
            "the current non-ready state is kept: " + keptKeys);
        helper.assertTrue(keptKeys.contains("folkways.processing.card.running"),
            "live processing status is kept: " + keptKeys);
        helper.assertFalse(keptKeys.contains("folkways.processing.card.completed"),
            "the cumulative completed-output line is dropped: " + keptKeys);
        helper.assertFalse(keptKeys.contains("folkways.mine.card.cycle"),
            "cycle and output ledgers are dropped: " + keptKeys);
        helper.assertTrue(keptKeys.contains("plain detail")
                || kept.stream().anyMatch(line -> line instanceof Line.Text text
                && text.component().getString().equals("plain detail")),
            "a non-translatable text line passes through: " + kept);
        helper.assertFalse(kept.stream().anyMatch(Line.Told.class::isInstance),
            "a told goods sentence is dropped: " + kept);
        helper.assertFalse(kept.stream().anyMatch(Line.Goods.class::isInstance),
            "a goods row is dropped: " + kept);
        helper.succeed();
    }

    private static CardStatus roundTrip(GameTestHelper helper, CardStatus status) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        try {
            CardStatus.STREAM_CODEC.encode(buffer, status);
            CardStatus decoded = CardStatus.STREAM_CODEC.decode(buffer);
            helper.assertTrue(!buffer.isReadable(), "the card status codec leaves the buffer empty");
            return decoded;
        } finally {
            buffer.release();
        }
    }

    private static void assertNoOperatingSections(GameTestHelper helper, Card card, String what) {
        helper.assertTrue(card.elements().stream().noneMatch(element ->
                element instanceof Card.Element.Heading heading
                    && ("folkways.operators".equals(heading.text().text())
                        || "folkways.assignment.facility.heading".equals(heading.text().text()))),
            what + " adds no operator or work-policy heading: " + card.elements());
        helper.assertTrue(card.elements().stream().noneMatch(element ->
                element instanceof Card.Element.Rows rows && "operators".equals(rows.source())),
            what + " adds no operator rows: " + card.elements());
    }

    private static boolean chips(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Chips chips) {
                for (Line.Chip chip : chips.chips()) {
                    if (key(chip.title()).orElse("").equals(key)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static java.util.Optional<String> key(Component component) {
        return component.getContents() instanceof TranslatableContents contents
            ? java.util.Optional.of(contents.getKey()) : java.util.Optional.empty();
    }

    private static List<String> keys(List<Line> lines) {
        List<String> keys = new ArrayList<>();
        for (Line line : lines) {
            switch (line) {
                case Line.Text text -> walk(text.component(), keys);
                case Line.Said said -> walk(said.notice().component(), keys);
                case Line.Blocked blocked -> walk(blocked.component(), keys);
                default -> {
                }
            }
        }
        return keys;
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

    private static Set<Cell> cells(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width, int depth) {
        Set<Cell> cells = new HashSet<>();
        for (int a = x; a < x + width; a++) {
            for (int b = z; b < z + depth; b++) {
                cells.add(new Cell(fixture.origin.getX() + a, fixture.origin.getZ() + b));
            }
        }
        return cells;
    }
}
