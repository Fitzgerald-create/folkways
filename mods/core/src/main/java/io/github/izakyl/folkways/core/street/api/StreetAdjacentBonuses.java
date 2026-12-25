package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.Objects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** The installed {@link StreetAdjacentBonus} and a revision that advances whenever what it reads changes. */
public final class StreetAdjacentBonuses {

    private static volatile StreetAdjacentBonus installed = StreetAdjacentBonus.NONE;
    private static volatile long revision;

    private StreetAdjacentBonuses() {
    }

    public static void install(StreetAdjacentBonus bonus) {
        installed = Objects.requireNonNull(bonus, "bonus");
        revision++;
    }

    public static void reset() {
        installed = StreetAdjacentBonus.NONE;
        revision++;
    }

    /** Marks the bonus inputs as changed so cached street plans rebuild. */
    public static void changed() {
        revision++;
    }

    public static long revision() {
        return revision;
    }

    public static StreetAdjacentBonus current() {
        return installed;
    }

    public static StreetAdjacentBonus.Bonus at(ServerLevel level, Colony colony, Vec3 start, Vec3 end) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        StreetAdjacentBonus.Bonus bonus = installed.at(level, colony, start, end);
        return bonus == null ? StreetAdjacentBonus.Bonus.ZERO : bonus;
    }
}
