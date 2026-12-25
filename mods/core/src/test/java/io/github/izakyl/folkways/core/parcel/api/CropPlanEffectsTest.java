package io.github.izakyl.folkways.core.parcel.api;

import static org.junit.Assert.assertEquals;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import java.util.EnumMap;
import java.util.Map;
import org.junit.Test;

public final class CropPlanEffectsTest {

    private static void assertClose(double expected, double actual, String message) {
        assertEquals(message, expected, actual, 1.0E-9D);
    }

    private static void assertEffect(CropPlanEffects.Effect effect, double growth, double scenery,
            double premium, double output, String message) {
        assertClose(growth, effect.growthSpeed(), message + " growth");
        assertClose(scenery, effect.scenery(), message + " scenery");
        assertClose(premium, effect.premiumChance(), message + " premium chance");
        assertClose(output, effect.output(), message + " output");
    }

    @Test
    public void shippedDefaultsMatchTheTableAndConfigAnswersWithoutALoadedSpec() {
        CropPlanEffects.Settings defaults = CropPlanEffects.defaults();
        assertEffect(defaults.kind(CropPlan.Kind.SINGLE), 0, 0, 0, 0, "single");
        assertEffect(defaults.kind(CropPlan.Kind.MIX_STRIPES), 0, 0.5, 0.01, 0, "stripes");
        assertEffect(defaults.kind(CropPlan.Kind.MIX_CHECKER), 0.05, 0, 0, 0, "checker");
        assertEffect(defaults.kind(CropPlan.Kind.FALLOW), 0, 0, 0, 0, "fallow");
        assertEffect(defaults.kind(CropPlan.Kind.ROTATION), 0.05, 0, 0.01, 0, "rotation");
        assertClose(0.20, defaults.caps().growthSpeed(), "growth cap");
        assertClose(5.0, defaults.caps().scenery(), "scenery cap");
        assertClose(0.10, defaults.caps().premiumChance(), "premium cap");
        assertClose(0.10, defaults.caps().output(), "output cap");
        assertEquals("a null kind is zero", CropPlanEffects.ZERO, defaults.kind(null));

        CropPlanEffects.Settings configured = FolkwaysConfig.cropPlan();
        for (CropPlan.Kind kind : CropPlan.Kind.values()) {
            CropPlanEffects.Effect expected = defaults.kind(kind);
            CropPlanEffects.Effect actual = configured.kind(kind);
            assertEffect(actual, expected.growthSpeed(), expected.scenery(), expected.premiumChance(),
                expected.output(), "configured " + kind);
        }
        assertClose(defaults.caps().growthSpeed(), configured.caps().growthSpeed(), "configured growth cap");
        assertClose(defaults.caps().scenery(), configured.caps().scenery(), "configured scenery cap");
        assertClose(defaults.caps().premiumChance(), configured.caps().premiumChance(), "configured premium cap");
        assertClose(defaults.caps().output(), configured.caps().output(), "configured output cap");
    }

    @Test
    public void sanitizeZerosBadValuesCutsAtCapsAndFillsMissingKinds() {
        Map<CropPlan.Kind, CropPlanEffects.Effect> raw = new EnumMap<>(CropPlan.Kind.class);
        raw.put(CropPlan.Kind.SINGLE, new CropPlanEffects.Effect(-0.5D, Double.NaN, Double.POSITIVE_INFINITY, 0.02D));
        raw.put(CropPlan.Kind.MIX_STRIPES,
            new CropPlanEffects.Effect(0.9D, 9.0D, 0.5D, 0.5D));
        CropPlanEffects.Settings clean = CropPlanEffects.sanitize(raw,
            new CropPlanEffects.Caps(0.20D, 5.0D, 0.10D, 0.10D));
        assertEffect(clean.kind(CropPlan.Kind.SINGLE), 0, 0, 0, 0.02, "bad values become zero");
        assertEffect(clean.kind(CropPlan.Kind.MIX_STRIPES), 0.20, 5.0, 0.10, 0.10, "values cut at caps");
        assertEquals("a missing checker kind is zero", CropPlanEffects.ZERO, clean.kind(CropPlan.Kind.MIX_CHECKER));
        assertEquals("a missing fallow kind is zero", CropPlanEffects.ZERO, clean.kind(CropPlan.Kind.FALLOW));
        assertEquals("a missing rotation kind is zero", CropPlanEffects.ZERO, clean.kind(CropPlan.Kind.ROTATION));
        assertClose(0.20D, clean.caps().growthSpeed(), "the valid cap is kept");

        CropPlanEffects.Settings fallback = CropPlanEffects.sanitize(Map.of(),
            new CropPlanEffects.Caps(-1.0D, Double.NaN, -0.1D, Double.POSITIVE_INFINITY));
        CropPlanEffects.Caps defaults = CropPlanEffects.defaults().caps();
        assertClose(defaults.growthSpeed(), fallback.caps().growthSpeed(), "bad growth cap falls back");
        assertClose(defaults.scenery(), fallback.caps().scenery(), "bad scenery cap falls back");
        assertClose(defaults.premiumChance(), fallback.caps().premiumChance(), "bad premium cap falls back");
        assertClose(defaults.output(), fallback.caps().output(), "bad output cap falls back");
        for (CropPlan.Kind kind : CropPlan.Kind.values()) {
            assertEquals("an absent table leaves " + kind + " zero", CropPlanEffects.ZERO, fallback.kind(kind));
        }
    }
}
