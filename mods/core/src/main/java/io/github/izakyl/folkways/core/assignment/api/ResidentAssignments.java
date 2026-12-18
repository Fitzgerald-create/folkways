package io.github.izakyl.folkways.core.assignment.api;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * One resident's sparse facility states: only facilities whose state departs from {@link AssignmentState#NORMAL} are
 * kept, and at most one of them may be {@link AssignmentState#EXCLUSIVE}. Malformed sets with more than one
 * exclusive keep the lowest facility id so reading is deterministic.
 */
public record ResidentAssignments(Map<UUID, AssignmentState> facilities) {

    public static final ResidentAssignments EMPTY = new ResidentAssignments(Map.of());

    public ResidentAssignments {
        Map<UUID, AssignmentState> sparse = new LinkedHashMap<>();
        if (facilities != null) {
            facilities.forEach((facility, state) -> {
                if (facility != null && state != null && state != AssignmentState.NORMAL) {
                    sparse.put(facility, state);
                }
            });
        }
        UUID kept = sparse.entrySet().stream()
            .filter(entry -> entry.getValue() == AssignmentState.EXCLUSIVE)
            .map(Map.Entry::getKey)
            .min(Comparator.comparing(UUID::toString))
            .orElse(null);
        if (kept != null) {
            sparse.entrySet().removeIf(entry -> entry.getValue() == AssignmentState.EXCLUSIVE
                && !entry.getKey().equals(kept));
        }
        facilities = Map.copyOf(sparse);
    }

    public static ResidentAssignments of(Map<UUID, AssignmentState> facilities) {
        return facilities == null || facilities.isEmpty() ? EMPTY : new ResidentAssignments(facilities);
    }

    /** The stored state, or {@link AssignmentState#NORMAL} when no override exists. */
    public AssignmentState stateOf(UUID facility) {
        return facilities.getOrDefault(facility, AssignmentState.NORMAL);
    }

    /** Whether an explicit non-normal state is kept for this facility. */
    public boolean overridden(UUID facility) {
        return facilities.containsKey(facility);
    }

    public Optional<UUID> exclusive() {
        return facilities.entrySet().stream()
            .filter(entry -> entry.getValue() == AssignmentState.EXCLUSIVE)
            .map(Map.Entry::getKey)
            .findFirst();
    }

    public boolean isEmpty() {
        return facilities.isEmpty();
    }
}
