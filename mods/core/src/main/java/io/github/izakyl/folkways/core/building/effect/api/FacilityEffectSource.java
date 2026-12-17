package io.github.izakyl.folkways.core.building.effect.api;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/** Supplies the current building evaluation for a facility, so its settlement can read the effects it holds. */
@FunctionalInterface
public interface FacilityEffectSource {

    /** The evaluation of this facility, or empty when it has no building profile or is not evaluated. */
    Optional<BuildingEvaluation> evaluation(UUID facility, ResourceLocation facilityType);

    /** A source that knows no facility; the default until a facility system publishes its evaluations. */
    static FacilityEffectSource none() {
        return (facility, facilityType) -> Optional.empty();
    }

    /** A source that answers with one fixed evaluation for one facility and facility type. */
    static FacilityEffectSource of(UUID facility, ResourceLocation facilityType, BuildingEvaluation evaluation) {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        Objects.requireNonNull(evaluation, "evaluation");
        return (foundFacility, foundType) -> foundFacility.equals(facility) && foundType.equals(facilityType)
            ? Optional.of(evaluation) : Optional.empty();
    }
}
