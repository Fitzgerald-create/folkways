package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * One read-only recent-status fact projected from M27 facility memory for M28 talk (W44). It names the facility,
 * the typed memory kind and tone, when it happened, the reporting source and the event's participants. It carries no
 * free text, no heard state and no per-resident knowledge; nothing here is persisted or written back.
 */
public record FacilityMemoryTopic(UUID facility, ResourceLocation facilityKind, FacilityMemoryKind kind,
        FacilityMemoryTone tone, long at, ResourceLocation source, List<UUID> participants, long expiresAt,
        String activeTag) {

    public FacilityMemoryTopic {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityKind, "facilityKind");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(tone, "tone");
        if (at < 0L) {
            throw new IllegalArgumentException("facility memory topic at must not be negative: " + at);
        }
        Objects.requireNonNull(source, "source");
        participants = List.copyOf(Objects.requireNonNull(participants, "participants"));
        Objects.requireNonNull(activeTag, "activeTag");
        if (!FacilityActiveTag.valid(facilityKind, activeTag)) {
            throw new IllegalArgumentException("unknown facility active tag " + facilityKind + " / " + activeTag);
        }
    }

    public boolean expired(long now) {
        return now >= expiresAt;
    }
}
