package io.github.izakyl.folkways.core.output.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

public final class FacilityOutputTest {

    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation SOURCE = ResourceLocation.fromNamespaceAndPath("folkways_test", "effect");
    private static final ResourceLocation AREA = ResourceLocation.fromNamespaceAndPath("folkways_test", "north_field");
    private static final ResourceLocation WORK = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest");
    private static final UUID FACILITY = new UUID(11L, 22L);

    @BeforeClass
    public static void bootstrap() {
        OutputTestSupport.bootstrap();
    }

    private static WorkContext context() {
        return new WorkContext(FACILITY, TYPE, new OutputCycle(1));
    }

    private static OutputProfile profile(int rolls, double chance, OutputProfile.Entry... entries) {
        return new OutputProfile(ResourceLocation.fromNamespaceAndPath("folkways_test", "profile"), rolls, chance,
            List.of(entries));
    }

    @Test
    public void weightedSelectionFollowsWeights() {
        OutputProfile profile = profile(1, 0.0D,
            new OutputProfile.Entry(Items.WHEAT, 1, 1, 1, false),
            new OutputProfile.Entry(Items.CARROT, 3, 1, 1, false));
        RandomSource random = RandomSource.create(20261217L);
        int wheat = 0;
        int carrot = 0;
        for (int cycle = 0; cycle < 20_000; cycle++) {
            OutputBatch batch = FacilityOutput.settle(profile, context(), List.of(), random);
            assertEquals(1, batch.totalUnits());
            Item item = batch.units().get(0).item();
            if (item == Items.WHEAT) {
                wheat++;
            } else if (item == Items.CARROT) {
                carrot++;
            } else {
                throw new AssertionError("unexpected output item " + item);
            }
        }
        assertEquals(20_000, wheat + carrot);
        double share = wheat / 20_000.0D;
        assertTrue("wheat share " + share + " should be near 0.25", share > 0.23D && share < 0.27D);
    }

    @Test
    public void countsStayInsideTheEntryRange() {
        OutputProfile profile = profile(1, 0.0D, new OutputProfile.Entry(Items.WHEAT, 1, 2, 5, false));
        RandomSource random = RandomSource.create(7L);
        Set<Integer> seen = new HashSet<>();
        for (int cycle = 0; cycle < 500; cycle++) {
            int total = FacilityOutput.settle(profile, context(), List.of(), random).totalUnits();
            assertTrue("count " + total + " outside 2..5", total >= 2 && total <= 5);
            seen.add(total);
        }
        assertEquals(Set.of(2, 3, 4, 5), seen);
    }

    @Test
    public void fixedCountsAndRollsAddUp() {
        OutputProfile profile = profile(2, 0.0D, new OutputProfile.Entry(Items.WHEAT, 1, 4, 4, false));
        OutputBatch batch = FacilityOutput.settle(profile, context(), List.of(), RandomSource.create(3L));
        assertEquals(8, batch.totalUnits());
        assertEquals(1, batch.entries().size());
        assertEquals(8, batch.entries().get(0).count());
    }

