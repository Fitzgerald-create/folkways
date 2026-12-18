package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import net.minecraft.server.level.ServerLevel;

/**
 * The mild positive scenery mood source (M30 P3). It reads only the cached regional/colony scenery index of the
 * dimension (D37) at the existing mood refresh cadence, never the local value and never a block scan. The source is
 * off by default; when disabled or without scenery data it returns zero and leaves every mood reading unchanged.
 */
final class SceneryMoodSource {

    static final String REASON = "scenery";

    private SceneryMoodSource() {
    }

    /** The positive mood contribution for a resident in this level; 0 when disabled, weakened to zero or no data. */
    static int amount(ServerLevel level) {
        SceneryMoodSettings settings = SceneryMoodSettings.current();
        if (!settings.enabled() || settings.strength() <= 0.0D) {
            return 0;
        }
        return amount(SceneryField.regionValue(level.dimension()), settings);
    }

    /** Maps a 0-1 regional index into mild positive mood points using the supplied reloadable tuning. */
    static int amount(double regionIndex, SceneryMoodSettings settings) {
        if (!settings.enabled() || settings.strength() <= 0.0D || !Double.isFinite(regionIndex)) {
            return 0;
        }
        double clamped = Math.clamp(regionIndex, settings.indexMin(), settings.indexMax());
        double normalized = (clamped - settings.indexMin()) / (settings.indexMax() - settings.indexMin());
        return Math.max(0, (int) Math.round(settings.strength() * normalized));
    }
}
