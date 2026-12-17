package io.github.izakyl.folkways.core.quality.api;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Objects;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/** The registered name of a quality a stack can carry. An absent component means ordinary. */
public record QualityId(ResourceLocation id) implements Comparable<QualityId> {

    public static final Codec<QualityId> CODEC = ResourceLocation.CODEC.xmap(QualityId::new, QualityId::id);

    public static final StreamCodec<ByteBuf, QualityId> STREAM_CODEC =
        ResourceLocation.STREAM_CODEC.map(QualityId::new, QualityId::id);

    public QualityId {
        Objects.requireNonNull(id, "id");
    }

    public static QualityId of(String namespace, String path) {
        return new QualityId(ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    public static QualityId parse(String value) {
        return new QualityId(ResourceLocation.parse(value));
    }

    @Override
    public int compareTo(QualityId other) {
        return id.compareTo(other.id);
    }

    @Override
    public String toString() {
        return id.toString();
    }
}
