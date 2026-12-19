package io.github.izakyl.folkways.core.leisure.api;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Explicitly publishes a recognized leisure venue on the leisure read layer. A venue is never merged with a
 * production facility source or with an M30 scenery source: it uses its own leisure family and stable source id, and
 * publishing the same venue again replaces its one source instead of adding a second contribution. Scenery is only
 * published when a family explicitly opts in and publishes through the scenery layer's own explicit entry point.
 */
public final class LeisureVenueSources {

    private LeisureVenueSources() {
    }

    public static ResourceLocation sourceId(ResourceLocation family, UUID venue) {
        return LeisureSource.facilityId(family, venue);
    }

    public static LeisureSource publish(LeisureVenueFamily family, UUID venue, ResourceKey<Level> dimension,
            BlockPos anchor, LeisureEvaluation evaluation) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(venue, "venue");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(evaluation, "evaluation");
        ResourceLocation id = sourceId(family.id(), venue);
        double ceiling = LeisureSettings.current().ceiling();
        double score = evaluation.recognized() ? Math.min(evaluation.score(), ceiling) : 0.0D;
        if (!Double.isFinite(score) || score <= 0.0D) {
            LeisureField.remove(id);
            return null;
        }
        LeisureSource source = new LeisureSource(id, family.id(), family.tags(), score, dimension, anchor);
        LeisureField.register(source);
        return source;
    }

    public static void remove(ResourceLocation family, UUID venue) {
        LeisureField.remove(sourceId(family, venue));
    }
}
