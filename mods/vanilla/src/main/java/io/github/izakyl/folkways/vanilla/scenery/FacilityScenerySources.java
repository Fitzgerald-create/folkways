package io.github.izakyl.folkways.vanilla.scenery;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Publishes each of the five production facilities as one aggregated {@link ScenerySource} on the unified M30 read
 * layer whenever its existing building evaluation updates. It does not scan blocks or run on a tick of its own.
 */
public final class FacilityScenerySources {

    private FacilityScenerySources() {
    }

    /** The scene source id of one facility instance. */
    public static ResourceLocation sourceId(ResourceLocation family, UUID facility) {
        return ScenerySource.facilityId(family, facility);
    }

    /** Publishes or clears one facility's aggregated scenery source from its current evaluation. */
    public static ScenerySource publish(ResourceLocation family, UUID facility, ResourceKey<Level> dimension,
            BlockPos anchor, BuildingEvaluation evaluation) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(evaluation, "evaluation");
        double score = ScenerySource.scoreOf(evaluation);
        ResourceLocation id = sourceId(family, facility);
        if (score <= 0.0D) {
            SceneryField.remove(id);
            return null;
        }
        ScenerySource source = new ScenerySource(id, family, Set.of(), score, dimension, anchor);
        SceneryField.register(source);
        return source;
    }

    /** Publishes a facility source anchored at the centre of its zone cells. */
    public static ScenerySource publish(ResourceLocation family, UUID facility, ResourceKey<Level> dimension,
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
        SceneryField.remove(sourceId(family, facility));
    }

    /** Removes every source of one facility family. */
    public static void clearFamily(ResourceLocation family) {
        SceneryField.removeFamily(family);
    }
}
