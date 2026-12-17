package io.github.izakyl.folkways.core.building.api;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.chat.Component;

/**
 * The external facility level scale: 0-2. Space grades keep their 0-4 tier for housing scoring, and the configured
 * mapping turns a space tier into the facility level that drive effects and cards. All defaults are overridable
 * through the server config.
 */
public final class FacilityLevels {

    public static final int MIN_LEVEL = 0;
    public static final int MAX_LEVEL = 2;
    /** One level per space grade tier 0..4: tiers 0-1 are level 0, 2-3 are level 1, 4 is level 2. */
    public static final List<Integer> DEFAULT_TIER_LEVELS = List.of(0, 0, 1, 1, 2);
    /** Main output count bonus at levels 0, 1 and 2, as fractions of the base count. */
    public static final List<Double> DEFAULT_OUTPUT_BONUSES = List.of(0.0D, 0.10D, 0.20D);

    private FacilityLevels() {
    }

    /** Maps a space grade tier to the configured external 0-2 level; tiers outside the list clamp to its ends. */
    public static int levelForTier(int tier) {
        return levelForTier(tier, FolkwaysConfig.facilityTierLevels());
    }

    /** Maps a space grade tier using an explicit tier list; an empty list falls back to the defaults. */
    public static int levelForTier(int tier, List<Integer> tierLevels) {
        Objects.requireNonNull(tierLevels, "tierLevels");
        List<Integer> mapping = tierLevels.isEmpty() ? DEFAULT_TIER_LEVELS : tierLevels;
        for (Integer level : mapping) {
            if (level == null || level < MIN_LEVEL || level > MAX_LEVEL) {
                throw new IllegalArgumentException("facility level must be between 0 and 2: " + level);
            }
        }
        int index = Math.max(0, Math.min(tier, mapping.size() - 1));
        return mapping.get(index);
    }

    /** The configured main output count bonus for a level, as a fraction: 0.10 is +10%. */
    public static double outputBonus(int level) {
        return outputBonus(level, FolkwaysConfig.facilityLevelOutputBonuses());
    }

    /** The main output count bonus using an explicit list; an empty list falls back to the defaults. */
    public static double outputBonus(int level, List<Double> bonuses) {
        Objects.requireNonNull(bonuses, "bonuses");
        List<Double> values = bonuses.isEmpty() ? DEFAULT_OUTPUT_BONUSES : bonuses;
        for (Double bonus : values) {
            if (bonus == null || !Double.isFinite(bonus) || bonus < 0.0D || bonus > 1.0D) {
                throw new IllegalArgumentException("facility level output bonus must be between 0 and 1: " + bonus);
            }
        }
        int index = Math.max(MIN_LEVEL, Math.min(level, values.size() - 1));
        return values.get(index);
    }

    public static int clamp(int level) {
        return Math.max(MIN_LEVEL, Math.min(level, MAX_LEVEL));
    }

    /** The player-facing name of a level, carrying both the number and the level name. */
    public static Component title(int level) {
        return Component.translatable("folkways.level." + clamp(level));
    }
}
