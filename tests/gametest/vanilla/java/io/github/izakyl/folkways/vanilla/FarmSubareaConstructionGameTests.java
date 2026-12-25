package io.github.izakyl.folkways.vanilla;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.Blueprint;
import io.github.izakyl.folkways.core.build.BlueprintBlock;
import io.github.izakyl.folkways.core.build.BlueprintBuildOrder;
import io.github.izakyl.folkways.core.build.BlueprintVolume;
import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildOrders;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.DistrictDemolition;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.build.district.SubareaStates;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.api.operation.Commissioning;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.farming.ShedFramePlanner;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W90: subarea construction state and rebuilding. Every standing order shows under construction on its first
 * line; a subarea whose orders are out cannot change state and its orders cannot be cancelled; changing the state
 * of a built subarea demolishes only recorded blocks that still match the record, then files the new structure
 * behind the demolition, while a stale configuration offers an explicit rebuild; an unrecorded older structure is
 * neither migrated nor guessed at, and the order book is pre-checked so a state change is refused whole when its
 * orders would not fit.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class FarmSubareaConstructionGameTests {

    private static final ResourceLocation FARM = id("farm");
    private static final ResourceLocation STORAGE = id("farm.storage");
    private static final ResourceLocation FIELD = id("farm.field");
    private static final ResourceLocation GARDEN = id("farm.garden");
    private static final ResourceLocation SHED = id("farm.shed");
    private static final ResourceLocation TEST_SHED = id("test.shed_small");
    private static final String BUILD_UNDER = "folkways.build.under_construction";
    private static final String SUBAREA_UNDER = "folkways.district.subdistrict.under_construction";

    private record PublishedTraits(UUID facility, ResourceLocation type, BuildingEvaluation area,
            Map<String, BuildingEvaluation> subareas) implements FacilityEffectSource {

        @Override
        public Optional<BuildingEvaluation> evaluation(UUID found, ResourceLocation facilityType) {
            return found.equals(facility) && facilityType.equals(type) ? Optional.of(area) : Optional.empty();
        }

        @Override
        public Map<String, BuildingEvaluation> subareaEvaluations(UUID found, ResourceLocation facilityType) {
            return found.equals(facility) && facilityType.equals(type) ? subareas : Map.of();
        }
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmSubareaConstructionGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 1200)
    public static void standingOrdersShowUnderConstructionAndClearOrderLeavesSubareaState(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        String id = brush(fixture, district, new HashSet<>(ground.keySet()));
        Parcel parcel = parcel(fixture, district, id);
        BlockPos anchor = parcel.subareaCells().iterator().next().block();

        Blueprint ordinary = blockBlueprint(fixture.level, "ordinary-order", Blocks.STONE.defaultBlockState());
        Set<UUID> before = orderIds(fixture);
        helper.assertTrue(BuildOrders.fileOnce(fixture.colony, fixture.level, ordinary,
            WorldPos.of(fixture.level, anchor)), "the ordinary build order is filed");
        UUID ordinaryId = onlyNew(before, orderIds(fixture), "ordinary order");

        Blueprint clear = blockBlueprint(fixture.level, "clear-order", Blocks.AIR.defaultBlockState());
        before = orderIds(fixture);
        helper.assertTrue(BuildOrders.fileOnce(fixture.colony, fixture.level, clear,
            WorldPos.of(fixture.level, anchor)), "the clear order is filed");
        UUID clearId = onlyNew(before, orderIds(fixture), "clear order");

        Blueprint waiting = blockBlueprint(fixture.level, "waiting-order", Blocks.STONE.defaultBlockState());
        Optional<UUID> waitingId = BuildOrders.fileSubarea(fixture.colony, fixture.level, waiting,
            WorldPos.of(fixture.level, anchor), "test:waiting", Set.of(ordinaryId));
        helper.assertTrue(waitingId.isPresent(), "the waiting order is filed");

        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "orders of other work never mark the subarea under construction");
        assertConstructionCard(helper, fixture, ordinaryId, true, "ordinary order");
        assertConstructionCard(helper, fixture, clearId, true, "clear order");
        assertConstructionCard(helper, fixture, waitingId.get(), true, "waiting order");

        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(shed.applied(), "the shed state is applied: " + shed.reason());
        helper.assertTrue(shed.filed(), "the shed files its construction order");
        UUID shedId = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .map(BlueprintBuildOrder::id).findFirst().orElseThrow();
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "the shed order puts the subarea under construction");
        assertConstructionCard(helper, fixture, shedId, false, "subarea shed order");
        helper.assertFalse(Commissioning.source().orElseThrow().cancel(fixture.colony, shedId),
            "a subarea order cannot be cancelled");
        SubareaStates.Outcome blocked = SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN);
        helper.assertFalse(blocked.applied(), "a subarea under construction refuses another state");
        helper.assertValueEqual(blocked.reason(), "under_construction", "the refusal names construction");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2400)
    public static void deskCardNearbyAndRebuildShowConstructionAndStale(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 14);
        CompoundTag knobs = new CompoundTag();
        knobs.putString("crop", "minecraft:wheat");
        District district = fixture.paint("farm", fixture.rect(1, 1, 14, 12), knobs);
        Set<Cell> zoneColumns = ColonyFront.of(fixture.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        helper.assertTrue(zoneColumns.size() >= 100, "the fenced farm zone keeps its interior ground");
        Set<Cell> shedCells = findBlock(fixture, zoneColumns, new HashSet<>(), 5, 5, "shed");
        String id = brush(fixture, district, shedCells);

        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(shed.applied(), "the rectangular shed takes its state: " + shed.reason());
        helper.assertTrue(shed.filed(), "the shed files its construction order");
        BlueprintBuildOrder filedOrder = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .findFirst().orElseThrow();
        UUID shedOrder = filedOrder.id();
        Blueprint shedBlueprint = savedBlueprint(fixture, filedOrder.blueprintId());
        Map<BlockPos, BlockState> shedShape = absolute(filedOrder.anchor().block(fixture.level), shedBlueprint);

        Operating districtOperating = Operations.find(fixture.colony, district.id()).orElseThrow();
        helper.assertTrue(districtOperating instanceof DistrictFacilities.DistrictFacility,
            "the farm lists as a district facility");
        DistrictFacilities.DistrictFacility facility = (DistrictFacilities.DistrictFacility) districtOperating;
        helper.assertTrue(containsLineKey(facility.lines(fixture.level, Map.of()), SUBAREA_UNDER),
            "the district card marks the building subarea under construction");
        helper.assertTrue(containsLineKey(Operations.find(fixture.colony, district.id()).orElseThrow()
            .panelLines(fixture.level, Map.of()), SUBAREA_UNDER),
            "the district detail marks the building subarea under construction");
        assertConstructionCard(helper, fixture, shedOrder, false, "shed order");
        helper.assertFalse(Commissioning.source().orElseThrow().cancel(fixture.colony, shedOrder),
            "the shed order cannot be cancelled");

        ServerPlayer player = FakePlayerFactory.get(fixture.level,
            new GameProfile(UUID.randomUUID(), "w90_desk"));
        player.moveTo(fixture.origin.getX() + 0.5, fixture.origin.getY(), fixture.origin.getZ() + 0.5, 0f, 0f);
        JsonObject nearby = W90DeskProbe.nearby(player, fixture.colony);
        Map<String, Boolean> nearFlags = nearbyFlags(nearby, district.id());
        helper.assertTrue(nearFlags.containsKey(id) && nearFlags.get(id),
            "nearby marks the building subarea under construction: " + nearFlags);
        for (Map.Entry<String, Boolean> entry : nearFlags.entrySet()) {
            if (!entry.getKey().equals(id)) {
                helper.assertFalse(entry.getValue(), "another subarea stays out of construction: " + entry.getKey());
            }
        }

        JsonObject statesBody = new JsonObject();
        statesBody.addProperty("id", district.id().toString());
        statesBody.addProperty("subarea", id);
        JsonObject menu = W90DeskProbe.subareaStates(player, fixture.colony, statesBody);
        helper.assertTrue(menu.get("applied").getAsBoolean(), "the subarea menu opens");
        helper.assertTrue(menu.get("under_construction").getAsBoolean(),
            "the menu tells the subarea is under construction");
        helper.assertFalse(menu.get("stale").getAsBoolean(), "a building subarea never computes staleness");
        helper.assertFalse(menu.get("replaces_structure").getAsBoolean(), "nothing is recorded before the shed stands");
        JsonArray states = menu.getAsJsonArray("states");
        helper.assertTrue(states.size() >= 1, "the menu offers its configured states");
        for (JsonElement element : states) {
            JsonObject entry = element.getAsJsonObject();
            helper.assertTrue(entry.get("disabled").getAsBoolean(), "every state option is disabled: " + entry);
            helper.assertValueEqual(entry.get("reason").getAsString(), "under_construction",
                "the disabled option names construction");
        }

        completeOrder(helper, fixture, shedOrder, "the shed structure completes");
        Building built = SubareaBuilds.record(fixture.colony, district.id(), id)
            .orElseThrow(() -> new AssertionError("the built shed is recorded"));
        helper.assertValueEqual(built.source(), SubareaBuilds.buildSource(district.id(), id),
            "the record names its subarea");
        helper.assertTrue(Buildings.all(fixture.colony).stream().anyMatch(record -> record.id().equals(shedOrder)),
            "the record takes the order id");
        helper.assertValueEqual(DistrictDemolition.placed(fixture.level, built), shedShape,
            "the record holds the placed blocks");
        helper.assertFalse(containsLineKey(facility.lines(fixture.level, Map.of()), SUBAREA_UNDER),
            "the district card drops the construction mark");
        nearby = W90DeskProbe.nearby(player, fixture.colony);
        helper.assertFalse(nearbyFlags(nearby, district.id()).get(id), "nearby drops the construction mark");
        menu = W90DeskProbe.subareaStates(player, fixture.colony, statesBody);
        helper.assertFalse(menu.get("under_construction").getAsBoolean(), "the menu says construction ended");
        helper.assertFalse(menu.get("stale").getAsBoolean(), "the built shed matches the current configuration");
        helper.assertTrue(menu.get("replaces_structure").getAsBoolean(),
            "the built shed is recorded for replacement");
        helper.assertFalse(stateEntry(menu, GARDEN).get("disabled").getAsBoolean(),
            "the garden option is available after building");

        SubareaBuilds.Planner original = SubareaBuilds.planner(ShedFramePlanner.STRUCTURE).orElseThrow();
        try {
            SubareaBuilds.register(ShedFramePlanner.STRUCTURE, new SubareaBuilds.Planner() {
                @Override
                public SubareaBuilds.Draft plan(ServerLevel level, Parcel subarea, SubareaKindConfig state,
                        String orderName) {
                    return original.plan(level, subarea, state, orderName);
                }

                @Override
                public SubareaBuilds.Draft shape(ServerLevel level, Parcel subarea, SubareaKindConfig state,
                        String orderName) {
                    SubareaBuilds.Draft shaped = original.shape(level, subarea, state, orderName);
                    if (shaped.blocked()) {
                        return shaped;
                    }
                    List<BlueprintBlock> blocks = new ArrayList<>(shaped.blueprint().blocks());
                    blocks.add(new BlueprintBlock(new BlockPos(1, 3, 1), Blocks.OAK_PLANKS.defaultBlockState()));
                    BlueprintVolume volume = BlueprintVolume.around(
                        blocks.stream().map(BlueprintBlock::offset).toList()).orElseThrow();
                    Blueprint changed = new Blueprint(UUID.randomUUID(), shaped.blueprint().name(), blocks,
                        List.of(), List.of(), volume, level.getGameTime(), true);
                    return SubareaBuilds.Draft.ready(changed, shaped.anchor());
                }
            });
            helper.assertTrue(SubareaBuilds.stale(fixture.level, fixture.colony, district.id(),
                parcel(fixture, district, id)), "changed configuration makes the record stale");
            SubareaStates.Outcome same = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
            helper.assertFalse(same.applied(), "the same state alone does not rebuild");
            helper.assertValueEqual(same.reason(), "same_state", "the refusal names the unchanged state");
            menu = W90DeskProbe.subareaStates(player, fixture.colony, statesBody);
            helper.assertTrue(menu.get("stale").getAsBoolean(),
                "the menu tells the record no longer matches the configuration");
            helper.assertTrue(menu.get("replaces_structure").getAsBoolean(), "the menu offers replacement");
            helper.assertFalse(menu.get("under_construction").getAsBoolean(), "nothing is building yet");

            JsonObject rebuildBody = new JsonObject();
            rebuildBody.addProperty("id", district.id().toString());
            rebuildBody.addProperty("subarea", id);
            rebuildBody.addProperty("state", SHED.toString());
            rebuildBody.addProperty("rebuild", true);
            JsonObject rebuilt = W90DeskProbe.subareaState(player, fixture.colony, rebuildBody);
            helper.assertTrue(rebuilt.get("applied").getAsBoolean(), "the rebuild entry applies: " + rebuilt);
            helper.assertTrue(rebuilt.get("filed").getAsBoolean(), "the rebuild files its orders");
            helper.assertValueEqual(rebuilt.get("split").getAsInt(), 1, "the rebuild keeps one subarea");
            helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isEmpty(),
                "the old record is dropped when the rebuild is filed");
            List<BlueprintBuildOrder> afterRebuild = savedOrders(fixture);
            helper.assertValueEqual(afterRebuild.size(), 2, "one demolition and one new build order are filed");
            BlueprintBuildOrder demolition = afterRebuild.stream()
                .filter(order -> order.source().equals(SubareaBuilds.demolitionSource(district.id(), id)))
                .findFirst().orElseThrow();
            BlueprintBuildOrder build = afterRebuild.stream()
                .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
                .findFirst().orElseThrow();
            helper.assertTrue(demolition.after().isEmpty(), "the demolition waits for nothing");
            helper.assertTrue(build.after().contains(demolition.id()), "the new shed waits for the demolition");
            helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
                parcel(fixture, district, id)), "the rebuilding subarea is under construction");
            helper.assertTrue(containsLineKey(facility.lines(fixture.level, Map.of()), SUBAREA_UNDER),
                "the district card marks the rebuild under construction");
            nearby = W90DeskProbe.nearby(player, fixture.colony);
            helper.assertTrue(nearbyFlags(nearby, district.id()).get(id),
                "nearby marks the rebuilding subarea under construction");

            completeOrder(helper, fixture, demolition.id(), "the old shed demolition completes");
            helper.assertTrue(hasOrder(fixture, build.id()), "the new shed waits for its turn after the demolition");
            helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
                parcel(fixture, district, id)), "the subarea stays under construction between the orders");
            BlueprintBuildOrder buildOrder = savedOrder(fixture, build.id());
            Blueprint buildBlueprint = savedBlueprint(fixture, buildOrder.blueprintId());
            Map<BlockPos, BlockState> newShape = absolute(buildOrder.anchor().block(fixture.level), buildBlueprint);
            BlockPos extra = buildOrder.anchor().block(fixture.level).offset(1, 3, 1);
            helper.assertTrue(newShape.get(extra) != null && newShape.get(extra).is(Blocks.OAK_PLANKS),
                "the changed configuration places the new block");
            completeOrder(helper, fixture, build.id(), "the new shed structure completes");
            Building rebuiltRecord = SubareaBuilds.record(fixture.colony, district.id(), id)
                .orElseThrow(() -> new AssertionError("the rebuilt shed is recorded"));
            helper.assertValueEqual(DistrictDemolition.placed(fixture.level, rebuiltRecord), newShape,
                "the rebuilt record holds the new shape");
            helper.assertFalse(SubareaBuilds.stale(fixture.level, fixture.colony, district.id(),
                parcel(fixture, district, id)), "the rebuilt shed matches its configuration");
            helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
                parcel(fixture, district, id)), "the rebuild construction ended");
            menu = W90DeskProbe.subareaStates(player, fixture.colony, statesBody);
            helper.assertFalse(menu.get("stale").getAsBoolean(), "the menu clears the stale notice after rebuild");
            helper.assertFalse(menu.get("under_construction").getAsBoolean(), "the menu says the rebuild finished");
            SubareaStates.Outcome again = SubareaStates.apply(fixture.level, fixture.colony, district, id,
                SHED, true);
            helper.assertFalse(again.applied(), "a fresh record needs no rebuild");
            helper.assertValueEqual(again.reason(), "same_state", "the refusal names the unchanged state");
        } finally {
            SubareaBuilds.register(ShedFramePlanner.STRUCTURE, original);
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2000)
    public static void shedStateChangeDemolishesOnlyRecordedBlocksAndKeepsPlayerBlocks(GameTestHelper helper) {
        var fixture = openFixture(helper, 12, 10);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        String id = brush(fixture, district, new HashSet<>(ground.keySet()));
        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(shed.applied(), "the shed is accepted: " + shed.reason());
        helper.assertTrue(shed.filed(), "the shed files its order");
        BlueprintBuildOrder shedOrder = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .findFirst().orElseThrow();
        Blueprint shedBlueprint = savedBlueprint(fixture, shedOrder.blueprintId());
        BlockPos anchor = shedOrder.anchor().block(fixture.level);
        completeOrder(helper, fixture, shedOrder.id(), "the shed completes");
        Building record = SubareaBuilds.record(fixture.colony, district.id(), id)
            .orElseThrow(() -> new AssertionError("the shed is recorded"));
        helper.assertValueEqual(record.source(), SubareaBuilds.buildSource(district.id(), id),
            "the record names its subarea");
        Map<BlockPos, BlockState> placed = DistrictDemolition.placed(fixture.level, record);
        helper.assertValueEqual(placed, absolute(anchor, shedBlueprint), "the record holds the shed blocks");
        helper.assertFalse(SubareaBuilds.stale(fixture.level, fixture.colony, district.id(),
            parcel(fixture, district, id)), "the fresh shed matches its configuration");

        BlockPos changed = placed.keySet().stream().filter(at -> placed.get(at).is(Blocks.OAK_LOG))
            .sorted().findFirst().orElseThrow();
        fixture.level.setBlockAndUpdate(changed, Blocks.OBSIDIAN.defaultBlockState());
        BlockPos chestPos = anchor.offset(1, 2, 1);
        helper.assertFalse(placed.containsKey(chestPos), "the chest spot is not part of the shed");
        fixture.level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        BlockPos cropPos = anchor.offset(2, 1, 2);
        helper.assertFalse(placed.containsKey(cropPos), "the crop spot is not part of the shed");
        fixture.level.setBlockAndUpdate(cropPos,
            Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));

        SubareaStates.Outcome garden = SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN);
        helper.assertTrue(garden.applied(), "changing to garden is accepted: " + garden.reason());
        helper.assertFalse(garden.filed(), "a garden files no new structure order");
        helper.assertValueEqual(garden.split(), 1, "the state keeps one subarea");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isEmpty(),
            "the old shed record is dropped");
        List<BlueprintBuildOrder> filed = savedOrders(fixture);
        helper.assertValueEqual(filed.size(), 1, "only the demolition order is filed");
        BlueprintBuildOrder demolition = filed.getFirst();
        helper.assertValueEqual(demolition.source(), SubareaBuilds.demolitionSource(district.id(), id),
            "the demolition order names the subarea");
        Blueprint demolitionBlueprint = savedBlueprint(fixture, demolition.blueprintId());
        helper.assertValueEqual(demolitionBlueprint.name(), SubareaBuilds.orderName(district.id(), id),
            "the demolition drawing keeps the subarea's order name");
        Map<BlockPos, BlockState> targets = new HashMap<>();
        for (BlueprintBlock block : demolitionBlueprint.blocks()) {
            helper.assertTrue(block.state().isAir(), "demolition targets are air");
            targets.put(demolition.anchor().block(fixture.level).offset(block.offset()), block.state());
        }
        Set<BlockPos> expected = new HashSet<>(placed.keySet());
        expected.remove(changed);
        helper.assertValueEqual(targets.keySet(), expected,
            "demolition covers only recorded blocks still matching the record");
        helper.assertFalse(targets.containsKey(chestPos) || targets.containsKey(cropPos),
            "player blocks are never demolition targets");
        assertConstructionCard(helper, fixture, demolition.id(), false, "demolition order");
        helper.assertFalse(Commissioning.source().orElseThrow().cancel(fixture.colony, demolition.id()),
            "the demolition order cannot be cancelled");
        SubareaStates.Outcome blocked = SubareaStates.apply(fixture.level, fixture.colony, district, id, STORAGE);
        helper.assertValueEqual(blocked.reason(), "under_construction",
            "the demolition keeps the subarea under construction");

        completeOrder(helper, fixture, demolition.id(), "the demolition completes");
        helper.assertTrue(fixture.level.getBlockState(changed).is(Blocks.OBSIDIAN),
            "a changed recorded block is kept");
        helper.assertTrue(fixture.level.getBlockState(chestPos).is(Blocks.CHEST), "a player's chest is kept");
        helper.assertTrue(fixture.level.getBlockState(cropPos).is(Blocks.WHEAT), "a player's crop is kept");
        for (BlockPos target : expected) {
            helper.assertTrue(fixture.level.getBlockState(target).isAir(),
                "a matching recorded block is taken down");
        }
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, id)), "nothing remains under construction");
        helper.assertTrue(Buildings.all(fixture.colony).stream()
            .noneMatch(building -> building.source().startsWith(SubareaBuilds.BUILD_PREFIX)),
            "no structure record remains");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2400)
    public static void stateChangeDemolishesThenWaitsForAfterBeforeRebuilding(GameTestHelper helper) {
        var fixture = openFixture(helper, 12, 10);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        String id = brush(fixture, district, new HashSet<>(ground.keySet()));
        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(shed.applied() && shed.filed(), "the shed is filed: " + shed.reason());
        UUID shedOrderId = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .findFirst().orElseThrow().id();
        completeOrder(helper, fixture, shedOrderId, "the old shed completes");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isPresent(),
            "the old shed is recorded");

        SubareaStates.Outcome changed = SubareaStates.apply(fixture.level, fixture.colony, district, id, TEST_SHED);
        helper.assertTrue(changed.applied(), "changing to the smaller shed is accepted: " + changed.reason());
        helper.assertTrue(changed.filed(), "the new shed files its order behind the demolition");
        helper.assertValueEqual(changed.split(), 1, "the state keeps one subarea");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isEmpty(),
            "the old record is dropped on state change");
        List<Parcel> after = stored(fixture, district);
        helper.assertValueEqual(after.size(), 1, "one subarea stays stored");
        helper.assertValueEqual(after.getFirst().kind(), Optional.of(TEST_SHED), "the new state is written");
        List<BlueprintBuildOrder> filed = savedOrders(fixture);
        helper.assertValueEqual(filed.size(), 2, "a demolition and a new build are filed");
        BlueprintBuildOrder demolition = filed.stream()
            .filter(order -> order.source().equals(SubareaBuilds.demolitionSource(district.id(), id)))
            .findFirst().orElseThrow();
        BlueprintBuildOrder build = filed.stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .findFirst().orElseThrow();
        helper.assertTrue(demolition.after().isEmpty(), "the demolition waits for nothing");
        helper.assertTrue(build.after().equals(Set.of(demolition.id())), "the new build waits for the demolition");
        assertConstructionCard(helper, fixture, demolition.id(), false, "demolition order");
        assertConstructionCard(helper, fixture, build.id(), false, "new build order");
        helper.assertFalse(Commissioning.source().orElseThrow().cancel(fixture.colony, demolition.id()),
            "the demolition order cannot be cancelled");
        helper.assertFalse(Commissioning.source().orElseThrow().cancel(fixture.colony, build.id()),
            "the new build order cannot be cancelled");
        Parcel parcel = parcel(fixture, district, id);
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "the subarea is under construction");
        helper.assertValueEqual(SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN).reason(),
            "under_construction", "another state is refused while changing");

        tickPresence(fixture, 6);
        helper.assertTrue(hasOrder(fixture, demolition.id()) && hasOrder(fixture, build.id()),
            "both orders stay out while the old shed still stands");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isEmpty(),
            "no structure is recorded before the new shed stands");
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "the subarea stays under construction while the old shed stands");

        completeOrder(helper, fixture, demolition.id(), "the old shed demolition completes");
        helper.assertTrue(hasOrder(fixture, build.id()), "the new shed is still open after the demolition");
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "the subarea stays under construction until the new shed stands");

        BlueprintBuildOrder buildOrder = savedOrder(fixture, build.id());
        Blueprint buildBlueprint = savedBlueprint(fixture, buildOrder.blueprintId());
        completeOrder(helper, fixture, build.id(), "the new shed completes");
        Building record = SubareaBuilds.record(fixture.colony, district.id(), id)
            .orElseThrow(() -> new AssertionError("the new shed is recorded"));
        helper.assertValueEqual(record.source(), SubareaBuilds.buildSource(district.id(), id),
            "the record names its subarea");
        Map<BlockPos, BlockState> expected = absolute(buildOrder.anchor().block(fixture.level), buildBlueprint);
        helper.assertValueEqual(DistrictDemolition.placed(fixture.level, record), expected,
            "the record holds the new shape");
        helper.assertFalse(SubareaBuilds.stale(fixture.level, fixture.colony, district.id(), parcel),
            "the new shed matches its configuration");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "construction ended");
        helper.assertValueEqual(SubareaStates.apply(fixture.level, fixture.colony, district, id, TEST_SHED).reason(),
            "same_state", "the same state is refused");
        helper.assertValueEqual(
            SubareaStates.apply(fixture.level, fixture.colony, district, id, TEST_SHED, true).reason(),
            "same_state", "a fresh record needs no rebuild");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 1200)
    public static void oldStateWithoutBuildSkipsDemolitionAndSameStateDoesNotRebuild(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 12);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 12, 8);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        String id = brush(fixture, district, new HashSet<>(ground.keySet()));
        SubareaStates.Outcome storage = SubareaStates.apply(fixture.level, fixture.colony, district, id, STORAGE);
        helper.assertTrue(storage.applied(), "storage takes the ground: " + storage.reason());
        helper.assertFalse(storage.filed(), "storage files no structure order");
        Parcel afterStorage = parcel(fixture, district, id);
        BlockPos chestPos = afterStorage.subareaCells().iterator().next().block().above();
        fixture.level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        helper.assertTrue(fixture.level.getBlockState(chestPos).is(Blocks.CHEST), "the player's chest stands");

        SubareaStates.Outcome field = SubareaStates.apply(fixture.level, fixture.colony, district, id, FIELD);
        helper.assertTrue(field.applied(), "field takes ninety-six columns: " + field.reason());
        helper.assertFalse(field.filed(), "field files no structure order");
        helper.assertValueEqual(field.split(), 1, "field never splits");
        Parcel afterField = parcel(fixture, district, id);
        helper.assertValueEqual(afterField.kind(), Optional.of(FIELD), "the field state is written");
        helper.assertTrue(orders(fixture).isEmpty(), "no order is filed for a state without structure");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isEmpty(), "no record is written");
        helper.assertTrue(fixture.level.getBlockState(chestPos).is(Blocks.CHEST), "the chest is untouched");
        List<Parcel> before = stored(fixture, district);

        SubareaStates.Outcome same = SubareaStates.apply(fixture.level, fixture.colony, district, id, FIELD);
        helper.assertFalse(same.applied(), "the same state is refused");
        helper.assertValueEqual(same.reason(), "same_state", "the refusal names the unchanged state");
        SubareaStates.Outcome rebuild = SubareaStates.apply(fixture.level, fixture.colony, district, id, FIELD, true);
        helper.assertFalse(rebuild.applied(), "a rebuild without a record or staleness is refused");
        helper.assertValueEqual(rebuild.reason(), "same_state", "the refusal names the unchanged state");
        helper.assertTrue(stored(fixture, district).equals(before), "the refused calls change nothing stored");
        helper.assertTrue(orders(fixture).isEmpty(), "the refused calls file no order");
        helper.assertTrue(fixture.level.getBlockState(chestPos).is(Blocks.CHEST), "the chest stays");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2400)
    public static void splitPiecesStayUnderConstructionUntilDemolitionFinishes(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 12);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 12, 8);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        String id = brush(fixture, district, new HashSet<>(ground.keySet()));
        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(shed.applied() && shed.filed(), "the shed is filed: " + shed.reason());
        UUID shedOrderId = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .findFirst().orElseThrow().id();
        completeOrder(helper, fixture, shedOrderId, "the shed completes");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isPresent(),
            "the shed is recorded");

        SubareaStates.Outcome garden = SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN);
        helper.assertTrue(garden.applied(), "garden splits the ninety-six columns: " + garden.reason());
        helper.assertFalse(garden.filed(), "a garden files no new structure");
        helper.assertValueEqual(garden.split(), 2, "the ground splits into two garden pieces");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isEmpty(),
            "the old shed record is dropped");
        List<Parcel> pieces = stored(fixture, district);
        helper.assertValueEqual(pieces.size(), 2, "both pieces are stored");
        helper.assertTrue(pieces.stream().anyMatch(piece -> piece.id().equals(id)),
            "the first piece keeps the old id");
        helper.assertValueEqual(pieces.stream().mapToInt(Subareas::area).sum(), 96, "the split keeps every column");
        List<SubareaBuilds.OpenOrder> open = SubareaBuilds.openOrders(fixture.colony, fixture.level);
        SubareaBuilds.Activity activity = SubareaBuilds.activity(district.id(), open);
        for (Parcel piece : pieces) {
            helper.assertTrue(activity.underConstruction(fixture.level, piece),
                "every split piece stays under construction: " + piece.id());
            helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, piece),
                "the open check keeps every split piece under construction");
            SubareaStates.Outcome refused = SubareaStates.apply(fixture.level, fixture.colony, district,
                piece.id(), FIELD);
            helper.assertFalse(refused.applied(), "a split piece cannot change state while demolition is out");
            helper.assertValueEqual(refused.reason(), "under_construction", "the refusal names construction");
        }
        List<BlueprintBuildOrder> filed = savedOrders(fixture);
        helper.assertValueEqual(filed.size(), 1, "one demolition order is filed for the split");
        helper.assertValueEqual(filed.getFirst().source(), SubareaBuilds.demolitionSource(district.id(), id),
            "the demolition order names the old subarea");
        completeOrder(helper, fixture, filed.getFirst().id(), "the split demolition completes");
        for (Parcel piece : pieces) {
            helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district, piece),
                "construction ends for every split piece");
        }
        helper.assertTrue(Buildings.all(fixture.colony).stream()
            .noneMatch(building -> building.source().startsWith(SubareaBuilds.BUILD_PREFIX)),
            "no structure record remains after the change");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2000)
    public static void orderBookFullRefusesWholeStateChange(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        String id = brush(fixture, district, new HashSet<>(ground.keySet()));
        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(shed.applied() && shed.filed(), "the shed is filed: " + shed.reason());
        UUID shedOrderId = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .findFirst().orElseThrow().id();
        completeOrder(helper, fixture, shedOrderId, "the shed completes");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isPresent(),
            "the shed is recorded");
        helper.assertValueEqual(BuildOrders.freeOrders(fixture.colony), 64, "the finished order frees the book");

        for (int index = 0; index < 63; index++) {
            Blueprint fill = blockBlueprint(fixture.level, "fill-" + index, Blocks.STONE.defaultBlockState());
            BlockPos anchor = fixture.origin.offset(-1 + (index % 8), 0, -1 + (index / 8));
            helper.assertTrue(BuildOrders.fileOnce(fixture.colony, fixture.level, fill,
                WorldPos.of(fixture.level, anchor)), "the fill order is filed");
        }
        helper.assertValueEqual(BuildOrders.freeOrders(fixture.colony), 1, "one slot is left on the book");
        helper.assertValueEqual(orders(fixture).size(), 63, "sixty-three fill orders stand");
        List<Parcel> before = stored(fixture, district);
        Building recordBefore = SubareaBuilds.record(fixture.colony, district.id(), id).orElseThrow();

        SubareaStates.Outcome twoSlots = SubareaStates.apply(fixture.level, fixture.colony, district, id, TEST_SHED);
        helper.assertFalse(twoSlots.applied(), "a change needing two slots is refused whole");
        helper.assertValueEqual(twoSlots.reason(), "orders_full", "the refusal names the full book");
        helper.assertTrue(stored(fixture, district).equals(before), "the refused change leaves the state");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isPresent(), "the record stays");
        helper.assertTrue(DistrictDemolition.placed(fixture.level,
            SubareaBuilds.record(fixture.colony, district.id(), id).orElseThrow())
            .equals(DistrictDemolition.placed(fixture.level, recordBefore)), "the record is unchanged");
        helper.assertValueEqual(orders(fixture).size(), 63, "the refused change files nothing");
        helper.assertTrue(savedOrders(fixture).stream()
            .noneMatch(order -> SubareaBuilds.isSubareaSource(order.source())),
            "the refused change leaves no subarea order");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, id)), "the refused change leaves nothing under construction");

        Blueprint last = blockBlueprint(fixture.level, "fill-last", Blocks.STONE.defaultBlockState());
        helper.assertTrue(BuildOrders.fileOnce(fixture.colony, fixture.level, last,
            WorldPos.of(fixture.level, fixture.origin.offset(7, 0, 7))), "the last fill order is filed");
        helper.assertValueEqual(BuildOrders.freeOrders(fixture.colony), 0, "the book is full");
        SubareaStates.Outcome oneSlot = SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN);
        helper.assertFalse(oneSlot.applied(), "a change needing one slot is refused on a full book");
        helper.assertValueEqual(oneSlot.reason(), "orders_full", "the refusal names the full book");
        helper.assertTrue(stored(fixture, district).equals(before), "the refused change leaves the state");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), id).isPresent(), "the record stays");
        helper.assertValueEqual(orders(fixture).size(), 64, "the refused change files nothing");
        helper.assertTrue(savedOrders(fixture).stream()
            .noneMatch(order -> SubareaBuilds.isSubareaSource(order.source())),
            "the refused change leaves no subarea order");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, id)), "the refused change leaves nothing under construction");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2400)
    public static void districtDeletionCancelsSubareaOrdersAndDropsRecords(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 14);
        CompoundTag knobs = new CompoundTag();
        knobs.putString("crop", "minecraft:wheat");
        District district = fixture.paint("farm", fixture.rect(1, 1, 14, 12), knobs);
        Set<Cell> zoneColumns = ColonyFront.of(fixture.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Set<Cell> used = new HashSet<>();
        Set<Cell> aCells = findBlock(fixture, zoneColumns, used, 5, 5, "first shed");
        used.addAll(aCells);
        Set<Cell> bCells = findBlock(fixture, zoneColumns, used, 5, 5, "second shed");
        String idA = brush(fixture, district, aCells);
        String idB = brush(fixture, district, bCells);
        SubareaStates.Outcome stateA = SubareaStates.apply(fixture.level, fixture.colony, district, idA, SHED);
        helper.assertTrue(stateA.applied() && stateA.filed(), "the first shed is filed: " + stateA.reason());
        SubareaStates.Outcome stateB = SubareaStates.apply(fixture.level, fixture.colony, district, idB, SHED);
        helper.assertTrue(stateB.applied() && stateB.filed(), "the second shed is filed: " + stateB.reason());
        List<BlueprintBuildOrder> filed = savedOrders(fixture);
        UUID orderA = filed.stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), idA)))
            .findFirst().orElseThrow().id();
        UUID orderB = filed.stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), idB)))
            .findFirst().orElseThrow().id();
        completeOrder(helper, fixture, orderA, "the first shed completes");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), idA).isPresent(),
            "the completed shed is recorded");
        helper.assertFalse(SubareaBuilds.record(fixture.colony, district.id(), idB).isPresent(),
            "the unfinished shed has no record");
        helper.assertTrue(hasOrder(fixture, orderB), "the second shed is still building");

        Districts.delete(fixture.colony, district.id());
        helper.assertTrue(Districts.all(fixture.colony).stream()
            .noneMatch(record -> record.id().equals(district.id())), "the district is deleted");
        helper.assertTrue(SubareaBuilds.records(fixture.colony, district.id()).isEmpty(),
            "the district's subarea records are removed");
        helper.assertTrue(Buildings.all(fixture.colony).stream()
            .noneMatch(building -> building.source().startsWith(SubareaBuilds.BUILD_PREFIX)),
            "no subarea building record remains");
        helper.assertTrue(orders(fixture).stream().filter(order -> order.id().equals(orderB)).findFirst()
            .orElseThrow().cancelling(), "the open subarea order is cancelled by the district teardown");
        helper.assertFalse(Commissioning.source().orElseThrow().cancel(fixture.colony, orderB),
            "the already cancelled subarea order cannot be cancelled by the player");
        drive(helper, fixture, () -> !hasOrder(fixture, orderB), "the cancelled subarea order cleans up");
        helper.assertTrue(Buildings.all(fixture.colony).stream()
            .noneMatch(building -> building.source().startsWith(SubareaBuilds.BUILD_PREFIX)),
            "no record appears after the cancelled order retires");
        helper.assertTrue(SubareaBuilds.records(fixture.colony, district.id()).isEmpty(),
            "no subarea record remains after cleanup");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2400)
    public static void legacyRecordlessStructureIsNotMigratedAndBlocksNewBuild(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 12);
        Map<Cell, Integer> ground = new HashMap<>();
        ground.putAll(flat(fixture, 0, 0, 4, 2));
        ground.putAll(flat(fixture, 0, 4, 8, 6));
        helper.assertValueEqual(ground.size(), 56, "the test ground holds two blocks");
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        Set<Cell> aCells = rect(fixture, 0, 0, 4, 2);
        Set<Cell> bCells = rect(fixture, 0, 4, 8, 6);
        String idA = brush(fixture, district, aCells);
        String idB = brush(fixture, district, bCells);
        helper.assertValueEqual(stored(fixture, district).size(), 2, "both subareas are explicit");

        // A: an older unrecorded structure lets the state change without demolition and stays as it is.
        SubareaStates.Outcome shedA = SubareaStates.apply(fixture.level, fixture.colony, district, idA, SHED);
        helper.assertTrue(shedA.applied() && shedA.filed(), "the first shed is filed: " + shedA.reason());
        BlueprintBuildOrder orderA = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), idA)))
            .findFirst().orElseThrow();
        Blueprint oldA = savedBlueprint(fixture, orderA.blueprintId());
        BlockPos anchorA = orderA.anchor().block(fixture.level);
        place(fixture.level, oldA, anchorA);
        Map<BlockPos, BlockState> oldAShape = absolute(anchorA, oldA);
        BuildOrders.discardOrder(fixture.colony, orderA.id());
        helper.assertFalse(hasOrder(fixture, orderA.id()), "the filed order is taken back");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), idA).isEmpty(),
            "no structure was recorded");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, idA)), "no order keeps the first subarea under construction");
        for (Map.Entry<BlockPos, BlockState> entry : oldAShape.entrySet()) {
            helper.assertTrue(fixture.level.getBlockState(entry.getKey()).equals(entry.getValue()),
                "the unrecorded old structure stands");
        }
        SubareaStates.Outcome garden = SubareaStates.apply(fixture.level, fixture.colony, district, idA, GARDEN);
        helper.assertTrue(garden.applied(), "changing the state skips demolition: " + garden.reason());
        helper.assertFalse(garden.filed(), "a garden files no order");
        helper.assertValueEqual(garden.split(), 1, "the first subarea keeps one piece");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), idA).isEmpty(),
            "the unrecorded structure is not migrated");
        helper.assertTrue(savedOrders(fixture).stream()
            .noneMatch(order -> order.source().startsWith(SubareaBuilds.DEMOLITION_PREFIX)),
            "no demolition order is filed for an unrecorded structure");
        for (Map.Entry<BlockPos, BlockState> entry : oldAShape.entrySet()) {
            helper.assertTrue(fixture.level.getBlockState(entry.getKey()).equals(entry.getValue()),
                "the unrecorded old structure is left untouched");
        }

        // B: the older unrecorded structure blocks the new build; the order stays under construction.
        SubareaStates.Outcome shedB = SubareaStates.apply(fixture.level, fixture.colony, district, idB, SHED);
        helper.assertTrue(shedB.applied() && shedB.filed(), "the second shed is filed: " + shedB.reason());
        BlueprintBuildOrder orderB = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), idB)))
            .findFirst().orElseThrow();
        Blueprint oldB = savedBlueprint(fixture, orderB.blueprintId());
        BlockPos anchorB = orderB.anchor().block(fixture.level);
        place(fixture.level, oldB, anchorB);
        BlockPos blocker = anchorB.offset(5, 5, 0);
        helper.assertTrue(fixture.level.getBlockState(blocker).is(Blocks.OAK_LOG),
            "the old shed post stands where the smaller shed wants its roof");
        BuildOrders.discardOrder(fixture.colony, orderB.id());
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), idB).isEmpty(),
            "the second legacy structure is not recorded");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, idB)), "no order keeps the second subarea under construction");

        SubareaStates.Outcome changed = SubareaStates.apply(fixture.level, fixture.colony, district, idB, TEST_SHED);
        helper.assertTrue(changed.applied(), "the new state is accepted over the old structure: " + changed.reason());
        helper.assertTrue(changed.filed(), "the new structure files its build order");
        helper.assertValueEqual(changed.split(), 1, "the second subarea keeps one piece");
        List<BlueprintBuildOrder> filedB = savedOrders(fixture);
        helper.assertValueEqual(filedB.size(), 1, "no demolition order is filed for the unrecorded structure");
        BlueprintBuildOrder build = filedB.getFirst();
        helper.assertValueEqual(build.source(), SubareaBuilds.buildSource(district.id(), idB),
            "only the new build order is filed");
        helper.assertTrue(build.after().isEmpty(), "nothing precedes the new build");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), idB).isEmpty(),
            "a legacy structure is not migrated");
        helper.assertValueEqual(parcel(fixture, district, idB).kind(), Optional.of(TEST_SHED),
            "the new state is written");
        helper.assertTrue(fixture.level.getBlockState(blocker).is(Blocks.OAK_LOG),
            "the blocking old block still stands");
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, idB)), "the replacement subarea is under construction");
        helper.assertValueEqual(SubareaStates.apply(fixture.level, fixture.colony, district, idB, GARDEN).reason(),
            "under_construction", "another state is refused while replacing");
        helper.assertFalse(Commissioning.source().orElseThrow().cancel(fixture.colony, build.id()),
            "the replacement build order cannot be cancelled");
        assertConstructionCard(helper, fixture, build.id(), false, "replacement build order");
        tickPresence(fixture, 8);
        helper.assertTrue(hasOrder(fixture, build.id()),
            "the new shed stays open while the old blocks stand in the way");
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, idB)), "the blocked new shed stays under construction");
        helper.assertTrue(SubareaBuilds.record(fixture.colony, district.id(), idB).isEmpty(),
            "no record is written while the new shed is blocked");
        helper.assertTrue(fixture.level.getBlockState(blocker).is(Blocks.OAK_LOG),
            "the blocking old block is left for the player to clear");

        for (BlueprintBlock block : oldB.blocks()) {
            fixture.level.setBlock(anchorB.offset(block.offset()), Blocks.AIR.defaultBlockState(),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        BlueprintBuildOrder buildOrder = savedOrder(fixture, build.id());
        Blueprint buildBlueprint = savedBlueprint(fixture, buildOrder.blueprintId());
        BlockPos buildAnchor = buildOrder.anchor().block(fixture.level);
        Map<BlockPos, BlockState> newShape = absolute(buildAnchor, buildBlueprint);
        place(fixture.level, buildBlueprint, buildAnchor);
        drive(helper, fixture, () -> !hasOrder(fixture, build.id()), "the replacement shed completes");
        Building record = SubareaBuilds.record(fixture.colony, district.id(), idB)
            .orElseThrow(() -> new AssertionError("the replacement shed is recorded"));
        helper.assertValueEqual(record.source(), SubareaBuilds.buildSource(district.id(), idB),
            "the record names its subarea");
        helper.assertValueEqual(DistrictDemolition.placed(fixture.level, record), newShape,
            "the new record holds the new shape");
        helper.assertTrue(fixture.level.getBlockState(anchorB.offset(0, 6, 0)).isAir(),
            "an old roof block outside the new shape is not recreated");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district,
            parcel(fixture, district, idB)), "construction ended");
        helper.assertFalse(SubareaBuilds.stale(fixture.level, fixture.colony, district.id(),
            parcel(fixture, district, idB)), "the new shed matches its configuration");
        helper.assertValueEqual(SubareaStates.apply(fixture.level, fixture.colony, district, idB, TEST_SHED).reason(),
            "same_state", "the same state is refused");
        helper.assertValueEqual(
            SubareaStates.apply(fixture.level, fixture.colony, district, idB, TEST_SHED, true).reason(),
            "same_state", "a fresh record needs no rebuild");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 600)
    public static void clearOrderCardShowsUnderConstruction(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        String id = brush(fixture, district, new HashSet<>(ground.keySet()));
        Parcel parcel = parcel(fixture, district, id);
        BlockPos anchor = parcel.subareaCells().iterator().next().block();
        Blueprint clear = blockBlueprint(fixture.level, "clear-order-card", Blocks.AIR.defaultBlockState());
        Set<UUID> before = orderIds(fixture);
        helper.assertTrue(BuildOrders.fileOnce(fixture.colony, fixture.level, clear,
            WorldPos.of(fixture.level, anchor)), "the clear order is filed");
        UUID clearId = onlyNew(before, orderIds(fixture), "clear order");
        assertConstructionCard(helper, fixture, clearId, true, "clear order");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 2400)
    public static void nearbyEntryMarksSubareaUnderConstruction(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 14);
        CompoundTag knobs = new CompoundTag();
        knobs.putString("crop", "minecraft:wheat");
        District district = fixture.paint("farm", fixture.rect(1, 1, 14, 12), knobs);
        Set<Cell> zoneColumns = ColonyFront.of(fixture.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Set<Cell> shedCells = findBlock(fixture, zoneColumns, new HashSet<>(), 5, 5, "shed");
        String id = brush(fixture, district, shedCells);
        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(shed.applied(), "the shed takes its state: " + shed.reason());
        helper.assertTrue(shed.filed(), "the shed files its construction order");
        UUID orderId = savedOrders(fixture).stream()
            .filter(order -> order.source().equals(SubareaBuilds.buildSource(district.id(), id)))
            .map(BlueprintBuildOrder::id).findFirst().orElseThrow();
        ServerPlayer player = FakePlayerFactory.get(fixture.level,
            new GameProfile(UUID.randomUUID(), "w90_nearby_mark"));
        player.moveTo(fixture.origin.getX() + 0.5, fixture.origin.getY(), fixture.origin.getZ() + 0.5, 0f, 0f);
        Map<String, Boolean> building = nearbyFlags(W90DeskProbe.nearby(player, fixture.colony), district.id());
        helper.assertTrue(building.containsKey(id) && building.get(id),
            "the nearby entry marks the building subarea under construction: " + building);
        for (Map.Entry<String, Boolean> entry : building.entrySet()) {
            if (!entry.getKey().equals(id)) {
                helper.assertFalse(entry.getValue(), "another subarea stays out of construction: " + entry.getKey());
            }
        }
        completeOrder(helper, fixture, orderId, "the shed construction finishes");
        Map<String, Boolean> finished = nearbyFlags(W90DeskProbe.nearby(player, fixture.colony), district.id());
        helper.assertFalse(finished.get(id), "the nearby entry drops the mark once construction finishes");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", batch = "subarea_construction", timeoutTicks = 1200)
    public static void deskReportsSubareaTraitChainsAndLockedSummary(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 14);
        CompoundTag knobs = new CompoundTag();
        knobs.putString("crop", "minecraft:wheat");
        District district = fixture.paint("farm", fixture.rect(1, 1, 14, 12), knobs);
        Set<Cell> zoneColumns = ColonyFront.of(fixture.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Set<Cell> plotCells = findBlock(fixture, zoneColumns, new HashSet<>(), 6, 6, "plot");
        String id = brush(fixture, district, plotCells);
        ServerPlayer player = FakePlayerFactory.get(fixture.level,
            new GameProfile(UUID.randomUUID(), "w90_traits"));
        player.moveTo(fixture.origin.getX() + 0.5, fixture.origin.getY(), fixture.origin.getZ() + 0.5, 0f, 0f);
        JsonObject body = new JsonObject();
        body.addProperty("id", district.id().toString());
        body.addProperty("subarea", id);

        JsonObject absent = W90DeskProbe.subareaTraits(player, fixture.colony, body);
        helper.assertFalse(absent.get("applied").getAsBoolean(), "without a farm reading no traits are reported");
        helper.assertValueEqual(absent.get("reason").getAsString(), "traits_unavailable",
            "the refusal names the missing module reading");
        JsonObject bareMenu = W90DeskProbe.subareaStates(player, fixture.colony, body);
        helper.assertFalse(bareMenu.has("traits"), "a menu without a module reading carries no traits: " + bareMenu);

        BuildingProfile profile = BuildingProfiles.required(id("farm"));
        Set<String> mechanisms = new HashSet<>();
        for (BuildingProfile.Node node : profile.nodes()) {
            mechanisms.addAll(node.requiresMechanism());
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            mechanisms.addAll(craft.requiresMechanism());
        }
        BuildingEvaluation area = BuildingEvaluator.evaluate(profile,
            BuildingInput.builder(0).self(BuildingMetrics.builder().metric("flag", 0, 1).build())
                .mechanisms(mechanisms).build());
        BuildingMetrics open = BuildingMetrics.builder()
            .metric("canopy_ratio", 0.1D, 9)
            .metric("crop_cells", 9, 9)
            .metric("subarea_cells", 9, 1)
            .metric("edged_sides", 4, 1)
            .build();
        BuildingEvaluation subarea = BuildingEvaluator.evaluateSubarea(profile,
            BuildingInput.builder(0).self(open).mechanisms(mechanisms).build());
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FacilityEffects.source(new PublishedTraits(district.id(), id("farm"), area, Map.of(id, subarea)));
            JsonObject reply = W90DeskProbe.subareaTraits(player, fixture.colony, body);
            helper.assertTrue(reply.get("applied").getAsBoolean(), "the subarea traits answer applies: " + reply);
            helper.assertValueEqual(reply.get("subarea").getAsString(), id, "the answer names the subarea");
            helper.assertValueEqual(reply.get("style").getAsString(), "garden", "the current form is reported");
            JsonArray traits = reply.getAsJsonArray("traits");
            helper.assertValueEqual(traits.size(), 1, "one unlocked garden chain is listed: " + reply);
            JsonObject row = traits.get(0).getAsJsonObject();
            helper.assertValueEqual(row.get("chain").getAsString(), "garden_small", "the row names its chain");
            helper.assertValueEqual(row.get("node").getAsString(), "small_garden", "the row names its tier node");
            helper.assertValueEqual(row.get("tier").getAsInt(), 1, "the row reports its tier");
            helper.assertValueEqual(row.get("total").getAsInt(), 3, "the row reports the chain length");
            helper.assertValueEqual(reply.get("locked").getAsInt(), 1, "the second garden chain stays locked");
            helper.assertValueEqual(reply.get("next").getAsString(), "flower_edge",
                "the locked summary names the next tier");

            JsonObject menu = W90DeskProbe.subareaStates(player, fixture.colony, body);
            helper.assertTrue(menu.get("applied").getAsBoolean(), "the subarea menu opens");
            helper.assertValueEqual(menu.getAsJsonArray("traits").size(), 1,
                "the menu carries the same trait rows: " + menu);
            helper.assertValueEqual(menu.get("locked").getAsInt(), 1, "the menu carries the locked count");
            helper.assertValueEqual(menu.get("next").getAsString(), "flower_edge",
                "the menu carries the next locked tier");

            JsonObject nearby = W90DeskProbe.nearby(player, fixture.colony);
            JsonObject entry = subareaEntry(nearby, district.id(), id);
            helper.assertValueEqual(entry.getAsJsonArray("traits").size(), 1,
                "the nearby subarea entry carries the trait rows: " + entry);
            helper.assertValueEqual(entry.get("locked").getAsInt(), 1, "the nearby entry carries the locked count");
            helper.assertValueEqual(entry.get("next").getAsString(), "flower_edge",
                "the nearby entry carries the next locked tier");
        } finally {
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, path);
    }

    private static DistrictGrowthGameTests.Fixture openFixture(GameTestHelper helper, int width, int depth) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, width, depth);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        return fixture;
    }

    private static District synthetic(DistrictGrowthGameTests.Fixture fixture, UUID id, ResourceLocation kind,
            Map<Cell, Integer> ground) {
        Set<SurfaceCell> cells = new HashSet<>();
        ground.forEach((cell, y) -> cells.add(new SurfaceCell(new BlockPos(cell.x(), y, cell.z()), Direction.UP)));
        return new District(id, kind, fixture.level.dimension().location(), new CompoundTag(), 0L, cells,
            null, 0, null, Map.of(), Map.of(), false, false);
    }

    private static Cell column(DistrictGrowthGameTests.Fixture fixture, int x, int z) {
        return new Cell(fixture.origin.getX() + x, fixture.origin.getZ() + z);
    }

    private static Set<Cell> rect(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width, int depth) {
        Set<Cell> cells = new HashSet<>();
        for (int a = x; a < x + width; a++) {
            for (int b = z; b < z + depth; b++) {
                cells.add(column(fixture, a, b));
            }
        }
        return cells;
    }

    private static Map<Cell, Integer> flat(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width,
            int depth) {
        Map<Cell, Integer> ground = new HashMap<>();
        rect(fixture, x, z, width, depth).forEach(cell -> ground.put(cell, fixture.origin.getY() - 1));
        return ground;
    }

    private static List<Parcel> stored(DistrictGrowthGameTests.Fixture fixture, District district) {
        return ColonyFront.of(fixture.colony).subareas(fixture.level, SubareaOwner.district(district.id()));
    }

    private static Set<Cell> columns(Parcel parcel) {
        Set<Cell> columns = new HashSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        return columns;
    }

    private static String brush(DistrictGrowthGameTests.Fixture fixture, District district, Set<Cell> cells) {
        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, cells, false, null);
        if (!outcome.applied()) {
            throw new AssertionError("brush refused: " + outcome.reason());
        }
        var listing = Subareas.of(fixture.level, fixture.colony, district);
        return listing.subareas().stream().filter(parcel -> columns(parcel).equals(cells)).findFirst()
            .orElseThrow(() -> new AssertionError("no subarea covers the brushed columns")).id();
    }

    private static Parcel parcel(DistrictGrowthGameTests.Fixture fixture, District district, String id) {
        return Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
    }

    private static List<Commissioning.Order> orders(DistrictGrowthGameTests.Fixture fixture) {
        return Commissioning.source().orElseThrow().orders(fixture.colony);
    }

    private static Set<UUID> orderIds(DistrictGrowthGameTests.Fixture fixture) {
        return orders(fixture).stream().map(Commissioning.Order::id).collect(Collectors.toSet());
    }

    private static UUID onlyNew(Set<UUID> before, Set<UUID> after, String what) {
        Set<UUID> added = new HashSet<>(after);
        added.removeAll(before);
        if (added.size() != 1) {
            throw new AssertionError(what + " added " + added.size() + " orders: " + added);
        }
        return added.iterator().next();
    }

    private static boolean hasOrder(DistrictGrowthGameTests.Fixture fixture, UUID id) {
        return orders(fixture).stream().anyMatch(order -> order.id().equals(id));
    }

    private static List<BlueprintBuildOrder> savedOrders(DistrictGrowthGameTests.Fixture fixture) {
        Reader book = Reader.of(fixture.colony.kept(BuildContent.ID).getCompound("book"));
        return book.children("buildOrders").stream()
            .map(entry -> BlueprintBuildOrder.load(entry, fixture.level.registryAccess()).orElseThrow())
            .toList();
    }

    private static BlueprintBuildOrder savedOrder(DistrictGrowthGameTests.Fixture fixture, UUID id) {
        return savedOrders(fixture).stream().filter(order -> order.id().equals(id)).findFirst()
            .orElseThrow(() -> new AssertionError("no filed order " + id));
    }

    private static Blueprint savedBlueprint(DistrictGrowthGameTests.Fixture fixture, UUID blueprintId) {
        Reader book = Reader.of(fixture.colony.kept(BuildContent.ID).getCompound("book"));
        return book.children("blueprints").stream()
            .map(entry -> Blueprint.load(entry, fixture.level.registryAccess()).orElseThrow())
            .filter(drawing -> drawing.id().equals(blueprintId)).findFirst()
            .orElseThrow(() -> new AssertionError("no filed blueprint " + blueprintId));
    }

    private static Blueprint blockBlueprint(ServerLevel level, String name, BlockState state) {
        List<BlueprintBlock> blocks = List.of(new BlueprintBlock(BlockPos.ZERO, state));
        BlueprintVolume volume = BlueprintVolume.around(List.of(BlockPos.ZERO)).orElseThrow();
        return new Blueprint(UUID.randomUUID(), name, blocks, List.of(), List.of(), volume,
            level.getGameTime(), true);
    }

    private static Map<BlockPos, BlockState> absolute(BlockPos anchor, Blueprint blueprint) {
        Map<BlockPos, BlockState> result = new HashMap<>();
        for (BlueprintBlock block : blueprint.blocks()) {
            if (!block.state().isAir()) {
                result.put(anchor.offset(block.offset()), block.state());
            }
        }
        return result;
    }

    private static void place(ServerLevel level, Blueprint blueprint, BlockPos anchor) {
        for (BlueprintBlock block : blueprint.blocks()) {
            level.setBlock(anchor.offset(block.offset()), block.state(),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private static BuildPresence presence(DistrictGrowthGameTests.Fixture fixture) {
        return fixture.colony.service(BuildContent.ID, BuildPresence.class).orElseThrow();
    }

    private static void tickPresence(DistrictGrowthGameTests.Fixture fixture, int times) {
        BuildPresence presence = presence(fixture);
        for (int step = 0; step < times; step++) {
            BlockWatch.flush(fixture.level.getServer());
            presence.tick(fixture.level.getServer());
        }
    }

    private static void drive(GameTestHelper helper, DistrictGrowthGameTests.Fixture fixture, BooleanSupplier done,
            String what) {
        BuildPresence presence = presence(fixture);
        for (int step = 0; step < 400; step++) {
            BlockWatch.flush(fixture.level.getServer());
            presence.tick(fixture.level.getServer());
            if (done.getAsBoolean()) {
                return;
            }
        }
        helper.fail("timed out waiting for " + what + "; standing orders: "
            + orders(fixture).stream().map(Commissioning.Order::name).toList());
    }

    private static void completeOrder(GameTestHelper helper, DistrictGrowthGameTests.Fixture fixture, UUID orderId,
            String what) {
        BlueprintBuildOrder order = savedOrder(fixture, orderId);
        Blueprint blueprint = savedBlueprint(fixture, order.blueprintId());
        place(fixture.level, blueprint, order.anchor().block(fixture.level));
        drive(helper, fixture, () -> !hasOrder(fixture, orderId), what);
    }

    private static void assertConstructionCard(GameTestHelper helper, DistrictGrowthGameTests.Fixture fixture,
            UUID orderId, boolean cancellable, String what) {
        Operating operating = Operations.find(fixture.colony, orderId)
            .orElseThrow(() -> new AssertionError("no order facility for " + what));
        List<Line> lines = operating.facility().lines(fixture.level, Map.of());
        helper.assertValueEqual(firstLineKey(lines), BUILD_UNDER, what + " shows under construction first");
        Set<String> routines = buttonRoutines(operating.card());
        if (cancellable) {
            helper.assertTrue(routines.contains("cancel"), what + " keeps its cancel button");
        } else {
            helper.assertFalse(routines.contains("cancel"), what + " keeps no cancel button");
        }
    }

    private static Set<String> buttonRoutines(Card card) {
        return card.elements().stream().filter(Card.Element.Button.class::isInstance)
            .map(element -> ((Card.Element.Button) element).routine()).collect(Collectors.toSet());
    }

    private static String firstLineKey(List<Line> lines) {
        if (lines.isEmpty()) {
            return "";
        }
        Line first = lines.getFirst();
        if (first instanceof Line.Text text
                && text.component().getContents() instanceof TranslatableContents translated) {
            return translated.getKey();
        }
        return "";
    }

    private static boolean containsLineKey(List<Line> lines, String wanted) {
        for (Line line : lines) {
            switch (line) {
                case Line.Text text -> {
                    if (hasKey(text.component(), wanted)) {
                        return true;
                    }
                }
                case Line.Said said -> {
                    if (hasKey(said.notice().component(), wanted)) {
                        return true;
                    }
                }
                case Line.Blocked blocked -> {
                    if (hasKey(blocked.component(), wanted)) {
                        return true;
                    }
                }
                case Line.Chips chips -> {
                    for (Line.Chip chip : chips.chips()) {
                        if (hasKey(chip.title(), wanted) || hasKey(chip.detail(), wanted)) {
                            return true;
                        }
                    }
                }
                default -> {
                }
            }
        }
        return false;
    }

    private static boolean hasKey(Component component, String wanted) {
        if (component.getContents() instanceof TranslatableContents translated) {
            if (translated.getKey().equals(wanted)) {
                return true;
            }
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child && hasKey(child, wanted)) {
                    return true;
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            if (hasKey(sibling, wanted)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Boolean> nearbyFlags(JsonObject reply, UUID districtId) {
        for (JsonElement element : reply.getAsJsonArray("districts")) {
            JsonObject view = element.getAsJsonObject();
            if (!view.get("id").getAsString().equals(districtId.toString())) {
                continue;
            }
            Map<String, Boolean> flags = new LinkedHashMap<>();
            for (JsonElement entry : view.getAsJsonArray("subareas")) {
                JsonObject subarea = entry.getAsJsonObject();
                flags.put(subarea.get("id").getAsString(), subarea.get("under_construction").getAsBoolean());
            }
            return flags;
        }
        throw new AssertionError("the nearby reply does not carry district " + districtId);
    }

    private static JsonObject subareaEntry(JsonObject reply, UUID districtId, String subareaId) {
        for (JsonElement element : reply.getAsJsonArray("districts")) {
            JsonObject view = element.getAsJsonObject();
            if (!view.get("id").getAsString().equals(districtId.toString())) {
                continue;
            }
            for (JsonElement entry : view.getAsJsonArray("subareas")) {
                JsonObject subarea = entry.getAsJsonObject();
                if (subarea.get("id").getAsString().equals(subareaId)) {
                    return subarea;
                }
            }
        }
        throw new AssertionError("the nearby reply does not carry subarea " + subareaId + " of " + districtId);
    }

    private static JsonObject stateEntry(JsonObject menu, ResourceLocation state) {
        for (JsonElement element : menu.getAsJsonArray("states")) {
            JsonObject entry = element.getAsJsonObject();
            if (entry.get("id").getAsString().equals(state.toString())) {
                return entry;
            }
        }
        throw new AssertionError("the menu does not offer state " + state);
    }

    private static Set<Cell> findBlock(DistrictGrowthGameTests.Fixture fixture, Set<Cell> allowed, Set<Cell> used,
            int width, int depth, String what) {
        for (int z = 2; z + depth <= 12; z++) {
            for (int x = 2; x + width <= 14; x++) {
                Set<Cell> candidate = rect(fixture, x, z, width, depth);
                if (allowed.containsAll(candidate) && candidate.stream().noneMatch(used::contains)) {
                    return candidate;
                }
            }
        }
        throw new AssertionError("no free " + width + "x" + depth + " block for the " + what + " subarea");
    }
}
