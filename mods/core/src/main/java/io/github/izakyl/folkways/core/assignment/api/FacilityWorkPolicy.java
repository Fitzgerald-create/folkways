package io.github.izakyl.folkways.core.assignment.api;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * One facility instance's admission policy: residents it accepts, residents it turns away, and residents it is
 * dedicated to. An empty policy imposes no restriction. These lists only narrow candidates; they never grant a
 * vocation, tool or state, and blacklist wins over every other list.
 */
public record FacilityWorkPolicy(Set<UUID> whitelist, Set<UUID> blacklist, Set<UUID> dedicated) {

    public static final FacilityWorkPolicy EMPTY = new FacilityWorkPolicy(Set.of(), Set.of(), Set.of());

    public FacilityWorkPolicy {
        whitelist = copy(whitelist);
        blacklist = copy(blacklist);
        dedicated = copy(dedicated);
    }

    private static Set<UUID> copy(Set<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Set.of();
        }
        LinkedHashSet<UUID> kept = new LinkedHashSet<>();
        for (UUID id : ids) {
            if (id != null) {
                kept.add(id);
            }
        }
        return kept.isEmpty() ? Set.of() : Set.copyOf(kept);
    }

    public static FacilityWorkPolicy of(Set<UUID> whitelist, Set<UUID> blacklist, Set<UUID> dedicated) {
        FacilityWorkPolicy policy = new FacilityWorkPolicy(whitelist, blacklist, dedicated);
        return policy.isEmpty() ? EMPTY : policy;
    }

    public boolean isEmpty() {
        return whitelist.isEmpty() && blacklist.isEmpty() && dedicated.isEmpty();
    }

    public boolean whitelisted(UUID resident) {
        return whitelist.contains(resident);
    }

    public boolean blacklisted(UUID resident) {
        return blacklist.contains(resident);
    }

    public boolean dedicatedTo(UUID resident) {
        return dedicated.contains(resident);
    }
}
