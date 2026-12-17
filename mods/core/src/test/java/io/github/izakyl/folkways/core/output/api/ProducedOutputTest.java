package io.github.izakyl.folkways.core.output.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.quality.api.QualityTally;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

public final class ProducedOutputTest {

    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation OTHER = ResourceLocation.fromNamespaceAndPath("folkways_test", "pasture");
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath("folkways_test", "effect");
    private static final ResourceLocation WORK = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest");
    private static final UUID FACILITY = new UUID(13L, 24L);

    @BeforeClass
    public static void bootstrap() {
        OutputTestSupport.bootstrap();
    }

    private static WorkContext context() {
        return new WorkContext(FACILITY, TYPE, Optional.empty(), Optional.of(WORK), new OutputCycle(5));
    }

    private static OutputSource source(ResourceLocation type) {
        return new OutputSource() {
            @Override
            public ResourceLocation facilityType() {
                return type;
            }

            @Override
            public Optional<ResourceLocation> profile(WorkContext context) {
                return Optional.empty();
            }
        };
    }

    private static ItemStack named(net.minecraft.world.item.Item item, int count, String name) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static int total(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).sum();
    }

    @Test
    public void zeroModifiersAndZeroRollKeepEntriesCountsAndComponents() {
        ItemStack wheat = named(Items.WHEAT, 3, "first harvest");
        ItemStack logs = new ItemStack(Items.OAK_LOG, 2);
        List<ItemStack> settled = FacilityOutput.settleProduced(source(TYPE), context(), List.of(),
            List.of(wheat, logs), QualityRoll.of(0.0D, item -> true), RandomSource.create(1L));
        assertEquals(2, settled.size());
        assertTrue(settled.get(0).is(Items.WHEAT));
        assertEquals(3, settled.get(0).getCount());
        assertEquals(Component.literal("first harvest"), settled.get(0).get(DataComponents.CUSTOM_NAME));
        assertTrue(QualityApi.id(settled.get(0)).isEmpty());
        assertTrue(settled.get(1).is(Items.OAK_LOG));
        assertEquals(2, settled.get(1).getCount());
        assertTrue(QualityApi.id(settled.get(1)).isEmpty());
        assertEquals(5, total(settled));
    }

    @Test
    public void eligibleUnitsBecomePremiumAndIneligibleOnesStayOrdinary() {
        ItemStack wheat = named(Items.WHEAT, 5, "premium wheat");
        ItemStack logs = new ItemStack(Items.OAK_LOG, 2);
        List<ItemStack> settled = FacilityOutput.settleProduced(source(TYPE), context(), List.of(),
            List.of(wheat, logs), QualityRoll.of(1.0D, item -> item == Items.WHEAT), RandomSource.create(2L));
        assertEquals(2, settled.size());
        assertTrue(settled.get(0).is(Items.WHEAT));
        assertEquals(5, settled.get(0).getCount());
        assertTrue(QualityApi.is(settled.get(0), QualityDefinitions.PREMIUM_ID));
        assertEquals(Component.literal("premium wheat"), settled.get(0).get(DataComponents.CUSTOM_NAME));
        assertTrue(settled.get(1).is(Items.OAK_LOG));
        assertEquals(2, settled.get(1).getCount());
        assertTrue(QualityApi.id(settled.get(1)).isEmpty());
        assertEquals(7, total(settled));
    }

    @Test
    public void fullChanceSplitsLargeStacksToMaxStackSize() {
        List<ItemStack> settled = FacilityOutput.settleProduced(source(TYPE), context(), List.of(),
            List.of(new ItemStack(Items.WHEAT, 65)), QualityRoll.of(1.0D, item -> true),
            RandomSource.create(3L));
        assertEquals(2, settled.size());
        assertEquals(64, settled.get(0).getCount());
        assertEquals(1, settled.get(1).getCount());
        assertTrue(settled.stream().allMatch(stack -> QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)));
        assertEquals(65, total(settled));
    }

    @Test
    public void perUnitRollSplitsOneProducedStackIntoOrdinaryAndPremium() {
        QualityRoll roll = QualityRoll.of(0.5D, item -> true);
        List<ItemStack> settled = FacilityOutput.settleProduced(source(TYPE), context(), List.of(),
            List.of(named(Items.WHEAT, 24, "split wheat")), roll, RandomSource.create(20261217L));
        List<OutputBatch.Unit> units = new ArrayList<>();
        for (int index = 0; index < 24; index++) {
            units.add(new OutputBatch.Unit(Items.WHEAT, false));
        }
        QualityTally tally = new OutputBatch(context(), units).roll(roll, RandomSource.create(20261217L))
            .qualityTally();
        int premium = 0;
        int ordinary = 0;
        for (ItemStack stack : settled) {
            assertEquals(Component.literal("split wheat"), stack.get(DataComponents.CUSTOM_NAME));
            if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                premium += stack.getCount();
            } else {
                assertTrue(QualityApi.id(stack).isEmpty());
                ordinary += stack.getCount();
            }
        }
        assertTrue("premium count should not be empty", premium > 0);
        assertTrue("ordinary count should not be empty", ordinary > 0);
        assertEquals(tally.premium(), premium);
        assertEquals(tally.ordinary(), ordinary);
        assertEquals(24, premium + ordinary);
        assertEquals(24, total(settled));
    }

    @Test
    public void countModifiersAdjustEachProducedStack() {
        List<ItemStack> produced = List.of(new ItemStack(Items.WHEAT, 2), new ItemStack(Items.CARROT, 3));
        List<OutputModifier> both = List.of(
            OutputModifier.multiply(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.item(Items.WHEAT)),
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 1.0D, OutputModifier.Scope.ALL));
        List<ItemStack> adjusted = FacilityOutput.settleProduced(source(TYPE), context(), both, produced,
            QualityRoll.of(0.0D, item -> true), RandomSource.create(4L));
        assertEquals(2, adjusted.size());
        assertEquals(6, adjusted.get(0).getCount());
        assertEquals(4, adjusted.get(1).getCount());

        List<ItemStack> rounded = FacilityOutput.settleProduced(source(TYPE), context(),
            List.of(OutputModifier.multiply(SOURCE, OutputModifier.Target.COUNT, 1.5D, OutputModifier.Scope.ALL)),
            List.of(new ItemStack(Items.WHEAT, 3)), QualityRoll.of(0.0D, item -> true), RandomSource.create(4L));
        assertEquals(1, rounded.size());
        assertEquals(5, rounded.get(0).getCount());

        List<ItemStack> capped = FacilityOutput.settleProduced(source(TYPE), context(),
            List.of(OutputModifier.cap(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.ALL)),
            produced, QualityRoll.of(0.0D, item -> true), RandomSource.create(4L));
        assertEquals(4, total(capped));

        List<ItemStack> removed = FacilityOutput.settleProduced(source(TYPE), context(),
            List.of(OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, -10.0D, OutputModifier.Scope.ALL)),
            produced, QualityRoll.of(0.0D, item -> true), RandomSource.create(4L));
        assertTrue(removed.isEmpty());

        List<OutputModifier> otherFacility = List.of(
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 10.0D,
                OutputModifier.Scope.facility(ResourceLocation.fromNamespaceAndPath("folkways_test", "mine"))),
            OutputModifier.multiply(SOURCE, OutputModifier.Target.WEIGHT, 0.0D, OutputModifier.Scope.ALL),
            OutputModifier.add(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 1.0D, OutputModifier.Scope.ALL));
        List<ItemStack> unscoped = FacilityOutput.settleProduced(source(TYPE), context(), otherFacility, produced,
            QualityRoll.of(0.0D, item -> true), RandomSource.create(4L));
        assertEquals(5, total(unscoped));
        assertEquals(2, unscoped.size());
    }

    @Test
    public void emptyProducedItemsAreSkippedAndMismatchedSourcesAreRejected() {
        assertTrue(FacilityOutput.settleProduced(source(TYPE), context(), List.of(), List.of(),
            QualityRoll.of(1.0D, item -> true), RandomSource.create(1L)).isEmpty());
        List<ItemStack> settled = FacilityOutput.settleProduced(source(TYPE), context(), List.of(),
            List.of(ItemStack.EMPTY, new ItemStack(Items.WHEAT, 1), ItemStack.EMPTY),
            QualityRoll.of(1.0D, item -> true), RandomSource.create(1L));
        assertEquals(1, settled.size());
        assertTrue(QualityApi.is(settled.get(0), QualityDefinitions.PREMIUM_ID));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityOutput.settleProduced(source(OTHER), context(), List.of(),
                List.of(new ItemStack(Items.WHEAT, 1)), QualityRoll.of(0.0D, item -> true),
                RandomSource.create(1L)));
        assertThrows(NullPointerException.class,
            () -> FacilityOutput.settleProduced(source(TYPE), context(), List.of(), null,
                QualityRoll.of(0.0D, item -> true), RandomSource.create(1L)));
        assertThrows(NullPointerException.class,
            () -> FacilityOutput.settleProduced(source(TYPE), context(), List.of(), List.of(),
                null, RandomSource.create(1L)));
    }
}
