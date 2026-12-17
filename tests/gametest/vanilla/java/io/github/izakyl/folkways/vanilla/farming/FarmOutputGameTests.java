package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmOutputGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmOutputGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void fieldScanAttachesZoneFacilityToHarvestWork(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(1, 1, 1));
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos cell : BlockPos.betweenClosed(ground, ground.offset(2, 0, 2))) {
            level.setBlockAndUpdate(cell, Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(cell.above(), Blocks.AIR.defaultBlockState());
            cells.add(cell.immutable());
        }
        BlockPos base = ground.above();
        level.setBlockAndUpdate(base, Blocks.SWEET_BERRY_BUSH.defaultBlockState()
            .setValue(SweetBerryBushBlock.AGE, 3));
        Crop crop = Crop.of(level, ground, ResourceLocation.withDefaultNamespace("sweet_berry_bush"))
            .orElseThrow();
        Field field = new Field(crop, Tillage.Clearing.ALL, WorldPos.of(level, ground), () -> { },
            new PastDay());
        try {
            var zone = FieldChoresGameTests.zone(level, cells);
            field.scan(level, zone, crop, 1);
            field.settle(1);
            List<Grown> goals = new ArrayList<>();
            field.chores().forEach(chores -> chores.goals(level, goals));
            List<Node> harvests = goals.stream().flatMap(goal -> goal.nodes().stream())
                .filter(node -> node.spec().doing().equals(FarmingContent.HARVESTING)).toList();
            helper.assertFalse(harvests.isEmpty(), "a full berry bush offers harvest work");
            for (Node harvest : harvests) {
                helper.assertValueEqual(harvest.spec().facility(), Optional.of(zone.id()),
                    "harvest work carries the zone facility id from the field scan");
            }
        } finally {
            field.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void berryHarvestRollsEachBerryWithoutExtraDrops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        level.setBlockAndUpdate(ground, Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(base, Blocks.SWEET_BERRY_BUSH.defaultBlockState()
            .setValue(SweetBerryBushBlock.AGE, 3));
        Crop crop = Crop.of(level, ground, ResourceLocation.withDefaultNamespace("sweet_berry_bush"))
            .orElseThrow();
        UUID facility = new UUID(0L, 0x6B01L);
        FieldChores chores = new FieldChores("harvest", HarvestNode::new, () -> { }, new PastDay(),
            cell -> Optional.of(facility));
        Job job = new Job(WorldPos.of(level, ground), List.of(base), Stances.WHEREVER, ground);
        Body body = PersonBody.RESIDENT.get().create(level);
        body.mob().setPos(ground.getCenter());
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
            List<ItemStack> mixed = null;
            int mixedPremium = 0;
            for (long seed = 0; seed < 5000 && mixed == null; seed++) {
                level.setBlockAndUpdate(base, Blocks.SWEET_BERRY_BUSH.defaultBlockState()
                    .setValue(SweetBerryBushBlock.AGE, 3));
                level.random.setSeed(seed);
                FarmNode.Chore chore = new FarmNode.Chore(UUID.randomUUID(), crop, job, chores,
                    Optional.of(facility));
                Outcome outcome = Commit.run(level, new HarvestNode(chore), worker);
                helper.assertTrue(outcome instanceof Outcome.Done, "the full bush is picked: " + outcome);
                List<ItemStack> made = ((Outcome.Done) outcome).made();
                int total = 0;
                int premium = 0;
                for (ItemStack stack : made) {
                    helper.assertTrue(stack.is(Items.SWEET_BERRIES), "only berries come from the bush");
                    total += stack.getCount();
                    if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                        premium += stack.getCount();
                    } else {
                        helper.assertTrue(QualityApi.id(stack).isEmpty(), "ordinary berries carry no quality");
                    }
                }
                helper.assertTrue(total >= 2 && total <= 3, "a full bush gives two or three berries: " + made);
                if (premium > 0 && premium < total) {
                    mixed = made;
                    mixedPremium = premium;
                }
            }
            helper.assertTrue(mixed != null, "some seed makes a mixed-quality berry harvest");
            helper.assertTrue(mixed.size() >= 2, "mixed berries are split into quality stacks");
            helper.assertTrue(mixedPremium > 0, "mixed berries keep their premium units");
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(base).inflate(2),
                item -> item.getItem().is(Items.SWEET_BERRIES)).isEmpty(),
                "picking leaves no duplicate berry drops");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void wheatHarvestRollsUnitsAndKeepsVanillaDropCounts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
        Crop crop = Crop.of(level, ground, ResourceLocation.withDefaultNamespace("wheat")).orElseThrow();
        UUID facility = new UUID(0L, 0x6B02L);
        FieldChores chores = new FieldChores("harvest", HarvestNode::new, () -> { }, new PastDay(),
            cell -> Optional.of(facility));
        Job job = new Job(WorldPos.of(level, ground), List.of(base), Stances.WHEREVER, ground);
        Body body = PersonBody.RESIDENT.get().create(level);
        body.mob().setPos(ground.getCenter());
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
            List<ItemStack> mixed = null;
            int mixedPremium = 0;
            int mixedTotal = 0;
            for (long seed = 0; seed < 5000 && mixed == null; seed++) {
                level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
                level.setBlockAndUpdate(base, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
                level.random.setSeed(seed);
                FarmNode.Chore chore = new FarmNode.Chore(UUID.randomUUID(), crop, job, chores,
                    Optional.of(facility));
                Outcome outcome = Commit.run(level, new HarvestNode(chore), worker);
                helper.assertTrue(outcome instanceof Outcome.Done, "ripe wheat is harvested: " + outcome);
                List<ItemStack> made = ((Outcome.Done) outcome).made();
                int wheat = 0;
                int seeds = 0;
                int premium = 0;
                for (ItemStack stack : made) {
                    helper.assertTrue(stack.is(Items.WHEAT) || stack.is(Items.WHEAT_SEEDS),
                        "ripe wheat drops its wheat and seeds: " + stack);
                    if (stack.is(Items.WHEAT)) {
                        wheat += stack.getCount();
                    } else {
                        seeds += stack.getCount();
                    }
                    if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                        premium += stack.getCount();
                    } else {
                        helper.assertTrue(QualityApi.id(stack).isEmpty(), "ordinary drops carry no quality");
                    }
                }
                helper.assertValueEqual(wheat, 1, "one ripe wheat gives one wheat item");
                helper.assertTrue(seeds >= 1 && seeds <= 4, "seeds stay within vanilla 1..4: " + seeds);
                if (premium > 0 && premium < wheat + seeds) {
                    mixed = made;
                    mixedPremium = premium;
                    mixedTotal = wheat + seeds;
                }
            }
            helper.assertTrue(mixed != null, "some seed makes a mixed-quality wheat harvest");
            helper.assertTrue(mixed.size() >= 2, "mixed wheat drops are split into quality stacks");
            helper.assertTrue(mixedPremium > 0 && mixedPremium < mixedTotal,
                "mixed wheat drops keep both qualities");
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(base).inflate(2),
                item -> item.getItem().is(Items.WHEAT) || item.getItem().is(Items.WHEAT_SEEDS)).isEmpty(),
                "harvesting leaves no duplicate ground drops");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void fellingLogsSettleThroughTheFarmWithoutQualityOrExtraDrops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(1, 1, 1));
        List<BlockPos> logs = List.of(base, base.above(), base.above(2));
        logs.forEach(at -> level.setBlock(at, Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_CLIENTS));
        Crop crop = Crop.of(level, base, ResourceLocation.withDefaultNamespace("oak_sapling")).orElseThrow();
        UUID facility = new UUID(0L, 0x6B03L);
        Job job = new Job(WorldPos.of(level, base), logs, List.of(), Stances.WHEREVER, base);
        FieldChores chores = new FieldChores("fell", FellNode::new, () -> { }, new PastDay(),
            cell -> Optional.of(facility));
        FarmNode.Chore chore = new FarmNode.Chore(UUID.randomUUID(), crop, job, chores, Optional.of(facility));
        FellNode node = new FellNode(chore);
        helper.assertValueEqual(node.spec().facility(), Optional.of(facility), "felling work carries the id");
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE)
                .held(need -> new ItemStack(Items.IRON_AXE));
            level.random.setSeed(123456L);
            Outcome outcome = Commit.run(level, node, worker);
            helper.assertTrue(outcome instanceof Outcome.Done, "the resident fells the logs: " + outcome);
            int count = 0;
            for (ItemStack stack : ((Outcome.Done) outcome).made()) {
                helper.assertTrue(stack.is(Items.OAK_LOG), "only logs come from the trunk: " + stack);
                helper.assertTrue(QualityApi.id(stack).isEmpty(), "oak logs are not premium-eligible");
                count += stack.getCount();
            }
            helper.assertValueEqual(count, 3, "three logs stay three logs");
            logs.forEach(at -> helper.assertTrue(level.getBlockState(at).isAir(), "the log block is removed"));
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class,
                new AABB(base).expandTowards(0, 4, 0).inflate(2),
                item -> item.getItem().is(Items.OAK_LOG)).isEmpty(),
                "felling leaves no duplicate log drops");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }
}
