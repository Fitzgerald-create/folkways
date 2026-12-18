package io.github.izakyl.folkways.core.venue.api;

import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
import java.util.Objects;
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
        Objects.requireNonNull(venue, "venue");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(evaluation, "evaluation");
        ResourceLocation id = sourceId(family.id(), venue);
        double cap = FacilityEffects.settings().sceneryCap();
        double score = evaluation.recognized() ? Math.min(evaluation.score(), cap) : 0.0D;
        if (!Double.isFinite(score) || score <= 0.0D) {
            SceneryField.remove(id);
            return null;
        }
        ScenerySource source = new ScenerySource(id, family.id(), family.tags(), score, dimension, anchor);
        SceneryField.register(source);
        return source;
    }

    public static void remove(ResourceLocation family, UUID venue) {
        SceneryField.remove(sourceId(family, venue));
    }
}
