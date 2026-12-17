package io.github.izakyl.folkways.core.building.effect.api;

import io.github.izakyl.folkways.core.building.api.FacilityEffectKey;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import java.util.Objects;

/**
 * The facility-side ceilings every building effect total is held to. Values for the four built-in keys are
 * fractions or points: +0.40 is +40% output, +0.10 is +10 percentage points of a chance, and scenery is an
 * absolute point ceiling. Custom keys registered by other modules are not capped unless a setting names them.
 */
public record FacilityEffectSettings(double primaryOutputCountCap, double highTierChanceCap,
        double premiumChanceCap, double sceneryCap) {

    public static final double DEFAULT_PRIMARY_OUTPUT_COUNT_CAP = 0.40D;
    public static final double DEFAULT_HIGH_TIER_CHANCE_CAP = 0.10D;
    public static final double DEFAULT_PREMIUM_CHANCE_CAP = 0.10D;
    public static final double DEFAULT_SCENERY_CAP = 100.0D;

    public FacilityEffectSettings {
        requireNonNegative("primary output count cap", primaryOutputCountCap);
        requireChanceCap("high-tier chance cap", highTierChanceCap);
        requireChanceCap("premium chance cap", premiumChanceCap);
        requireNonNegative("scenery cap", sceneryCap);
    }

    /** The defaults: +40% output count, +10pp high-tier chance, +10pp premium chance, scenery 100. */
    public static FacilityEffectSettings defaults() {
        return new FacilityEffectSettings(DEFAULT_PRIMARY_OUTPUT_COUNT_CAP, DEFAULT_HIGH_TIER_CHANCE_CAP,
            DEFAULT_PREMIUM_CHANCE_CAP, DEFAULT_SCENERY_CAP);
    }

    /** The ceiling for one key; an unlisted custom key has no facility-side ceiling. */
    public double capFor(FacilityEffectKey key) {
        Objects.requireNonNull(key, "key");
        if (key.id().equals(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT)) {
            return primaryOutputCountCap;
        }
        if (key.id().equals(FacilityEffectKeys.HIGH_TIER_CHANCE)) {
            return highTierChanceCap;
        }
        if (key.id().equals(FacilityEffectKeys.PREMIUM_CHANCE)) {
            return premiumChanceCap;
        }
        if (key.id().equals(FacilityEffectKeys.SCENERY)) {
            return sceneryCap;
        }
        return Double.POSITIVE_INFINITY;
    }

    private static void requireNonNegative(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0D) {
            throw new IllegalArgumentException(name + " must be a non-negative finite number: " + value);
        }
    }

    private static void requireChanceCap(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0D || value > 1.0D) {
            throw new IllegalArgumentException(name + " must be between 0 and 1: " + value);
        }
    }
}
