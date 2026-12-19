package io.github.izakyl.folkways.core.venue.api;

import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Explicitly publishes a recognized scenic venue on the unified M30 scenery read layer. A venue is never merged
 * automatically with a production facility source: it uses its own family and stable source id, and publishing the
 * same venue again replaces its one source instead of adding a second contribution.
 */
public final class VenueScenerySources {

    private VenueScenerySources() {
    }

    public static ResourceLocation sourceId(ResourceLocation family, UUID venue) {
        return ScenerySource.facilityId(family, venue);
    }

    public static ScenerySource publish(VenueFamily family, UUID venue, ResourceKey<Level> dimension, BlockPos anchor,
            VenueEvaluation evaluation) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(evaluation, "evaluation");
        double score = evaluation.recognized() ? evaluation.score() : 0.0D;
        return publish(family.id(), family.tags(), venue, dimension, anchor, score);
    }

    /**
     * Explicitly registers one venue of any family as a scenery source with its own id and tags. A leisure venue
     * only calls this when its family is explicitly configured as a scenery source; it is never automatic.
     */
    public static ScenerySource publish(ResourceLocation family, Set<ResourceLocation> tags, UUID venue,
            ResourceKey<Level> dimension, BlockPos anchor, double score) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(venue, "venue");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        ResourceLocation id = sourceId(family, venue);
        double cap = FacilityEffects.settings().sceneryCap();
        double clamped = Double.isFinite(score) && score > 0.0D ? Math.min(score, cap) : 0.0D;
        if (clamped <= 0.0D) {
            SceneryField.remove(id);
            return null;
        }
        ScenerySource source = new ScenerySource(id, family, tags, clamped, dimension, anchor);
        SceneryField.register(source);
        return source;
    }

    public static void remove(ResourceLocation family, UUID venue) {
        SceneryField.remove(sourceId(family, venue));
    }
}
