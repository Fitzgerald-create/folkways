package io.github.izakyl.folkways.core.building.effect.api;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;

/**
 * The most recent subarea evaluations of each facility, keyed by parcel id. They are recomputed on every facility
 * scan and replaced as a whole; nothing here is ever written to a save.
 */
public final class FacilitySubareaEvaluations {

    private record Key(UUID facility, ResourceLocation facilityType) {
    }

    private static final Map<Key, Map<String, BuildingEvaluation>> BY_FACILITY = new ConcurrentHashMap<>();

    private FacilitySubareaEvaluations() {
    }

    /** Replaces every subarea evaluation of one facility; an empty map clears it. */
    public static void replace(UUID facility, ResourceLocation facilityType,
            Map<String, BuildingEvaluation> evaluations) {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        Objects.requireNonNull(evaluations, "evaluations");
        if (evaluations.isEmpty()) {
            BY_FACILITY.remove(new Key(facility, facilityType));
            return;
        }
        BY_FACILITY.put(new Key(facility, facilityType), Map.copyOf(new LinkedHashMap<>(evaluations)));
    }

    /** The subarea evaluations of one facility, keyed by parcel id; empty when none are published. */
    public static Map<String, BuildingEvaluation> get(UUID facility, ResourceLocation facilityType) {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        return BY_FACILITY.getOrDefault(new Key(facility, facilityType), Map.of());
    }

    /** One subarea evaluation, when it is published. */
    public static Optional<BuildingEvaluation> find(UUID facility, ResourceLocation facilityType, String parcelId) {
        Objects.requireNonNull(parcelId, "parcelId");
        return Optional.ofNullable(get(facility, facilityType).get(parcelId));
    }

    /** Forgets one facility, for a facility that closed or a test that cleans up. */
    public static void clear(UUID facility, ResourceLocation facilityType) {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        BY_FACILITY.remove(new Key(facility, facilityType));
    }

    /** Forgets every published subarea evaluation; meant for tests. */
    public static void reset() {
        BY_FACILITY.clear();
    }
}
