package io.github.izakyl.folkways.core.quality.api;

import java.util.List;
import java.util.Objects;

/**
 * Resolves a facility's premium chance from the level baseline plus facility-side modifiers. All values are
 * fractions (0.05 is 5 percentage points). The modifier total is capped at the facility bonus cap, and the
 * final chance is capped at the overall cap.
 */
public final class PremiumChance {

    public static final List<Double> DEFAULT_LEVEL_BASELINES = List.of(0.005D, 0.02D, 0.05D);
    public static final double DEFAULT_FACILITY_BONUS_CAP = 0.10D;
    public static final double DEFAULT_TOTAL_CAP = 0.25D;

    private PremiumChance() {
    }

    /** The configured baselines and caps. */
    public record Settings(List<Double> levelBaselines, double facilityBonusCap, double totalCap) {

        public Settings {
            Objects.requireNonNull(levelBaselines, "levelBaselines");
            if (levelBaselines.isEmpty()) {
                throw new IllegalArgumentException("at least one level baseline is required");
            }
            levelBaselines = List.copyOf(levelBaselines);
            for (int index = 0; index < levelBaselines.size(); index++) {
                requireChance("level baseline " + index, levelBaselines.get(index));
            }
            requireChance("facility bonus cap", facilityBonusCap);
            requireChance("total cap", totalCap);
        }

        /** The suggested defaults: level 0/1/2 at 0.5% / 2% / 5%, facility cap +10pp, total cap 25%. */
        public static Settings defaults() {
            return new Settings(DEFAULT_LEVEL_BASELINES, DEFAULT_FACILITY_BONUS_CAP, DEFAULT_TOTAL_CAP);
        }

        /** The baseline for a facility level; levels before 0 use level 0 and levels past the list use its last entry. */
        public double baseline(int level) {
            int index = Math.max(0, Math.min(level, levelBaselines.size() - 1));
            return levelBaselines.get(index);
        }
    }

    /** Resolves the chance from a facility level and an already summed facility-side modifier bonus. */
    public static double resolve(Settings settings, int level, double modifierBonus) {
        Objects.requireNonNull(settings, "settings");
        if (!Double.isFinite(modifierBonus)) {
            throw new IllegalArgumentException("premium modifier bonus must be finite: " + modifierBonus);
        }
        double facilityBonus = Math.min(modifierBonus, settings.facilityBonusCap());
        double total = settings.baseline(level) + facilityBonus;
        return Math.max(0.0D, Math.min(total, settings.totalCap()));
    }

    /** Sums the modifiers for this context and resolves the chance. */
    public static double resolve(Settings settings, int level, List<PremiumChanceModifier> modifiers,
            PremiumChanceModifier.Context context) {
        Objects.requireNonNull(modifiers, "modifiers");
        Objects.requireNonNull(context, "context");
        double bonus = 0.0D;
        for (PremiumChanceModifier modifier : modifiers) {
            Objects.requireNonNull(modifier, "modifier");
            double value = modifier.bonus(context);
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("premium modifier returned a non-finite bonus: " + value);
            }
            bonus += value;
        }
        return resolve(settings, level, bonus);
    }

    private static void requireChance(String name, double chance) {
        if (!Double.isFinite(chance) || chance < 0.0D || chance > 1.0D) {
            throw new IllegalArgumentException(name + " must be between 0 and 1: " + chance);
        }
    }
}
