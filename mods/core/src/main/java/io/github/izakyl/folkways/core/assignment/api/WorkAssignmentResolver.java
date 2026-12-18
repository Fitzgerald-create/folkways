package io.github.izakyl.folkways.core.assignment.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads resident facility states on the work planning path. All checks are O(1) over one hand's sparse map;
 * nothing here scans residents against facilities or ticks on its own.
 */
public final class WorkAssignmentResolver {

    private WorkAssignmentResolver() {
    }

    /** Whether the resident's own states rule out work tied to this facility (or untied work). */
    public static boolean refuses(ResidentAssignments assignments, Optional<UUID> facility) {
        if (assignments == null || assignments.isEmpty()) {
            return false;
        }
        if (facility == null || facility.isEmpty()) {
            return assignments.exclusive().isPresent();
        }
        UUID id = facility.get();
        AssignmentState state = assignments.stateOf(id);
        if (state == AssignmentState.IGNORE) {
            return true;
        }
        if (state == AssignmentState.EXCLUSIVE) {
            return assignments.exclusive().filter(id::equals).isEmpty();
        }
        return assignments.exclusive().filter(bound -> !bound.equals(id)).isPresent();
    }

    public static boolean refuses(ResidentAssignments assignments, UUID facility) {
        return refuses(assignments, Optional.ofNullable(facility));
    }

    /** The keenness tier used for candidate ordering; Priority lowers it by the configured steps, never below 0. */
    public static int tier(ResidentAssignments assignments, Optional<UUID> facility, int keennessTier,
            int prioritySteps) {
        if (prioritySteps <= 0 || assignments == null || assignments.isEmpty() || facility == null
                || facility.isEmpty()) {
            return keennessTier;
        }
        if (assignments.stateOf(facility.get()) != AssignmentState.PRIORITY) {
            return keennessTier;
        }
        return Math.max(0, keennessTier - prioritySteps);
    }

    /**
     * Why the selected resident and facility conflict, for the panel: a translation key suffix under
     * {@code folkways.assignment.conflict.} or empty when nothing conflicts.
     */
    public static Optional<String> conflict(ResidentAssignments assignments, UUID facility, boolean listed,
            boolean operatorsAllow) {
        if (!listed) {
            return Optional.of("missing");
        }
        AssignmentState state = assignments.stateOf(facility);
        if (state == AssignmentState.IGNORE) {
            return Optional.of("ignored");
        }
        if (assignments.exclusive().filter(bound -> !bound.equals(facility)).isPresent()) {
            return Optional.of("exclusive_elsewhere");
        }
        if (!operatorsAllow) {
            return Optional.of(state == AssignmentState.EXCLUSIVE ? "exclusive_refused" : "whitelist");
        }
        return Optional.empty();
    }
}
