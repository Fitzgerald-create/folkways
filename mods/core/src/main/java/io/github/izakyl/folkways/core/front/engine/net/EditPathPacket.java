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

/** Opens the node editor on a saved path, carrying what the server holds for it now. */
public record EditPathPacket(UUID colonyId, UUID pathId, List<BlockPos> points, List<Double> radii)
    implements CustomPacketPayload {

    public static final Type<EditPathPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "ui_edit_path"));
    public static final StreamCodec<RegistryFriendlyByteBuf, EditPathPacket> STREAM_CODEC =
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
            return new EditPathPacket(colonyId, pathId, points, radii);
        });

    public EditPathPacket {
        points = List.copyOf(points);
        radii = RouteGeometry.normalizeRadii(points.size(), radii);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
