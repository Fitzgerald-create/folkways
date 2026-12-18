package io.github.izakyl.folkways.core.scenery.api;

import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * One in-memory scenery source read by M30: a facility, venue, road or other explicitly registered place that
 * contributes a raw scenery score at one anchor in one dimension. Nothing here is saved to a world.
 */
public record ScenerySource(ResourceLocation id, ResourceLocation family, Set<ResourceLocation> tags, double score,
        ResourceKey<Level> dimension, BlockPos anchor) {

    public ScenerySource {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(anchor, "anchor");
        if (!Double.isFinite(score) || score < 0.0D) {
            throw new IllegalArgumentException("scenery score must be a non-negative finite number: " + score);
        }
        tags = Set.copyOf(tags);
        anchor = anchor.immutable();
    }

    /** The stable source id of one facility instance of the given family. */
    public static ResourceLocation facilityId(ResourceLocation family, UUID facility) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(facility, "facility");
        return ResourceLocation.fromNamespaceAndPath(family.getNamespace(), family.getPath() + "/" + facility);
    }

    /** Builds the single aggregated source one facility publishes from its current evaluation. */
    public static ScenerySource facility(ResourceLocation family, UUID facility, ResourceKey<Level> dimension,
            BlockPos anchor, BuildingEvaluation evaluation) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(evaluation, "evaluation");
        return new ScenerySource(facilityId(family, facility), family, Set.of(), scoreOf(evaluation), dimension,
            anchor);
    }

    /**
     * The authoritative scenery score of one facility evaluation. The W11 {@code folkways_core:scenery} effect key is
     * the only counted source, summed once per matching active contribution across all of the facility's own effect
     * scopes and clamped by the configured W11 scenery ceiling. The W9 {@code BuildingEvaluation.scenery()} property
     * is the same source written in the older beauty form: it is recognized only when the evaluation carries no
     * scenery effect key at all, and is never added on top of the key total.
     */
    public static double scoreOf(BuildingEvaluation evaluation) {
        Objects.requireNonNull(evaluation, "evaluation");
        double keyed = 0.0D;
        boolean hasKey = false;
        for (BuildingEvaluation.Contribution contribution : evaluation.contributions()) {
            BuildingEffect effect = contribution.effect();
            if (!FacilityEffectKeys.SCENERY.equals(effect.stat())) {
                continue;
            }
            FacilityEffectKeys.validate(effect);
            hasKey = true;
            if (effect.operation() == BuildingEffect.Operation.ADD) {
                keyed += effect.value();
            }
        }
        double raw = hasKey ? keyed : evaluation.scenery();
        double cap = FacilityEffects.settings().sceneryCap();
        if (!Double.isFinite(raw) || raw <= 0.0D) {
            return 0.0D;
        }
        return Math.min(raw, cap);
    }
}
