package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.PremiumChance;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class PastureOutputGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PastureOutputGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void milkingRollsTheMainOutputAtLevelZeroBaseline(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6C01L);
        Cow cow = EntityType.COW.create(level);
        Herd herd = new Herd(() -> { }, new PastDay());
        MilkNode node = new MilkNode(WorkSite.on(cow), Stances.WHEREVER, cow.getUUID(), herd,
            Optional.of(facility));
        helper.assertValueEqual(node.spec().facility(), Optional.of(facility),
            "milking work carries the pasture id");
        helper.assertValueEqual(node.spec().doing(), PastureContent.MILKING, "milking activity");
        double chance = QualityRoll.forFacility(new WorkContext(facility, PastureContent.PASTURE,
            Optional.empty(), Optional.of(PastureContent.MILKING), OutputCycle.FIRST).premiumChanceContext(),
            FacilityOutputs.LEVEL_BEFORE_W12, List.of()).chance();
        helper.assertTrue(Math.abs(chance - PremiumChance.DEFAULT_LEVEL_BASELINES.getFirst()) < 1.0E-9D,
            "before W12 facilities roll at the level-0 baseline: " + chance);
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
            helper.assertTrue(QualityRoll.of(chance).eligible(Items.MILK_BUCKET),
                "milk bucket is premium-eligible");
            long premiumSeed = firstSeed(chance, true);
            long ordinarySeed = firstSeed(chance, false);
            level.random.setSeed(premiumSeed);
            Outcome premiumOutcome = node.work(level, worker, cow);
            helper.assertTrue(premiumOutcome instanceof Outcome.Done, "a cow gives milk: " + premiumOutcome);
            List<ItemStack> premiumMade = ((Outcome.Done) premiumOutcome).made();
            helper.assertTrue(premiumMade.size() == 1 && premiumMade.getFirst().is(Items.MILK_BUCKET)
                && premiumMade.getFirst().getCount() == 1, "milking still gives one milk bucket: " + premiumMade);
            helper.assertTrue(QualityApi.is(premiumMade.getFirst(), QualityDefinitions.PREMIUM_ID),
                "seed " + premiumSeed + " rolls premium milk, got " + QualityApi.id(premiumMade.getFirst()));
            level.random.setSeed(ordinarySeed);
            Outcome ordinaryOutcome = node.work(level, worker, cow);
            helper.assertTrue(ordinaryOutcome instanceof Outcome.Done, "a cow gives milk: " + ordinaryOutcome);
            List<ItemStack> ordinaryMade = ((Outcome.Done) ordinaryOutcome).made();
            helper.assertTrue(ordinaryMade.size() == 1 && ordinaryMade.getFirst().is(Items.MILK_BUCKET)
                && ordinaryMade.getFirst().getCount() == 1, "milking still gives one milk bucket: " + ordinaryMade);
            helper.assertTrue(QualityApi.id(ordinaryMade.getFirst()).isEmpty(),
                "seed " + ordinarySeed + " leaves milk ordinary");
        } finally {
            body.mob().discard();
            cow.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void gleaningEggsRollsEveryEggAndKeepsTheTotal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6C02L);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
            boolean found = false;
            for (long seed = 0; seed < 5000 && !found; seed++) {
                ItemEntity drop = new ItemEntity(level, at.getX() + 0.5D, at.getY(), at.getZ() + 0.5D,
                    new ItemStack(Items.EGG, 3));
                level.addFreshEntity(drop);
                Quarry quarry = new Quarry(drop.getUUID(), WorkSite.on(drop), Stances.WHEREVER);
                PenNode.Chore chore = new PenNode.Chore(UUID.randomUUID(), quarry, () -> { }, new PastDay(),
                    Optional.of(facility));
                GleanNode node = new GleanNode(level, chore);
                helper.assertValueEqual(node.spec().facility(), Optional.of(facility),
                    "gleaning work carries the pasture id");
                level.random.setSeed(seed);
                Outcome outcome = node.commit(level, worker);
                helper.assertTrue(outcome instanceof Outcome.Done, "the eggs are gleaned: " + outcome);
                List<ItemStack> made = ((Outcome.Done) outcome).made();
                int total = 0;
                int premium = 0;
                for (ItemStack stack : made) {
                    helper.assertTrue(stack.is(Items.EGG), "only eggs come from the drop: " + stack);
                    total += stack.getCount();
                    if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                        premium += stack.getCount();
                    } else {
                        helper.assertTrue(QualityApi.id(stack).isEmpty(), "ordinary eggs carry no quality");
                    }
                }
                helper.assertValueEqual(total, 3, "three lying eggs stay three eggs");
                helper.assertTrue(drop.isRemoved() || !drop.isAlive(), "the gleaned drop is gone");
                if (premium > 0 && premium < total) {
                    found = true;
                    helper.assertTrue(made.size() >= 2, "mixed eggs are split into quality stacks");
                }
            }
            helper.assertTrue(found, "some seed gleans a mixed-quality egg drop");
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2),
                item -> item.isAlive() && item.getItem().is(Items.EGG)).isEmpty(),
                "gleaning leaves no duplicate eggs");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void apiaryBottleIsPremiumAtTheRollAndCombStaysOrdinary(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6C03L);
        double chance = QualityRoll.forFacility(new WorkContext(facility, PastureContent.APIARY,
            Optional.empty(), Optional.of(PastureContent.HARVESTING_HONEY), OutputCycle.FIRST)
            .premiumChanceContext(), FacilityOutputs.LEVEL_BEFORE_W12, List.of()).chance();
        long premiumSeed = firstSeed(chance, true);
        BlockPos hive = placeHive(helper);
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            ApiaryHarvestNode bottle = new ApiaryHarvestNode(WorldPos.of(level, hive),
                Stances.at(level, hive.east()), true, new PastDay(), () -> { }, Optional.of(facility));
            helper.assertValueEqual(bottle.spec().facility(), Optional.of(facility),
                "apiary work carries the apiary id");
            SimpleContainer pack = new SimpleContainer(new ItemStack(Items.GLASS_BOTTLE, 2));
            Worker worker = TestWorker.of(body).pack(pack).effects(Effects.NONE)
                .held(need -> new ItemStack(Items.SHEARS));
            level.random.setSeed(premiumSeed);
            Outcome outcome = Commit.run(level, bottle, worker);
            helper.assertTrue(outcome instanceof Outcome.Done, "a smoked full hive gives honey: " + outcome);
            List<ItemStack> made = ((Outcome.Done) outcome).made();
            helper.assertTrue(made.size() == 1 && made.getFirst().is(Items.HONEY_BOTTLE)
                && made.getFirst().getCount() == 1, "bottle harvest gives one honey bottle: " + made);
            helper.assertTrue(QualityApi.is(made.getFirst(), QualityDefinitions.PREMIUM_ID),
                "the premium seed makes the honey bottle premium");
            helper.assertValueEqual(pack.countItem(Items.GLASS_BOTTLE), 1, "one bottle is spent");

            hive = placeHive(helper);
            ApiaryHarvestNode comb = new ApiaryHarvestNode(WorldPos.of(level, hive),
                Stances.at(level, hive.east()), false, new PastDay(), () -> { }, Optional.of(facility));
            helper.assertValueEqual(comb.spec().facility(), Optional.of(facility),
                "comb work carries the apiary id");
            level.random.setSeed(premiumSeed);
            Outcome combed = Commit.run(level, comb, worker);
            helper.assertTrue(combed instanceof Outcome.Done, "a smoked full hive gives comb: " + combed);
            List<ItemStack> combMade = ((Outcome.Done) combed).made();
            helper.assertTrue(combMade.size() == 1 && combMade.getFirst().is(Items.HONEYCOMB)
                && combMade.getFirst().getCount() == 3, "comb harvest gives three honeycomb: " + combMade);
            helper.assertTrue(QualityApi.id(combMade.getFirst()).isEmpty(),
                "honeycomb is not premium-eligible");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void shearingWoolStaysOrdinaryEvenOnAPremiumSeed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6C04L);
        Sheep sheep = EntityType.SHEEP.create(level);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        sheep.moveTo(at.getX(), at.getY(), at.getZ());
        PenNode.Chore chore = new PenNode.Chore(UUID.randomUUID(),
            new Quarry(sheep.getUUID(), WorkSite.on(sheep), Stances.WHEREVER), () -> { }, new PastDay(),
            Optional.of(facility));
        ShearNode node = new ShearNode(chore);
        helper.assertValueEqual(node.spec().facility(), Optional.of(facility),
            "shearing work carries the pasture id");
        double chance = QualityRoll.forFacility(new WorkContext(facility, PastureContent.PASTURE,
            Optional.empty(), Optional.of(PastureContent.SHEARING), OutputCycle.FIRST).premiumChanceContext(),
            FacilityOutputs.LEVEL_BEFORE_W12, List.of()).chance();
        long premiumSeed = firstSeed(chance, true);
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(new ItemStack(Items.SHEARS)))
                .effects(Effects.NONE).held(need -> new ItemStack(Items.SHEARS));
            level.random.setSeed(premiumSeed);
            Outcome outcome = node.work(level, worker, sheep);
            helper.assertTrue(outcome instanceof Outcome.Done, "a woolly sheep is shorn: " + outcome);
            int total = 0;
            for (ItemStack stack : ((Outcome.Done) outcome).made()) {
                helper.assertTrue(stack.is(ItemTags.WOOL), "only wool comes off the sheep: " + stack);
                helper.assertTrue(QualityApi.id(stack).isEmpty(), "wool is not premium-eligible");
                total += stack.getCount();
            }
            helper.assertTrue(total >= 1, "shearing still drops wool");
        } finally {
            body.mob().discard();
            sheep.discard();
        }
        helper.succeed();
    }

    private static BlockPos placeHive(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos hive = helper.absolutePos(new BlockPos(2, 3, 2));
        level.setBlockAndUpdate(hive.below(3), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(hive.below(2), Blocks.CAMPFIRE.defaultBlockState());
        level.setBlockAndUpdate(hive.below(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(hive, Blocks.BEEHIVE.defaultBlockState()
            .setValue(BeehiveBlock.HONEY_LEVEL, 5));
        return hive;
    }

    private static long firstSeed(double chance, boolean premium) {
        for (long seed = 0; seed < 100000L; seed++) {
            boolean hit = RandomSource.create(seed).nextDouble() < chance;
            if (hit == premium) {
                return seed;
            }
        }
        throw new AssertionError("no seed with premium=" + premium + " for chance " + chance);
    }
}
