package io.github.izakyl.folkways.core.assignment.api;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Reads resident facility states and facility admission policies on the work planning path. All checks are O(1)
 * over one hand's sparse map and one facility's sparse policy; nothing here scans residents against facilities or
 * ticks on its own.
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

    /**
     * Why the facility's own policy turns this resident away, as a suffix under
     * {@code folkways.assignment.conflict.}, or empty when it accepts them. Blacklist wins over every other rule;
     * a dedicated facility excludes everyone not dedicated to it; a non-empty whitelist admits only its members.
     */
    public static Optional<String> policyRefusal(FacilityWorkPolicy policy, UUID resident) {
        if (policy == null || policy.isEmpty() || resident == null) {
            return Optional.empty();
        }
        if (policy.blacklisted(resident)) {
            return Optional.of("blacklisted");
        }
        if (!policy.dedicated().isEmpty() && !policy.dedicatedTo(resident)) {
            return Optional.of("dedicated_other");
        }
        if (!policy.whitelist().isEmpty() && !policy.whitelisted(resident)) {
            return Optional.of("not_whitelisted");
        }
        return Optional.empty();
    }

    /** The facility policy's refusal of this resident for work tied to this facility, if any. */
    public static Optional<String> facilityRefusal(FacilityWorkPolicies policies, UUID resident,
            Optional<UUID> facility) {
        if (policies == null || policies.isEmpty() || resident == null || facility == null || facility.isEmpty()) {
            return Optional.empty();
        }
        return policyRefusal(policies.forFacility(facility.get()), resident);
    }

    /** Both hard filters together: resident-side states and facility-side admission. */
    public static boolean refuses(ResidentAssignments assignments, FacilityWorkPolicies policies, UUID resident,
            Optional<UUID> facility) {
        return refuses(assignments, facility) || facilityRefusal(policies, resident, facility).isPresent();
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
        return conflict(assignments, facility, listed, operatorsAllow, FacilityWorkPolicy.EMPTY, null);
    }

    /** The same conflict check including the facility's own admission policy and the resident's id. */
    public static Optional<String> conflict(ResidentAssignments assignments, UUID facility, boolean listed,
            boolean operatorsAllow, FacilityWorkPolicy policy, UUID resident) {
        if (!listed) {
            return Optional.of("missing");
        }
        AssignmentState state = assignments == null ? AssignmentState.NORMAL : assignments.stateOf(facility);
        if (state == AssignmentState.IGNORE) {
            return Optional.of("ignored");
        }
        if (assignments != null
                && assignments.exclusive().filter(bound -> !bound.equals(facility)).isPresent()) {
            return Optional.of("exclusive_elsewhere");
        }
        Optional<String> refused = policyRefusal(policy, resident);
        if (refused.isPresent()) {
            return refused;
        }
        if (!operatorsAllow) {
            return Optional.of(state == AssignmentState.EXCLUSIVE ? "exclusive_refused" : "whitelist");
        }
        return Optional.empty();
    }

    /**
     * Why a facility has no candidate among these residents, or empty when one passes every admission layer this
     * resolver reads. When the facility is dedicated, that resident's own conflict is the reason; otherwise a
     * single shared reason is returned, or {@code no_candidates} when the refusals differ.
     */
    public static Optional<String> noCandidate(UUID facility, FacilityWorkPolicy policy, Collection<UUID> residents,
            Function<UUID, ResidentAssignments> assignmentsOf, Predicate<UUID> operatorsAllow) {
        FacilityWorkPolicy rules = policy == null ? FacilityWorkPolicy.EMPTY : policy;
        List<UUID> ordered = residents == null ? List.of() : residents.stream().filter(Objects::nonNull).distinct()
            .sorted(Comparator.comparing(UUID::toString)).toList();
        if (ordered.isEmpty()) {
            return Optional.of("no_residents");
        }
        Function<UUID, ResidentAssignments> assignments =
            assignmentsOf == null ? id -> ResidentAssignments.EMPTY : assignmentsOf;
        Predicate<UUID> allowed = operatorsAllow == null ? id -> true : operatorsAllow;
        Set<String> reasons = new LinkedHashSet<>();
        if (!rules.dedicated().isEmpty()) {
            boolean present = false;
            for (UUID id : rules.dedicated().stream().sorted(Comparator.comparing(UUID::toString)).toList()) {
                if (!ordered.contains(id)) {
                    continue;
                }
                present = true;
                Optional<String> why = conflict(assignments.apply(id), facility, true, allowed.test(id), rules, id);
                if (why.isEmpty()) {
                    return Optional.empty();
                }
                reasons.add(why.get());
            }
            if (!present) {
                return Optional.of("dedicated_missing");
            }
            return Optional.of(reasons.size() == 1 ? reasons.iterator().next() : "no_candidates");
        }
        for (UUID id : ordered) {
            Optional<String> why = conflict(assignments.apply(id), facility, true, allowed.test(id), rules, id);
            if (why.isEmpty()) {
                return Optional.empty();
            }
            reasons.add(why.get());
        }
        return Optional.of(reasons.size() == 1 ? reasons.iterator().next() : "no_candidates");
    }
}
