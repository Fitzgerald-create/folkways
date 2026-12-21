package io.github.izakyl.folkways.core.street.api;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The road corridor's scenery reading. The shared implementation delegates to {@link RoadEnvironment}, which reads
 * the unified facility metric field's SCENERY metric at evenly spaced points along the segment, so road scenery,
 * adjacent facility scenery and distance decay all come from the same metric reader and nothing here edits any
 * facility's scenery value or reads LEISURE.
 */
@FunctionalInterface
public interface StreetScenerySource {

    /** The normalized 0-1 scenery reading along one segment, sampled at {@code samples} evenly spaced points. */
    double value(ServerLevel level, Vec3 from, Vec3 to, int samples);

    static StreetScenerySource shared() {
        return (level, from, to, samples) -> RoadEnvironment.sceneryValue(level, from, to, samples);
    }
}
