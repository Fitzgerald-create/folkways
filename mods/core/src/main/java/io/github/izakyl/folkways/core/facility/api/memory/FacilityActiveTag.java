package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * M27/W45 preset text library active tag: every production facility has at most one active recent-status tag at a
 * time. Specific tags (planting, harvest, feed_low, incident and the rest) take priority over the busy/idle fallback,
 * and a facility with no tag shows no recent line and is not spoken about. The five production facilities and their
 * six states are fixed by the shipped preset text library v0.4; venues and other facilities have no tag.
 */
public record FacilityActiveTag(ResourceLocation facility, String state) {

    private static final Map<ResourceLocation, List<String>> STATES = buildStates();

    private static Map<ResourceLocation, List<String>> buildStates() {
        Map<ResourceLocation, List<String>> states = new LinkedHashMap<>();
        states.put(id("farm"), List.of("busy", "idle", "planting", "harvest", "staff_change", "incident"));
        states.put(id("pasture"), List.of("busy", "idle", "calf_boom", "feed_low", "staff_change", "incident"));
        states.put(id("mine"), List.of("busy", "idle", "just_repaired", "rich_vein", "staff_change", "incident"));
        states.put(id("fish"), List.of("busy", "idle", "good_catch", "slow_catch", "staff_change", "incident"));
        states.put(id("forestry"), List.of("busy", "idle", "replanting", "logging", "staff_change", "incident"));
        return Collections.unmodifiableMap(states);
    }

    public FacilityActiveTag {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(state, "state");
        if (!valid(facility, state)) {
            throw new IllegalArgumentException("unknown facility active tag " + facility + " / " + state);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path);
    }

    /** Stable internal tag id such as farm.busy; never shown to players, only used for keys and diagnostics. */
    public String id() {
        return facility.getPath() + "." + state;
    }

    /** Whether a state is the busy/idle fallback instead of a specific event tag. */
    public boolean fallback() {
        return "busy".equals(state) || "idle".equals(state);
    }

    public static Set<ResourceLocation> facilities() {
        return STATES.keySet();
    }

    public static List<String> statesFor(ResourceLocation facility) {
        List<String> states = STATES.get(facility);
        return states == null ? List.of() : states;
    }

    public static boolean valid(ResourceLocation facility, String state) {
        if (facility == null || state == null) {
            return false;
        }
        return STATES.getOrDefault(facility, List.of()).contains(state);
    }

    public static Set<String> allStates() {
        Set<String> all = new LinkedHashSet<>();
        for (List<String> states : STATES.values()) {
            all.addAll(states);
        }
        return Collections.unmodifiableSet(all);
    }

    public static Optional<FacilityActiveTag> of(ResourceLocation facility, String state) {
        return valid(facility, state) ? Optional.of(new FacilityActiveTag(facility, state)) : Optional.empty();
    }

    /** All five facility kinds with their states, stable order, for text pool registration. */
    public static Map<ResourceLocation, List<String>> table() {
        return STATES;
    }
}
