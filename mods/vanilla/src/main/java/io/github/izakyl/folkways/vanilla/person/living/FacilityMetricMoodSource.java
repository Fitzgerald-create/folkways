package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import net.minecraft.server.level.ServerLevel;

/**
 * The single generic regional mood read shared by the scenery and leisure venue mood reasons. It reads only the
 * cached regional/colony index of one metric at the existing mood refresh cadence, never a local value and never a
 * block scan. Each metric keeps its own switch and keeps its own mood reason; disabled metrics return zero without
 * touching the field and leave every mood reading unchanged.
 */
final class FacilityMetricMoodSource {

    static final String SCENERY_REASON = "scenery";
    static final String LEISURE_REASON = "leisure_venue";

    private FacilityMetricMoodSource() {
    }

    /** The stable mood reason id of one metric; the two reasons are never merged into one value. */
    static String reason(FacilityMetric metric) {
        return metric == FacilityMetric.SCENERY ? SCENERY_REASON : LEISURE_REASON;
    }

    /** The positive mood contribution for a resident in this level; 0 when disabled, weakened to zero or no data. */
    static int amount(ServerLevel level, FacilityMetric metric) {
        FacilityMetricMoodSettings settings = FacilityMetricMoodSettings.current(metric);
        if (!settings.enabled() || settings.strength() <= 0.0D) {
            return 0;
        }
        return amount(FacilityMetricField.regionValue(metric, level.dimension()), settings);
    }

    /** Maps a 0-1 regional index into mild positive mood points using the supplied reloadable tuning. */
    static int amount(double regionIndex, FacilityMetricMoodSettings settings) {
        if (!settings.enabled() || settings.strength() <= 0.0D || !Double.isFinite(regionIndex)) {
            return 0;
        }
        double clamped = Math.clamp(regionIndex, settings.indexMin(), settings.indexMax());
        double normalized = (clamped - settings.indexMin()) / (settings.indexMax() - settings.indexMin());
        return Math.max(0, (int) Math.round(settings.strength() * normalized));
    }
}
