package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.Locale;
import java.util.Optional;

/** How much of M27 is shown: off, panel only, panel with talk, or panel with talk and an optional gentle hint. */
public enum FacilityMemoryMode {
    OFF("off"),
    PANEL("panel"),
    PANEL_AND_TALK("panel_and_talk"),
    GENTLE_LINK("gentle_link");

    private final String id;

    FacilityMemoryMode(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /** Whether events may be recorded and kept in this mode. */
    public boolean records() {
        return this != OFF;
    }

    /** Whether the facility card may show a recent-status line in this mode. */
    public boolean showsPanel() {
        return this != OFF;
    }

    /** Whether talk may read facility memory, when a talk host is installed. */
    public boolean wantsTalk() {
        return this == PANEL_AND_TALK || this == GENTLE_LINK;
    }

    /** Whether the optional low-probability gentle hint is configured. */
    public boolean wantsGentle() {
        return this == GENTLE_LINK;
    }

    public static Optional<FacilityMemoryMode> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "off" -> Optional.of(OFF);
            case "panel" -> Optional.of(PANEL);
            case "panel_and_talk" -> Optional.of(PANEL_AND_TALK);
            case "gentle_link" -> Optional.of(GENTLE_LINK);
            default -> Optional.empty();
        };
    }
}
