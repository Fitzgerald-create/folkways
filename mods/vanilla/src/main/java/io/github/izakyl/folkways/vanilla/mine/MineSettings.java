package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import java.util.Locale;

/**
 * The mine's data-pack tuning: cycle length, cooldown, per-cycle output cap, size scaling and the resident
 * attendance requirement. Every value lives in {@code building/mine.json}'s parameters and is re-read on reload.
 */
record MineSettings(int cycleTicks, int cooldownTicks, int maxUnits, int referenceCells, double sizeFactorMin,
        double sizeFactorMax, int attendanceWood, int attendanceMechanical, int attendanceDefault, double radius) {

    static final int DEFAULT_CYCLE_TICKS = 2_400;
    static final int DEFAULT_COOLDOWN_TICKS = 200;
    static final int DEFAULT_MAX_UNITS = 64;
    static final int DEFAULT_REFERENCE_CELLS = 64;
    static final double DEFAULT_SIZE_FACTOR_MIN = 0.5D;
    static final double DEFAULT_SIZE_FACTOR_MAX = 2.0D;
    static final int DEFAULT_ATTENDANCE_WOOD = 2;
    static final int DEFAULT_ATTENDANCE_MECHANICAL = 1;
    static final int DEFAULT_ATTENDANCE = 1;
    static final double DEFAULT_RADIUS = 8.0D;

    static final MineSettings DEFAULTS = new MineSettings(DEFAULT_CYCLE_TICKS, DEFAULT_COOLDOWN_TICKS,
        DEFAULT_MAX_UNITS, DEFAULT_REFERENCE_CELLS, DEFAULT_SIZE_FACTOR_MIN, DEFAULT_SIZE_FACTOR_MAX,
        DEFAULT_ATTENDANCE_WOOD, DEFAULT_ATTENDANCE_MECHANICAL, DEFAULT_ATTENDANCE, DEFAULT_RADIUS);

    static MineSettings of(BuildingProfile profile) {
        if (profile == null) {
            return DEFAULTS;
        }
        int cycleTicks = Math.max(1, profile.intParameter("mine.output.cycle_ticks", DEFAULT_CYCLE_TICKS));
        int cooldownTicks = Math.max(0, profile.intParameter("mine.output.cooldown_ticks", DEFAULT_COOLDOWN_TICKS));
        int maxUnits = Math.clamp(profile.intParameter("mine.output.max_units", DEFAULT_MAX_UNITS), 1,
            io.github.izakyl.folkways.core.output.api.OutputProfile.MAX_COUNT);
        int referenceCells = Math.max(1,
            profile.intParameter("mine.output.size_reference_cells", DEFAULT_REFERENCE_CELLS));
        double factorMin = Math.max(0.0D,
            profile.parameter("mine.output.size_factor_min", DEFAULT_SIZE_FACTOR_MIN));
        double factorMax = Math.max(factorMin,
            profile.parameter("mine.output.size_factor_max", DEFAULT_SIZE_FACTOR_MAX));
        int wood = Math.max(0, profile.intParameter("mine.resident.attendance_wood", DEFAULT_ATTENDANCE_WOOD));
        int mechanical = Math.max(0,
            profile.intParameter("mine.resident.attendance_mechanical", DEFAULT_ATTENDANCE_MECHANICAL));
        int fallback = Math.max(0, profile.intParameter("mine.resident.attendance_default", DEFAULT_ATTENDANCE));
        double radius = Math.max(0.0D, profile.parameter("mine.resident.attendance_radius", DEFAULT_RADIUS));
        return new MineSettings(cycleTicks, cooldownTicks, maxUnits, referenceCells, factorMin, factorMax,
            wood, mechanical, fallback, radius);
    }

    /** Ticks a cycle occupies before the next cycle may start: cycle length plus cooldown. */
    long interval() {
        return (long) cycleTicks + cooldownTicks;
    }

    /** The count multiplier that scales a cycle by the mine's actual working space. */
    double sizeFactor(int cells) {
        if (cells <= 0) {
            return sizeFactorMin;
        }
        double raw = cells / (double) referenceCells;
        return Math.clamp(raw, sizeFactorMin, sizeFactorMax);
    }

    /** The attendance a style needs: wood working needs more residents, mechanical less, anything else the default. */
    int attendanceFor(String styleId) {
        String id = styleId == null ? "" : styleId.toLowerCase(Locale.ROOT);
        if (id.contains("wood")) {
            return attendanceWood;
        }
        if (id.contains("mech")) {
            return attendanceMechanical;
        }
        return attendanceDefault;
    }
}
