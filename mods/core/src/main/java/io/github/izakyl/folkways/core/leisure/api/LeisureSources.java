package io.github.izakyl.folkways.core.leisure.api;

import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Explicitly publishes a recognized leisure facility on the unified facility metric field. The family's base
 * evidence score and active {@code leisure} trait effects go to the LEISURE metric; active {@code scenery} trait
 * effects go to SCENERY, scaled only by the road-access share, so LEISURE never depends on road access. A leisure
 * facility is never merged automatically with a production facility source: it uses its own family and stable
 * source id, and publishing the same facility again replaces its one source instead of adding a second
 * contribution.
 */
public final class LeisureSources {

    private LeisureSources() {
    }

    public static ResourceLocation sourceId(ResourceLocation family, UUID venue) {
        return FacilityMetricSource.facilityId(family, venue);
    }

    public static FacilityMetricSource publish(LeisureFamily family, UUID venue, ResourceKey<Level> dimension,
            BlockPos anchor, LeisureEvaluation evaluation) {
        return publish(family, venue, dimension, anchor, evaluation, 1.0D);
    }

    /**
     * Publishes one leisure family's per-metric scores; the access share scales only SCENERY, never LEISURE.
     */
    public static FacilityMetricSource publish(LeisureFamily family, UUID venue, ResourceKey<Level> dimension,
            BlockPos anchor, LeisureEvaluation evaluation, double sceneryShare) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(evaluation, "evaluation");
        Map<FacilityMetric, Double> scores = new EnumMap<>(FacilityMetric.class);
        scores.put(FacilityMetric.LEISURE, evaluation.score(FacilityMetric.LEISURE));
        scores.put(FacilityMetric.SCENERY, evaluation.score(FacilityMetric.SCENERY) * share(sceneryShare));
        return publish(family.id(), family.tags(), venue, dimension, anchor, scores);
    }

    /**
     * Explicitly registers one leisure facility of any family with per-metric scores and its own id and tags. A metric
     * with a non-positive score removes that metric's entry for the same id and leaves the other metric untouched.
     */
    public static FacilityMetricSource publish(ResourceLocation family, Set<ResourceLocation> tags, UUID venue,
            ResourceKey<Level> dimension, BlockPos anchor, Map<FacilityMetric, Double> rawScores) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(venue, "venue");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(rawScores, "rawScores");
        ResourceLocation id = sourceId(family, venue);
        Map<FacilityMetric, Double> scores = new EnumMap<>(FacilityMetric.class);
        for (Map.Entry<FacilityMetric, Double> entry : rawScores.entrySet()) {
            FacilityMetric metric = Objects.requireNonNull(entry.getKey(), "metric");
            double raw = entry.getValue() == null ? 0.0D : entry.getValue();
            double cap = FacilityMetricSettings.current().ceiling(metric);
            double clamped = Double.isFinite(raw) && raw > 0.0D && cap > 0.0D ? Math.min(raw, cap) : 0.0D;
            if (clamped <= 0.0D) {
                FacilityMetricField.remove(metric, id);
            } else {
                scores.put(metric, clamped);
            }
        }
        if (scores.isEmpty()) {
            return null;
        }
        FacilityMetricSource source = new FacilityMetricSource(id, family, tags, scores, dimension, anchor);
        FacilityMetricField.register(source);
        return source;
    }

    public static void remove(ResourceLocation family, UUID venue) {
        FacilityMetricField.remove(sourceId(family, venue));
    }

    private static double share(double value) {
        if (!Double.isFinite(value)) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }
}
