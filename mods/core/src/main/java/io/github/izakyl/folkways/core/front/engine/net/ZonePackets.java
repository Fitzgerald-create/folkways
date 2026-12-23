package io.github.izakyl.folkways.core.front.engine.net;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * What the book asks of a held zone's subareas, and what it is told back: the subareas a zone holds and the roles
 * they may take, a stroke that draws or erases one, and the role one is given. Each question carries a number its
 * answer repeats, so the client can drop answers it has stopped waiting for.
 */
public final class ZonePackets {

    /** The longest body either way: a stroke of many cells, or the subareas of one zone. */
    public static final int MOST_CHARACTERS = 1024 * 1024;

    private ZonePackets() {
    }

    public record Ask(UUID colony, int request, String op, String body) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "zone_ask"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Ask::colony,
            ByteBufCodecs.VAR_INT, Ask::request,
            ByteBufCodecs.stringUtf8(64), Ask::op,
            ByteBufCodecs.stringUtf8(MOST_CHARACTERS), Ask::body,
            Ask::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Answer(int request, String op, String body) implements CustomPacketPayload {
        public static final Type<Answer> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "zone_answer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Answer> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Answer::request,
            ByteBufCodecs.stringUtf8(64), Answer::op,
            ByteBufCodecs.stringUtf8(MOST_CHARACTERS), Answer::body,
            Answer::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
