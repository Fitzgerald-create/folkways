package io.github.izakyl.folkways.core.output.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.quality.api.PremiumChance;
import io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.quality.api.QualityTally;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

public final class QualityRollTest {

    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation AREA = ResourceLocation.fromNamespaceAndPath("folkways_test", "field");
    private static final ResourceLocation WORK = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest");
    private static final UUID FACILITY = new UUID(31L, 41L);

    @BeforeClass
    public static void bootstrap() {
        OutputTestSupport.bootstrap();
    }

    private static WorkContext context() {
        return new WorkContext(FACILITY, TYPE, Optional.of(AREA), Optional.of(WORK), new OutputCycle(2));
    }

    private static OutputBatch batch(Item item, int count) {
        List<OutputBatch.Unit> units = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            units.add(new OutputBatch.Unit(item, false));
        }
        return new OutputBatch(context(), units);
    }

    @Test
    public void zeroChanceLeavesEveryUnitOrdinaryWithoutDrawing() {
        OutputBatch plain = batch(Items.WHEAT, 12);
        RandomSource random = RandomSource.create(42L);
        OutputBatch rolled = plain.roll(QualityRoll.of(0.0D, item -> true), random);
        assertEquals(plain, rolled);
        QualityTally tally = rolled.qualityTally();
        assertEquals(12, tally.ordinary());
        assertEquals(0, tally.premium());
        assertEquals(12, tally.total());
        assertEquals(1, rolled.stacks().size());
        ItemStack stack = rolled.stacks().get(0);
        assertEquals(12, stack.getCount());
        assertTrue(QualityApi.id(stack).isEmpty());

        double afterRoll = random.nextDouble();
        double fresh = RandomSource.create(42L).nextDouble();
        assertEquals(fresh, afterRoll, 0.0D);
    }

    @Test
    public void fullChanceMakesEveryEligibleUnitPremiumAndConservesTotal() {
        OutputBatch batch = batch(Items.WHEAT, 65);
        OutputBatch rolled = batch.roll(QualityRoll.of(1.0D, item -> true), RandomSource.create(3L));
        assertEquals(65, rolled.totalUnits());
        for (OutputBatch.Unit unit : rolled.units()) {
            assertEquals(Optional.of(QualityDefinitions.PREMIUM_ID), unit.quality());
        }
        QualityTally tally = rolled.qualityTally();
        assertEquals(0, tally.ordinary());
        assertEquals(65, tally.premium());
        assertEquals(65, tally.total());
        List<ItemStack> stacks = rolled.stacks();
        assertEquals(2, stacks.size());
        assertEquals(64, stacks.get(0).getCount());
        assertEquals(1, stacks.get(1).getCount());
        for (ItemStack stack : stacks) {
            assertTrue(QualityApi.is(stack, QualityDefinitions.PREMIUM_ID));
        }
    }

    @Test
    public void perUnitRollSplitsOrdinaryAndPremiumStacks() {
        OutputBatch plain = batch(Items.WHEAT, 24);
        OutputBatch rolled = plain.roll(QualityRoll.of(0.5D, item -> true), RandomSource.create(20261217L));
        QualityTally tally = rolled.qualityTally();
        assertTrue("premium count should not be empty", tally.premium() > 0);
        assertTrue("ordinary count should not be empty", tally.ordinary() > 0);
        assertEquals(24, tally.total());
        assertEquals(plain.totalUnits(), rolled.totalUnits());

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
        assertEquals(tally.premium(), premium);
        assertEquals(tally.ordinary(), ordinary);
        assertEquals(24, premium + ordinary);
    }

    @Test
    public void largeSampleFollowsTheChanceWithinTolerance() {
        OutputBatch batch = batch(Items.WHEAT, 20_000);
        OutputBatch rolled = batch.roll(QualityRoll.of(0.10D, item -> true), RandomSource.create(20261217L));
        QualityTally tally = rolled.qualityTally();
        assertEquals(20_000, tally.total());
        double share = tally.premiumShare();
        assertTrue("premium share " + share + " should be near 0.10", share > 0.085D && share < 0.115D);
    }

    @Test
    public void ineligibleItemsStayOrdinaryEvenAtFullChance() {
        List<OutputBatch.Unit> units = List.of(
            new OutputBatch.Unit(Items.WHEAT, false),
            new OutputBatch.Unit(Items.CARROT, false),
            new OutputBatch.Unit(Items.OAK_LOG, false));
        OutputBatch rolled = new OutputBatch(context(), units)
            .roll(QualityRoll.of(1.0D, item -> item == Items.CARROT), RandomSource.create(1L));
        assertTrue(rolled.units().get(0).quality().isEmpty());
        assertEquals(Optional.of(QualityDefinitions.PREMIUM_ID), rolled.units().get(1).quality());
        assertTrue(rolled.units().get(2).quality().isEmpty());
        QualityTally tally = rolled.qualityTally();
        assertEquals(2, tally.ordinary());
        assertEquals(1, tally.premium());
        assertEquals(3, tally.total());
    }

    @Test
    public void fixedSeedReproducesTheSameRoll() {
        QualityRoll roll = QualityRoll.of(0.35D, item -> true);
        OutputBatch first = batch(Items.WHEAT, 40).roll(roll, RandomSource.create(77L));
        OutputBatch second = batch(Items.WHEAT, 40).roll(roll, RandomSource.create(77L));
        assertEquals(first, second);
        OutputBatch other = batch(Items.WHEAT, 40).roll(roll, RandomSource.create(78L));
        assertFalse(first.equals(other));
    }

    @Test
    public void settlementFactoryAppliesConfigCapsAndPassesContext() {
        WorkContext context = context();
        PremiumChanceModifier.Context[] seen = new PremiumChanceModifier.Context[1];
        List<PremiumChanceModifier> modifiers = List.of(
            value -> 0.20D,
            value -> {
                seen[0] = value;
                return 0.30D;
            });
        QualityRoll roll = QualityRoll.forSettlement(PremiumChance.Settings.defaults(),
            context.premiumChanceContext(), 2, modifiers);
        assertEquals(0.15D, roll.chance(), 1e-12D);
        assertEquals(QualityDefinitions.PREMIUM_ID, roll.qualityId());
        assertEquals(FACILITY, seen[0].facility());
        assertEquals(TYPE, seen[0].facilityType());
        assertEquals(Optional.of(AREA), seen[0].area());
        assertEquals(Optional.of(WORK), seen[0].work());

        assertEquals(0.005D, QualityRoll.forFacility(context.premiumChanceContext(), 0, List.of()).chance(), 1e-12D);
        assertEquals(0.02D, QualityRoll.forFacility(context.premiumChanceContext(), 1, List.of()).chance(), 1e-12D);
        assertEquals(0.05D, QualityRoll.forFacility(context.premiumChanceContext(), 2, List.of()).chance(), 1e-12D);
    }

    @Test
    public void rejectsInvalidChancesAndHookAnswers() {
        assertThrows(IllegalArgumentException.class, () -> QualityRoll.of(-0.01D));
        assertThrows(IllegalArgumentException.class, () -> QualityRoll.of(1.01D));
        assertThrows(IllegalArgumentException.class, () -> QualityRoll.of(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> QualityRoll.of(Double.POSITIVE_INFINITY));
        OutputBatch batch = batch(Items.WHEAT, 1);
        assertThrows(NullPointerException.class, () -> batch.roll(PremiumRoll.NONE, null));
        assertThrows(IllegalStateException.class, () -> new OutputBatch(context(),
            List.of(new OutputBatch.Unit(Items.WHEAT, false))).roll((index, unit, random) -> null,
                RandomSource.create(1L)));
    }
}
