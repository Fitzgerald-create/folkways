package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.Locale;
import java.util.Optional;

/** The kinds of recent facility events M27 may record; every kind is typed and carries no free text. */
public enum FacilityMemoryKind {
    BUSY("busy"),
    IDLE("idle"),
    INCIDENT("incident"),
    OUTPUT("output"),
    STAFF("staff"),
    CUSTOM("custom");

    private final String id;

    FacilityMemoryKind(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static Optional<FacilityMemoryKind> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "busy" -> Optional.of(BUSY);
            case "idle" -> Optional.of(IDLE);
            case "incident" -> Optional.of(INCIDENT);
            case "output" -> Optional.of(OUTPUT);
            case "staff" -> Optional.of(STAFF);
            case "custom" -> Optional.of(CUSTOM);
            default -> Optional.empty();
        };
    }
}
