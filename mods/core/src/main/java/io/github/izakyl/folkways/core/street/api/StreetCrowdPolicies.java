package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * Colony-local sparse store of street crowd policies, saved in the colony kept bag
 * {@code folkways_core:street_crowd_policies}. Only owners with a non-NORMAL policy are written; reads cache against
 * the kept bag revision, like the facility work policies.
 */
public final class StreetCrowdPolicies {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "street_crowd_policies");

    private record Cached(long revision, Map<UUID, StreetCrowdPolicy> owners) {
    }

    private static final Map<Colony, Cached> CACHE = new WeakHashMap<>();

    private StreetCrowdPolicies() {
    }

    public static synchronized Map<UUID, StreetCrowdPolicy> read(Colony colony) {
        if (colony == null) {
            return Map.of();
        }
        long revision = colony.keptRevision(ID);
        Cached cached = CACHE.get(colony);
        if (cached != null && cached.revision() == revision) {
            return cached.owners();
        }
        Map<UUID, StreetCrowdPolicy> owners = from(colony.kept(ID));
        CACHE.put(colony, new Cached(revision, owners));
        return owners;
    }

    public static StreetCrowdPolicy of(Colony colony, UUID owner) {
        if (colony == null || owner == null) {
            return StreetCrowdPolicy.NORMAL;
        }
        return read(colony).getOrDefault(owner, StreetCrowdPolicy.NORMAL);
    }

    /** Replaces one owner's policy; NORMAL clears it. Returns whether anything changed. */
    public static synchronized boolean set(Colony colony, UUID owner, StreetCrowdPolicy policy) {
        if (colony == null || owner == null || policy == null) {
            return false;
        }
        Map<UUID, StreetCrowdPolicy> current = new LinkedHashMap<>(read(colony));
        StreetCrowdPolicy before = current.getOrDefault(owner, StreetCrowdPolicy.NORMAL);
        if (before == policy) {
            return false;
        }
        if (policy == StreetCrowdPolicy.NORMAL) {
            current.remove(owner);
        } else {
            current.put(owner, policy);
        }
        write(colony, current);
        return true;
    }

    public static synchronized void forget() {
        CACHE.clear();
    }

    private static void write(Colony colony, Map<UUID, StreetCrowdPolicy> owners) {
        CompoundTag tag = new CompoundTag();
        CompoundTag list = new CompoundTag();
        owners.forEach((owner, policy) -> {
            if (policy != null && policy != StreetCrowdPolicy.NORMAL) {
                list.putString(owner.toString(), policy.token());
            }
        });
        if (!list.isEmpty()) {
            tag.put("owners", list);
        }
        colony.keep(ID, tag);
        CACHE.put(colony, new Cached(colony.keptRevision(ID), Map.copyOf(owners)));
    }

    private static Map<UUID, StreetCrowdPolicy> from(CompoundTag tag) {
        if (tag == null || !tag.contains("owners", Tag.TAG_COMPOUND)) {
            return Map.of();
        }
        CompoundTag list = tag.getCompound("owners");
        Map<UUID, StreetCrowdPolicy> owners = new LinkedHashMap<>();
        for (String key : list.getAllKeys()) {
            UUID owner;
            try {
                owner = UUID.fromString(key);
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            StreetCrowdPolicy.parse(list.getString(key))
                .filter(policy -> policy != StreetCrowdPolicy.NORMAL)
                .ifPresent(policy -> owners.put(owner, policy));
        }
        return owners.isEmpty() ? Map.of() : Map.copyOf(owners);
    }
}
