package io.github.izakyl.folkways.core.handling.api;

import io.github.izakyl.folkways.core.resident.api.RefusalKind;

/** Why an animal move could not choose or reach its pen; shown on the card and retried while it stays so. */
public enum HandlingRefusal implements RefusalKind.Named {

    NOT_A_PEN,
    WRONG_PEN_FUNCTION,
    SPECIES_NOT_ALLOWED,
    PEN_FULL,
    UNREACHABLE,
    ANIMAL_GONE,
    ANIMAL_TAKEN,
    PLAYER_HANDLING,
    CANNOT_CARRY,
    CANNOT_LEAD,
    TOO_LARGE,
    NO_TOOL,
    PASSES_NO_DOOR,
    STARTLED,
    STUCK,
    NO_ROOM,
    TARGET_CHANGED,
    ALREADY_IN_PEN,
    NOT_IN_NURSERY;

    @Override
    public Shortfall shortfall() {
        return this == PEN_FULL || this == NO_ROOM ? Shortfall.NO_ROOM : Shortfall.NONE;
    }

    @Override
    public boolean lasting() {
        return switch (this) {
            case NOT_A_PEN, WRONG_PEN_FUNCTION, SPECIES_NOT_ALLOWED, PEN_FULL, UNREACHABLE,
                CANNOT_CARRY, CANNOT_LEAD, TOO_LARGE, NO_TOOL, PASSES_NO_DOOR, NO_ROOM, NOT_IN_NURSERY -> true;
            default -> false;
        };
    }
}
