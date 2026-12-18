package io.github.izakyl.folkways.core.assignment.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.HashMap;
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
 * Colony-local sparse store of resident facility states, saved in the colony kept bag
 * {@code folkways_core:work_assignments}. Only non-normal states are written; unknown or removed facility and
 * resident ids stay harmlessly in place. Reads cache against the kept bag revision, like the operator whitelists.
 */
public record ResidentFacilityAssignments(Map<UUID, ResidentAssignments> residents) {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "work_assignments");

    private static final ResidentFacilityAssignments EMPTY = new ResidentFacilityAssignments(Map.of());
    private static final Map<Colony, Cached> CACHE = new WeakHashMap<>();

    private record Cached(long revision, ResidentFacilityAssignments assignments) {
    }

    public ResidentFacilityAssignments {
        Map<UUID, ResidentAssignments> sparse = new LinkedHashMap<>();
        if (residents != null) {
            residents.forEach((resident, assignments) -> {
                if (resident != null && assignments != null && !assignments.isEmpty()) {
                    sparse.put(resident, assignments);
                }
            });
        }
        residents = Map.copyOf(sparse);
    }

    public static ResidentFacilityAssignments empty() {
        return EMPTY;
    }

    public static ResidentAssignments emptyOf() {
        return ResidentAssignments.EMPTY;
    }

    public ResidentAssignments forResident(UUID resident) {
        return residents.getOrDefault(resident, ResidentAssignments.EMPTY);
    }

    public boolean isEmpty() {
        return residents.isEmpty();
    }

    public static synchronized ResidentFacilityAssignments read(Colony colony) {
        long revision = colony.keptRevision(ID);
        Cached cached = CACHE.get(colony);
        if (cached != null && cached.revision == revision) {
            return cached.assignments;
        }
        CompoundTag saved = colony.kept(ID);
        ResidentFacilityAssignments assignments = saved.isEmpty() ? EMPTY : from(saved);
        CACHE.put(colony, new Cached(revision, assignments));
        return assignments;
    }

    /**
     * Sets one resident's state for one facility. Normal clears the override; Exclusive replaces any earlier
     * exclusive binding the resident held. Returns whether anything changed.
     */
    public static synchronized boolean set(Colony colony, UUID resident, UUID facility, AssignmentState state) {
        if (colony == null || resident == null || facility == null || state == null) {
            return false;
        }
        ResidentFacilityAssignments current = read(colony);
        ResidentAssignments before = current.forResident(resident);
        Map<UUID, AssignmentState> states = new LinkedHashMap<>(before.facilities());
        if (state == AssignmentState.NORMAL) {
            states.remove(facility);
        } else {
            if (state == AssignmentState.EXCLUSIVE) {
                states.entrySet().removeIf(entry -> entry.getValue() == AssignmentState.EXCLUSIVE);
            }
            states.put(facility, state);
        }
        ResidentAssignments after = ResidentAssignments.of(states);
        if (after.equals(before)) {
            return false;
        }
        Map<UUID, ResidentAssignments> next = new LinkedHashMap<>(current.residents());
        if (after.isEmpty()) {
            next.remove(resident);
        } else {
            next.put(resident, after);
        }
        write(colony, new ResidentFacilityAssignments(next));
        return true;
    }

    /**
     * Sets the same state for every selected resident and selected facility. Exclusive is refused when more than one
     * facility is selected, since a resident can hold only one exclusive binding at a time.
     */
    public static synchronized boolean setBatch(Colony colony, Set<UUID> residents, Set<UUID> facilities,
            AssignmentState state) {
        if (colony == null || residents == null || facilities == null || state == null) {
            return false;
        }
        Set<UUID> targets = new LinkedHashSet<>();
        for (UUID resident : residents) {
            if (resident != null) {
                targets.add(resident);
            }
        }
        Set<UUID> sites = new LinkedHashSet<>();
        for (UUID facility : facilities) {
            if (facility != null) {
                sites.add(facility);
            }
        }
        if (targets.isEmpty() || sites.isEmpty()) {
            return false;
        }
        if (state == AssignmentState.EXCLUSIVE && sites.size() != 1) {
            return false;
        }
        ResidentFacilityAssignments current = read(colony);
        Map<UUID, ResidentAssignments> next = new LinkedHashMap<>(current.residents());
        boolean changed = false;
        for (UUID resident : targets) {
            ResidentAssignments before = current.forResident(resident);
            Map<UUID, AssignmentState> states = new LinkedHashMap<>(before.facilities());
            for (UUID facility : sites) {
                if (state == AssignmentState.NORMAL) {
                    states.remove(facility);
                } else {
                    if (state == AssignmentState.EXCLUSIVE) {
                        states.entrySet().removeIf(entry -> entry.getValue() == AssignmentState.EXCLUSIVE);
                    }
                    states.put(facility, state);
                }
            }
            ResidentAssignments after = ResidentAssignments.of(states);
            if (!after.equals(before)) {
                changed = true;
                if (after.isEmpty()) {
                    next.remove(resident);
                } else {
                    next.put(resident, after);
                }
            }
        }
        if (!changed) {
            return false;
        }
        write(colony, new ResidentFacilityAssignments(next));
        return true;
    }

    private static void write(Colony colony, ResidentFacilityAssignments next) {
        colony.keep(ID, next.save());
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (residents.isEmpty()) {
            return tag;
        }
        CompoundTag list = new CompoundTag();
        residents.forEach((resident, assignments) -> {
            CompoundTag states = new CompoundTag();
            assignments.facilities().forEach((facility, state) -> states.putString(facility.toString(), state.key()));
            if (!states.isEmpty()) {
                list.put(resident.toString(), states);
            }
        });
        if (!list.isEmpty()) {
            tag.put("residents", list);
        }
        return tag;
    }

    public static ResidentFacilityAssignments from(CompoundTag tag) {
        if (tag == null || !tag.contains("residents", Tag.TAG_COMPOUND)) {
            return EMPTY;
        }
        CompoundTag list = tag.getCompound("residents");
        Map<UUID, ResidentAssignments> residents = new HashMap<>();
        for (String residentKey : list.getAllKeys()) {
            UUID resident = uuid(residentKey);
            if (resident == null) {
                continue;
            }
            CompoundTag entries = list.getCompound(residentKey);
            Map<UUID, AssignmentState> states = new HashMap<>();
            for (String facilityKey : entries.getAllKeys()) {
                UUID facility = uuid(facilityKey);
                AssignmentState state = AssignmentState.parse(entries.getString(facilityKey)).orElse(null);
                if (facility != null && state != null) {
                    states.put(facility, state);
                }
            }
            ResidentAssignments assignments = ResidentAssignments.of(states);
            if (!assignments.isEmpty()) {
                residents.put(resident, assignments);
            }
        }
        return residents.isEmpty() ? EMPTY : new ResidentFacilityAssignments(residents);
    }

    private static UUID uuid(String key) {
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
