package io.github.izakyl.folkways.core.front.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Shared geometry of a marked route: the corner radius kept at each node, and the centreline sampled from it.
 * Both the server's patterns and the client's previews read the same samples, so what the player sees is what
 * the road is drawn to. A radius of zero leaves a sharp corner, and a route with no radii samples to its own
 * points unchanged, so every path saved before radii existed keeps its exact shape.
 */
public final class RouteGeometry {

    /** A sharp corner. */
    public static final double NONE = 0.0D;

    /** The smallest corner radius a node may keep. */
    public static final double MIN_RADIUS = 0.25D;

    /** The largest corner radius any node may keep. */
    public static final double MAX_RADIUS = 64.0D;

    /** Radii are kept in quarter blocks. */
    public static final double STEP = 0.25D;

    /** The most points a sampled centreline may hold. */
    public static final int MAX_SAMPLES = 16384;

    /** The most arc samples one corner may contribute. */
    private static final int MOST_ARC_SAMPLES = 64;

    /** How far apart arc samples are laid, in blocks. */
    private static final double ARC_STEP = 0.75D;

    private static final double EPSILON = 1.0E-9D;

    /** Why a node's requested radius is held down. */
    public enum Restriction {
        /** The requested radius is kept. */
        NONE,
        /** An open route's first or last node never rounds. */
        ENDPOINT,
        /** The adjacent stretches are too short for the requested radius. */
        SEGMENT_LENGTH
    }

    private RouteGeometry() {
    }

    /** Quantises a requested radius: zero stays sharp, a positive one at least the smallest step, at most the largest. */
    public static double clamp(double radius) {
        if (!(radius > 0.0D) || Double.isNaN(radius)) {
            return NONE;
        }
        double capped = Math.min(radius, MAX_RADIUS);
        double rounded = Math.round(capped / STEP) * STEP;
        if (rounded < MIN_RADIUS) {
            rounded = MIN_RADIUS;
        }
        return Math.min(rounded, MAX_RADIUS);
    }

    /** One normalised radius per point, endpoints always sharp and missing values sharp. */
    public static List<Double> normalizeRadii(int count, List<Double> radii) {
        if (count <= 0) {
            return List.of();
        }
        List<Double> normalized = new ArrayList<>(count);
        for (int at = 0; at < count; at++) {
            if (at == 0 || at == count - 1 || radii == null || at >= radii.size() || radii.get(at) == null) {
                normalized.add(NONE);
            } else {
                normalized.add(clamp(radii.get(at)));
            }
        }
        return List.copyOf(normalized);
    }

    /** Whether any node of the list asks for a rounding. */
    public static boolean any(List<Double> radii) {
        if (radii == null) {
            return false;
        }
        for (Double radius : radii) {
            if (radius != null && radius > 0.0D) {
                return true;
            }
        }
        return false;
    }

    /** The radius at a node, sharp when the list is short. */
    public static double radiusAt(List<Double> radii, int index) {
        return radii == null || index < 0 || index >= radii.size() || radii.get(index) == null
            ? NONE : radii.get(index);
    }

    /** Radii as quarter-block whole numbers, the persisted and carried form. */
    public static int[] toUnits(List<Double> radii) {
        int[] units = new int[radii == null ? 0 : radii.size()];
        for (int at = 0; at < units.length; at++) {
            units[at] = (int) Math.round(radiusAt(radii, at) / STEP);
        }
        return units;
    }

    /** Radii read from quarter-block whole numbers; a missing or mismatched array reads as sharp corners. */
    public static List<Double> fromUnits(int[] units, int count) {
        if (units == null || units.length != count) {
            return normalizeRadii(count, List.of());
        }
        List<Double> radii = new ArrayList<>(count);
        for (int at = 0; at < count; at++) {
            radii.add(at == 0 || at == count - 1 ? NONE : clamp(units[at] * STEP));
        }
        return List.copyOf(radii);
    }

