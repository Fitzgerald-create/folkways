package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.EffectScope;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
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
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmPlanGameTests {

    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");
    private static final ResourceLocation POTATOES = ResourceLocation.withDefaultNamespace("potatoes");
    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmPlanGameTests.class);
    }

    private record Planned(Node node, FarmNode.Chore chore, String parcelId, ResourceLocation crop, BlockPos cell) {
    }

    private static FarmNode.Chore choreOf(Node node) throws ReflectiveOperationException {
        var held = FarmNode.class.getDeclaredField("chore");
        held.setAccessible(true);
        return (FarmNode.Chore) held.get(node);
    }

    private static List<Planned> planned(List<Grown> goals) throws ReflectiveOperationException {
        List<Planned> plans = new ArrayList<>();
        for (Grown goal : goals) {
            for (Node node : goal.nodes()) {
                FarmNode.Chore chore = choreOf(node);
                plans.add(new Planned(node, chore, chore.job().parcelId(), chore.crop().id(),
                    chore.job().cell()));
            }
        }
        return plans;
    }

    private static void clearArea(ServerLevel level, BlockPos origin, int radiusX, int radiusZ) {
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-radiusX, 0, -radiusZ),
                origin.offset(radiusX, 0, radiusZ))) {
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
        }
    }

    private static void placeCrop(ServerLevel level, BlockPos ground, BlockState soil, BlockState crop) {
        level.setBlockAndUpdate(ground, soil);
        level.setBlockAndUpdate(ground.above(), crop);
    }

    private static BlockState crop(Block block) {
        return block == Blocks.WHEAT || block == Blocks.CARROTS || block == Blocks.POTATOES
            ? block.defaultBlockState().setValue(CropBlock.AGE, 7)
            : block.defaultBlockState();
    }

    private static FarmPresence presence(Colony colony) {
        return colony.service(FarmingContent.ID, FarmPresence.class).orElseThrow(
            () -> new AssertionError("the farming presence service is available"));
    }

    private static Worker worker(Body body, ItemStack held) {
        SimpleContainer pack = new SimpleContainer(9);
        var built = TestWorker.of(body).pack(pack).effects(Effects.NONE);
        return held.isEmpty() ? built : built.held(need -> held.copy());
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void parcelsTillAndHarvestWithTheirOwnPlans(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 3, 2);
        Set<BlockPos> westCells = new LinkedHashSet<>();
        Set<BlockPos> eastCells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            BlockPos west = origin.offset(x, 0, 1);
            placeCrop(level, west, Blocks.FARMLAND.defaultBlockState(), crop(Blocks.WHEAT));
            westCells.add(west.immutable());
        }
        for (int x = 4; x < 8; x++) {
            BlockPos east = origin.offset(x, 0, 1);
            level.setBlockAndUpdate(east, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(east.above(), Blocks.AIR.defaultBlockState());
            eastCells.add(east.immutable());
        }
        Set<BlockPos> cells = new LinkedHashSet<>(westCells);
        cells.addAll(eastCells);

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow(
                () -> new AssertionError("the farm zone is drawn"));
            helper.assertTrue(front.addParcel(level, zone.id(), new Parcel("west", ParcelRoles.CROP_PLOT, westCells,
                ParcelSettings.empty().withChoice(FarmingContent.CROP, WHEAT), Optional.of("West"))).isPresent(),
                "the west parcel is kept");
            helper.assertTrue(front.addParcel(level, zone.id(), new Parcel("east", ParcelRoles.CROP_PLOT, eastCells,
                ParcelSettings.empty().withChoice(FarmingContent.CROP, CARROTS), Optional.of("East"))).isPresent(),
                "the east parcel is kept");

            FarmPresence presence = presence(colony);
            presence.refresh(level.getServer());
            List<Planned> planned = planned(presence.goals(colony.view(level)));

            List<Planned> westHarvest = planned.stream()
                .filter(item -> "west".equals(item.parcelId()) && item.node() instanceof HarvestNode).toList();
            List<Planned> eastTill = planned.stream()
                .filter(item -> "east".equals(item.parcelId()) && item.node() instanceof TillNode).toList();
            helper.assertValueEqual(westHarvest.size(), 4, "every west wheat cell has its own harvest");
            helper.assertValueEqual(eastTill.size(), 4, "every east dirt cell has its own tilling");
            helper.assertTrue(planned.stream().noneMatch(item -> "west".equals(item.parcelId())
                    && item.node() instanceof TillNode), "west farmland is not tilled again");
            helper.assertTrue(planned.stream().noneMatch(item -> "east".equals(item.parcelId())
                    && item.node() instanceof HarvestNode), "east parcel has nothing to harvest");
            helper.assertTrue(westHarvest.stream().allMatch(item -> item.crop().equals(WHEAT)
                    && westCells.contains(item.cell())
                    && item.chore.job().parcelRole().equals(ParcelRoles.CROP_PLOT.toString())),
                "west work keeps its crop, role and cells");
            helper.assertTrue(eastTill.stream().allMatch(item -> item.crop().equals(CARROTS)
                    && eastCells.contains(item.cell())
                    && item.chore.job().parcelRole().equals(ParcelRoles.CROP_PLOT.toString())),
                "east work keeps its crop, role and cells");
            helper.assertTrue(westHarvest.stream().map(Planned::cell).collect(java.util.stream.Collectors.toSet())
                    .equals(westCells), "west harvest covers every west cell");
            helper.assertTrue(eastTill.stream().map(Planned::cell).collect(java.util.stream.Collectors.toSet())
                    .equals(eastCells), "east tilling covers every east cell");

            Planned harvest = westHarvest.getFirst();
            Body body = PersonBody.RESIDENT.get().create(level);
            body.mob().setPos(harvest.cell().getX() + .5, harvest.cell().getY() + 1, harvest.cell().getZ() + .5);
            try {
                helper.assertTrue(harvest.node().planned(level).isEmpty(), "the west harvest can be planned");
                Outcome outcome = Commit.run(level, harvest.node(), worker(body, ItemStack.EMPTY));
                helper.assertTrue(outcome instanceof Outcome.Done, "the west wheat is harvested: " + outcome);
                harvest.node().ended(level, new Ending.Done());
            } finally {
                body.mob().discard();
            }
            helper.assertTrue(level.getBlockState(harvest.cell().above()).isAir(), "only the chosen west cell is cut");
            helper.assertValueEqual(westCells.stream().filter(cell -> level.getBlockState(cell.above()).is(Blocks.WHEAT))
                .count(), 3L, "the other west wheat stands");

            Planned till = eastTill.getFirst();
            Body tiller = PersonBody.RESIDENT.get().create(level);
            tiller.mob().setPos(till.cell().getX() + .5, till.cell().getY() + 1, till.cell().getZ() + .5);
            try {
                helper.assertTrue(till.node().planned(level).isEmpty(), "the east till can be planned");
                Outcome outcome = Commit.run(level, till.node(),
                    worker(tiller, new ItemStack(Items.IRON_HOE)));
                helper.assertTrue(outcome instanceof Outcome.Done, "the east soil is tilled: " + outcome);
                till.node().ended(level, new Ending.Done());
            } finally {
                tiller.mob().discard();
            }
            for (BlockPos cell : eastCells) {
                if (cell.equals(till.cell())) {
                    helper.assertTrue(level.getBlockState(cell).is(Blocks.FARMLAND), "the chosen east cell is tilled");
                } else {
                    helper.assertTrue(level.getBlockState(cell).is(Blocks.DIRT), "the other east cells stay dirt");
                }
            }
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void mixedPlansAssignStripesAndCheckerCells(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        // Stand above every fixture another test leaves behind: fresh air keeps its sky light, so the crops can be
        // planned even in a full run where earlier high fixtures still shade the ground below.
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1)).atY(100);
        // Clear the sky above this fixture too, so no earlier block overhead can darken a cell.
        for (int x = -1; x <= 9; x++) {
            for (int z = -1; z <= 3; z++) {
                for (int y = origin.getY() + 1; y <= origin.getY() + 128; y++) {
                    BlockPos above = new BlockPos(origin.getX() + x, y, origin.getZ() + z);
                    if (!level.getBlockState(above).isAir()) {
                        level.setBlockAndUpdate(above, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        // Clear the whole ground and standing space this fixture uses, inside its own template, so no neighbour's
        // leftover floor can take a cell's footing away.
        for (int x = -1; x <= 9; x++) {
            for (int z = -1; z <= 3; z++) {
                BlockPos floor = origin.offset(x, 0, z);
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
            }
        }
        Set<BlockPos> westCells = new LinkedHashSet<>();
        Set<BlockPos> eastCells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 2; z++) {
                BlockPos west = origin.offset(x, 0, z);
                placeCrop(level, west, Blocks.FARMLAND.defaultBlockState(), Blocks.AIR.defaultBlockState());
                westCells.add(west.immutable());
            }
        }
        for (int x = 4; x < 8; x++) {
            for (int z = 0; z < 2; z++) {
                BlockPos east = origin.offset(x, 0, z);
                placeCrop(level, east, Blocks.FARMLAND.defaultBlockState(), Blocks.AIR.defaultBlockState());
                eastCells.add(east.immutable());
            }
        }
        Set<BlockPos> cells = new LinkedHashSet<>(westCells);
        cells.addAll(eastCells);

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("west", ParcelRoles.CROP_PLOT, westCells,
                ParcelSettings.empty(), Optional.of("West"))).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("east", ParcelRoles.CROP_PLOT, eastCells,
                ParcelSettings.empty(), Optional.of("East"))).orElseThrow();
            FarmPresence presence = presence(colony);
            CropPlan stripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS));
            CropPlan checker = CropPlan.mixChecker(List.of(WHEAT, POTATOES));
            presence.setPlan(zone.id(), "west", stripes);
            presence.setPlan(zone.id(), "east", checker);
            presence.refresh(level.getServer());
            List<Planned> planned = planned(presence.goals(colony.view(level)));
            Map<BlockPos, ResourceLocation> cropAt = new LinkedHashMap<>();
            Map<BlockPos, String> parcelAt = new LinkedHashMap<>();
            for (Planned item : planned) {
                helper.assertTrue(cropAt.put(item.cell(), item.crop()) == null,
                    "one crop job per cell: " + item.cell());
                parcelAt.put(item.cell(), item.parcelId());
                helper.assertTrue(item.chore.job().parcelRole().equals(ParcelRoles.CROP_PLOT.toString()),
                    "mixed work keeps the parcel role");
            }
            helper.assertValueEqual(cropAt.size(), 16, "every mixed cell has work");
            for (int x = 0; x < 4; x++) {
                for (int z = 0; z < 2; z++) {
                    BlockPos cell = origin.offset(x, 0, z);
                    int expected = x < 2 ? 0 : 1;
                    helper.assertValueEqual(cropAt.get(cell), stripes.crops().get(expected),
                        "stripe column " + x + " grows its band crop");
                    helper.assertValueEqual(parcelAt.get(cell), "west", "stripe cell belongs to the west parcel");
                }
            }
            for (int x = 0; x < 4; x++) {
                for (int z = 0; z < 2; z++) {
                    BlockPos cell = origin.offset(x + 4, 0, z);
                    int expected = (x + z) % 2;
                    helper.assertValueEqual(cropAt.get(cell), checker.crops().get(expected),
                        "checker cell " + cell + " alternates its crop");
                    helper.assertValueEqual(parcelAt.get(cell), "east", "checker cell belongs to the east parcel");
                }
            }
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void harvestDrivenRotationAdvancesAndSurvivesReload(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 3, 2);
        BlockPos west = origin.offset(0, 0, 1);
        BlockPos east = origin.offset(1, 0, 1);
        placeCrop(level, west, Blocks.FARMLAND.defaultBlockState(), crop(Blocks.WHEAT));
        placeCrop(level, east, Blocks.DIRT.defaultBlockState(), Blocks.AIR.defaultBlockState());
        Set<BlockPos> cells = new LinkedHashSet<>(List.of(west, east));

        Colony colony = Colonies.mint(level.getServer());
        FarmPresence reloaded = null;
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("a", ParcelRoles.CROP_PLOT, Set.of(west),
                ParcelSettings.empty(), Optional.of("A"))).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("b", ParcelRoles.CROP_PLOT, Set.of(east),
                ParcelSettings.empty(), Optional.of("B"))).orElseThrow();
            FarmPresence presence = presence(colony);
            CropPlan plan = CropPlan.rotation(List.of(WHEAT, CARROTS), 1, CropPlan.Trigger.HARVEST, 1);
            presence.setPlan(zone.id(), "a", plan);
            presence.setPlan(zone.id(), "b", plan);
            presence.refresh(level.getServer());
            List<Planned> before = planned(presence.goals(colony.view(level)));
            helper.assertTrue(before.stream().anyMatch(item -> item.cell().equals(west)
                    && "a".equals(item.parcelId()) && item.crop().equals(WHEAT)
                    && item.node() instanceof HarvestNode),
                "parcel a starts on wheat: " + before);
            helper.assertTrue(before.stream().anyMatch(item -> item.cell().equals(east)
                    && "b".equals(item.parcelId()) && item.crop().equals(CARROTS)
                    && item.node() instanceof TillNode),
                "parcel b is offset to carrots: " + before);
            helper.assertValueEqual(presence.rotationCycle(zone.id(), 1), 0, "harvest rotation starts at cycle zero");

            Planned harvest = before.stream().filter(item -> item.node() instanceof HarvestNode).findFirst()
                .orElseThrow();
            Body body = PersonBody.RESIDENT.get().create(level);
            body.mob().setPos(harvest.cell().getX() + .5, harvest.cell().getY() + 1, harvest.cell().getZ() + .5);
            try {
                helper.assertTrue(harvest.node().planned(level).isEmpty(), "rotation harvest can be planned");
                Outcome outcome = Commit.run(level, harvest.node(), worker(body, ItemStack.EMPTY));
                helper.assertTrue(outcome instanceof Outcome.Done, "rotation wheat is harvested: " + outcome);
                harvest.node().ended(level, new Ending.Done());
            } finally {
                body.mob().discard();
            }
            helper.assertValueEqual(presence.rotationCycle(zone.id(), 1), 1, "a completed harvest turns the cycle");
            helper.assertValueEqual(presence.rotationProgress(zone.id(), 1), 0, "the turned cycle starts fresh");
            helper.assertTrue(colony.kept(FarmingContent.ID).contains("plans"),
                "the rotated plan store is written to the colony keep");

            reloaded = new FarmPresence(colony, level.getServer());
            helper.assertTrue(plan.equals(reloaded.storedPlan(zone.id(), "a")), "the stored plan survives reload");
            helper.assertValueEqual(reloaded.rotationCycle(zone.id(), 1), 1,
                "the rotation cycle survives reload");
            reloaded.refresh(level.getServer());
            List<Planned> after = planned(reloaded.goals(colony.view(level)));
            helper.assertTrue(after.stream().anyMatch(item -> item.cell().equals(west)
                    && "a".equals(item.parcelId()) && item.crop().equals(CARROTS)
                    && item.node() instanceof PlantNode),
                "parcel a grows carrots in the new cycle: " + after);
            helper.assertTrue(after.stream().anyMatch(item -> item.cell().equals(east)
                    && "b".equals(item.parcelId()) && item.crop().equals(WHEAT)
                    && item.node() instanceof TillNode),
                "parcel b wraps to wheat in the new cycle: " + after);
        } finally {
            if (reloaded != null) {
                reloaded.closed(Closing.SHUTDOWN);
            }
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void dayDrivenRotationAdvancesAndSurvivesReload(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 3, 2);
        BlockPos ground = origin.offset(0, 0, 1);
        placeCrop(level, ground, Blocks.DIRT.defaultBlockState(), Blocks.AIR.defaultBlockState());
        Set<BlockPos> cells = Set.of(ground);

        Colony colony = Colonies.mint(level.getServer());
        FarmPresence reloaded = null;
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("d", ParcelRoles.CROP_PLOT, cells,
                ParcelSettings.empty(), Optional.of("D"))).orElseThrow();
            FarmPresence presence = presence(colony);
            CropPlan plan = CropPlan.rotation(List.of(WHEAT, POTATOES), 2, CropPlan.Trigger.DAYS,
                List.of(3, 5));
            presence.setPlan(zone.id(), "d", plan);
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.rotationCycle(zone.id(), 2), 0, "day rotation starts at cycle zero");
            long today = level.getDayTime() / 24000L;

            level.setDayTime((today + 3L) * 24000L);
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.rotationCycle(zone.id(), 2), 1,
                "three days turn the rotation's three-day first step");
            helper.assertValueEqual(presence.rotationProgress(zone.id(), 2), 0, "the new cycle has no progress");
            List<Planned> afterThree = planned(presence.goals(colony.view(level)));
            helper.assertTrue(afterThree.stream().anyMatch(item -> item.crop().equals(POTATOES)
                    && item.node() instanceof TillNode), "the parcel grows the next crop: " + afterThree);

            reloaded = new FarmPresence(colony, level.getServer());
            helper.assertValueEqual(reloaded.rotationCycle(zone.id(), 2), 1, "day cycle survives reload");
            reloaded.refresh(level.getServer());
            helper.assertValueEqual(reloaded.rotationCycle(zone.id(), 2), 1,
                "reloading on the same day does not advance the cycle again");

            level.setDayTime((today + 5L) * 24000L);
            reloaded.refresh(level.getServer());
            helper.assertValueEqual(reloaded.rotationCycle(zone.id(), 2), 1,
                "two days do not yet turn the rotation's five-day second step");
            helper.assertValueEqual(reloaded.rotationProgress(zone.id(), 2), 2,
                "two days of progress are kept across reload");
            level.setDayTime((today + 6L) * 24000L);
            reloaded.refresh(level.getServer());
            helper.assertValueEqual(reloaded.rotationCycle(zone.id(), 2), 1,
                "three days still do not turn the five-day second step");
            helper.assertValueEqual(reloaded.rotationProgress(zone.id(), 2), 3,
                "the third day adds one more day of progress");
            level.setDayTime((today + 8L) * 24000L);
            reloaded.refresh(level.getServer());
            helper.assertValueEqual(reloaded.rotationCycle(zone.id(), 2), 2,
                "the fifth day of the second step turns the cycle after reload");
            helper.assertValueEqual(reloaded.rotationProgress(zone.id(), 2), 0, "progress resets on the turn");
        } finally {
            if (reloaded != null) {
                reloaded.closed(Closing.SHUTDOWN);
            }
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void legacyFarmUsesZoneSettingsWithoutParcels(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 3, 2);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            BlockPos ground = origin.offset(x, 0, 1);
            placeCrop(level, ground, Blocks.FARMLAND.defaultBlockState(), Blocks.AIR.defaultBlockState());
            cells.add(ground.immutable());
        }

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(CARROTS));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow();
            helper.assertTrue(zone.parts().explicitParcels().isEmpty(), "an old farm has no explicit parcels");
            FarmPresence presence = presence(colony);
            presence.refresh(level.getServer());
            List<Planned> planned = planned(presence.goals(colony.view(level)));
            helper.assertTrue(planned.isEmpty(), "the ground a farm leaves undivided is not worked: " + planned);
            Parcel implicit = zone.parts().defaultParcel().orElseThrow(
                () -> new AssertionError("an old farm maps to a default parcel"));
            helper.assertTrue(presence.planStatus(zone, implicit).isEmpty(),
                "the ground a farm leaves undivided takes no crop plan");
            helper.assertTrue(presence.storedPlan(zone.id(), ZoneParts.DEFAULT_ID) == null,
                "no plan was stored for a legacy zone");

            // Ground the player marks as a parcel still follows the zone's settings when it has none of its own.
            List<BlockPos> ordered = new ArrayList<>(cells);
            Set<BlockPos> marked = new LinkedHashSet<>(ordered.subList(0, 2));
            helper.assertTrue(front.addParcel(level, zone.id(), new Parcel("marked", ParcelRoles.CROP_PLOT,
                marked, ParcelSettings.empty(), Optional.of("Marked"))).isPresent(),
                "the marked ground is drawn as an explicit parcel");
            presence.refresh(level.getServer());
            planned = planned(presence.goals(colony.view(level)));
            helper.assertValueEqual(planned.size(), 2, "only the marked ground is planned");
            helper.assertTrue(planned.stream().allMatch(item -> item.crop().equals(CARROTS)
                    && "marked".equals(item.parcelId())
                    && marked.contains(item.cell())
                    && item.chore.job().parcelRole().equals(ParcelRoles.CROP_PLOT.toString())
                    && item.node() instanceof PlantNode),
                "marked ground follows the zone's crop: " + planned);
            helper.assertTrue(presence.storedPlan(zone.id(), "marked") == null,
                "no plan was stored for marked ground that follows its zone");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void cropDiversityIgnoresNeighborsWhenParcelsExistButLegacyCountsThem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(4, 1, 4));
        clearArea(level, origin, 4, 4);
        Set<BlockPos> zoneCells = new LinkedHashSet<>();
        for (int x = 0; x < 2; x++) {
            BlockPos ground = origin.offset(x, 0, 0);
            placeCrop(level, ground, Blocks.FARMLAND.defaultBlockState(), crop(Blocks.WHEAT));
            zoneCells.add(ground.immutable());
        }
        placeCrop(level, origin.offset(-2, 0, 0), Blocks.FARMLAND.defaultBlockState(), crop(Blocks.CARROTS));
        placeCrop(level, origin.offset(-2, 0, 2), Blocks.FARMLAND.defaultBlockState(), crop(Blocks.POTATOES));

        ParcelSettings settings = ParcelSettings.empty().withChoice(FarmingContent.CROP, WHEAT);
        UUID id = UUID.randomUUID();
        Parcel north = new Parcel("north", ParcelRoles.CROP_PLOT, zoneCells, settings, Optional.of("North"));
        ZoneParts parts = ZoneParts.of(id, FarmingContent.PLOT, zoneCells, settings, ParcelRoles.CROP_PLOT,
            List.of(north));
        ZoneView partitioned = new ZoneView() {
            @Override
            public UUID id() {
                return id;
            }

            @Override
            public ResourceLocation delegation() {
                return FarmingContent.PLOT;
            }

            @Override
            public ResourceKey<Level> dimension() {
                return level.dimension();
            }

            @Override
            public WorldPos at(BlockPos cell) {
                return WorldPos.of(level, cell);
            }

            @Override
            public Set<BlockPos> cells() {
                return zoneCells;
            }

            @Override
            public io.github.izakyl.folkways.core.front.api.Settings settings() {
                throw new AssertionError("the style reading uses the parcel parts");
            }

            @Override
            public ParcelSettings parcelSettings() {
                return settings;
            }

            @Override
            public ZoneParts parts() {
                return parts;
            }
        };
        FarmStyles.Reading own = FarmStyles.read(level, partitioned, 0, FarmStyles.MECHANISMS);
        helper.assertValueEqual(own.metrics().self().of("crop_kinds").orElseThrow().value(), 1.0D,
            "a partitioned farm counts only its own parcel crops: "
                + own.metrics().self().of("crop_kinds").orElseThrow().value());

        ZoneView legacy = FieldChoresGameTests.zone(level, zoneCells);
        FarmStyles.Reading neighbors = FarmStyles.read(level, legacy, 0, FarmStyles.MECHANISMS);
        helper.assertValueEqual(neighbors.metrics().self().of("crop_kinds").orElseThrow().value(), 3.0D,
            "an unpartitioned legacy farm still reads neighboring crops: "
                + neighbors.metrics().self().of("crop_kinds").orElseThrow().value());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void farmProfileShipsTunedParametersAndAllowedEffects(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        helper.assertValueEqual(profile.parameters().size(), 4, "four farm scanner parameters are tuned in data");
        helper.assertTrue(Math.abs(profile.parameter("irrigation_reach", -1.0D) - 2.0D) < 1.0E-9D,
            "irrigation reach defaults to two");
        helper.assertTrue(Math.abs(profile.parameter("light_min", -1.0D) - 8.0D) < 1.0E-9D,
            "light minimum defaults to eight");
        helper.assertTrue(Math.abs(profile.parameter("neighbor_radius", -1.0D) - 16.0D) < 1.0E-9D,
            "neighbor radius defaults to sixteen");
        helper.assertTrue(Math.abs(profile.parameter("livestock_radius", -1.0D) - 16.0D) < 1.0E-9D,
            "livestock radius defaults to sixteen");

        Set<String> nodes = new LinkedHashSet<>();
        profile.nodes().forEach(node -> {
            nodes.add(node.id());
            helper.assertTrue(node.requiresMechanism().contains("M03"),
                "trait node " + node.id() + " declares M03");
            helper.assertTrue(node.parent().isPresent() || node.layer() == BuildingProfile.Node.Layer.AREA,
                "trait node " + node.id() + " is chained or a root area trait");
        });
        helper.assertValueEqual(nodes.size(), 35, "thirty-five trait tiers are shipped: " + nodes);
        helper.assertValueEqual(profile.schemaVersion(), 2, "the farm profile reads schema two");
        helper.assertValueEqual(profile.chains().size(), 13, "thirteen trait chains are shipped");
        helper.assertValueEqual(profile.craftSlots(), 0, "farm craft slots are unlimited");
        helper.assertValueEqual(profile.beautySlots(), 0, "farm beauty slots are unlimited");
        Set<String> craft = new LinkedHashSet<>();
        profile.craft().forEach(entry -> craft.add(entry.id()));
        helper.assertTrue(craft.equals(Set.of("intercropping", "crop_livestock")),
            "only the two farm crafts remain: " + craft);
        helper.assertTrue(profile.beauty().isEmpty(), "the farm beauty entries moved into chains and subarea states");
        helper.assertTrue(nodes.containsAll(Set.of("contiguous", "warm_house", "four_season", "flower_hedge",
            "bee_pollination")), "the old implemented traits keep their ids inside the chains: " + nodes);

        BuildingProfile.Node byWater = profile.nodes().stream().filter(node -> node.id().equals("by_water"))
            .findFirst().orElseThrow();
        helper.assertTrue(byWater.parents().equals(List.of("bountiful")),
            "by water chains after bountiful: " + byWater.parents());
        BuildingProfile.Node fourSeason = profile.nodes().stream().filter(node -> node.id().equals("four_season"))
            .findFirst().orElseThrow();
        helper.assertTrue(fourSeason.parents().equals(List.of("warm_house")),
            "four season chains after the warm house: " + fourSeason.parents());
        helper.assertValueEqual(profile.chainOf("four_season").orElseThrow().id(), "shed_warmth",
            "four season belongs to the shed warmth chain");
        helper.assertTrue(FarmStyles.MECHANISMS.contains("M03"), "the farm mechanisms back its trait chains");

        Set<ResourceLocation> allowed = Set.of(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT,
            FacilityEffectKeys.PREMIUM_CHANCE, FacilityEffectKeys.SCENERY,
            FacilityEffectKeys.WORK_TIME_REDUCTION, FacilityEffectKeys.WORKER_MOOD,
            FacilityEffectKeys.EXTRA_SEED, FacilityEffectKeys.FIRST_HARVEST_DEPOSIT,
            FacilityEffectKeys.MOISTURE_DECAY_REDUCTION, FacilityEffectKeys.IRRIGATION_REACH,
            FacilityEffectKeys.ROAD_CROWD, FacilityEffectKeys.ROAD_SCENERY);
        List<BuildingEffect> effects = new ArrayList<>();
        profile.nodes().forEach(node -> effects.addAll(node.effects()));
        profile.craft().forEach(entry -> effects.addAll(entry.effects()));
        profile.beauty().forEach(entry -> effects.addAll(entry.effects()));
        helper.assertTrue(effects.size() >= 35, "every farm trait tier carries at least one effect: "
            + effects.size());
        helper.assertTrue(effects.stream().allMatch(effect -> allowed.contains(effect.stat())
                && effect.operation() == BuildingEffect.Operation.ADD
                && (effect.scope() instanceof EffectScope.Facility
                    || effect.scope() instanceof EffectScope.SubareaStyle)),
            "farm effects only add known keys at the facility or subarea style scope: " + effects);
        helper.succeed();
    }
}
