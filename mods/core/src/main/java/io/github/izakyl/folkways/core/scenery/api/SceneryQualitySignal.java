package io.github.izakyl.folkways.core.scenery.api;

import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Reserved read-only scenery input for a future resident quality system (M30 P4). A signal is only a derived
 * snapshot of the unified facility metric field's SCENERY metric: it is never saved, has no mutable state, and this
 * version applies it to no settlement, skill, recruitment, work, output or relationship.
 */
public interface SceneryQualitySignal {

    ResourceKey<Level> dimension();

    /** The normalized local scenery value 0-1 at the queried position; 0 for a region-only query. */
    double localValue();

    /** The normalized regional/colony scenery index 0-1 for the dimension. */
    double regionIndex();

    /** The distinct theme tags carried by the positive scenery sources of the dimension, sorted by id. */
    List<ResourceLocation> themes();

    /** Reads the current derived signal at one position; nothing is written back to the read layer or the save. */
    static SceneryQualitySignal read(ResourceKey<Level> dimension, BlockPos at) {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(at, "at");
        return new Snapshot(dimension, FacilityMetricField.localValue(FacilityMetric.SCENERY, dimension, at),
            FacilityMetricField.regionValue(FacilityMetric.SCENERY, dimension), themesOf(dimension));
    }

    /** Reads the current derived regional index for one dimension without a local position. */
    static SceneryQualitySignal region(ResourceKey<Level> dimension) {
        Objects.requireNonNull(dimension, "dimension");
        return new Snapshot(dimension, 0.0D, FacilityMetricField.regionValue(FacilityMetric.SCENERY, dimension),
            themesOf(dimension));
    }

    private static List<ResourceLocation> themesOf(ResourceKey<Level> dimension) {
        TreeSet<ResourceLocation> themes = new TreeSet<>(Comparator.comparing(ResourceLocation::toString));
        for (FacilityMetricSource source : FacilityMetricField.sourcesIn(FacilityMetric.SCENERY, dimension)) {
            if (source.contributes(FacilityMetric.SCENERY)) {
                themes.addAll(source.tags());
            }
        }
        return List.copyOf(themes);
    }

    /** One immutable derived reading; it intentionally has no codec, save or load form. */
    record Snapshot(ResourceKey<Level> dimension, double localValue, double regionIndex,
            List<ResourceLocation> themes) implements SceneryQualitySignal {
        public Snapshot {
            Objects.requireNonNull(dimension, "dimension");
            if (!Double.isFinite(localValue) || localValue < 0.0D || localValue > 1.0D) {
                throw new IllegalArgumentException("local scenery value must be normalized 0-1: " + localValue);
            }
            if (!Double.isFinite(regionIndex) || regionIndex < 0.0D || regionIndex > 1.0D) {
                throw new IllegalArgumentException("regional scenery index must be normalized 0-1: " + regionIndex);
            }
            themes = List.copyOf(Objects.requireNonNull(themes, "themes"));
        }
    }
}
