package io.github.izakyl.folkways.core.quality.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class PremiumChanceTest {

    private static final UUID FACILITY = new UUID(7L, 9L);
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation AREA = ResourceLocation.fromNamespaceAndPath("folkways_test", "field");
    private static final ResourceLocation WORK = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest");

    private static PremiumChanceModifier.Context context() {
        return new PremiumChanceModifier.Context(FACILITY, TYPE, Optional.of(AREA), Optional.of(WORK));
    }

    @Test
    public void defaultsMatchTheSuggestedValues() {
        PremiumChance.Settings settings = PremiumChance.Settings.defaults();
        assertEquals(List.of(0.005D, 0.02D, 0.05D), settings.levelBaselines());
        assertEquals(0.005D, settings.baseline(0), 0.0D);
        assertEquals(0.02D, settings.baseline(1), 0.0D);
        assertEquals(0.05D, settings.baseline(2), 0.0D);
        assertEquals(0.10D, settings.facilityBonusCap(), 0.0D);
        assertEquals(0.25D, settings.totalCap(), 0.0D);
    }

    @Test
    public void levelsUseBaselineWithClampedIndex() {
        PremiumChance.Settings settings = PremiumChance.Settings.defaults();
        assertEquals(0.005D, settings.baseline(-3), 0.0D);
        assertEquals(0.005D, settings.baseline(0), 0.0D);
        assertEquals(0.02D, settings.baseline(1), 0.0D);
        assertEquals(0.05D, settings.baseline(2), 0.0D);
        assertEquals(0.05D, settings.baseline(9), 0.0D);
        assertEquals(0.005D, PremiumChance.resolve(settings, 0, 0.0D), 0.0D);
        assertEquals(0.02D, PremiumChance.resolve(settings, 1, 0.0D), 0.0D);
        assertEquals(0.05D, PremiumChance.resolve(settings, 2, 0.0D), 0.0D);
    }

    @Test
    public void facilityModifiersAreSummedAndCappedBeforeTheTotalCap() {
        PremiumChance.Settings settings = PremiumChance.Settings.defaults();
        PremiumChanceModifier.Context context = context();
        PremiumChanceModifier.Context[] seen = new PremiumChanceModifier.Context[1];
        List<PremiumChanceModifier> modifiers = List.of(
            value -> 0.20D,
            value -> {
                seen[0] = value;
                return 0.30D;
            });
        assertEquals(0.15D, PremiumChance.resolve(settings, 2, modifiers, context), 1e-12D);
        assertEquals(FACILITY, seen[0].facility());
        assertEquals(TYPE, seen[0].facilityType());
        assertEquals(Optional.of(AREA), seen[0].area());
        assertEquals(Optional.of(WORK), seen[0].work());

        assertEquals(0.15D, PremiumChance.resolve(settings, 2, 0.30D), 1e-12D);
        assertEquals(0.05D, PremiumChance.resolve(settings, 2, 0.0D), 1e-12D);
        assertEquals(0.07D, PremiumChance.resolve(settings, 2, 0.02D), 1e-12D);

        PremiumChance.Settings raised = new PremiumChance.Settings(List.of(0.20D), 0.10D, 0.25D);
        assertEquals(0.25D, PremiumChance.resolve(raised, 0, 0.10D), 1e-12D);
        assertEquals(0.25D, PremiumChance.resolve(raised, 0, 0.80D), 1e-12D);
        PremiumChance.Settings roomy = new PremiumChance.Settings(List.of(0.20D), 0.20D, 0.60D);
        assertEquals(0.40D, PremiumChance.resolve(roomy, 0, 0.20D), 1e-12D);
    }

    @Test
    public void negativeModifiersLowerTheChanceAndFinalChanceStaysInRange() {
        PremiumChance.Settings settings = PremiumChance.Settings.defaults();
        assertEquals(0.02D, PremiumChance.resolve(settings, 2, -0.03D), 1e-12D);
        assertEquals(0.0D, PremiumChance.resolve(settings, 0, -0.50D), 0.0D);
    }

    @Test
    public void rejectsInvalidSettingsAndModifiers() {
        assertThrows(IllegalArgumentException.class,
            () -> new PremiumChance.Settings(List.of(), 0.10D, 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new PremiumChance.Settings(List.of(1.2D), 0.10D, 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new PremiumChance.Settings(List.of(-0.1D), 0.10D, 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new PremiumChance.Settings(List.of(Double.NaN), 0.10D, 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new PremiumChance.Settings(List.of(0.05D), -0.1D, 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new PremiumChance.Settings(List.of(0.05D), 0.10D, 1.1D));
        assertThrows(IllegalArgumentException.class,
            () -> PremiumChance.resolve(PremiumChance.Settings.defaults(), 0, Double.NaN));
        assertThrows(IllegalArgumentException.class,
            () -> PremiumChance.resolve(PremiumChance.Settings.defaults(), 0,
                List.of(value -> Double.POSITIVE_INFINITY), context()));
        assertThrows(NullPointerException.class,
            () -> PremiumChance.resolve(PremiumChance.Settings.defaults(), 0, List.of(), null));
        assertThrows(NullPointerException.class,
            () -> new PremiumChanceModifier.Context(null, TYPE, Optional.empty(), Optional.empty()));
    }

    @Test
    public void tallyCountsBothHalvesAndKeepsTheirTotal() {
        QualityTally tally = new QualityTally(7, 3);
        assertEquals(10, tally.total());
        assertEquals(0.3D, tally.premiumShare(), 1e-12D);
        QualityTally sum = tally.plus(new QualityTally(1, 4));
        assertEquals(new QualityTally(8, 7), sum);
        assertEquals(15, sum.total());
        assertEquals(0.0D, QualityTally.EMPTY.premiumShare(), 0.0D);
        assertEquals(0, QualityTally.EMPTY.total());
        assertThrows(IllegalArgumentException.class, () -> new QualityTally(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new QualityTally(0, -1));
    }
}
