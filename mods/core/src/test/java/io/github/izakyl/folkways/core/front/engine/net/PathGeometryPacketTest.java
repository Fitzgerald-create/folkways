package io.github.izakyl.folkways.core.front.engine.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class PathGeometryPacketTest {

    private static final List<BlockPos> POINTS = List.of(
        new BlockPos(0, 64, 0), new BlockPos(4, 64, 0), new BlockPos(4, 64, 4));

    @Test
    public void pointsAndRadiiRoundTripOnTheWire() {
        var buffer = Unpooled.buffer();
        PathWire.points(buffer, POINTS);
        PathWire.radii(buffer, List.of(0.0D, 2.25D, 0.0D));
        assertEquals(POINTS, PathWire.points(buffer));
        assertEquals(List.of(0.0D, 2.25D, 0.0D), PathWire.radii(buffer, POINTS.size()));
        assertFalse(buffer.isReadable());
    }

    @Test
    public void aMessageEndingAfterItsPointsIsReadAsSharp() {
        var buffer = Unpooled.buffer();
        PathWire.points(buffer, POINTS);
        assertEquals(POINTS, PathWire.points(buffer));
        List<Double> radii = PathWire.radii(buffer, POINTS.size());
        assertEquals(List.of(), radii);
        assertFalse(RouteGeometry.any(RouteGeometry.normalizeRadii(POINTS.size(), radii)));
    }

    @Test
    public void radiiCountThatDoesNotMatchItsPointsAreIgnored() {
        var buffer = Unpooled.buffer();
        PathWire.radii(buffer, List.of(0.0D, 2.0D, 0.0D));
        assertEquals(List.of(), PathWire.radii(buffer, 2));
    }

    @Test
    public void oldCreatePathConstructorHasNoRadiiAndNormalizesEndpoints() {
        CreatePathPacket old = new CreatePathPacket(java.util.UUID.randomUUID(), POINTS,
            ResourceLocation.fromNamespaceAndPath("folkways_core", "road"), new CompoundTag(), POINTS.getFirst());
        assertFalse(RouteGeometry.any(old.radii()));
        CreatePathPacket rounded = new CreatePathPacket(java.util.UUID.randomUUID(), POINTS,
            ResourceLocation.fromNamespaceAndPath("folkways_core", "road"), new CompoundTag(), POINTS.getFirst(),
            List.of(5.0D, 1.25D, 5.0D));
        assertEquals(0.0D, rounded.radii().get(0), 0.0D);
        assertEquals(1.25D, rounded.radii().get(1), 0.0D);
        assertEquals(0.0D, rounded.radii().get(2), 0.0D);
        assertTrue(rounded.points().equals(POINTS));
    }
}
