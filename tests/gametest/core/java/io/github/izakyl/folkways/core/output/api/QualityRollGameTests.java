package io.github.izakyl.folkways.core.output.api;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.quality.api.QualityTally;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysCoreMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class QualityRollGameTests {

    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("folkways_core", "fake_farm");
    private static final UUID FACILITY = new UUID(0L, 0x95L);

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(QualityRollGameTests.class);
    }

    private static WorkContext context() {
        return new WorkContext(FACILITY, TYPE, new OutputCycle(6));
    }

    private static OutputBatch settleWheat(int count) {
        OutputProfile profile = new OutputProfile(ResourceLocation.fromNamespaceAndPath("folkways_core", "quality_roll"),
            1, 0.0D, List.of(new OutputProfile.Entry(Items.WHEAT, 1, count, count, false)));
        return FacilityOutput.settle(profile, context(), List.of(), RandomSource.create(11L));
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void qualityRollSplitsBatchIntoOrdinaryAndPremiumStacks(GameTestHelper helper) {
        OutputBatch plain = settleWheat(20);
        OutputBatch rolled = plain.roll(QualityRoll.of(0.5D), RandomSource.create(20261217L));
        QualityTally tally = rolled.qualityTally();
        helper.assertTrue(tally.total() == plain.totalUnits(), "rolling keeps the unit total");
        helper.assertTrue(tally.premium() > 0 && tally.ordinary() > 0,
            "a 50% roll over twenty units produces both ordinary and premium units");
        helper.assertTrue(rolled.totalUnits() == 20, "the rolled batch still has twenty units");

        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.CHEST);
        BlockPos absolute = helper.absolutePos(at);
        FacilityOutput.Delivery delivery = FacilityOutput.deliver(helper.getLevel(), absolute, rolled);
        helper.assertTrue(delivery.complete(), "the chest takes the whole batch");
        helper.assertTrue(delivery.units() == plain.totalUnits(), "delivered units equal the plain total");

        Container chest = Containers.at(helper.getLevel(), absolute).orElseThrow();
        int premium = 0;
        int ordinary = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            helper.assertTrue(stack.is(Items.WHEAT), "only wheat reaches the chest");
            if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                premium += stack.getCount();
            } else {
                helper.assertTrue(QualityApi.id(stack).isEmpty(), "ordinary stacks have no quality component");
                ordinary += stack.getCount();
            }
        }
        helper.assertTrue(premium > 0 && ordinary > 0, "the chest holds both ordinary and premium stacks");
        helper.assertTrue(premium == tally.premium(), "stored premium units match the roll tally");
        helper.assertTrue(ordinary == tally.ordinary(), "stored ordinary units match the roll tally");
        helper.assertTrue(premium + ordinary == plain.totalUnits(), "stored units equal the plain total");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void zeroChanceRollLeavesDeliveredStacksOrdinary(GameTestHelper helper) {
        OutputBatch plain = settleWheat(9);
        OutputBatch rolled = plain.roll(QualityRoll.of(0.0D), RandomSource.create(5L));
        helper.assertTrue(rolled.equals(plain), "a zero chance roll leaves the batch unchanged");
        BlockPos at = new BlockPos(1, 2, 2);
        helper.setBlock(at, Blocks.CHEST);
        BlockPos absolute = helper.absolutePos(at);
        FacilityOutput.Delivery delivery = FacilityOutput.deliver(helper.getLevel(), absolute, rolled);
        helper.assertTrue(delivery.complete(), "the chest takes the whole batch");
        Container chest = Containers.at(helper.getLevel(), absolute).orElseThrow();
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            total += stack.getCount();
            helper.assertTrue(QualityApi.id(stack).isEmpty(), "zero chance leaves every stack ordinary");
        }
        helper.assertTrue(total == 9, "the chest holds all nine units");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void rolledStacksKeepQualityThroughSaveAndReload(GameTestHelper helper) {
        OutputBatch rolled = settleWheat(20).roll(QualityRoll.of(0.5D), RandomSource.create(20261217L));
        BlockPos at = new BlockPos(2, 2, 2);
        helper.setBlock(at, Blocks.CHEST);
        BlockPos absolute = helper.absolutePos(at);
        FacilityOutput.Delivery delivery = FacilityOutput.deliver(helper.getLevel(), absolute, rolled);
        helper.assertTrue(delivery.complete(), "the chest takes the whole batch");
        Container chest = Containers.at(helper.getLevel(), absolute).orElseThrow();
        var registries = helper.getLevel().registryAccess();
        int total = 0;
        int premium = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            Tag saved = stack.save(registries);
            ItemStack loaded = ItemStack.parse(registries, saved).orElseThrow();
            helper.assertTrue(loaded.getCount() == stack.getCount(), "saved stacks keep their count");
            helper.assertTrue(QualityApi.id(loaded).equals(QualityApi.id(stack)), "saved stacks keep their quality");
            helper.assertTrue(ItemStack.isSameItemSameComponents(loaded, stack),
                "saved stacks match the stored components");
            total += loaded.getCount();
            if (QualityApi.is(loaded, QualityDefinitions.PREMIUM_ID)) {
                premium += loaded.getCount();
            }
        }
        QualityTally tally = rolled.qualityTally();
        helper.assertTrue(total == 20, "reloaded stacks add up to the batch total");
        helper.assertTrue(premium == tally.premium(), "reloaded premium count matches the roll");
        helper.assertTrue(tally.premium() > 0 && tally.premium() < 20, "the roll mixed both qualities");
        helper.succeed();
    }
}
