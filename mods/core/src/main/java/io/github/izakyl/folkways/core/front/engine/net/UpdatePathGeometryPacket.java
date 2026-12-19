package io.github.izakyl.folkways.core.front.engine.net;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The player's finished node edit of a saved path: its points and corner radii. */
public record UpdatePathGeometryPacket(UUID colonyId, UUID pathId, List<BlockPos> points, List<Double> radii)
    implements CustomPacketPayload {

    public static final Type<UpdatePathGeometryPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "ui_update_path_geometry"));
    public static final StreamCodec<RegistryFriendlyByteBuf, UpdatePathGeometryPacket> STREAM_CODEC =
        StreamCodec.of((buffer, packet) -> {
            UUIDUtil.STREAM_CODEC.encode(buffer, packet.colonyId());
            UUIDUtil.STREAM_CODEC.encode(buffer, packet.pathId());
            PathWire.points(buffer, packet.points());
            PathWire.radii(buffer, packet.radii());
        }, buffer -> {
            UUID colonyId = UUIDUtil.STREAM_CODEC.decode(buffer);
            UUID pathId = UUIDUtil.STREAM_CODEC.decode(buffer);
            List<BlockPos> points = PathWire.points(buffer);
            List<Double> radii = PathWire.radii(buffer, points.size());
            return new UpdatePathGeometryPacket(colonyId, pathId, points, radii);
        });

    public UpdatePathGeometryPacket {
        points = List.copyOf(points);
        radii = RouteGeometry.normalizeRadii(points.size(), radii);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