    @Test
    public void fixedSeedReproducesTheSameSettlement() {
        OutputProfile profile = profile(3, 0.4D,
            new OutputProfile.Entry(Items.WHEAT, 2, 2, 5, false),
            new OutputProfile.Entry(Items.CARROT, 1, 1, 3, false),
            new OutputProfile.Entry(Items.GOLDEN_APPLE, 1, 1, 1, true));
        List<OutputModifier> modifiers = List.of(
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 1.0D, OutputModifier.Scope.ALL),
            OutputModifier.multiply(SOURCE, OutputModifier.Target.WEIGHT, 1.5D, OutputModifier.Scope.ALL));
        OutputBatch first = FacilityOutput.settle(profile, context(), modifiers, RandomSource.create(99L));
        OutputBatch second = FacilityOutput.settle(profile, context(), modifiers, RandomSource.create(99L));
        assertEquals(first, second);
        assertFalse(first.isEmpty());
    }

    @Test
    public void modifiersAddMultiplyAndCap() {
        WorkContext context = new WorkContext(FACILITY, TYPE, Optional.of(AREA), Optional.of(WORK),
            new OutputCycle(3));
        OutputProfile.Entry wheat = new OutputProfile.Entry(Items.WHEAT, 2, 3, 3, false);
        OutputProfile.Entry carrot = new OutputProfile.Entry(Items.CARROT, 2, 3, 3, false);

        List<OutputModifier> both = List.of(
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.ALL),
            OutputModifier.multiply(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.ALL));
        assertEquals(10.0D, OutputModifier.apply(OutputModifier.Target.COUNT, 3.0D, both, context, wheat,
            0.0D, OutputProfile.MAX_COUNT), 0.0D);

        List<OutputModifier> capped = List.of(
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.ALL),
            OutputModifier.multiply(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.ALL),
            OutputModifier.cap(SOURCE, OutputModifier.Target.COUNT, 8.0D, OutputModifier.Scope.ALL));
        assertEquals(8.0D, OutputModifier.apply(OutputModifier.Target.COUNT, 3.0D, capped, context, wheat,
            0.0D, OutputProfile.MAX_COUNT), 0.0D);
        assertEquals(0.0D, OutputModifier.apply(OutputModifier.Target.COUNT, 3.0D,
            List.of(OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, -10.0D, OutputModifier.Scope.ALL)),
            context, wheat, 0.0D, OutputProfile.MAX_COUNT), 0.0D);

        List<OutputModifier> weight = List.of(
            OutputModifier.add(SOURCE, OutputModifier.Target.WEIGHT, 2.0D, OutputModifier.Scope.ALL),
            OutputModifier.multiply(SOURCE, OutputModifier.Target.WEIGHT, 3.0D, OutputModifier.Scope.ALL));
        assertEquals(12.0D, OutputModifier.apply(OutputModifier.Target.WEIGHT, 2.0D, weight, context, wheat,
            0.0D, Double.MAX_VALUE), 0.0D);
        assertEquals(5.0D, OutputModifier.apply(OutputModifier.Target.WEIGHT, 2.0D, appendCap(weight, 5.0D),
            context, wheat, 0.0D, Double.MAX_VALUE), 0.0D);

        List<OutputModifier> chance = List.of(
            OutputModifier.add(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 0.05D, OutputModifier.Scope.ALL),
            OutputModifier.multiply(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 2.0D, OutputModifier.Scope.ALL));
        assertEquals(0.30D, OutputModifier.apply(OutputModifier.Target.HIGH_TIER_CHANCE, 0.10D, chance, context,
            null, 0.0D, 1.0D), 1e-9D);
        assertEquals(0.25D, OutputModifier.apply(OutputModifier.Target.HIGH_TIER_CHANCE, 0.10D,
            List.of(OutputModifier.add(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 0.05D, OutputModifier.Scope.ALL),
                OutputModifier.multiply(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 2.0D,
                    OutputModifier.Scope.ALL),
                OutputModifier.cap(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 0.25D, OutputModifier.Scope.ALL)),
            context, null, 0.0D, 1.0D), 1e-9D);
        assertEquals(1.0D, OutputModifier.apply(OutputModifier.Target.HIGH_TIER_CHANCE, 0.8D,
            List.of(OutputModifier.add(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 0.5D, OutputModifier.Scope.ALL)),
            context, null, 0.0D, 1.0D), 0.0D);

        List<OutputModifier> scoped = List.of(
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 1.0D,
                OutputModifier.Scope.facility(ResourceLocation.fromNamespaceAndPath("folkways_test", "mine"))),
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.area(AREA)),
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 4.0D, OutputModifier.Scope.work(WORK)),
            OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, 8.0D, OutputModifier.Scope.item(Items.WHEAT)));
        assertEquals(17.0D, OutputModifier.apply(OutputModifier.Target.COUNT, 3.0D, scoped, context, wheat,
            0.0D, OutputProfile.MAX_COUNT), 0.0D);
        assertEquals(9.0D, OutputModifier.apply(OutputModifier.Target.COUNT, 3.0D, scoped, context, carrot,
            0.0D, OutputProfile.MAX_COUNT), 0.0D);
        WorkContext bare = context();
        assertEquals(11.0D, OutputModifier.apply(OutputModifier.Target.COUNT, 3.0D, scoped, bare, wheat,
            0.0D, OutputProfile.MAX_COUNT), 0.0D);
        assertEquals(0.0D, OutputModifier.apply(OutputModifier.Target.HIGH_TIER_CHANCE, 0.0D,
            List.of(OutputModifier.add(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 0.5D,
                OutputModifier.Scope.item(Items.WHEAT))),
            context, null, 0.0D, 1.0D), 0.0D);
    }

    private static List<OutputModifier> appendCap(List<OutputModifier> modifiers, double cap) {
        java.util.ArrayList<OutputModifier> all = new java.util.ArrayList<>(modifiers);
        all.add(OutputModifier.cap(SOURCE, OutputModifier.Target.WEIGHT, cap, OutputModifier.Scope.ALL));
        return all;
    }

    @Test
    public void rejectsInvalidModifiersAndBuilders() {
        assertThrows(IllegalArgumentException.class,
            () -> OutputModifier.multiply(SOURCE, OutputModifier.Target.COUNT, -1.0D, OutputModifier.Scope.ALL));
        assertThrows(IllegalArgumentException.class,
            () -> OutputModifier.cap(SOURCE, OutputModifier.Target.COUNT, -1.0D, OutputModifier.Scope.ALL));
        assertThrows(IllegalArgumentException.class,
            () -> OutputModifier.add(SOURCE, OutputModifier.Target.COUNT, Double.NaN, OutputModifier.Scope.ALL));
        assertThrows(IllegalArgumentException.class,
            () -> new OutputProfile(ResourceLocation.parse("folkways_test:bad"), 0, 0.0D,
                List.of(new OutputProfile.Entry(Items.WHEAT, 1, 1, 1, false))));
        assertThrows(IllegalArgumentException.class,
            () -> new OutputProfile(ResourceLocation.parse("folkways_test:bad"), 1, 1.1D,
                List.of(new OutputProfile.Entry(Items.WHEAT, 1, 1, 1, false))));
        assertThrows(IllegalArgumentException.class, () -> new OutputProfile.Entry(Items.WHEAT, 0, 1, 1, false));
        assertThrows(IllegalArgumentException.class, () -> new OutputProfile.Entry(Items.WHEAT, 1, 3, 2, false));
        assertThrows(IllegalArgumentException.class, () -> new OutputProfile.Entry(Items.WHEAT, 1, -1, 1, false));
    }

    @Test
    public void settlementAppliesHighTierChanceAndWeightModifiers() {
        OutputProfile profile = profile(1, 0.0D,
            new OutputProfile.Entry(Items.WHEAT, 1, 2, 2, false),
            new OutputProfile.Entry(Items.GOLDEN_APPLE, 1, 1, 1, true));
        RandomSource random = RandomSource.create(5L);
        for (int cycle = 0; cycle < 50; cycle++) {
            OutputBatch batch = FacilityOutput.settle(profile, context(),
                List.of(OutputModifier.add(SOURCE, OutputModifier.Target.HIGH_TIER_CHANCE, 1.0D,
                    OutputModifier.Scope.ALL)), random);
            assertEquals(1, batch.totalUnits());
            assertEquals(Items.GOLDEN_APPLE, batch.units().get(0).item());
            assertTrue(batch.units().get(0).highTier());
        }
        RandomSource weighted = RandomSource.create(11L);
        for (int cycle = 0; cycle < 30; cycle++) {
            OutputBatch batch = FacilityOutput.settle(profile, context(),
                List.of(OutputModifier.multiply(SOURCE, OutputModifier.Target.WEIGHT, 0.0D,
                    OutputModifier.Scope.item(Items.WHEAT))), weighted);
            assertEquals(1, batch.totalUnits());
            assertEquals(Items.GOLDEN_APPLE, batch.units().get(0).item());
        }
    }

    @Test
    public void countModifiersChangeTheDrawnCount() {
        OutputProfile profile = profile(1, 0.0D, new OutputProfile.Entry(Items.WHEAT, 1, 3, 3, false));
        OutputBatch batch = FacilityOutput.settle(profile, context(),
            List.of(OutputModifier.multiply(SOURCE, OutputModifier.Target.COUNT, 2.0D, OutputModifier.Scope.ALL)),
            RandomSource.create(1L));
        assertEquals(6, batch.totalUnits());
        OutputBatch capped = FacilityOutput.settle(profile, context(),
            List.of(OutputModifier.multiply(SOURCE, OutputModifier.Target.COUNT, 10.0D, OutputModifier.Scope.ALL),
                OutputModifier.cap(SOURCE, OutputModifier.Target.COUNT, 8.0D, OutputModifier.Scope.ALL)),
            RandomSource.create(1L));
        assertEquals(8, capped.totalUnits());
    }

    @Test
    public void batchContainsOnlyProfileEntriesAndStacksKeepTheTotal() {
        OutputProfile profile = profile(3, 0.3D,
            new OutputProfile.Entry(Items.WHEAT, 3, 2, 4, false),
            new OutputProfile.Entry(Items.CARROT, 1, 1, 2, false),
            new OutputProfile.Entry(Items.GOLDEN_APPLE, 1, 1, 1, true));
        RandomSource random = RandomSource.create(314L);
        Set<Item> allowed = Set.of(Items.WHEAT, Items.CARROT, Items.GOLDEN_APPLE);
        for (int cycle = 0; cycle < 200; cycle++) {
            OutputBatch batch = FacilityOutput.settle(profile, context(), List.of(), random);
            for (OutputBatch.Unit unit : batch.units()) {
                assertTrue("unexpected output " + unit.item(), allowed.contains(unit.item()));
            }
            int entryTotal = batch.entries().stream().mapToInt(OutputBatch.Entry::count).sum();
            assertEquals(batch.totalUnits(), entryTotal);
            int stackTotal = batch.stacks().stream().mapToInt(ItemStack::getCount).sum();
            assertEquals(batch.totalUnits(), stackTotal);
            assertTrue(batch.totalUnits() <= 12);
        }
    }

    @Test
    public void premiumHookFillsSlotsAndSplitsStacks() {
        OutputProfile profile = profile(1, 0.0D, new OutputProfile.Entry(Items.WHEAT, 1, 5, 5, false));
        OutputBatch plain = FacilityOutput.settle(profile, context(), List.of(), RandomSource.create(1L));
        assertEquals(5, plain.totalUnits());
        assertTrue(plain.units().stream().allMatch(unit -> unit.quality().isEmpty()));
        assertEquals(1, plain.stacks().size());
        assertTrue(plain.stacks().stream().allMatch(stack -> QualityApi.id(stack).isEmpty()));

        OutputBatch untouched = plain.roll(PremiumRoll.NONE, RandomSource.create(1L));
        assertEquals(plain, untouched);

        OutputBatch rolled = plain.roll((index, unit, random) -> index % 2 == 0
            ? Optional.of(QualityDefinitions.PREMIUM_ID) : Optional.empty(), RandomSource.create(1L));
        assertTrue(rolled.units().get(0).quality().isPresent());
        assertTrue(rolled.units().get(1).quality().isEmpty());
        List<OutputBatch.Entry> entries = rolled.entries();
        assertEquals(2, entries.size());
        assertEquals(3, entries.get(0).count());
        assertEquals(Optional.of(QualityDefinitions.PREMIUM_ID), entries.get(0).quality());
        assertEquals(2, entries.get(1).count());
        assertTrue(entries.get(1).quality().isEmpty());
        List<ItemStack> stacks = rolled.stacks();
        assertEquals(2, stacks.size());
        int premium = 0;
        int ordinary = 0;
        for (ItemStack stack : stacks) {
            if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                premium += stack.getCount();
            } else {
                assertTrue(QualityApi.id(stack).isEmpty());
                ordinary += stack.getCount();
            }
        }
        assertEquals(3, premium);
        assertEquals(2, ordinary);
        assertEquals(5, premium + ordinary);
    }

    @Test
    public void deliveryIntoAContainerConservesUnitsAndReportsLeftovers() {
        OutputProfile profile = profile(1, 0.0D, new OutputProfile.Entry(Items.WHEAT, 1, 70, 70, false));
        OutputBatch batch = FacilityOutput.settle(profile, context(), List.of(), RandomSource.create(1L));
        List<ItemStack> stacks = batch.stacks();
        assertEquals(2, stacks.size());
        assertEquals(64, stacks.get(0).getCount());
        assertEquals(6, stacks.get(1).getCount());

        SimpleContainer oneSlot = new SimpleContainer(1);
        FacilityOutput.Delivery partial = FacilityOutput.deliver(oneSlot, batch);
        assertEquals(64, partial.units());
        assertFalse(partial.complete());
        assertEquals(1, partial.leftovers().size());
        assertEquals(6, partial.leftovers().get(0).getCount());
        assertEquals(64, oneSlot.getItem(0).getCount());

        SimpleContainer three = new SimpleContainer(3);
        FacilityOutput.Delivery full = FacilityOutput.deliver(three, batch);
        assertTrue(full.complete());
        assertEquals(70, full.units());
        assertEquals(70, totalOf(three));
    }

    private static int totalOf(SimpleContainer container) {
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            total += container.getItem(slot).getCount();
        }
        return total;
    }

    @Test
    public void fakeSourceResolvesItsDataPackProfile() {
        OutputProfiles.reload(OutputTestSupport.manager(Map.of(
            "folkways_test:folkways/output/fake_harvest.json",
            "{\"rolls\": 1, \"entries\": [{\"item\": \"minecraft:wheat\", \"count\": 4}]}")));
        OutputSource source = new OutputSource() {
            @Override
            public ResourceLocation facilityType() {
                return TYPE;
            }

            @Override
            public Optional<ResourceLocation> profile(WorkContext context) {
                return Optional.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "fake_harvest"));
            }
        };
        OutputBatch batch = FacilityOutput.settle(source, context(), List.of(), RandomSource.create(1L)).orElseThrow();
        assertEquals(4, batch.totalUnits());
        assertEquals(Items.WHEAT, batch.units().get(0).item());

        OutputSource silent = new OutputSource() {
            @Override
            public ResourceLocation facilityType() {
                return TYPE;
            }

            @Override
            public Optional<ResourceLocation> profile(WorkContext context) {
                return Optional.empty();
            }
        };
        assertTrue(FacilityOutput.settle(silent, context(), List.of(), RandomSource.create(1L)).isEmpty());

        OutputSource wrongType = new OutputSource() {
            @Override
            public ResourceLocation facilityType() {
                return ResourceLocation.fromNamespaceAndPath("folkways_test", "mine");
            }

            @Override
            public Optional<ResourceLocation> profile(WorkContext context) {
                return Optional.empty();
            }
        };
        assertThrows(IllegalArgumentException.class,
            () -> FacilityOutput.settle(wrongType, context(), List.of(), RandomSource.create(1L)));
    }
}
