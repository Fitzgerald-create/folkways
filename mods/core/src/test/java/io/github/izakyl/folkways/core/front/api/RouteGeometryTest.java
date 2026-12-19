package io.github.izakyl.folkways.core.front.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

public final class RouteGeometryTest {

    private static final BlockPos A = new BlockPos(0, 64, 0);
    private static final BlockPos B = new BlockPos(4, 64, 0);
    private static final BlockPos C = new BlockPos(4, 64, 4);

    @Test
    public void sharpRouteSamplesItsOwnPoints() {
        List<BlockPos> points = List.of(A, B, C);
        List<Double> radii = RouteGeometry.normalizeRadii(3, List.of());
        assertFalse(RouteGeometry.any(radii));
        List<Vec3> line = RouteGeometry.sample(points, radii);
        assertEquals(3, line.size());
        assertEquals(new Vec3(0.5D, 64.0D, 0.5D), line.get(0));
        assertEquals(new Vec3(4.5D, 64.0D, 0.5D), line.get(1));
        assertEquals(new Vec3(4.5D, 64.0D, 4.5D), line.get(2));
    }

    @Test
    public void endpointsNeverRoundAndAreReported() {
        List<BlockPos> points = List.of(A, B, C);
        List<Double> radii = RouteGeometry.normalizeRadii(3, List.of(4.0D, 4.0D, 4.0D));
        assertEquals(0.0D, radii.get(0), 0.0D);
        assertEquals(4.0D, radii.get(1), 0.0D);
        assertEquals(0.0D, radii.get(2), 0.0D);
        List<Double> requested = List.of(1.0D, 0.0D, 1.0D);
        assertEquals(RouteGeometry.Restriction.ENDPOINT, RouteGeometry.restriction(0, points, requested));
        assertEquals(RouteGeometry.Restriction.ENDPOINT, RouteGeometry.restriction(2, points, requested));
        assertEquals(0.0D, RouteGeometry.effectiveRadius(0, points, requested), 0.0D);
        assertEquals(0.0D, RouteGeometry.effectiveRadius(2, points, requested), 0.0D);
        assertEquals(0.0D, RouteGeometry.limit(0, points), 0.0D);
        List<Vec3> line = RouteGeometry.sample(points, radii);
        assertEquals(new Vec3(0.5D, 64.0D, 0.5D), line.getFirst());
        assertEquals(new Vec3(4.5D, 64.0D, 4.5D), line.getLast());
    }

    @Test
    public void radiusQuantizesToQuarterBlocksAndLimits() {
        assertEquals(0.25D, RouteGeometry.clamp(0.1D), 0.0D);
        assertEquals(0.25D, RouteGeometry.clamp(0.3D), 0.0D);
        assertEquals(0.5D, RouteGeometry.clamp(0.4D), 0.0D);
        assertEquals(1.5D, RouteGeometry.clamp(1.49D), 0.0D);
        assertEquals(64.0D, RouteGeometry.clamp(64.0D), 0.0D);
        assertEquals(64.0D, RouteGeometry.clamp(100.0D), 0.0D);
        assertEquals(0.0D, RouteGeometry.clamp(0.0D), 0.0D);
        assertEquals(0.0D, RouteGeometry.clamp(-2.0D), 0.0D);
    }

    @Test
    public void radiusIsLimitedByAdjacentStretches() {
        List<BlockPos> points = List.of(A, B, C);
        assertEquals(2.0D, RouteGeometry.limit(1, points), 0.0D);
        List<Double> requested = List.of(0.0D, 10.0D, 0.0D);
        assertEquals(2.0D, RouteGeometry.effectiveRadius(1, points, requested), 0.0D);
        assertEquals(RouteGeometry.Restriction.SEGMENT_LENGTH, RouteGeometry.restriction(1, points, requested));
        List<Vec3> line = RouteGeometry.sample(points, requested);
        assertTrue("rounded corner adds arc samples", line.size() > 3);
        Vec3 corner = new Vec3(4.5D, 64.0D, 0.5D);
        for (Vec3 point : line) {
            assertTrue("the sharp corner is cut away", point.distanceTo(corner) > 0.5D);
        }
        Vec3 centre = new Vec3(2.5D, 64.0D, 2.5D);
        boolean onArc = false;
        for (Vec3 point : line) {
            double fromCentre = Math.hypot(point.x - centre.x, point.z - centre.z);
            if (Math.abs(fromCentre - 2.0D) < 0.02D) {
                onArc = true;
            }
        }
        assertTrue("samples follow the arc around the centre", onArc);
        assertTrue("arc samples stay within the rounding quadrant", line.subList(1, line.size() - 1).stream()
            .allMatch(point -> point.x >= 2.5D - 1.0E-6D && point.z <= 2.5D + 1.0E-6D));
        assertEquals(new Vec3(2.5D, 64.0D, 0.5D), line.get(1));
        assertEquals(new Vec3(4.5D, 64.0D, 2.5D), line.get(line.size() - 2));
    }

