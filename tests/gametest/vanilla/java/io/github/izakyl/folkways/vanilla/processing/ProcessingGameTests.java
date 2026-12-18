package io.github.izakyl.folkways.vanilla.processing;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.processing.api.ProcessingEngine;
import io.github.izakyl.folkways.core.processing.api.ProcessingPort;
import io.github.izakyl.folkways.core.processing.api.ProcessingProfiles;
import io.github.izakyl.folkways.core.processing.api.ProcessingRecipe;
import io.github.izakyl.folkways.core.processing.api.ProcessingRun;
import io.github.izakyl.folkways.core.processing.api.ProcessingStates;
import io.github.izakyl.folkways.core.processing.api.ProcessingWork;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityPropagation;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class ProcessingGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ProcessingGameTests.class);
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static void clearArea(ServerLevel level, BlockPos origin, int radiusX, int radiusZ, int height) {
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-radiusX, 0, -radiusZ),
                origin.offset(radiusX, 0, radiusZ))) {
            level.setBlockAndUpdate(floor.below(), Blocks.STONE.defaultBlockState());
            for (int dy = 0; dy <= height; dy++) {
                level.setBlockAndUpdate(floor.above(dy), Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static Set<BlockPos> cells(BlockPos origin) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(1, 0, 1))) {
            cells.add(pos.immutable());
        }
        return cells;
    }

    private static void chest(ServerLevel level, BlockPos pos, ItemStack... stacks) {
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        Container container = Containers.at(level, pos).orElseThrow(() -> new AssertionError("chest exists"));
        for (ItemStack stack : stacks) {
            ItemStack left = Containers.insert(container, stack.copy());
            if (!left.isEmpty()) {
                throw new AssertionError("chest did not take " + stack);
            }
        }
    }

    private static int count(ServerLevel level, BlockPos pos, Item item) {
        Container container = Containers.at(level, pos).orElseThrow();
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static int totalUnits(ServerLevel level, BlockPos pos) {
        Container container = Containers.at(level, pos).orElseThrow();
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            total += container.getItem(slot).getCount();
        }
        return total;
    }

    private static List<ItemStack> stacks(ServerLevel level, BlockPos pos) {
        Container container = Containers.at(level, pos).orElseThrow();
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) {
                stacks.add(stack.copy());
            }
        }
        return stacks;
    }

    private static ProcessingEngine.Outcome step(ServerLevel level, UUID facility, OutputSource source,
            Set<BlockPos> cells, ProcessingWork work, ProcessingEngine.Outcome previous, long now) {
        if (previous == null) {
            return ProcessingEngine.advance(level, facility, source.facilityType(), source, 0, cells, work,
                Optional.empty(), 0, Map.of(), Set.of(), now);
        }
        return ProcessingEngine.advance(level, facility, source.facilityType(), source, 0, cells, work,
            previous.active(), previous.completed(), previous.lastOutput(), previous.sinks(), now);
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

    private static CompoundTag tagOf(ServerLevel level, ItemStack stack) {
        Tag saved = stack.save(level.registryAccess());
        if (!(saved instanceof CompoundTag compound)) {
            throw new AssertionError("item stack did not save to a compound tag");
        }
        return compound;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void profilesLoadConfiguredMineAndFishingWorks(GameTestHelper helper) {
        ProcessingWork mine = ProcessingProfiles.of(id("folkways_vanilla", "mine_smelting")).orElseThrow();
        helper.assertValueEqual(mine.facility(), MineContent.ID, "mine smelting serves the mine facility");
        helper.assertValueEqual(mine.work(), id("folkways_vanilla", "smelting"),
            "mine smelting records the smelting activity");
        helper.assertValueEqual(mine.name(), "folkways.processing.work.mine_smelting",
            "mine smelting uses its translation key");
        helper.assertTrue(mine.stationTag().equals(TagKey.create(Registries.BLOCK,
                id("folkways_vanilla", "building/mine/smelt_station"))), "mine smelting uses the smelt station tag");
        helper.assertTrue(mine.fuelBlockTag().orElseThrow().equals(TagKey.create(Registries.BLOCK,
                id("folkways_vanilla", "building/mine/fuel"))), "mine smelting needs a fuel block tag");
        helper.assertValueEqual(mine.stationsMin(), 1, "mine smelting needs one station");
        helper.assertValueEqual(mine.fuelBlocksMin(), 1, "mine smelting needs one fuel block");
        helper.assertValueEqual(mine.storesMin(), 2, "mine smelting needs input and output storage");
        helper.assertValueEqual(mine.recipes().size(), 3, "mine smelting declares three conversion recipes");
        ProcessingRecipe iron = mine.recipes().stream().filter(recipe -> recipe.id().getPath().equals("smelt_iron"))
            .findFirst().orElseThrow();
        helper.assertTrue(iron.inputs().size() == 1
                && iron.inputs().get(0).item().equals(ItemSpec.of(Items.RAW_IRON))
                && iron.inputs().get(0).count() == 1, "smelt_iron takes one raw iron");
        helper.assertTrue(iron.fuel().orElseThrow().item().equals(ItemSpec.of(TagKey.create(Registries.ITEM,
                id("folkways_vanilla", "building/mine/fuel_items")))), "smelt_iron uses the fuel item tag");
        helper.assertValueEqual(iron.outputItem().orElseThrow(), Items.IRON_INGOT, "smelt_iron yields iron ingots");
        helper.assertValueEqual(iron.timeTicks(), 100, "smelt_iron takes one hundred ticks");
        helper.assertValueEqual(iron.outputCount(), 1, "smelt_iron yields one main output");

        ProcessingWork sorting = ProcessingProfiles.of(id("folkways_vanilla", "fish_sorting")).orElseThrow();
        helper.assertValueEqual(sorting.facility(), FishingContent.FISHERY,
            "fish sorting serves the fish facility");
        helper.assertTrue(sorting.classifyOutputs(), "fish sorting classifies outputs into different stores");
        helper.assertValueEqual(sorting.storesMin(), 2, "fish sorting needs at least two stores");
        helper.assertTrue(Math.abs(sorting.premiumChanceAdd() - 0.02D) < 1.0E-9D,
            "fish sorting adds its configured premium chance");
        ProcessingRecipe sortRecipe = sorting.recipes().get(0);
        helper.assertTrue(sortRecipe.outputItem().isEmpty(), "fish sorting keeps the caught fish item");
        helper.assertTrue(sortRecipe.skipPremiumInputs(), "fish sorting skips already premium fish");
        helper.assertTrue(sortRecipe.inputs().get(0).item().equals(ItemSpec.of(TagKey.create(Registries.ITEM,
            ResourceLocation.withDefaultNamespace("fishes")))), "fish sorting matches the fish item tag");

        ProcessingWork preserving = ProcessingProfiles.of(id("folkways_vanilla", "fish_preserving")).orElseThrow();
        helper.assertValueEqual(preserving.facility(), FishingContent.FISHERY,
            "fish preserving serves the fish facility");
        helper.assertTrue(!preserving.classifyOutputs(), "fish preserving keeps one output store order");
        helper.assertTrue(Math.abs(preserving.premiumChanceAdd() - 0.03D) < 1.0E-9D,
            "fish preserving adds its configured premium chance");
        helper.assertValueEqual(preserving.recipes().get(0).timeTicks(), 60,
            "fish preserving takes sixty ticks");
        helper.assertTrue(preserving.recipes().get(0).outputItem().isEmpty(),
            "fish preserving keeps the fish item");
        helper.assertValueEqual(ProcessingProfiles.forFacility(FishingContent.FISHERY).size(), 2,
            "the fishing facility loads sorting and preserving works");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void storagePortReadsTakesAndInsertsExistingChest(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 3, 3, 3);
        chest(level, origin, new ItemStack(Items.COD, 3), new ItemStack(Items.RAW_IRON, 2));
        Set<BlockPos> cells = Set.of(origin);
        helper.assertValueEqual(ProcessingPort.positions(level, cells).size(), 1,
            "one chest is found as one storage position");
        ProcessingPort port = ProcessingPort.at(level, origin).orElseThrow();
        helper.assertTrue(port.canTake() && port.canPut(), "a chest port takes and puts items");
        helper.assertValueEqual(port.count(ItemSpec.of(Items.COD)), 3L, "the port counts matching items");
        helper.assertValueEqual(port.count(ItemSpec.of(Items.COD), stack -> stack.getCount() > 1), 3L,
            "the port applies the extraction filter while counting");
        helper.assertTrue(port.peek(ItemSpec.of(Items.RAW_IRON), 1).orElseThrow().is(Items.RAW_IRON),
            "the port peeks a matching item without taking it");
        List<ItemStack> taken = port.extract(ItemSpec.of(Items.COD), 2);
        int takenCount = taken.stream().mapToInt(ItemStack::getCount).sum();
        helper.assertValueEqual(takenCount, 2, "the port extracts up to the requested amount");
        helper.assertValueEqual(count(level, origin, Items.COD), 1, "two cod were removed from the chest");
        helper.assertValueEqual(count(level, origin, Items.RAW_IRON), 2, "other items stay untouched");
        ItemStack leftover = port.insert(new ItemStack(Items.SALMON, 4));
        helper.assertTrue(leftover.isEmpty(), "the chest accepts the inserted stack");
        helper.assertValueEqual(count(level, origin, Items.SALMON), 4, "the inserted salmon is in the chest");
        helper.assertTrue(port.canAccept(new ItemStack(Items.COD, 1)), "the chest has room for another cod");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void smeltingConsumesInputAndFuelWithoutByproducts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 4, 3);
        Set<BlockPos> cells = cells(origin);
        BlockPos source = origin;
        BlockPos output = origin.offset(1, 0, 0);
        BlockPos station = origin.offset(0, 0, 1);
        BlockPos fuelBlock = origin.offset(1, 0, 1);
        chest(level, source, new ItemStack(Items.RAW_IRON, 2), new ItemStack(Items.COAL, 2));
        chest(level, output);
        level.setBlockAndUpdate(station, Blocks.FURNACE.defaultBlockState());
        level.setBlockAndUpdate(fuelBlock, Blocks.CAMPFIRE.defaultBlockState());
        ProcessingWork work = ProcessingProfiles.of(id("folkways_vanilla", "mine_smelting")).orElseThrow();
        UUID facility = UUID.randomUUID();

        ProcessingEngine.Outcome started = step(level, facility, FacilityOutputs.MINE, cells, work, null, 1000L);
        helper.assertValueEqual(started.status(), ProcessingEngine.Status.STARTED, "smelting starts the recipe");
        ProcessingRun run = started.active().orElseThrow(() -> new AssertionError("run active after start"));
        helper.assertValueEqual(run.recipe().getPath(), "smelt_iron", "the iron recipe is chosen");
        helper.assertValueEqual(run.outputItem(), id("minecraft", "iron_ingot"), "the run targets iron ingots");
        helper.assertValueEqual(run.outputCount(), 1, "the run makes one iron ingot");
        helper.assertValueEqual(count(level, source, Items.RAW_IRON), 1, "one raw iron was consumed");
        helper.assertValueEqual(count(level, source, Items.COAL), 1, "one fuel item was consumed");
        helper.assertValueEqual(totalUnits(level, output), 0, "no output exists before the time passes");
        helper.assertTrue(started.lastOutput().isEmpty(), "starting does not report output");

        ProcessingEngine.Outcome running = step(level, facility, FacilityOutputs.MINE, cells, work, started, 1050L);
        helper.assertValueEqual(running.status(), ProcessingEngine.Status.RUNNING, "smelting is still running");
        helper.assertValueEqual(running.active().orElseThrow().progressTicks(), 50, "half the time passed");
        helper.assertValueEqual(totalUnits(level, output), 0, "no early output while running");

        ProcessingEngine.Outcome completed = step(level, facility, FacilityOutputs.MINE, cells, work, running, 1100L);
        helper.assertValueEqual(completed.status(), ProcessingEngine.Status.COMPLETED, "smelting completes on time");
        helper.assertTrue(completed.active().isEmpty(), "no run remains active after completion");
        helper.assertValueEqual(completed.completed(), 1, "one run completed");
        helper.assertValueEqual(completed.lastOutput().get(id("minecraft", "iron_ingot")), 1,
            "the last output records one iron ingot");
        helper.assertValueEqual(completed.lastOutput().size(), 1, "no byproduct is recorded");
        helper.assertValueEqual(count(level, output, Items.IRON_INGOT), 1, "one iron ingot reached the output chest");
        helper.assertValueEqual(totalUnits(level, output), 1, "the output chest has exactly one item");
        helper.assertTrue(!QualityPropagation.premium(stacks(level, output).get(0)),
            "an ineligible iron ingot never carries premium quality");
        helper.assertTrue(completed.sinks().contains(output), "the output chest is remembered as output storage");
        helper.assertValueEqual(count(level, source, Items.RAW_IRON), 1, "one raw iron remains in the source chest");
        helper.assertValueEqual(count(level, source, Items.COAL), 1, "one coal remains in the source chest");

        ProcessingEngine.Outcome second = step(level, facility, FacilityOutputs.MINE, cells, work, completed, 1100L);
        helper.assertValueEqual(second.status(), ProcessingEngine.Status.STARTED, "remaining stock starts a second run");
        helper.assertValueEqual(count(level, source, Items.RAW_IRON), 0, "the second raw iron was consumed");
        helper.assertValueEqual(count(level, source, Items.COAL), 0, "the second coal was consumed");
        ProcessingEngine.Outcome secondDone = step(level, facility, FacilityOutputs.MINE, cells, work, second, 1200L);
        helper.assertValueEqual(secondDone.status(), ProcessingEngine.Status.COMPLETED, "the second run completes");
        helper.assertValueEqual(secondDone.completed(), 2, "two runs completed");
        helper.assertValueEqual(count(level, output, Items.IRON_INGOT), 2, "two iron ingots reached the output chest");
        helper.assertValueEqual(totalUnits(level, output), 2, "the output chest has no extra items");
        ProcessingEngine.Outcome empty = step(level, facility, FacilityOutputs.MINE, cells, work, secondDone, 1200L);
        helper.assertValueEqual(empty.status(), ProcessingEngine.Status.WAITING_INPUT, "empty storage waits for input");
        helper.assertTrue(empty.active().isEmpty(), "no run starts without input");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void smeltingStatusesRequireStationStorageAndFuel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 4, 3);
        Set<BlockPos> cells = cells(origin);
        BlockPos source = origin;
        BlockPos output = origin.offset(1, 0, 0);
        BlockPos station = origin.offset(0, 0, 1);
        BlockPos fuelBlock = origin.offset(1, 0, 1);
        chest(level, source, new ItemStack(Items.RAW_IRON, 1));
        ProcessingWork work = ProcessingProfiles.of(id("folkways_vanilla", "mine_smelting")).orElseThrow();
        UUID facility = UUID.randomUUID();

        ProcessingEngine.Outcome noStation = step(level, facility, FacilityOutputs.MINE, cells, work, null, 2000L);
        helper.assertValueEqual(noStation.status(), ProcessingEngine.Status.NO_STATION,
            "a smelting work without its station reports no station");
        level.setBlockAndUpdate(station, Blocks.FURNACE.defaultBlockState());
        ProcessingEngine.Outcome noFuel = step(level, facility, FacilityOutputs.MINE, cells, work, noStation, 2000L);
        helper.assertValueEqual(noFuel.status(), ProcessingEngine.Status.NO_FUEL,
            "a smelting work without its fuel block reports no fuel block");
        level.setBlockAndUpdate(fuelBlock, Blocks.CAMPFIRE.defaultBlockState());
        ProcessingEngine.Outcome noStorage = step(level, facility, FacilityOutputs.MINE, cells, work, noFuel, 2000L);
        helper.assertValueEqual(noStorage.status(), ProcessingEngine.Status.NO_STORAGE,
            "a smelting work without input and output storage reports no storage");
        chest(level, output);
        ProcessingEngine.Outcome noFuelItem = step(level, facility, FacilityOutputs.MINE, cells, work, noStorage,
            2000L);
        helper.assertValueEqual(noFuelItem.status(), ProcessingEngine.Status.WAITING_FUEL,
            "with input but no fuel item the work waits for fuel");
        Container container = Containers.at(level, source).orElseThrow();
        Containers.insert(container, new ItemStack(Items.COAL, 1));
        ProcessingEngine.Outcome started = step(level, facility, FacilityOutputs.MINE, cells, work, noFuelItem,
            2000L);
        helper.assertValueEqual(started.status(), ProcessingEngine.Status.STARTED,
            "adding fuel lets the smelting work start");
        helper.assertValueEqual(count(level, source, Items.RAW_IRON), 0, "the input was consumed on start");
        helper.assertValueEqual(count(level, source, Items.COAL), 0, "the fuel item was consumed on start");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void qualityPropagationAndPremiumSkipWorkForIdentityProcessing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 4, 3);
        Set<BlockPos> cells = cells(origin);
        BlockPos source = origin;
        BlockPos output = origin.offset(1, 0, 0);
        ItemStack premiumCod = new ItemStack(Items.COD, 2);
        QualityApi.set(premiumCod, QualityDefinitions.PREMIUM_ID);
        chest(level, source, premiumCod);
        chest(level, output);
        ResourceLocation recipeId = id("folkways_vanilla", "test_identity_premium");
        ResourceLocation workId = id("folkways_vanilla", "test_premium_fish");
        TagKey<Block> anyTag = TagKey.create(Registries.BLOCK, id("folkways_vanilla", "building/mine/smelt_station"));
        ProcessingRecipe recipe = new ProcessingRecipe(recipeId,
            List.of(new ProcessingRecipe.Input(ItemSpec.of(Items.COD), 1)), Optional.empty(), 20, Optional.empty(),
            1, 0.0D, false);
        ProcessingWork work = new ProcessingWork(workId, FishingContent.FISHERY,
            id("folkways_vanilla", "fish_premium_test"), "test.processing", anyTag, Optional.empty(), 0, 0, 2,
            0.0D, false, List.of(recipe));
        UUID facility = UUID.randomUUID();

        ProcessingEngine.Outcome started = step(level, facility, FacilityOutputs.FISHERY, cells, work, null, 3000L);
        helper.assertValueEqual(started.status(), ProcessingEngine.Status.STARTED, "premium fish starts processing");
        helper.assertTrue(started.active().orElseThrow().premiumInputs(),
            "the run records that its eligible inputs were all premium");
        helper.assertValueEqual(count(level, source, Items.COD), 1, "one of two premium cod was consumed");
        ProcessingEngine.Outcome completed = step(level, facility, FacilityOutputs.FISHERY, cells, work, started,
            3020L);
        helper.assertValueEqual(completed.status(), ProcessingEngine.Status.COMPLETED, "the run completes");
        helper.assertValueEqual(completed.completed(), 1, "one run completed");
        helper.assertValueEqual(count(level, output, Items.COD), 1, "one cod reached the output chest");
        helper.assertValueEqual(count(level, source, Items.COD), 1, "one cod remains in the source chest");
        helper.assertTrue(QualityPropagation.premium(stacks(level, output).get(0)),
            "a fully premium eligible input propagates premium quality to the identity output");
        helper.assertValueEqual(completed.lastOutput().size(), 1, "no extra item is delivered");
        helper.assertValueEqual(totalUnits(level, source) + totalUnits(level, output), 2,
            "processing keeps exactly the original two fish units");

        ProcessingRecipe skipRecipe = new ProcessingRecipe(id("folkways_vanilla", "test_skip_premium"),
            List.of(new ProcessingRecipe.Input(ItemSpec.of(Items.COD), 1)), Optional.empty(), 20, Optional.empty(),
            1, 0.0D, true);
        ProcessingWork skipWork = new ProcessingWork(id("folkways_vanilla", "test_skip_premium_work"),
            FishingContent.FISHERY, id("folkways_vanilla", "fish_skip_premium_test"), "test.processing", anyTag,
            Optional.empty(), 0, 0, 2, 0.0D, false, List.of(skipRecipe));
        ProcessingEngine.Outcome skipped = step(level, facility, FacilityOutputs.FISHERY, cells, skipWork, null,
            4000L);
        helper.assertValueEqual(skipped.status(), ProcessingEngine.Status.WAITING_INPUT,
            "a recipe that skips premium inputs ignores premium-only storage");
        helper.assertTrue(skipped.active().isEmpty(), "no run starts from premium-only storage when skipped");
        helper.assertValueEqual(count(level, source, Items.COD) + count(level, output, Items.COD), 2,
            "skipping leaves every fish untouched");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void processingStatesRoundTripActiveRunAndLastOutput(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 2, 2, 2);
        UUID zone = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        ResourceLocation work = id("folkways_vanilla", "mine_smelting");
        ResourceLocation recipe = id("folkways_vanilla", "smelt_iron");
        ItemStack template = new ItemStack(Items.IRON_INGOT, 1);
        ProcessingRun run = new ProcessingRun(work, recipe, id("minecraft", "iron_ingot"),
            1, tagOf(level, template), false, 0.0D, 40, 100, 1200L, List.of(origin));
        ProcessingStates states = new ProcessingStates();
        states.set(zone, work, new ProcessingStates.Entry(Optional.of(run), 3,
            Map.of(id("minecraft", "iron_ingot"), 2), Set.of(origin)));
        helper.assertTrue(states.changed(), "setting state marks it changed");
        CompoundTag saved = states.save();
        ProcessingStates loaded = ProcessingStates.load(saved);
        helper.assertTrue(!loaded.changed(), "loading does not report a change");
        ProcessingStates.Entry entry = loaded.of(zone, work);
        helper.assertValueEqual(entry.completed(), 3, "the completed count round-trips");
        helper.assertValueEqual(entry.lastOutput().get(id("minecraft", "iron_ingot")), 2,
            "the last output round-trips");
        helper.assertTrue(entry.sinks().contains(origin), "remembered output stores round-trip");
        ProcessingRun loadedRun = entry.active().orElseThrow();
        helper.assertValueEqual(loadedRun.recipe(), recipe, "the active recipe round-trips");
        helper.assertValueEqual(loadedRun.outputItem(), id("minecraft", "iron_ingot"),
            "the active output item round-trips");
        helper.assertValueEqual(loadedRun.progressTicks(), 40, "the active progress round-trips");
        helper.assertValueEqual(loadedRun.timeTicks(), 100, "the active time round-trips");
        helper.assertValueEqual(loadedRun.lastTick(), 1200L, "the active last tick round-trips");
        helper.assertTrue(loadedRun.sources().contains(origin), "the active input sources round-trip");
        ItemStack parsed = ItemStack.parse(level.registryAccess(), loadedRun.template()).orElseThrow();
        helper.assertTrue(parsed.is(Items.IRON_INGOT), "the active output template round-trips");
        loaded.retain(Set.of(other));
        helper.assertTrue(loaded.of(zone, work).active().isEmpty(), "pruning drops zones that are gone");
        helper.assertTrue(loaded.changed(), "pruning marks state changed");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void facilityProcessingCardShowsCompletedWork(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 5, 5, 6);
        Set<BlockPos> cells = cells(origin);
        BlockPos source = origin;
        BlockPos output = origin.offset(1, 0, 0);
        BlockPos station = origin.offset(0, 0, 1);
        chest(level, source, new ItemStack(Items.COD, 1));
        chest(level, output);
        level.setBlockAndUpdate(station, Blocks.CRAFTING_TABLE.defaultBlockState());
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyZone zone = ColonyFront.of(colony)
                .addZone(level, FishingContent.FISHERY, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the fishing zone is added"));
            FacilityProcessing processing = new FacilityProcessing(colony,
                id("folkways_vanilla", "test_processing_card"), FishingContent.FISHERY);
            processing.advance(level, zone.id(), cells, 0, FacilityOutputs.FISHERY);
            helper.assertValueEqual(processing.summary(zone.id(), id("folkways_vanilla", "fish_sorting"))
                .orElseThrow().status(), ProcessingEngine.Status.STARTED, "sorting starts in one advance");
            List<String> started = keys(processing.lines(zone.id()));
            helper.assertTrue(started.contains("folkways.processing.card.started"),
                "the card reports started processing: " + started);
            helper.startSequence().thenExecuteAfter(45, () -> {
                try {
                    processing.advance(level, zone.id(), cells, 0, FacilityOutputs.FISHERY);
                    helper.assertValueEqual(processing.summary(zone.id(), id("folkways_vanilla", "fish_sorting"))
                        .orElseThrow().status(), ProcessingEngine.Status.COMPLETED,
                        "sorting completes after its time");
                    List<String> done = keys(processing.lines(zone.id()));
                    helper.assertTrue(done.contains("folkways.processing.work.fish_sorting"),
                        "the completed card names sorting: " + done);
                    helper.assertTrue(done.contains("folkways.processing.card.completed"),
                        "the card reports completed processing: " + done);
                    helper.assertValueEqual(count(level, output, Items.COD), 1,
                        "the sorted fish reached the output chest");
                } finally {
                    ColonyFront.forget(colony.id());
                    colony.raze();
                }
                helper.succeed();
            });
        } catch (RuntimeException | Error failure) {
            ColonyFront.forget(colony.id());
            colony.raze();
            throw failure;
        }
    }
}
