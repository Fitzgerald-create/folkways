package io.github.izakyl.folkways.core.facility.api.memory;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * One typed thing that really happened at a facility: its kind, tone, reporting source, game time, light severity,
 * merged count, participant resident ids and optional typed detail id. It never carries free text.
 */
public record FacilityMemoryEvent(FacilityMemoryKind kind, FacilityMemoryTone tone, ResourceLocation source, long at,
        int severity, int count, List<UUID> participants, Optional<ResourceLocation> detail) {

    public static final int MAX_SEVERITY = 2;

    public FacilityMemoryEvent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(tone, "tone");
        Objects.requireNonNull(source, "source");
        if (at < 0L) {
            throw new IllegalArgumentException("facility memory event at must not be negative: " + at);
        }
        if (severity < 0 || severity > MAX_SEVERITY) {
            throw new IllegalArgumentException("facility memory event severity must be between 0 and "
                + MAX_SEVERITY + ": " + severity);
        }
        if (count < 1) {
            throw new IllegalArgumentException("facility memory event count must be positive: " + count);
        }
        participants = List.copyOf(Objects.requireNonNull(participants, "participants"));
        Objects.requireNonNull(detail, "detail");
    }

    public CompoundTag save() {
        return Writer.of()
            .string("kind", kind.id())
            .string("tone", tone.id())
            .id("source", source)
            .longValue("at", at)
            .integer("severity", severity)
            .integer("count", count)
            .uuids("participants", participants)
            .id("detail", detail)
            .tag();
    }

    /** Reads one stored event; an unknown kind, tone or malformed field reads as empty instead of failing. */
    public static Optional<FacilityMemoryEvent> load(CompoundTag raw) {
        try {
            Reader reader = Reader.of(raw);
            Optional<FacilityMemoryKind> kind = reader.string("kind").flatMap(FacilityMemoryKind::parse);
            Optional<FacilityMemoryTone> tone = reader.string("tone").flatMap(FacilityMemoryTone::parse);
            Optional<ResourceLocation> source = reader.id("source");
            Optional<Long> at = reader.longValue("at");
            Optional<Integer> severity = reader.integer("severity");
            Optional<Integer> count = reader.integer("count");
            if (kind.isEmpty() || tone.isEmpty() || source.isEmpty() || at.isEmpty() || severity.isEmpty()
                    || count.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new FacilityMemoryEvent(kind.get(), tone.get(), source.get(), at.get(),
                severity.get(), count.get(), reader.uuids("participants"), reader.id("detail")));
        } catch (RuntimeException malformed) {
            return Optional.empty();
        }
    }

    /** Whether this event is newer than the given one for summary selection. */
    public boolean newerThan(FacilityMemoryEvent other) {
        return other == null || at > other.at;
    }
}