    /** The largest radius the point at {@code index} may keep before its two stretches run out of room. */
    public static double limit(int index, List<BlockPos> points) {
        if (points == null || index <= 0 || index >= points.size() - 1 || points.size() < 3) {
            return NONE;
        }
        BlockPos previous = points.get(index - 1);
        BlockPos here = points.get(index);
        BlockPos next = points.get(index + 1);
        double ax = here.getX() - previous.getX();
        double az = here.getZ() - previous.getZ();
        double bx = next.getX() - here.getX();
        double bz = next.getZ() - here.getZ();
        double first = Math.hypot(ax, az);
        double second = Math.hypot(bx, bz);
        if (first < EPSILON || second < EPSILON) {
            return NONE;
        }
        double dot = Math.max(-1.0D, Math.min(1.0D, (ax * bx + az * bz) / (first * second)));
        double cross = (ax * bz - az * bx) / (first * second);
        double turn = Math.atan2(Math.abs(cross), dot);
        if (turn < 1.0E-4D) {
            return MAX_RADIUS;
        }
        if (Math.PI - turn < 1.0E-4D) {
            return NONE;
        }
        double bound = Math.min(first, second) / 2.0D / Math.tan(turn / 2.0D);
        if (bound > MAX_RADIUS) {
            bound = MAX_RADIUS;
        }
        double quantized = Math.floor(bound / STEP + EPSILON) * STEP;
        return quantized < MIN_RADIUS ? NONE : quantized;
    }

    /** The radius a node keeps once the stretches beside it have their say. */
    public static double effectiveRadius(int index, List<BlockPos> points, List<Double> radii) {
        if (points == null || index <= 0 || index >= points.size() - 1) {
            return NONE;
        }
        double wanted = clamp(radiusAt(radii, index));
        if (wanted <= NONE) {
            return NONE;
        }
        return Math.min(wanted, limit(index, points));
    }

    /** Why the requested radius at a node is held down, if it is. */
    public static Restriction restriction(int index, List<BlockPos> points, List<Double> radii) {
        double wanted = clamp(radiusAt(radii, index));
        if (wanted <= NONE) {
            return Restriction.NONE;
        }
        if (points == null || index <= 0 || index >= points.size() - 1) {
            return Restriction.ENDPOINT;
        }
        if (wanted > limit(index, points) + EPSILON) {
            return Restriction.SEGMENT_LENGTH;
        }
        return Restriction.NONE;
    }

    /** The centreline from the control points, each rounding its corner as far as its radius allows. */
    public static List<Vec3> sample(List<BlockPos> points, List<Double> radii) {
        if (points == null || points.isEmpty()) {
            return List.of();
        }
        List<Vec3> control = new ArrayList<>(points.size());
        for (BlockPos point : points) {
            control.add(new Vec3(point.getX() + 0.5D, point.getY(), point.getZ() + 0.5D));
        }
        if (points.size() < 3) {
            return List.copyOf(control);
        }
        List<Double> normalized = normalizeRadii(points.size(), radii);
        boolean rounded = false;
        double[] effective = new double[points.size()];
        for (int at = 1; at < points.size() - 1; at++) {
            effective[at] = effectiveRadius(at, points, normalized);
            rounded |= effective[at] > NONE;
        }
        if (!rounded) {
            return List.copyOf(control);
        }
        List<Vec3> sampled = new ArrayList<>();
        sampled.add(control.getFirst());
        for (int at = 1; at < points.size() - 1; at++) {
            double radius = effective[at];
            if (radius <= NONE) {
                sampled.add(control.get(at));
                continue;
            }
            appendCorner(sampled, points, at, radius, sampled.size());
        }
        sampled.add(control.getLast());
        List<Vec3> clean = new ArrayList<>(sampled.size());
        for (Vec3 point : sampled) {
            if (clean.isEmpty() || clean.getLast().distanceToSqr(point) > 1.0E-12D) {
                clean.add(point);
            }
        }
        if (clean.size() > MAX_SAMPLES) {
            return List.copyOf(clean.subList(0, MAX_SAMPLES));
        }
        return List.copyOf(clean);
    }

