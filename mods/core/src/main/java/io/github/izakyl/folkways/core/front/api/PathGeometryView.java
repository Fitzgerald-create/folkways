package io.github.izakyl.folkways.core.front.api;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * A read-only view of a marked route's geometry: its control points, the radius asked at each node and the
 * centreline sampled from them. Handing back a changed view never touches the original, and sampling is worked
 * out when it is first asked for, then kept for as long as the view lives.
 */
public final class PathGeometryView {

    private final List<BlockPos> points;
    private final List<Double> radii;
    private volatile List<Vec3> centreline;

    private PathGeometryView(List<BlockPos> points, List<Double> radii) {
        this.points = List.copyOf(points.stream().map(BlockPos::immutable).toList());
        this.radii = RouteGeometry.normalizeRadii(this.points.size(), radii);
    }

    public static PathGeometryView of(List<BlockPos> points, List<Double> radii) {
        return new PathGeometryView(points, radii);
    }

    public static PathGeometryView of(List<BlockPos> points) {
        return new PathGeometryView(points, List.of());
    }

    public List<BlockPos> points() {
        return points;
    }

    /** One radius per point, endpoints sharp; a route with no rounding is all zeros. */
    public List<Double> radii() {
        return radii;
    }

    public int size() {
        return points.size();
    }

    public double radius(int index) {
        return RouteGeometry.radiusAt(radii, index);
    }

    /** The largest radius this node's neighbours leave room for. */
    public double limit(int index) {
        return RouteGeometry.limit(index, points);
    }

    public RouteGeometry.Restriction restriction(int index) {
        return RouteGeometry.restriction(index, points, radii);
    }

    public double effectiveRadius(int index) {
        return RouteGeometry.effectiveRadius(index, points, radii);
    }

    /** The centreline, sampled on first use with the shared geometry. */
    public List<Vec3> centreline() {
        List<Vec3> sampled = centreline;
        if (sampled == null) {
            sampled = RouteGeometry.sample(points, radii);
            centreline = sampled;
        }
        return sampled;
    }

    /** The same route with one node's radius changed; endpoints and limits are settled on construction. */
    public PathGeometryView withRadius(int index, double radius) {
        if (index < 0 || index >= points.size()) {
            return this;
        }
        List<Double> next = new ArrayList<>(radii);
        next.set(index, radius);
        return new PathGeometryView(points, next);
    }

    public PathGeometryView withPoint(int index, BlockPos point) {
        if (index < 0 || index >= points.size()) {
            return this;
        }
        List<BlockPos> next = new ArrayList<>(points);
        next.set(index, point);
        return new PathGeometryView(next, radii);
    }

    /** A node inserted before {@code at}, sharp until rounded. */
    public PathGeometryView withInserted(int at, BlockPos point) {
        if (at < 0 || at > points.size()) {
            return this;
        }
        List<BlockPos> nextPoints = new ArrayList<>(points);
        nextPoints.add(at, point);
        List<Double> nextRadii = new ArrayList<>(radii);
        nextRadii.add(at, RouteGeometry.NONE);
        return new PathGeometryView(nextPoints, nextRadii);
    }

    /** A node removed; the last two nodes of a route are never removed. */
    public PathGeometryView withRemoved(int index) {
        if (points.size() <= 2 || index < 0 || index >= points.size()) {
            return this;
        }
        List<BlockPos> nextPoints = new ArrayList<>(points);
        nextPoints.remove(index);
        List<Double> nextRadii = new ArrayList<>(radii);
        nextRadii.remove(index);
        return new PathGeometryView(nextPoints, nextRadii);
    }

    public PathGeometryView withRadiiReset() {
        return new PathGeometryView(points, List.of());
    }
}
