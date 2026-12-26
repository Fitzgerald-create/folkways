package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Premium-first sowing keeps the two crop shapes apart: a crop whose harvested product is its seed (carrot, potato)
 * spends a premium-marked product stack, while a crop with its own seed item (wheat, beetroot) spends a
 * premium-marked seed stack. Both fall back to ordinary goods when no premium one is offered, and both spend only
 * their own shape's goods.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class CropPlanPremiumSowingGameTests {

    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");
    private static final ResourceLocation POTATOES = ResourceLocation.withDefaultNamespace("potatoes");
    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation BEETROOTS = ResourceLocation.withDefaultNamespace("beetroots");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(CropPlanPremiumSowingGameTests.class);
    }

    private static ItemStack premium(ItemStack stack) {
        QualityApi.declarePremiumOutput(stack);
        return stack;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void premiumSowingSeparatesProductIsSeedFromSeparateSeedCrops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(2, 1, 2));
        Crop carrot = Crop.of(level, at, CARROTS).orElseThrow();
        Crop potato = Crop.of(level, at, POTATOES).orElseThrow();
        Crop wheat = Crop.of(level, at, WHEAT).orElseThrow();
        Crop beetroot = Crop.of(level, at, BEETROOTS).orElseThrow();

        helper.assertTrue(PremiumSowing.produceIsSeed(carrot), "carrots are a product-is-seed crop");
        helper.assertTrue(PremiumSowing.produceIsSeed(potato), "potatoes are a product-is-seed crop");
        helper.assertFalse(PremiumSowing.produceIsSeed(wheat), "wheat has a separate seed item");
        helper.assertFalse(PremiumSowing.produceIsSeed(beetroot), "beetroot has a separate seed item");

        // Product-is-seed shape: a premium-marked product stack is spent before an ordinary product stack.
        ItemStack ordinaryCarrot = new ItemStack(Items.CARROT);
        ItemStack premiumCarrot = premium(new ItemStack(Items.CARROT));
        helper.assertTrue(PremiumSowing.choose(carrot, List.of(ordinaryCarrot, premiumCarrot), true)
            == premiumCarrot, "a product-is-seed crop spends the premium-marked product stack first");
        helper.assertTrue(PremiumSowing.choose(carrot, List.of(ordinaryCarrot), true) == ordinaryCarrot,
            "a product-is-seed crop falls back to the ordinary product when none is premium");
        helper.assertTrue(PremiumSowing.choose(carrot, List.of(ordinaryCarrot, premiumCarrot), false)
            == ordinaryCarrot, "with premium-first off the ordinary product stays first");
        ItemStack premiumSeeds = premium(new ItemStack(Items.WHEAT_SEEDS));
        helper.assertTrue(PremiumSowing.choose(carrot, List.of(premiumSeeds, ordinaryCarrot), true)
            == ordinaryCarrot, "a product-is-seed crop never spends a separate seed item");

        ItemStack ordinaryPotato = new ItemStack(Items.POTATO);
        ItemStack premiumPotato = premium(new ItemStack(Items.POTATO));
        helper.assertTrue(PremiumSowing.choose(potato, List.of(ordinaryPotato, premiumPotato), true)
            == premiumPotato, "potatoes spend a premium-marked potato first");

        // Separate-seed shape: a premium-marked seed item stack is spent before an ordinary seed stack.
        ItemStack ordinarySeeds = new ItemStack(Items.WHEAT_SEEDS);
        ItemStack premiumWheatSeeds = premium(new ItemStack(Items.WHEAT_SEEDS));
        ItemStack premiumWheat = premium(new ItemStack(Items.WHEAT));
        helper.assertTrue(PremiumSowing.choose(wheat, List.of(ordinarySeeds, premiumWheatSeeds), true)
            == premiumWheatSeeds, "a separate-seed crop spends the premium-marked seed stack first");
        helper.assertTrue(PremiumSowing.choose(wheat, List.of(ordinarySeeds, premiumWheat), true)
            == ordinarySeeds, "a separate-seed crop ignores premium produce and spends its seed item");
        helper.assertTrue(PremiumSowing.choose(wheat, List.of(premiumWheat, ordinarySeeds, premiumWheatSeeds),
            true) == premiumWheatSeeds, "premium produce never stands in for a separate seed");
        helper.assertTrue(PremiumSowing.choose(wheat, List.of(ordinarySeeds), true) == ordinarySeeds,
            "a separate-seed crop falls back to the ordinary seed when none is premium");
        helper.assertTrue(PremiumSowing.choose(wheat, List.of(ordinarySeeds, premiumWheatSeeds), false)
            == ordinarySeeds, "with premium-first off the ordinary seed stays first");

        ItemStack ordinaryBeetrootSeeds = new ItemStack(Items.BEETROOT_SEEDS);
        ItemStack premiumBeetrootSeeds = premium(new ItemStack(Items.BEETROOT_SEEDS));
        helper.assertTrue(PremiumSowing.choose(beetroot, List.of(ordinaryBeetrootSeeds, premiumBeetrootSeeds),
            true) == premiumBeetrootSeeds, "beetroot spends a premium-marked beetroot seed first");

        // Replant order follows the same two shapes.
        List<ItemStack> carrotTaken = List.of(ordinaryCarrot, new ItemStack(Items.WHEAT), premiumCarrot);
        List<ItemStack> carrotOrder = PremiumSowing.replantOrder(carrot, carrotTaken, true);
        helper.assertTrue(carrotOrder.get(0) == premiumCarrot && carrotOrder.get(1) == ordinaryCarrot,
            "replanting product-is-seed crops tries the premium product first");
        List<ItemStack> wheatTaken = List.of(premiumWheat, ordinarySeeds, premiumWheatSeeds);
        List<ItemStack> wheatOrder = PremiumSowing.replantOrder(wheat, wheatTaken, true);
        helper.assertTrue(wheatOrder.get(0) == premiumWheatSeeds && wheatOrder.get(1) == premiumWheat
            && wheatOrder.get(2) == ordinarySeeds,
            "replanting separate-seed crops tries the premium seed first and keeps the rest in order");
        helper.assertTrue(PremiumSowing.replantOrder(wheat, wheatTaken, false) == wheatTaken,
            "with premium-first off replant order is unchanged");
        helper.succeed();
    }

    private static void till(ServerLevel level, BlockPos ground) {
        level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
    }

    private static PlantNode plantNode(ServerLevel level, BlockPos ground, Crop crop, boolean preferPremium) {
        Job job = new Job(WorldPos.of(level, ground), List.of(ground), List.of(), Stances.WHEREVER, ground, ground,
            "", "", CropPlan.Kind.SINGLE, preferPremium);
        FieldChores chores = new FieldChores("plant", PlantNode::new, () -> { }, new PastDay());
        chores.settle(crop, List.of(job), Set.of(ground));
        return new PlantNode(new FarmNode.Chore(UUID.randomUUID(), crop, job, chores));
    }

    private static HarvestNode harvestNode(ServerLevel level, BlockPos ground, Crop crop, boolean preferPremium) {
        Job job = new Job(WorldPos.of(level, ground), List.of(ground.above()), List.of(), Stances.WHEREVER, ground, ground,
            "", "", CropPlan.Kind.SINGLE, preferPremium);
        FieldChores chores = new FieldChores("harvest", HarvestNode::new, () -> { }, new PastDay());
        return new HarvestNode(new FarmNode.Chore(UUID.randomUUID(), crop, job, chores));
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void replantWritesAndClearsPremiumSownMarksOnItsOwn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos premiumGround = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos plainGround = helper.absolutePos(new BlockPos(4, 1, 2));
        BlockPos wheatGround = helper.absolutePos(new BlockPos(6, 1, 2));
        till(level, premiumGround);
        till(level, plainGround);
        till(level, wheatGround);
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            TestWorker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
            Crop carrots = Crop.of(level, premiumGround, CARROTS).orElseThrow();
            HarvestNode carrotHarvest = harvestNode(level, premiumGround, carrots, true);

            // Product-is-seed crop: the premium product in the harvest drops is replanted and the cell is marked.
            BlockPos premiumBase = premiumGround.above();
            ItemStack ordinaryCarrot = new ItemStack(Items.CARROT);
            ItemStack premiumCarrot = premium(new ItemStack(Items.CARROT));
            Optional<WorkNoise> planted = carrotHarvest.replant(level, worker, premiumBase,
                List.of(ordinaryCarrot, premiumCarrot));
            helper.assertTrue(planted.isPresent(), "replanting consumes a harvested product");
            helper.assertTrue(level.getBlockState(premiumBase).is(Blocks.CARROTS),
                "a carrot stands in the replanted cell");
            helper.assertTrue(premiumCarrot.isEmpty() && ordinaryCarrot.getCount() == 1,
                "the premium carrot is taken for the replant and the ordinary one is kept");
            helper.assertTrue(CropCare.refresh(level).isPremiumSown(premiumBase),
                "replanting a premium product records the premium-sown mark");

            // An ordinary product replanted over a marked cell clears the mark again.
            BlockPos plainBase = plainGround.above();
            CropCare.refresh(level).markPremiumSown(plainBase, true);
            ItemStack plainCarrot = new ItemStack(Items.CARROT);
            Optional<WorkNoise> cleared = carrotHarvest.replant(level, worker, plainBase, List.of(plainCarrot));
            helper.assertTrue(cleared.isPresent() && level.getBlockState(plainBase).is(Blocks.CARROTS),
                "the ordinary carrot is replanted");
            helper.assertTrue(plainCarrot.isEmpty(), "the ordinary carrot is spent");
            helper.assertFalse(CropCare.refresh(level).isPremiumSown(plainBase),
                "replanting an ordinary product clears the premium-sown mark");

            // A separate-seed crop spends its premium seed but never carries the product-is-seed mark.
            BlockPos wheatBase = wheatGround.above();
            Crop wheat = Crop.of(level, wheatGround, WHEAT).orElseThrow();
            HarvestNode wheatHarvest = harvestNode(level, wheatGround, wheat, true);
            ItemStack premiumSeeds = premium(new ItemStack(Items.WHEAT_SEEDS));
            ItemStack grain = new ItemStack(Items.WHEAT);
            Optional<WorkNoise> sown = wheatHarvest.replant(level, worker, wheatBase, List.of(grain, premiumSeeds));
            helper.assertTrue(sown.isPresent() && level.getBlockState(wheatBase).is(Blocks.WHEAT),
                "wheat is replanted from its harvested seed");
            helper.assertTrue(premiumSeeds.isEmpty() && grain.getCount() == 1,
                "replanting wheat spends the premium seed first and keeps the grain");
            helper.assertFalse(CropCare.refresh(level).isPremiumSown(wheatBase),
                "a separate-seed crop never records the premium-sown mark");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void plantingSpendsPremiumSeedFirstThroughCommitForBothShapes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos carrotGround = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos wheatGround = helper.absolutePos(new BlockPos(4, 1, 2));
        BlockPos ordinaryGround = helper.absolutePos(new BlockPos(6, 1, 2));
        till(level, carrotGround);
        till(level, wheatGround);
        till(level, ordinaryGround);

        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            // Product-is-seed crop: the pack holds ordinary carrots first and premium carrots second.
            Crop carrot = Crop.of(level, carrotGround, CARROTS).orElseThrow();
            SimpleContainer carrotPack = new SimpleContainer(9);
            carrotPack.setItem(0, new ItemStack(Items.CARROT));
            carrotPack.setItem(1, premium(new ItemStack(Items.CARROT)));
            TestWorker carrotWorker = TestWorker.of(body).pack(carrotPack).effects(Effects.NONE);
            body.mob().setPos(carrotGround.getX() + .5, carrotGround.getY() + 1, carrotGround.getZ() + .5);
            PlantNode carrotNode = plantNode(level, carrotGround, carrot, true);
            helper.assertTrue(Commit.run(level, carrotNode, carrotWorker) instanceof Outcome.Done,
                "the carrot plan plants its seed: " + carrotGround);
            helper.assertTrue(level.getBlockState(carrotGround.above()).is(Blocks.CARROTS),
                "a carrot is sown in the cell");
            helper.assertTrue(carrotPack.getItem(0).getCount() == 1
                && !QualityApi.is(carrotPack.getItem(0), QualityDefinitions.PREMIUM_ID),
                "the ordinary carrot stays when a premium product was spent first");
            helper.assertTrue(carrotPack.getItem(1).isEmpty(),
                "the premium carrot was spent as the seed");

            // Separate-seed crop: the pack holds ordinary wheat seeds first and premium wheat seeds second.
            Crop wheat = Crop.of(level, wheatGround, WHEAT).orElseThrow();
            SimpleContainer wheatPack = new SimpleContainer(9);
            wheatPack.setItem(0, new ItemStack(Items.WHEAT_SEEDS));
            wheatPack.setItem(1, premium(new ItemStack(Items.WHEAT_SEEDS)));
            TestWorker wheatWorker = TestWorker.of(body).pack(wheatPack).effects(Effects.NONE);
            body.mob().setPos(wheatGround.getX() + .5, wheatGround.getY() + 1, wheatGround.getZ() + .5);
            PlantNode wheatNode = plantNode(level, wheatGround, wheat, true);
            helper.assertTrue(Commit.run(level, wheatNode, wheatWorker) instanceof Outcome.Done,
                "the wheat plan plants its seed: " + wheatGround);
            helper.assertTrue(level.getBlockState(wheatGround.above()).is(Blocks.WHEAT),
                "wheat is sown in the cell");
            helper.assertTrue(wheatPack.getItem(0).getCount() == 1
                && !QualityApi.is(wheatPack.getItem(0), QualityDefinitions.PREMIUM_ID),
                "the ordinary seed stays when a premium seed was spent first");
            helper.assertTrue(wheatPack.getItem(1).isEmpty(),
                "the premium seed was spent as the seed");

            // With premium-first off the first matching stack is spent as before, leaving the premium one alone.
            Crop plainCarrot = Crop.of(level, ordinaryGround, CARROTS).orElseThrow();
            SimpleContainer plainPack = new SimpleContainer(9);
            plainPack.setItem(0, new ItemStack(Items.CARROT));
            plainPack.setItem(1, premium(new ItemStack(Items.CARROT)));
            TestWorker plainWorker = TestWorker.of(body).pack(plainPack).effects(Effects.NONE);
            body.mob().setPos(ordinaryGround.getX() + .5, ordinaryGround.getY() + 1,
                ordinaryGround.getZ() + .5);
            PlantNode plainNode = plantNode(level, ordinaryGround, plainCarrot, false);
            helper.assertTrue(Commit.run(level, plainNode, plainWorker) instanceof Outcome.Done,
                "a plan without premium-first still plants: " + ordinaryGround);
            helper.assertTrue(plainPack.getItem(0).isEmpty(),
                "with premium-first off the first matching ordinary stack is spent");
            helper.assertTrue(QualityApi.is(plainPack.getItem(1), QualityDefinitions.PREMIUM_ID),
                "with premium-first off the premium stack is left alone");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }
}