    private static void appendCorner(List<Vec3> into, List<BlockPos> points, int at, double radius, int taken) {
        BlockPos previous = points.get(at - 1);
        BlockPos here = points.get(at);
        BlockPos next = points.get(at + 1);
        double ax = here.getX() - previous.getX();
        double az = here.getZ() - previous.getZ();
        double bx = next.getX() - here.getX();
        double bz = next.getZ() - here.getZ();
        double first = Math.hypot(ax, az);
        double second = Math.hypot(bx, bz);
        if (first < EPSILON || second < EPSILON) {
            into.add(controlOf(here));
            return;
        }
        double ux = ax / first;
        double uz = az / first;
        double vx = bx / second;
        double vz = bz / second;
        double dot = Math.max(-1.0D, Math.min(1.0D, ux * vx + uz * vz));
        double cross = ux * vz - uz * vx;
        double turn = Math.atan2(Math.abs(cross), dot);
        double px = here.getX() + 0.5D;
        double pz = here.getZ() + 0.5D;
        double y = here.getY();
        if (turn < 1.0E-4D) {
            into.add(new Vec3(px, y, pz));
            return;
        }
        double half = turn / 2.0D;
        double tangent = Math.min(radius * Math.tan(half), Math.min(first, second) / 2.0D);
        if (tangent <= EPSILON) {
            into.add(new Vec3(px, y, pz));
            return;
        }
        double ax0 = px - ux * tangent;
        double az0 = pz - uz * tangent;
        double bx0 = px + vx * tangent;
        double bz0 = pz + vz * tangent;
        // The centre sits along the turn's bisector, at r / cos(turn / 2) from the corner.
        double mx = vx - ux;
        double mz = vz - uz;
        double ml = Math.hypot(mx, mz);
        if (ml < EPSILON) {
            into.add(new Vec3(px, y, pz));
            return;
        }
        double distance = radius / Math.cos(half);
        double cx = px + mx / ml * distance;
        double cz = pz + mz / ml * distance;
        double from = Math.atan2(az0 - cz, ax0 - cx);
        double to = Math.atan2(bz0 - cz, bx0 - cx);
        double sweep = to - from;
        while (sweep <= -Math.PI) {
            sweep += Math.PI * 2.0D;
        }
        while (sweep > Math.PI) {
            sweep -= Math.PI * 2.0D;
        }
        int room = MAX_SAMPLES - taken - 2;
        if (room < 2) {
            into.add(new Vec3(px, y, pz));
            return;
        }
        int steps = Math.max(1, (int) Math.ceil(radius * turn / ARC_STEP));
        steps = Math.min(steps, MOST_ARC_SAMPLES);
        steps = Math.min(steps, room - 2);
        steps = Math.max(1, steps);
        into.add(new Vec3(ax0, y, az0));
        for (int step = 1; step < steps; step++) {
            double angle = from + sweep * step / steps;
            into.add(new Vec3(cx + radius * Math.cos(angle), y, cz + radius * Math.sin(angle)));
        }
        into.add(new Vec3(bx0, y, bz0));
    }

    private static Vec3 controlOf(BlockPos point) {
        return new Vec3(point.getX() + 0.5D, point.getY(), point.getZ() + 0.5D);
    }

    /** A radius written for the HUD: up to two decimals, trailing zeros dropped. */
    public static String formatRadius(double radius) {
        double value = Math.round(radius * 100.0D) / 100.0D;
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        String written = String.format(Locale.ROOT, "%.2f", value);
        while (written.endsWith("0")) {
            written = written.substring(0, written.length() - 1);
        }
        return written.endsWith(".") ? written.substring(0, written.length() - 1) : written;
    }
}
