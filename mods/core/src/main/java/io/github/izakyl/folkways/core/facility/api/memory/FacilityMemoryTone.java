package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.Locale;
import java.util.Optional;

/** The neutral, positive or negative reading of a facility memory event. */
public enum FacilityMemoryTone {
    POSITIVE("positive"),
    NEUTRAL("neutral"),
    NEGATIVE("negative");

    private final String id;

    FacilityMemoryTone(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static Optional<FacilityMemoryTone> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "positive" -> Optional.of(POSITIVE);
            case "neutral" -> Optional.of(NEUTRAL);
            case "negative" -> Optional.of(NEGATIVE);
            default -> Optional.empty();
        };
    }
}
