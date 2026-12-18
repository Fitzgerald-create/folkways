package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;

/**
 * Dispatches published building evaluations to {@link FacilityEffects} by facility type. Farm and pasture each
 * publish their own evaluations; neither installs a source that would hide the other's facilities.
 */
public final class FacilityEffectSources {

    private static final Map<ResourceLocation, FacilityEffectSource> SOURCES = new ConcurrentHashMap<>();

    private static final FacilityEffectSource DISPATCH = (facility, facilityType) -> {
        FacilityEffectSource source = SOURCES.get(facilityType);
        return source == null ? Optional.empty() : source.evaluation(facility, facilityType);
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
