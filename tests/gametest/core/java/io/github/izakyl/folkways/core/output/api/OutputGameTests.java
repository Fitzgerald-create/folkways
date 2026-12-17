package io.github.izakyl.folkways.core.output.api;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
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
public final class OutputGameTests {

    private static final ResourceLocation FAKE_TYPE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "fake_farm");
    private static final ResourceLocation FAKE_PROFILE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "fake_farm");
    private static final ResourceLocation FAKE_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "testing");
    private static final UUID FACILITY = new UUID(0L, 0xf4L);

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(OutputGameTests.class);
    }

    private static final class FakeSource implements OutputSource {
        @Override
        public ResourceLocation facilityType() {
            return FAKE_TYPE;
        }

        @Override
        public Optional<ResourceLocation> profile(WorkContext context) {
            return Optional.of(FAKE_PROFILE);
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void fakeFacilityCycleDeliversToContainer(GameTestHelper helper) {
        OutputProfile profile = OutputProfiles.required(FAKE_PROFILE);
        helper.assertTrue(profile.rolls() == 2, "the data-pack profile loads with its rolls");
        WorkContext context = new WorkContext(FACILITY, FAKE_TYPE, new OutputCycle(4));
        OutputBatch first = FacilityOutput.settle(new FakeSource(), context, List.of(),
            RandomSource.create(20261217L)).orElseThrow();
        OutputBatch repeat = FacilityOutput.settle(new FakeSource(), context, List.of(),
            RandomSource.create(20261217L)).orElseThrow();
        helper.assertTrue(first.equals(repeat), "a fixed seed settles the same batch");
        helper.assertTrue(first.totalUnits() >= 2 && first.totalUnits() <= 8,
            "two rolls stay inside the profile ranges");
        for (OutputBatch.Unit unit : first.units()) {
            helper.assertTrue(unit.item() == Items.WHEAT || unit.item() == Items.CARROT,
                "only listed entries appear");
        }
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.CHEST);
        BlockPos absolute = helper.absolutePos(at);
        FacilityOutput.Delivery delivery = FacilityOutput.deliver(helper.getLevel(), absolute, first);
        helper.assertTrue(delivery.complete(), "the chest takes the whole batch");
        helper.assertTrue(delivery.units() == first.totalUnits(), "delivered units equal the batch total");
        Container chest = Containers.at(helper.getLevel(), absolute).orElseThrow();
        int wheat = 0;
        int carrot = 0;
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            total += stack.getCount();
            helper.assertTrue(QualityApi.id(stack).isEmpty(), "without a quality roll stacks stay ordinary");
            if (stack.getItem() == Items.WHEAT) {
                wheat += stack.getCount();
            } else if (stack.getItem() == Items.CARROT) {
                carrot += stack.getCount();
            } else {
                helper.assertTrue(false, "unexpected stack " + stack);
            }
        }
        final int storedWheat = wheat;
        final int storedCarrot = carrot;
        helper.assertTrue(total == first.totalUnits(), "the chest total matches the batch total");
        helper.assertTrue(first.units().stream().filter(unit -> unit.item() == Items.WHEAT).count() == storedWheat,
            "stored wheat matches the batch");
        helper.assertTrue(first.units().stream().filter(unit -> unit.item() == Items.CARROT).count() == storedCarrot,
            "stored carrot matches the batch");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void qualityHookAndModifierDeliveryConserveTheTotal(GameTestHelper helper) {
        OutputProfile profile = new OutputProfile(FAKE_PROFILE, 1, 0.0D,
            List.of(new OutputProfile.Entry(Items.WHEAT, 1, 3, 3, false)));
        WorkContext context = new WorkContext(FACILITY, FAKE_TYPE, new OutputCycle(5));
        OutputBatch batch = FacilityOutput.settle(profile, context,
            List.of(OutputModifier.multiply(FAKE_SOURCE, OutputModifier.Target.COUNT, 2.0D,
                OutputModifier.Scope.ALL)),
            RandomSource.create(7L));
        helper.assertTrue(batch.totalUnits() == 6, "the quantity modifier doubles the fixed count");
        OutputBatch rolled = batch.roll((index, unit, random) -> Optional.of(QualityDefinitions.PREMIUM_ID),
            RandomSource.create(7L));
        helper.assertTrue(rolled.units().stream()
            .allMatch(unit -> unit.quality().filter(QualityDefinitions.PREMIUM_ID::equals).isPresent()),
            "the quality hook fills every slot");
        BlockPos at = new BlockPos(2, 2, 2);
        helper.setBlock(at, Blocks.CHEST);
        BlockPos absolute = helper.absolutePos(at);
        FacilityOutput.Delivery delivery = FacilityOutput.deliver(helper.getLevel(), absolute, rolled);
        helper.assertTrue(delivery.complete() && delivery.units() == 6, "all units reach the chest");
        Container chest = Containers.at(helper.getLevel(), absolute).orElseThrow();
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            total += stack.getCount();
            helper.assertTrue(QualityApi.is(stack, QualityDefinitions.PREMIUM_ID),
                "delivered stacks carry the quality the hook chose");
        }
        helper.assertTrue(total == 6, "the chest holds all six units");
        helper.succeed();
    }
}
