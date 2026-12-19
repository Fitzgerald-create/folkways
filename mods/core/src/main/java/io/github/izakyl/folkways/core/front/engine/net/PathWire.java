package io.github.izakyl.folkways.core.front.engine.net;

import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.VarInt;

/** How a route's points and node radii travel between client and server. */
final class PathWire {

    static final int MAX_POINTS = 4096;

    private PathWire() {
    }

    static void points(ByteBuf buffer, List<BlockPos> points) {
        int size = Math.min(points.size(), MAX_POINTS);
        VarInt.write(buffer, size);
        for (int at = 0; at < size; at++) {
            BlockPos.STREAM_CODEC.encode(buffer, points.get(at));
        }
    }

    static List<BlockPos> points(ByteBuf buffer) {
        int count = VarInt.read(buffer);
        if (count < 0 || count > MAX_POINTS) {
            throw new IllegalArgumentException("Invalid route point count " + count);
        }
        List<BlockPos> points = new ArrayList<>(count);
        for (int at = 0; at < count; at++) {
            points.add(BlockPos.STREAM_CODEC.decode(buffer));
        }
        return List.copyOf(points);
    }

    static void radii(ByteBuf buffer, List<Double> radii) {
        int[] units = RouteGeometry.toUnits(radii);
        VarInt.write(buffer, units.length);
        for (int unit : units) {
            VarInt.write(buffer, unit);
        }
    }

    /** Reads the radii tail, if the sender wrote one; older clients and servers simply stop before it. */
    static List<Double> radii(ByteBuf buffer, int points) {
        if (!buffer.isReadable()) {
            return List.of();
        }
        int count = VarInt.read(buffer);
        if (count < 0 || count > MAX_POINTS) {
            throw new IllegalArgumentException("Invalid route radius count " + count);
        }
        int[] units = new int[count];
        for (int at = 0; at < count; at++) {
            units[at] = VarInt.read(buffer);
            if (units[at] < 0 || units[at] > (int) Math.round(RouteGeometry.MAX_RADIUS / RouteGeometry.STEP)) {
                throw new IllegalArgumentException("Invalid route radius " + units[at]);
            }
        }
        return count == points ? RouteGeometry.fromUnits(units, points) : List.of();
    }
}
