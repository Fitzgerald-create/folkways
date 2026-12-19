package io.github.izakyl.folkways.core.leisure.api;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * One in-memory leisure source read by M34: a leisure venue or other explicitly registered place that contributes
 * a raw leisure score at one anchor in one dimension. Leisure sources are never saved and never counted by the M30
 * scenery read layer unless the same venue also explicitly registers a separate scenery source.
 */
public record LeisureSource(ResourceLocation id, ResourceLocation family, Set<ResourceLocation> tags, double score,
        ResourceKey<Level> dimension, BlockPos anchor) {

    public LeisureSource {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        if (!Double.isFinite(score) || score < 0.0D) {
            throw new IllegalArgumentException("leisure score must be a non-negative finite number: " + score);
        }
        tags = Set.copyOf(tags);
        anchor = anchor.immutable();
    }

    /** The stable source id of one venue instance of the given family. */
    public static ResourceLocation facilityId(ResourceLocation family, UUID facility) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(facility, "facility");
        return ResourceLocation.fromNamespaceAndPath(family.getNamespace(), family.getPath() + "/" + facility);
    }
}
