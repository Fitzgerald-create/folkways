package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Optional read-only footfall summary for a point of a road. The shared implementation delegates to
 * {@link RoadEnvironment}, which counts completed buildings near the point within the configured radius; it only
 * reads {@link io.github.izakyl.folkways.core.build.Buildings} and never feeds anything back into production,
 * residents or scenery.
 */
@FunctionalInterface
public interface FootfallSource {

    /** The normalized 0-1 footfall reading at one point, or 0 when footfall is off or nothing is near. */
    double value(ServerLevel level, Colony colony, BlockPos at, StreetCrowdSettings settings);

    static FootfallSource nearbyBuildings() {
        return (level, colony, at, settings) -> RoadEnvironment.footfallValue(level, colony, at, settings);
    }
}
