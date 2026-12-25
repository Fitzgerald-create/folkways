package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The trait bonus an adjacent facility adds to one road segment: the scenery reading is raised by the bonus points
 * and the crowd density is multiplied by one plus the crowd factor. No street-facing facility grants one by default.
 */
@FunctionalInterface
public interface StreetAdjacentBonus {

    StreetAdjacentBonus NONE = (level, colony, start, end) -> Bonus.ZERO;

    /** The bonus of one segment from its two end points; the registry guards against a null answer. */
    Bonus at(ServerLevel level, Colony colony, Vec3 start, Vec3 end);

    /** A revision number that changes whenever bonuses change, so the cached street plans rebuild. */
    default long revision() {
        return 0L;
    }

    /** One segment's bonus: scenery points added to the 0-1 reading and the crowd factor added to one. */
    record Bonus(double scenery, double crowd) {

        public static final Bonus ZERO = new Bonus(0.0D, 0.0D);

        public Bonus {
            if (!Double.isFinite(scenery) || !Double.isFinite(crowd)) {
                throw new IllegalArgumentException("street adjacent bonus must be finite");
            }
        }
    }
}
