package io.github.izakyl.folkways.core.parcel.api;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The configured effects of each crop-plan kind. Every number comes from configuration; this class only holds the
 * shape, the shipped defaults and the cleaning rules: a missing kind is zero, a value that is not a finite
 * non-negative number becomes zero, and a value above its cap is cut to the cap, each with one warning.
 */
public final class CropPlanEffects {

    private static final Logger LOGGER = LoggerFactory.getLogger("folkways-core");

    /** The four effects of one kind; fractions are of the base value, scenery is in points. */
    public record Effect(double growthSpeed, double scenery, double premiumChance, double output) {
    }

    /** The ceilings the configured effects are held to. */
    public record Caps(double growthSpeed, double scenery, double premiumChance, double output) {
    }

    /** The cleaned per-kind effects and the ceilings they are held to. */
    public record Settings(Map<CropPlan.Kind, Effect> kinds, Caps caps) {

        public Settings {
            Objects.requireNonNull(kinds, "kinds");
            Objects.requireNonNull(caps, "caps");
            kinds = Map.copyOf(kinds);
        }

        /** The effects of one kind; a kind with no configured effects is {@link CropPlanEffects#ZERO}. */
        public Effect kind(CropPlan.Kind kind) {
            Effect effect = kind == null ? null : kinds.get(kind);
            return effect == null ? ZERO : effect;
        }
    }

    /** No effect at all: the neutral value every unconfigured kind and field takes. */
    public static final Effect ZERO = new Effect(0.0D, 0.0D, 0.0D, 0.0D);

    private CropPlanEffects() {
    }

    /** The shipped defaults: single is the baseline, stripes brings scenery and premium chance, checker brings growth. */
    public static Settings defaults() {
        Map<CropPlan.Kind, Effect> kinds = new EnumMap<>(CropPlan.Kind.class);
        kinds.put(CropPlan.Kind.SINGLE, ZERO);
        kinds.put(CropPlan.Kind.MIX_STRIPES, new Effect(0.0D, 0.5D, 0.01D, 0.0D));
        kinds.put(CropPlan.Kind.MIX_CHECKER, new Effect(0.05D, 0.0D, 0.0D, 0.0D));
        kinds.put(CropPlan.Kind.FALLOW, ZERO);
        kinds.put(CropPlan.Kind.ROTATION, new Effect(0.05D, 0.0D, 0.01D, 0.0D));
        return new Settings(kinds, new Caps(0.20D, 5.0D, 0.10D, 0.10D));
    }

    /**
     * Cleans raw configured values: a missing kind is zero, a field that is not finite or is negative becomes zero
     * with a warning, and a field above its cap is cut to its cap with a warning. Caps that cannot be used fall
     * back to the shipped defaults.
     */
    public static Settings sanitize(Map<CropPlan.Kind, Effect> rawKinds, Caps rawCaps) {
        Objects.requireNonNull(rawKinds, "rawKinds");
        Caps defaults = defaults().caps();
        Caps caps = new Caps(
            cleanCap("caps.growth_speed", rawCaps == null ? defaults.growthSpeed() : rawCaps.growthSpeed(),
                defaults.growthSpeed()),
            cleanCap("caps.scenery", rawCaps == null ? defaults.scenery() : rawCaps.scenery(), defaults.scenery()),
            cleanCap("caps.premium_chance", rawCaps == null ? defaults.premiumChance() : rawCaps.premiumChance(),
                defaults.premiumChance()),
            cleanCap("caps.output", rawCaps == null ? defaults.output() : rawCaps.output(), defaults.output()));
        Map<CropPlan.Kind, Effect> kinds = new EnumMap<>(CropPlan.Kind.class);
        for (CropPlan.Kind kind : CropPlan.Kind.values()) {
            Effect raw = rawKinds.get(kind);
            if (raw == null) {
                kinds.put(kind, ZERO);
                continue;
            }
            String label = "crop_plan.kinds." + kind.name().toLowerCase(java.util.Locale.ROOT) + ".";
            kinds.put(kind, new Effect(
                cleanValue(label + "growth_speed", raw.growthSpeed(), caps.growthSpeed()),
                cleanValue(label + "scenery", raw.scenery(), caps.scenery()),
                cleanValue(label + "premium_chance", raw.premiumChance(), caps.premiumChance()),
                cleanValue(label + "output", raw.output(), caps.output())));
        }
        return new Settings(kinds, caps);
    }

    private static double cleanCap(String name, double value, double fallback) {
        if (!Double.isFinite(value) || value < 0.0D) {
            LOGGER.warn("Crop plan cap {} is not a finite non-negative number ({}); keeping {}", name, value,
                fallback);
            return fallback;
        }
        return value;
    }

    private static double cleanValue(String name, double value, double cap) {
        if (!Double.isFinite(value) || value < 0.0D) {
            LOGGER.warn("Crop plan effect {} is not a finite non-negative number ({}); using 0", name, value);
            return 0.0D;
        }
        if (value > cap) {
            LOGGER.warn("Crop plan effect {} ({}) is above its cap ({}); cutting it to the cap", name, value, cap);
            return cap;
        }
        return value;
    }
}
