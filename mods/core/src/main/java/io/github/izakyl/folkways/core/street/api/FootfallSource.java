package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.colony.api.Colony;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Optional read-only footfall summary for a point of a road. The shared implementation counts completed buildings
 * near the point within the configured radius; it only reads {@link Buildings} and never feeds anything back into
 * production, residents or scenery.
 */
@FunctionalInterface
public interface FootfallSource {

    /** The normalized 0-1 footfall reading at one point, or 0 when footfall is off or nothing is near. */
    double value(ServerLevel level, Colony colony, BlockPos at, StreetCrowdSettings settings);

    static FootfallSource nearbyBuildings() {
        return (level, colony, at, settings) -> {
            if (!settings.footfallEnabled()) {
                return 0.0D;
            }
            double radius = settings.footfallRadius();
            double radiusSqr = radius * radius;
            int count = 0;
            for (Building building : Buildings.all(colony)) {
                if (!building.anchor().in(level)) {
                    continue;
                }
                BlockPos anchor = building.anchor().block(level);
                boolean near = radius <= 0.0D ? anchor.equals(at) : anchor.distSqr(at) <= radiusSqr;
                if (near) {
                    count++;
                }
            }
            return Math.min(1.0D, count / settings.footfallCap());
        };
    }
}