    @Test
    public void shorterAdjacentStretchShrinksTheLimit() {
        List<BlockPos> points = List.of(new BlockPos(0, 64, 0), new BlockPos(2, 64, 0), new BlockPos(2, 64, 8));
        assertEquals(1.0D, RouteGeometry.limit(1, points), 0.0D);
        assertEquals(1.0D, RouteGeometry.effectiveRadius(1, points, List.of(0.0D, 4.0D, 0.0D)), 0.0D);
    }

    @Test
    public void reversalHasNoRoomToRound() {
        List<BlockPos> points = List.of(A, new BlockPos(8, 64, 0), A);
        assertEquals(0.0D, RouteGeometry.limit(1, points), 0.0D);
        assertEquals(0.0D, RouteGeometry.effectiveRadius(1, points, List.of(0.0D, 1.0D, 0.0D)), 0.0D);
        assertEquals(3, RouteGeometry.sample(points, List.of(0.0D, 1.0D, 0.0D)).size());
    }

    @Test
    public void straightNodeKeepsTheLargestRadius() {
        List<BlockPos> points = List.of(new BlockPos(0, 64, 0), new BlockPos(4, 64, 0), new BlockPos(8, 64, 0));
        assertEquals(RouteGeometry.MAX_RADIUS, RouteGeometry.limit(1, points), 0.0D);
        assertEquals(64.0D, RouteGeometry.effectiveRadius(1, points, List.of(0.0D, 64.0D, 0.0D)), 0.0D);
        List<Vec3> line = RouteGeometry.sample(points, List.of(0.0D, 64.0D, 0.0D));
        assertEquals(3, line.size());
    }

    @Test
    public void unitsRoundTripAndRejectMismatchedLengths() {
        List<Double> radii = List.of(0.0D, 0.25D, 1.5D, 64.0D, 0.0D);
        int[] units = RouteGeometry.toUnits(radii);
        assertEquals(1, units[1]);
        assertEquals(6, units[2]);
        assertEquals(256, units[3]);
        assertEquals(radii, RouteGeometry.fromUnits(units, 5));
        List<Double> missing = RouteGeometry.fromUnits(null, 3);
        assertEquals(List.of(0.0D, 0.0D, 0.0D), missing);
        List<Double> mismatched = RouteGeometry.fromUnits(units, 3);
        assertEquals(List.of(0.0D, 0.0D, 0.0D), mismatched);
        assertEquals("1.5", RouteGeometry.formatRadius(1.5D));
        assertEquals("2", RouteGeometry.formatRadius(2.0D));
    }

    @Test
    public void viewIsAnImmutableSnapshotWithLazySampling() {
        List<BlockPos> points = List.of(A, B, C);
        PathGeometryView view = PathGeometryView.of(points, List.of(0.0D, 1.5D, 0.0D));
        assertEquals(1.5D, view.radius(1), 0.0D);
        assertEquals(2.0D, view.limit(1), 0.0D);
        assertEquals(RouteGeometry.Restriction.NONE, view.restriction(1));
        assertSame(view.centreline(), view.centreline());
        PathGeometryView sharper = view.withRadius(1, 0.0D);
        assertEquals(0.0D, sharper.radius(1), 0.0D);
        assertEquals(1.5D, view.radius(1), 0.0D);
        PathGeometryView wider = view.withRadius(1, 10.0D);
        assertEquals(10.0D, wider.radius(1), 0.0D);
        assertEquals(2.0D, wider.effectiveRadius(1), 0.0D);
        assertEquals(RouteGeometry.Restriction.SEGMENT_LENGTH, wider.restriction(1));
        PathGeometryView inserted = view.withInserted(1, new BlockPos(2, 64, 0));
        assertEquals(4, inserted.size());
        assertEquals(0.0D, inserted.radius(1), 0.0D);
        PathGeometryView removed = inserted.withRemoved(1);
        assertEquals(points, removed.points());
        PathGeometryView two = PathGeometryView.of(List.of(A, B));
        assertEquals(two, two.withRemoved(0));
        assertFalse(RouteGeometry.any(view.withRadiiReset().radii()));
        assertEquals(new BlockPos(1, 64, 0), view.withPoint(1, new BlockPos(1, 64, 0)).points().get(1));
    }
}
