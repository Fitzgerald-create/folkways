package io.github.izakyl.folkways.core.front.engine.net;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/** Asks the server for the street crowd snapshot of the colony in the player's current dimension. */
public record RequestStreetCrowdPacket(UUID colony, ResourceKey<Level> dimension) implements CustomPacketPayload {
    public static final Type<RequestStreetCrowdPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "request_street_crowd"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RequestStreetCrowdPacket> STREAM_CODEC = StreamCodec.of(
        (buffer, packet) -> {
            buffer.writeUUID(packet.colony());
            buffer.writeResourceKey(packet.dimension());
        },
        buffer -> new RequestStreetCrowdPacket(buffer.readUUID(), buffer.readResourceKey(Registries.DIMENSION)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
