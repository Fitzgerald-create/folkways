package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.leisure.api.LeisureField;
import net.minecraft.server.level.ServerLevel;

/**
 * The mild positive leisure venue mood source (M34/W51). It reads only the cached regional/colony leisure index of
 * the dimension at the existing mood refresh cadence, never a local value and never a block scan. The source is off by
 * default; when disabled or without leisure data it returns zero without touching the leisure field and leaves every
 * mood reading unchanged.
 */
final class LeisureMoodSource {

    static final String REASON = "leisure_venue";

    private LeisureMoodSource() {
    }

    /** The positive mood contribution for a resident in this level; 0 when disabled, weakened to zero or no data. */
    static int amount(ServerLevel level) {
        LeisureMoodSettings settings = LeisureMoodSettings.current();
        if (!settings.enabled() || settings.strength() <= 0.0D) {
            return 0;
        }
        return amount(LeisureField.regionValue(level.dimension()), settings);
    }

    /** Maps a 0-1 regional index into mild positive mood points using the supplied reloadable tuning. */
    static int amount(double regionIndex, LeisureMoodSettings settings) {
        if (!settings.enabled() || settings.strength() <= 0.0D || !Double.isFinite(regionIndex)) {
            return 0;
        }
        double clamped = Math.clamp(regionIndex, settings.indexMin(), settings.indexMax());
        double normalized = (clamped - settings.indexMin()) / (settings.indexMax() - settings.indexMin());
        return Math.max(0, (int) Math.round(settings.strength() * normalized));
    }
}
