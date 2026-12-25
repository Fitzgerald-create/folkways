package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.building.effect.api.FacilitySubareaEvaluations;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;

/**
 * Dispatches published building evaluations to {@link FacilityEffects} by facility type. Farm and pasture each
 * publish their own evaluations; neither installs a source that would hide the other's facilities.
 */
public final class FacilityEffectSources {

    private static final Map<ResourceLocation, FacilityEffectSource> SOURCES = new ConcurrentHashMap<>();

    private static final FacilityEffectSource DISPATCH = new FacilityEffectSource() {
        @Override
        public Optional<BuildingEvaluation> evaluation(UUID facility, ResourceLocation facilityType) {
            FacilityEffectSource source = SOURCES.get(facilityType);
            return source == null ? Optional.empty() : source.evaluation(facility, facilityType);
        }

        @Override
        public Map<String, BuildingEvaluation> subareaEvaluations(UUID facility, ResourceLocation facilityType) {
            FacilityEffectSource source = SOURCES.get(facilityType);
            Map<String, BuildingEvaluation> found = source == null
                ? Map.of() : source.subareaEvaluations(facility, facilityType);
            return found == null || found.isEmpty()
                ? FacilitySubareaEvaluations.get(facility, facilityType) : found;
        }
    };

    private FacilityEffectSources() {
    }

    public static void register(ResourceLocation facilityType, FacilityEffectSource source) {
        Objects.requireNonNull(facilityType, "facilityType");
        Objects.requireNonNull(source, "source");
        SOURCES.put(facilityType, source);
        FacilityEffects.source(DISPATCH);
    }

    public static void clear() {
        SOURCES.clear();
    }
}
