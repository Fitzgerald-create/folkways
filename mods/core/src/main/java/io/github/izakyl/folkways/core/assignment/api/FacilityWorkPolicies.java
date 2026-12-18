package io.github.izakyl.folkways.core.assignment.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * Colony-local sparse store of facility admission policies, saved in the colony kept bag
 * {@code folkways_core:facility_work_policies}. Only facilities with a non-empty policy are written; unknown or
 * removed facility ids stay harmlessly in place. Reads cache against the kept bag revision, like the resident-side
 * states and operator whitelists.
 */
public record FacilityWorkPolicies(Map<UUID, FacilityWorkPolicy> facilities) {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "facility_work_policies");

    private static final FacilityWorkPolicies EMPTY = new FacilityWorkPolicies(Map.of());
    private static final Map<Colony, Cached> CACHE = new WeakHashMap<>();

    private record Cached(long revision, FacilityWorkPolicies policies) {
    }

    public FacilityWorkPolicies {
        Map<UUID, FacilityWorkPolicy> sparse = new LinkedHashMap<>();
        if (facilities != null) {
            facilities.forEach((facility, policy) -> {
                if (facility != null && policy != null && !policy.isEmpty()) {
                    sparse.put(facility, policy);
                }
            });
        }
        facilities = Map.copyOf(sparse);
    }

    public static FacilityWorkPolicies empty() {
        return EMPTY;
    }

    public FacilityWorkPolicy forFacility(UUID facility) {
        return facility == null ? FacilityWorkPolicy.EMPTY
            : facilities.getOrDefault(facility, FacilityWorkPolicy.EMPTY);
    }

    public boolean isEmpty() {
        return facilities.isEmpty();
    }

    public static synchronized FacilityWorkPolicies read(Colony colony) {
        long revision = colony.keptRevision(ID);
        Cached cached = CACHE.get(colony);
        if (cached != null && cached.revision == revision) {
            return cached.policies;
        }
        CompoundTag saved = colony.kept(ID);
        FacilityWorkPolicies policies = saved.isEmpty() ? EMPTY : from(saved);
        CACHE.put(colony, new Cached(revision, policies));
        return policies;
    }

    /** Replaces one facility's policy; an empty policy clears it. Returns whether anything changed. */
    public static synchronized boolean set(Colony colony, UUID facility, FacilityWorkPolicy policy) {
        if (colony == null || facility == null || policy == null) {
            return false;
        }
        FacilityWorkPolicies current = read(colony);
        FacilityWorkPolicy before = current.facilities.get(facility);
        int limit = WorkAssignmentSettings.current().dedicatedResidentLimit();
        if (policy.dedicated().size() > limit
                && (before == null || !before.dedicated().equals(policy.dedicated()))) {
            return false;
        }
        FacilityWorkPolicy next = policy.isEmpty() ? null : policy;
        if (next == null ? before == null : next.equals(before)) {
            return false;
        }
        Map<UUID, FacilityWorkPolicy> updated = new LinkedHashMap<>(current.facilities);
        if (next == null) {
            updated.remove(facility);
        } else {
            updated.put(facility, next);
        }
        write(colony, new FacilityWorkPolicies(updated));
        return true;
    }

    public static boolean toggleWhitelist(Colony colony, UUID facility, UUID resident) {
        return toggle(colony, facility, resident, 0);
    }

    public static boolean toggleBlacklist(Colony colony, UUID facility, UUID resident) {
        return toggle(colony, facility, resident, 1);
    }

    public static boolean toggleDedicated(Colony colony, UUID facility, UUID resident) {
        return toggle(colony, facility, resident, 2);
    }

    private static boolean toggle(Colony colony, UUID facility, UUID resident, int list) {
        if (colony == null || facility == null || resident == null) {
            return false;
        }
        FacilityWorkPolicy current = read(colony).forFacility(facility);
        Set<UUID> whitelist = new LinkedHashSet<>(current.whitelist());
        Set<UUID> blacklist = new LinkedHashSet<>(current.blacklist());
        Set<UUID> dedicated = new LinkedHashSet<>(current.dedicated());
        switch (list) {
            case 0 -> flip(whitelist, resident);
            case 1 -> flip(blacklist, resident);
            case 2 -> {
                if (dedicated.contains(resident)) {
                    dedicated.remove(resident);
                } else {
                    int limit = WorkAssignmentSettings.current().dedicatedResidentLimit();
                    if (limit <= 0) {
                        return false;
                    }
                    if (limit == 1) {
                        dedicated.clear();
                        dedicated.add(resident);
                    } else {
                        if (dedicated.size() >= limit) {
                            return false;
                        }
                        dedicated.add(resident);
                    }
                }
            }
            default -> {
                return false;
            }
        }
        return set(colony, facility, FacilityWorkPolicy.of(whitelist, blacklist, dedicated));
    }

    private static void flip(Set<UUID> ids, UUID resident) {
        if (!ids.remove(resident)) {
            ids.add(resident);
        }
    }

    private static void write(Colony colony, FacilityWorkPolicies next) {
        colony.keep(ID, next.save());
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (facilities.isEmpty()) {
            return tag;
        }
        CompoundTag list = new CompoundTag();
        facilities.forEach((facility, policy) -> {
            CompoundTag entry = new CompoundTag();
            if (!policy.whitelist().isEmpty()) {
                entry.put("whitelist", ids(policy.whitelist()));
            }
            if (!policy.blacklist().isEmpty()) {
                entry.put("blacklist", ids(policy.blacklist()));
            }
            if (!policy.dedicated().isEmpty()) {
                entry.put("dedicated", ids(policy.dedicated()));
            }
            if (!entry.isEmpty()) {
                list.put(facility.toString(), entry);
            }
        });
        if (!list.isEmpty()) {
            tag.put("facilities", list);
        }
        return tag;
    }

    public static FacilityWorkPolicies from(CompoundTag tag) {
        if (tag == null || !tag.contains("facilities", Tag.TAG_COMPOUND)) {
            return EMPTY;
        }
        CompoundTag list = tag.getCompound("facilities");
        Map<UUID, FacilityWorkPolicy> facilities = new HashMap<>();
        for (String facilityKey : list.getAllKeys()) {
            UUID facility = uuid(facilityKey);
            if (facility == null) {
                continue;
            }
            CompoundTag entry = list.getCompound(facilityKey);
            FacilityWorkPolicy policy = FacilityWorkPolicy.of(readIds(entry, "whitelist"),
                readIds(entry, "blacklist"), readIds(entry, "dedicated"));
            if (!policy.isEmpty()) {
                facilities.put(facility, policy);
            }
        }
        return facilities.isEmpty() ? EMPTY : new FacilityWorkPolicies(facilities);
    }

    private static CompoundTag ids(Set<UUID> ids) {
        CompoundTag tag = new CompoundTag();
        ids.forEach(id -> tag.putBoolean(id.toString(), true));
        return tag;
    }

    private static Set<UUID> readIds(CompoundTag entry, String key) {
        if (!entry.contains(key, Tag.TAG_COMPOUND)) {
            return Set.of();
        }
        Set<UUID> ids = new HashSet<>();
        for (String token : entry.getCompound(key).getAllKeys()) {
            UUID id = uuid(token);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static UUID uuid(String key) {
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
