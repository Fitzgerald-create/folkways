package io.github.izakyl.folkways.core.front.engine.net;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The card of a held zone was asked for its subareas: the book takes up drawing them on that zone's ground. */
public record OpenZoneSubareasPacket(UUID colony, UUID zone) implements CustomPacketPayload {

    public static final Type<OpenZoneSubareasPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "open_zone_subareas"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenZoneSubareasPacket> STREAM_CODEC =
        StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, OpenZoneSubareasPacket::colony,
            UUIDUtil.STREAM_CODEC, OpenZoneSubareasPacket::zone,
            OpenZoneSubareasPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
