package io.github.izakyl.folkways.core.facility.api.memory;

import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Neutral M28 Talk adapter for M27 facility memory: it encodes one read-only facility status fact into the existing
 * {@code ColonyTopics.Selected} structure already carried by TalkPacket, without adding a packet or protocol field.
 * When the optional Talk module is absent every call returns empty, so callers degrade with no bubble and no error.
 */
public final class FacilityMemoryBridge {

    public static final ResourceLocation FACILITY_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "facility_memory");
    private static final String FACT_PREFIX = "facility_status/fact/";
    private static final String SUBJECT_PREFIX = "facility/";

    private FacilityMemoryBridge() {
    }

    public static boolean talkAvailable() {
        return FacilityMemory.talkAvailable();
    }

    /** The selected kind that marks one structured facility status fact and carries the memory kind id. */
    public static ResourceLocation factKind(String statusId) {
        Objects.requireNonNull(statusId, "statusId");
        return ResourceLocation.fromNamespaceAndPath("folkways_core", FACT_PREFIX + statusId);
    }

    public static boolean isFactKind(ResourceLocation kind) {
        return kind != null && "folkways_core".equals(kind.getNamespace()) && kind.getPath().startsWith(FACT_PREFIX);
    }

    public static String statusId(ResourceLocation kind) {
        return kind.getPath().substring(FACT_PREFIX.length());
    }

    /** A stable social subject for one facility uuid; the id is only an opaque key for cooldown and identity. */
    public static ResourceLocation subject(UUID facility) {
        Objects.requireNonNull(facility, "facility");
        return ResourceLocation.fromNamespaceAndPath("folkways_core", SUBJECT_PREFIX + facility);
    }

    public static Optional<UUID> facilityOf(ResourceLocation subject) {
        if (subject == null || !"folkways_core".equals(subject.getNamespace())
                || !subject.getPath().startsWith(SUBJECT_PREFIX)) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(subject.getPath().substring(SUBJECT_PREFIX.length())));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    /** The relative time label used by the existing talk topic structure. */
    public static String whenLabel(long ageTicks) {
        long age = Math.max(0L, ageTicks);
        return age < 1_200L ? "just now" : age < 24_000L ? "earlier today"
            : age < 48_000L ? "yesterday" : "a while ago";
    }

    /**
     * Encodes one structured facility status fact as a selected entry: facility name in the place component,
     * memory kind in the selected kind, relative time in when, source category in the content id and whether the
     * speaking resident participates in the flag. Returns empty without Talk, so no bubble or fact is produced.
     */
    public static Optional<ColonyTopics.Selected> selected(UUID facility, ResourceLocation facilityKind, String statusId,
            long at, ResourceLocation source, Collection<UUID> participants, UUID speaker, long now) {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityKind, "facilityKind");
        Objects.requireNonNull(statusId, "statusId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(participants, "participants");
        Objects.requireNonNull(speaker, "speaker");
        if (!talkAvailable()) {
            return Optional.empty();
        }
        Component name = Component.translatableWithFallback(
            "folkways.delegation." + facilityKind.getNamespace() + "." + facilityKind.getPath(),
            facilityKind.getPath());
        return Optional.of(new ColonyTopics.Selected(factKind(statusId),
            new ColonyTopics.Content(ColonyTopics.ContentType.OTHER, source, 1), Optional.of(name),
            whenLabel(now - at), participants.contains(speaker)));
    }
}
