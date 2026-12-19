package io.github.izakyl.folkways.core.build.draft;

import static org.junit.Assert.assertEquals;

import io.github.izakyl.folkways.core.front.api.PathGeometryView;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.starlark.java.eval.StarlarkList;
import org.junit.Test;

public final class DraftSiteCentrelineTest {

    private static final List<BlockPos> POINTS = List.of(
        new BlockPos(0, 64, 0), new BlockPos(4, 64, 0), new BlockPos(4, 64, 4));

    @Test
    public void patternCentrelineMatchesTheSharedClientSampling() throws Exception {
        List<Double> radii = List.of(0.0D, 2.0D, 0.0D);
        DraftSite.PathLine line = new DraftSite.PathLine(POINTS, radii);
        StarlarkList<DraftSite.PathPoint> sampled = line.centreline();
        List<Vec3> shared = PathGeometryView.of(POINTS, radii).centreline();
        assertEquals(shared.size(), sampled.size());
        for (int at = 0; at < shared.size(); at++) {
            DraftSite.PathPoint point = sampled.get(at);
            assertEquals(shared.get(at).x, point.starlarkX().toDouble(), 0.0D);
            assertEquals((int) Math.round(shared.get(at).y), point.starlarkY().toInt("y"));
            assertEquals(shared.get(at).z, point.starlarkZ().toDouble(), 0.0D);
        }
    }

    @Test
    public void sharpPathCentrelineIsTheOldPolyline() throws Exception {
        DraftSite.PathLine line = new DraftSite.PathLine(POINTS);
        StarlarkList<DraftSite.PathPoint> sampled = line.centreline();
        assertEquals(POINTS.size(), sampled.size());
        for (int at = 0; at < POINTS.size(); at++) {
            BlockPos point = POINTS.get(at);
            DraftSite.PathPoint sample = sampled.get(at);
            assertEquals(point.getX() + 0.5D, sample.starlarkX().toDouble(), 0.0D);
            assertEquals(point.getY(), sample.starlarkY().toInt("y"));
            assertEquals(point.getZ() + 0.5D, sample.starlarkZ().toDouble(), 0.0D);
        }
        assertEquals(3, line.points().size());
    }
}
