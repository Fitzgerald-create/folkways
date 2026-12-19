package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/** Registry of real facility memory sources, consulted only when explaining status or checking availability. */
public final class FacilityMemorySources {

    public static final ResourceLocation WORK_ACTIVITY =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "work_activity");

    private static final Map<ResourceLocation, FacilityMemorySource> SOURCES = new LinkedHashMap<>();

    static {
        register(WORK_ACTIVITY, available(WORK_ACTIVITY,
            Set.of(FacilityMemoryKind.BUSY, FacilityMemoryKind.IDLE)));
    }

    private FacilityMemorySources() {
    }

    public static synchronized void register(ResourceLocation id, FacilityMemorySource source) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        if (!id.equals(source.id())) {
            throw new IllegalArgumentException("facility memory source id mismatch: " + id + " and "
                + source.id());
        }
        if (SOURCES.putIfAbsent(id, source) != null) {
            throw new IllegalArgumentException("Duplicate facility memory source " + id);
        }
    }

    public static synchronized void uninstall(ResourceLocation id) {
        SOURCES.remove(id);
    }

    public static synchronized Optional<FacilityMemorySource> find(ResourceLocation id) {
        return Optional.ofNullable(SOURCES.get(id));
    }

    public static synchronized List<FacilityMemorySource> all() {
        return List.copyOf(SOURCES.values());
    }

    public static synchronized List<ResourceLocation> idsFor(FacilityMemoryKind kind) {
        Objects.requireNonNull(kind, "kind");
        return SOURCES.values().stream()
            .filter(source -> source.kinds().contains(kind))
            .map(FacilityMemorySource::id)
            .sorted(Comparator.comparing(ResourceLocation::toString))
            .toList();
    }

    public static FacilityMemorySource available(ResourceLocation id, Set<FacilityMemoryKind> kinds) {
        return new Simple(id, kinds, true, "");
    }

    public static FacilityMemorySource unavailable(ResourceLocation id, Set<FacilityMemoryKind> kinds,
            String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("an unavailable facility memory source needs a reason");
        }
        return new Simple(id, kinds, false, reason);
    }

    private record Simple(ResourceLocation id, Set<FacilityMemoryKind> kinds, boolean available,
            String unavailableReason) implements FacilityMemorySource {

        private Simple {
            Objects.requireNonNull(id, "id");
            kinds = Set.copyOf(Objects.requireNonNull(kinds, "kinds"));
            if (kinds.isEmpty()) {
                throw new IllegalArgumentException("facility memory source " + id + " names no kinds");
            }
            Objects.requireNonNull(unavailableReason, "unavailableReason");
        }
    }
}
