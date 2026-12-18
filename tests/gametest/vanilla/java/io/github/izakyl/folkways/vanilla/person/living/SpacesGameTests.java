package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.building.api.FacilityLevels;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.RoomUses;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class SpacesGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SpacesGameTests.class);
    }

    private static void tickSurveys(HousingRooms spaces) {
        for (int i = 0; i < 100; i++) {
            spaces.tick();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void farmHydration(GameTestHelper helper) throws ReflectiveOperationException {
        var level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        Set<BlockPos> ground = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(2, 0, 2))) {
            ground.add(pos.immutable());
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
        }
        var farm = RoomUses.spaces().stream().filter(use -> use.id().getPath().equals("farm")).findFirst().orElseThrow();
        HousingRooms spaces = new HousingRooms();
        spaces.refreshSpaces(level, Map.of(farm, List.of(ground)), Set.of());
        tickSurveys(spaces);
        var before = spaces.spacesAt(level, origin.above()).getFirst();
        for (BlockPos pos : ground) {
            level.setBlockAndUpdate(pos, Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
            level.setBlockAndUpdate(pos.above(), Blocks.WHEAT.defaultBlockState());
        }
        level.setBlockAndUpdate(origin.north(), Blocks.WATER.defaultBlockState());
        level.setBlockAndUpdate(origin.north().above(), Blocks.BEEHIVE.defaultBlockState());
        BlockWatch.flush(level.getServer());
        helper.assertTrue(spaces.spacesAt(level, origin.above()).getFirst() == before, "previous grade remains");
        tickSurveys(spaces);
        var after = spaces.spacesAt(level, origin.above()).getFirst();
        helper.assertTrue(after.criteria().get("hydration") > before.criteria().get("hydration"), "hydration");
        helper.assertTrue(after.room().grade().tier > before.room().grade().tier, "improved farm");
        for (var space : List.of(before, after)) {
            helper.assertValueEqual(List.copyOf(space.criteria().keySet()), farm.criteria(), "criteria in the data's order");
            var advice = (net.minecraft.network.chat.contents.TranslatableContents) space.room().advice().getContents();
            helper.assertTrue(advice.getKey().startsWith("folkways.room.advice"), "the farm says what would raise it");
        }
        helper.assertValueEqual(spaces.surveyedSpaces(level), List.of(after),
            "the service-space reader sees the incrementally updated grade");
        var counter = HousingRooms.class.getDeclaredMethod("spaceSurveys");
        counter.setAccessible(true);
        int count = (int) counter.invoke(spaces);
        spaces.refreshSpaces(level, Map.of(farm, List.of(Set.copyOf(ground))), Set.of());
        tickSurveys(spaces);
        helper.assertValueEqual(counter.invoke(spaces), count, "unchanged farm is not surveyed again");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void distantBeeAndRoofInvalidate(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos floor = helper.absolutePos(new BlockPos(5, 2, 5));
        level.setBlockAndUpdate(floor, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(floor.offset(3, 1, 0), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(floor.above(5), Blocks.AIR.defaultBlockState());
        var use = new RoomUses.Use(net.minecraft.resources.ResourceLocation.parse("folkways_test:probes"),
            null, List.of(), List.of("test"), "facility", "", List.of("bees", "shelter"), Map.of());
        HousingRooms spaces = new HousingRooms();
        spaces.refreshSpaces(level, Map.of(use, List.of(Set.of(floor))), Set.of());
        tickSurveys(spaces);
        var before = spaces.spacesAt(level, floor.above()).getFirst();
        helper.assertValueEqual(before.criteria().get("bees"), 0, "no hive");
        helper.assertValueEqual(before.criteria().get("shelter"), 0, "open sky");
        level.setBlockAndUpdate(floor.offset(3, 1, 0), Blocks.BEEHIVE.defaultBlockState());
        level.setBlockAndUpdate(floor.above(5), Blocks.STONE.defaultBlockState());
        BlockWatch.flush(level.getServer());
        tickSurveys(spaces);
        helper.assertValueEqual(spaces.spacesAt(level, floor.above()).getFirst().criteria().get("bees"), 4,
            "hive outside original watch");
        helper.runAfterDelay(10, () -> {
            try {
                helper.assertTrue(!level.canSeeSky(floor.above()), "sky light propagated");
                tickSurveys(spaces);
                var after = spaces.spacesAt(level, floor.above()).getFirst();
                helper.assertValueEqual(after.criteria().get("shelter"), 4, "roof above original watch");
                helper.succeed();
            } finally {
                spaces.clear();
            }
        });
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void pastureFence(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        Set<BlockPos> ground = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(2, 0, 2))) {
            ground.add(pos.immutable());
            level.setBlockAndUpdate(pos, Blocks.GRASS_BLOCK.defaultBlockState());
        }
        var pasture = RoomUses.spaces().stream().filter(use -> use.id().getPath().equals("pasture"))
            .findFirst().orElseThrow();
        HousingRooms spaces = new HousingRooms();
        spaces.refreshSpaces(level, Map.of(pasture, List.of(ground)), Set.of());
        tickSurveys(spaces);
        var before = spaces.spacesAt(level, origin.above()).getFirst();
        for (BlockPos pos : ground) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!ground.contains(pos.relative(side))) {
                    level.setBlockAndUpdate(pos.relative(side).above(), Blocks.OAK_FENCE.defaultBlockState());
                }
            }
        }
        BlockWatch.flush(level.getServer());
        tickSurveys(spaces);
        var after = spaces.spacesAt(level, origin.above()).getFirst();
        helper.assertValueEqual(before.criteria().get("enclosure"), 0, "open pasture");
        helper.assertValueEqual(after.criteria().get("enclosure"), 4, "closed pasture");
        helper.succeed();
    }
    private static RoomUses.Use testSpace(String path, String delegation, String... criteria) {
        return new RoomUses.Use(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path), null, List.of(),
            List.of("test"), "facility", delegation, List.of(criteria), Map.of());
    }

    private static HousingRooms surveyed(ServerLevel level, RoomUses.Use use, Set<BlockPos> cells) {
        HousingRooms spaces = new HousingRooms();
        spaces.refreshSpaces(level, Map.of(use, List.of(cells)), Set.of());
        tickSurveys(spaces);
        return spaces;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void spaceGradesMapToExternalLevels(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(2, 2, 2));
        Set<BlockPos> cells = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(1, 0, 1))) {
            cells.add(pos.immutable());
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
        }
        var farmUse = testSpace("farm", "folkways_vanilla:farm", "farmland");
        int[] plots = {0, 2, 4};
        int[] tiers = {0, 2, 4};
        for (int index = 0; index < plots.length; index++) {
            int tilled = 0;
            for (BlockPos ground : cells) {
                level.setBlockAndUpdate(ground,
                    tilled++ < plots[index] ? Blocks.FARMLAND.defaultBlockState() : Blocks.DIRT.defaultBlockState());
            }
            HousingRooms spaces = surveyed(level, farmUse, cells);
            HousingRooms.register(UUID.randomUUID(), spaces);
            try {
                var cached = spaces.spacesAt(level, base.above()).getFirst();
                helper.assertValueEqual(cached.room().grade().tier, tiers[index],
                    "farmland scoring gives tier " + tiers[index]);
                int expectedLevel = FacilityLevels.levelForTier(tiers[index]);
                helper.assertValueEqual(HousingRooms.facilityLevel(level, base.above(), FarmingContent.PLOT),
                    expectedLevel, "tier " + tiers[index] + " maps to external level " + expectedLevel);
            } finally {
                spaces.clear();
            }
        }
        helper.assertValueEqual(FacilityLevels.levelForTier(0), 0, "tier 0 is level 0");
        helper.assertValueEqual(FacilityLevels.levelForTier(2), 1, "tier 2 is level 1");
        helper.assertValueEqual(FacilityLevels.levelForTier(4), 2, "tier 4 is level 2");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void farmGrowthIgnoresOldTier(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(2, 2, 2));
        Set<BlockPos> cells = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(1, 0, 1))) {
            cells.add(pos.immutable());
            level.setBlockAndUpdate(pos, Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(pos.above(5), Blocks.STONE.defaultBlockState());
        }
        BlockPos crop = base.above();
        var wheat = Blocks.WHEAT.defaultBlockState();
        level.setBlockAndUpdate(crop, wheat);
        var farmUse = testSpace("farm", "folkways_vanilla:farm", "farmland");
        HousingRooms spaces = surveyed(level, farmUse, cells);
        HousingRooms.register(UUID.randomUUID(), spaces);
        try {
            helper.assertValueEqual(spaces.spacesAt(level, crop).getFirst().room().grade().tier, 4,
                "the test farm is at the top old tier");
            for (int trial = 0; trial < 200; trial++) {
                NeoForge.EVENT_BUS.post(new CropGrowEvent.Post(level, crop, wheat, wheat));
            }
            helper.assertValueEqual(level.getBlockState(crop).getValue(CropBlock.AGE), 0,
                "the old farm tier no longer grants extra crop growth");
        } finally {
            spaces.clear();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void pastureBreedingIgnoresOldTier(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(2, 2, 2));
        Set<BlockPos> cells = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(1, 0, 1))) {
            cells.add(pos.immutable());
            level.setBlockAndUpdate(pos, Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(pos.above(5), Blocks.STONE.defaultBlockState());
        }
        var pastureUse = testSpace("pasture", "folkways_vanilla:pasture", "grass");
        HousingRooms spaces = surveyed(level, pastureUse, cells);
        HousingRooms.register(UUID.randomUUID(), spaces);
        Sheep sheep = EntityType.SHEEP.create(level);
        sheep.moveTo(base.getX() + 0.5D, base.getY() + 1.0D, base.getZ() + 0.5D, 0.0F, 0.0F);
        sheep.setAge(6000);
        if (!level.addFreshEntity(sheep)) {
            spaces.clear();
            sheep.discard();
            helper.fail("the test sheep could not enter the level");
            return;
        }
        helper.runAfterDelay(2, () -> {
            try {
                helper.assertTrue(spaces.spacesAt(level, sheep.blockPosition()).getFirst().room().grade().tier == 4,
                    "the test pasture is at the top old tier");
                helper.assertTrue(sheep.getAge() >= 5990,
                    "the old pasture tier no longer shortens the breeding cooldown: " + sheep.getAge());
                helper.succeed();
            } finally {
                spaces.clear();
                sheep.discard();
            }
        });
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void mineWork(GameTestHelper helper) throws ReflectiveOperationException {
        var level = helper.getLevel();
        var colony = io.github.izakyl.folkways.core.colony.api.Colonies.mint(level.getServer());
        var living = colony.service(LivingContent.ID, LivingPresence.class).orElseThrow();
        var field = LivingPresence.class.getDeclaredField("rooms");
        field.setAccessible(true);
        var spaces = (HousingRooms) field.get(living);
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        Set<BlockPos> area = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(2, 0, 2))) {
            area.add(pos.immutable());
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos.above(2), Blocks.GLOWSTONE.defaultBlockState());
        }
        level.setBlockAndUpdate(origin, Blocks.RAIL.defaultBlockState());
        var mine = RoomUses.spaces().stream().filter(use -> use.id().getPath().equals("mine")).findFirst().orElseThrow();
        helper.runAfterDelay(5, () -> {
            try {
                io.github.izakyl.folkways.core.world.api.Fields.event(level, "mine-test",
                    new io.github.izakyl.folkways.core.world.api.Fields.Source(
                        io.github.izakyl.folkways.core.world.api.Fields.SAFETY, origin, 4, 8, level.getGameTime(),
                        level.getGameTime() + 100, false));
                spaces.refreshSpaces(level, Map.of(mine, List.of(area)), Set.of(origin));
                tickSurveys(spaces);
                var effects = living.effects(java.util.UUID.randomUUID(), level, origin.east());
                var building = io.github.izakyl.folkways.core.build.BuildContent.VOCATION;
                var workload = io.github.izakyl.folkways.core.work.api.Workload.DIG;
                var stat = io.github.izakyl.folkways.core.effect.Stats.WORK_SPEED;
                helper.assertValueEqual(effects.value(stat, building, workload), 1.0,
                    "digging is no longer faster in the mine");
                helper.assertValueEqual(effects.value(stat, building,
                    io.github.izakyl.folkways.core.work.api.Workload.PLACE), 1.0, "placing is not faster");
                var mineTrade = ResourceLocation.parse("folkways_vanilla:mine");
                helper.assertTrue(effects.value(stat, mineTrade) > 1,
                    "the mine facility still grants its main output bonus");
                helper.succeed();
            } finally {
                colony.raze();
            }
        });
    }

}
