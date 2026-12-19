package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * Everything explainable about one facility's memory: configured and effective modes, whether the panel and talk
 * or gentle hint are active, the active events, at most two chosen recent-status kinds, every category's settings
 * and every kind's source availability with its reason.
 */
public record FacilityMemoryStatus(UUID facility, ResourceLocation facilityKind, FacilityMemoryMode configuredMode,
        FacilityMemoryMode effectiveMode, boolean panelVisible, boolean talkActive, boolean gentleHint,
        List<FacilityMemoryEvent> events, List<Summary> summaries,
        Map<FacilityMemoryKind, CategoryStatus> categories,
        Map<FacilityMemoryKind, SourceStatus> sources) {

    public static final String SOURCE_AVAILABLE = "available";
    public static final String SOURCE_NO_SOURCE = "no_source";
    public static final String SOURCE_UNAVAILABLE = "unavailable";

    public record Summary(FacilityMemoryKind kind, double weight, long latestAt, int count, int severity,
            double score) {
    }

    public record CategoryStatus(FacilityMemoryKind kind, boolean enabled, double ttlDays, long ttlTicks,
            double weight, long mergeWindowTicks, int freshEvents) {
    }

    public record SourceStatus(FacilityMemoryKind kind, List<ResourceLocation> sources, boolean available,
            String reason) {
        public SourceStatus {
            Objects.requireNonNull(kind, "kind");
            sources = List.copyOf(sources);
            reason = Objects.requireNonNull(reason, "reason");
        }
    }

    public FacilityMemoryStatus {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(configuredMode, "configuredMode");
        Objects.requireNonNull(effectiveMode, "effectiveMode");
        events = List.copyOf(Objects.requireNonNull(events, "events"));
        summaries = List.copyOf(Objects.requireNonNull(summaries, "summaries"));
        EnumMap<FacilityMemoryKind, CategoryStatus> categoryCopy = new EnumMap<>(FacilityMemoryKind.class);
        categoryCopy.putAll(Objects.requireNonNull(categories, "categories"));
        categories = Collections.unmodifiableMap(categoryCopy);
        EnumMap<FacilityMemoryKind, SourceStatus> sourceCopy = new EnumMap<>(FacilityMemoryKind.class);
        sourceCopy.putAll(Objects.requireNonNull(sources, "sources"));
        sources = Collections.unmodifiableMap(sourceCopy);
    }

    public List<FacilityMemoryKind> summaryKinds() {
        return summaries.stream().map(Summary::kind).toList();
    }

    public SourceStatus source(FacilityMemoryKind kind) {
        return sources.get(kind);
    }
}
