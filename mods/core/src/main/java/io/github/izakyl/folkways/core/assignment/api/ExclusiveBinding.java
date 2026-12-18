package io.github.izakyl.folkways.core.assignment.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only view of one resident's Exclusive facility binding. Only the resident's own Exclusive state produces a
 * binding; facility-side admission lists and dedicated residents never do. Consumers such as the optional social
 * hook only read it, and nothing here changes work selection or imposes a cost.
 */
public record ExclusiveBinding(UUID resident, UUID facility) {

    public ExclusiveBinding {
        Objects.requireNonNull(resident, "resident");
        Objects.requireNonNull(facility, "facility");
    }

    public static Optional<ExclusiveBinding> of(UUID resident, ResidentAssignments assignments) {
        if (resident == null || assignments == null) {
            return Optional.empty();
        }
        return assignments.exclusive().map(facility -> new ExclusiveBinding(resident, facility));
    }

    public static Optional<ExclusiveBinding> of(Colony colony, UUID resident) {
        if (colony == null || resident == null) {
            return Optional.empty();
        }
        return of(resident, ResidentFacilityAssignments.read(colony).forResident(resident));
    }

    /** Every resident-side Exclusive binding in the colony, ordered by resident id. */
    public static List<ExclusiveBinding> all(Colony colony) {
        if (colony == null) {
            return List.of();
        }
        ResidentFacilityAssignments stored = ResidentFacilityAssignments.read(colony);
        List<ExclusiveBinding> bindings = new ArrayList<>();
        stored.residents().forEach((resident, assignments) ->
            assignments.exclusive().ifPresent(facility -> bindings.add(new ExclusiveBinding(resident, facility))));
        bindings.sort(Comparator.comparing(binding -> binding.resident().toString()));
        return List.copyOf(bindings);
    }
}
