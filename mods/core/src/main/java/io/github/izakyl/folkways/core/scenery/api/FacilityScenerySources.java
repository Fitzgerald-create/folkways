package io.github.izakyl.folkways.core.scenery.api;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * The one publish/remove path every production and leisure facility uses for its own scenery value on the unified
 * read layer's SCENERY metric. Each facility instance contributes at most one SCENERY source keyed by its facility id;
 * a non-positive own scenery value removes that source instead of registering an empty one. It never scans blocks or
 * runs on a tick of its own.
 */
public final class FacilityScenerySources {

    private FacilityScenerySources() {
    }

    /** The scene source id of one facility instance. */
    public static ResourceLocation sourceId(ResourceLocation family, UUID facility) {
        return FacilityMetricSource.facilityId(family, facility);
    }

    /**
     * The clamped own scenery value a facility publishes: non-finite or non-positive values are 0, and a positive
     * value never exceeds the configured SCENERY ceiling.
     */
    public static double ownScenery(double raw) {
        double cap = FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY);
        if (!Double.isFinite(raw) || raw <= 0.0D || !Double.isFinite(cap) || cap <= 0.0D) {
            return 0.0D;
        }
        return Math.min(raw, cap);
    }

    /**
     * The own scenery value of one production facility evaluation, kept on the W11/W9 rule:
     * {@link FacilityMetricSource#scoreOf(BuildingEvaluation)} already sums the authoritative
     * {@code folkways_core:scenery} effect key once and falls back to the W9 beauty property only when no key exists.
     */
    public static double ownScenery(BuildingEvaluation evaluation) {
        Objects.requireNonNull(evaluation, "evaluation");
        return ownScenery(FacilityMetricSource.scoreOf(evaluation));
    }

    /** Publishes or clears one production facility's SCENERY source from its current evaluation. */
    public static FacilityMetricSource publish(ResourceLocation family, UUID facility, ResourceKey<Level> dimension,
            BlockPos anchor, BuildingEvaluation evaluation) {
        Objects.requireNonNull(evaluation, "evaluation");
        return publish(family, Set.of(), facility, dimension, anchor, ownScenery(evaluation));
    }

    /**
     * Publishes or clears one facility's single SCENERY source from an already computed own scenery value. Non-positive
     * values remove the facility's SCENERY source and return null; positive values are clamped to the SCENERY ceiling.
     */
    public static FacilityMetricSource publish(ResourceLocation family, Set<ResourceLocation> tags, UUID facility,
            ResourceKey<Level> dimension, BlockPos anchor, double rawScenery) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        double score = ownScenery(rawScenery);
        ResourceLocation id = sourceId(family, facility);
        if (score <= 0.0D) {
            FacilityMetricField.remove(FacilityMetric.SCENERY, id);
            return null;
        }
        FacilityMetricSource source = new FacilityMetricSource(id, family, tags, FacilityMetric.SCENERY, score,
            dimension, anchor);
        FacilityMetricField.register(FacilityMetric.SCENERY, source);
        return source;
    }

    /** Publishes a facility source anchored at the centre of its zone cells. */
    public static FacilityMetricSource publish(ResourceLocation family, UUID facility, ResourceKey<Level> dimension,
            Collection<BlockPos> cells, BuildingEvaluation evaluation) {
        Objects.requireNonNull(cells, "cells");
        if (cells.isEmpty()) {
            return null;
        }
        return publish(family, facility, dimension, anchor(cells), evaluation);
    }

    /** The integer centre of a zone's cells. */
    public static BlockPos anchor(Collection<BlockPos> cells) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            Objects.requireNonNull(cell, "cell");
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        return new BlockPos((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2);
    }

    /** Removes one facility's source when its evaluation is dropped. */
    public static void remove(ResourceLocation family, UUID facility) {
        FacilityMetricField.remove(FacilityMetric.SCENERY, sourceId(family, facility));
    }

    /** Removes every source of one facility family from the SCENERY metric. */
    public static void clearFamily(ResourceLocation family) {
        FacilityMetricField.removeFamily(FacilityMetric.SCENERY, family);
    }
}
