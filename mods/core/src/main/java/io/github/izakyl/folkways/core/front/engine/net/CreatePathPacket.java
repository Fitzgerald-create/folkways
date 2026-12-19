package io.github.izakyl.folkways.core.front.engine.net;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record CreatePathPacket(UUID colonyId, List<BlockPos> points, ResourceLocation delegation,
        CompoundTag settings, BlockPos site, List<Double> radii)
    implements CustomPacketPayload {

    public static final int MAX_POINTS = PathWire.MAX_POINTS;

    public static final Type<CreatePathPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "ui_create_path"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CreatePathPacket> STREAM_CODEC =
        StreamCodec.of((buffer, packet) -> {
            UUIDUtil.STREAM_CODEC.encode(buffer, packet.colonyId());
            PathWire.points(buffer, packet.points());
            ResourceLocation.STREAM_CODEC.encode(buffer, packet.delegation());
            ByteBufCodecs.COMPOUND_TAG.encode(buffer, packet.settings());
            BlockPos.STREAM_CODEC.encode(buffer, packet.site());
            PathWire.radii(buffer, packet.radii());
        }, buffer -> {
            UUID colonyId = UUIDUtil.STREAM_CODEC.decode(buffer);
            List<BlockPos> points = PathWire.points(buffer);
            ResourceLocation delegation = ResourceLocation.STREAM_CODEC.decode(buffer);
            CompoundTag settings = ByteBufCodecs.COMPOUND_TAG.decode(buffer);
            BlockPos site = BlockPos.STREAM_CODEC.decode(buffer);
            List<Double> radii = PathWire.radii(buffer, points.size());
            return new CreatePathPacket(colonyId, points, delegation, settings, site, radii);
        });

    public CreatePathPacket(UUID colonyId, List<BlockPos> points, ResourceLocation delegation,
            CompoundTag settings, BlockPos site) {
        this(colonyId, points, delegation, settings, site, List.of());
    }

    public CreatePathPacket {
        points = List.copyOf(points);
        settings = settings == null ? new CompoundTag() : settings.copy();
        radii = RouteGeometry.normalizeRadii(points.size(), radii);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
