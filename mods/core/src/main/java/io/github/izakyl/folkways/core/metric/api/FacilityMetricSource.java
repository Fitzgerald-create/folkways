package io.github.izakyl.folkways.core.metric.api;

import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * One in-memory facility metric source: an explicitly registered facility, venue, road or other place that
 * contributes raw scores to one or both independent metrics at one anchor in one dimension. Nothing here is saved
 * to a world.
 */
public record FacilityMetricSource(ResourceLocation id, ResourceLocation family, Set<ResourceLocation> tags,
        Map<FacilityMetric, Double> scores, ResourceKey<Level> dimension, BlockPos anchor) {

    public FacilityMetricSource {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(scores, "scores");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        for (Map.Entry<FacilityMetric, Double> entry : scores.entrySet()) {
            FacilityMetric metric = Objects.requireNonNull(entry.getKey(), "metric");
            Double score = entry.getValue();
            if (score == null || !Double.isFinite(score) || score < 0.0D) {
                throw new IllegalArgumentException(
                    metric.id() + " score must be a non-negative finite number: " + score);
            }
        }
        scores = Map.copyOf(scores);
        tags = Set.copyOf(tags);
        anchor = anchor.immutable();
    }

    /** One source carrying a single metric score. */
    public FacilityMetricSource(ResourceLocation id, ResourceLocation family, Set<ResourceLocation> tags,
            FacilityMetric metric, double score, ResourceKey<Level> dimension, BlockPos anchor) {
        this(id, family, tags, Map.of(Objects.requireNonNull(metric, "metric"), score), dimension, anchor);
    }

    /** The raw score contributed to one metric; a metric not carried by this source contributes zero. */
    public double score(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        return scores.getOrDefault(metric, 0.0D);
    }

    /** Whether this source carries a positive raw score for the given metric. */
    public boolean contributes(FacilityMetric metric) {
        return score(metric) > 0.0D;
    }

    /** A copy carrying the given score for one metric while keeping every other metric unchanged. */
    public FacilityMetricSource withScore(FacilityMetric metric, double score) {
        Objects.requireNonNull(metric, "metric");
        Map<FacilityMetric, Double> changed = new java.util.EnumMap<>(FacilityMetric.class);
        changed.putAll(scores);
        changed.put(metric, score);
        return new FacilityMetricSource(id, family, tags, changed, dimension, anchor);
    }

    /** The stable source id of one facility instance of the given family. */
    public static ResourceLocation facilityId(ResourceLocation family, UUID facility) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(facility, "facility");
        return ResourceLocation.fromNamespaceAndPath(family.getNamespace(), family.getPath() + "/" + facility);
    }

    /** Builds the single aggregated scenery source one production facility publishes from its current evaluation. */
    public static FacilityMetricSource facility(ResourceLocation family, UUID facility, ResourceKey<Level> dimension,
            BlockPos anchor, BuildingEvaluation evaluation) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(evaluation, "evaluation");
        return new FacilityMetricSource(facilityId(family, facility), family, Set.of(),
            Map.of(FacilityMetric.SCENERY, scoreOf(evaluation)), dimension, anchor);
    }

    /**
     * The authoritative scenery score of one production facility evaluation. The W11 {@code folkways_core:scenery}
     * effect key is the only counted source, summed once per matching active contribution across all of the
     * facility's own effect scopes and clamped by the configured W11 scenery ceiling. The W9
     * {@code BuildingEvaluation.scenery()} property is the same source written in the older beauty form: it is
     * recognized only when the evaluation carries no scenery effect key at all, and is never added on top of the key
     * total.
     */
    public static double scoreOf(BuildingEvaluation evaluation) {
        Objects.requireNonNull(evaluation, "evaluation");
        double keyed = 0.0D;
        boolean hasKey = false;
        for (BuildingEvaluation.Contribution contribution : evaluation.contributions()) {
            BuildingEffect effect = contribution.effect();
            if (!FacilityEffectKeys.SCENERY.equals(effect.stat())) {
                continue;
            }
            FacilityEffectKeys.validate(effect);
            hasKey = true;
            if (effect.operation() == BuildingEffect.Operation.ADD) {
                keyed += effect.value();
            }
        }
        double raw = hasKey ? keyed : evaluation.scenery();
        double cap = FacilityEffects.settings().sceneryCap();
        if (!Double.isFinite(raw) || raw <= 0.0D) {
            return 0.0D;
        }
        return Math.min(raw, cap);
    }
}
