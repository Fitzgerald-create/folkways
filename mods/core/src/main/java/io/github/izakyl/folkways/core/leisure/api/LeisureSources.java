package io.github.izakyl.folkways.core.leisure.api;

import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Publishes a recognized leisure facility on the unified facility metric field. The family's base evidence score
 * and active {@code leisure} trait effects go to LEISURE; the facility's own scenery value goes to SCENERY through
 * the same {@link FacilityScenerySources} publish/remove path every production facility uses, scaled only by the
 * road-access share, so LEISURE never depends on road access. A leisure facility is never merged automatically with
 * a production facility source: it uses its own family and stable source id, and publishing the same facility again
 * replaces its one source instead of adding a second contribution.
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
        double leisure = evaluation.score(FacilityMetric.LEISURE);
        double scenery = ownScenery(evaluation, sceneryShare);
        return publishScores(family.id(), family.tags(), venue, dimension, anchor, leisure, scenery);
    }

    /**
     * The own scenery value one leisure facility publishes on the unified SCENERY metric: its own value scaled by
     * the road-access share and clamped exactly the way the publish path clamps it. Panels, details and the publish
     * read this one formula, so the value a venue shows is the value it contributes.
     */
    public static double ownScenery(LeisureEvaluation evaluation, double sceneryShare) {
        Objects.requireNonNull(evaluation, "evaluation");
        return FacilityScenerySources.ownScenery(evaluation.ownScenery() * share(sceneryShare));
    }

    /**
     * Explicitly registers one leisure facility of any family with per-metric scores and its own id and tags.
     * SCENERY always goes through {@link FacilityScenerySources}; LEISURE is registered beside it as its own source.
     * A metric with a non-positive score removes that metric's entry for the same id and leaves the other metric
     * untouched. Returns the registered LEISURE source when present, otherwise the registered SCENERY source, or null
     * when neither metric has a positive score.
     */
    public static FacilityMetricSource publish(ResourceLocation family, Set<ResourceLocation> tags, UUID venue,
            ResourceKey<Level> dimension, BlockPos anchor, Map<FacilityMetric, Double> rawScores) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(venue, "venue");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(rawScores, "rawScores");
        FacilityMetricSource leisureSource = null;
        FacilityMetricSource scenerySource = null;
        for (Map.Entry<FacilityMetric, Double> entry : rawScores.entrySet()) {
            FacilityMetric metric = Objects.requireNonNull(entry.getKey(), "metric");
            double raw = entry.getValue() == null ? 0.0D : entry.getValue();
            if (metric == FacilityMetric.SCENERY) {
                scenerySource = FacilityScenerySources.publish(family, tags, venue, dimension, anchor, raw);
            } else {
                leisureSource = publishLeisure(family, tags, venue, dimension, anchor, raw);
            }
        }
        return leisureSource != null ? leisureSource : scenerySource;
    }

    public static void remove(ResourceLocation family, UUID venue) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(venue, "venue");
        FacilityScenerySources.remove(family, venue);
        FacilityMetricField.remove(FacilityMetric.LEISURE, sourceId(family, venue));
    }

    private static FacilityMetricSource publishScores(ResourceLocation family, Set<ResourceLocation> tags, UUID venue,
            ResourceKey<Level> dimension, BlockPos anchor, double leisure, double scenery) {
        FacilityMetricSource leisureSource = publishLeisure(family, tags, venue, dimension, anchor, leisure);
        FacilityMetricSource scenerySource = FacilityScenerySources.publish(family, tags, venue, dimension, anchor,
            scenery);
        return leisureSource != null ? leisureSource : scenerySource;
    }

    private static FacilityMetricSource publishLeisure(ResourceLocation family, Set<ResourceLocation> tags,
            UUID venue, ResourceKey<Level> dimension, BlockPos anchor, double raw) {
        ResourceLocation id = sourceId(family, venue);
        double cap = FacilityMetricSettings.current().ceiling(FacilityMetric.LEISURE);
        double clamped = Double.isFinite(raw) && raw > 0.0D && cap > 0.0D ? Math.min(raw, cap) : 0.0D;
        if (clamped <= 0.0D) {
            FacilityMetricField.remove(FacilityMetric.LEISURE, id);
            return null;
        }
        FacilityMetricSource source = new FacilityMetricSource(id, family, tags, FacilityMetric.LEISURE, clamped,
            dimension, anchor);
        FacilityMetricField.register(FacilityMetric.LEISURE, source);
        return source;
    }

    private static double share(double value) {
        if (!Double.isFinite(value)) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }
}
