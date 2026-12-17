package io.github.izakyl.folkways.core.parcel.api;

/** Why a parcel or a change to a zone's parcels was refused. */
public final class ParcelRefused extends IllegalArgumentException {

    public enum Reason {
        UNKNOWN_ROLE,
        NESTING_UNSUPPORTED,
        DUPLICATE_ID,
        RESERVED_ID,
        EMPTY_CELLS,
        OVERLAP,
        OUT_OF_BOUNDS,
        TOO_MANY,
        NOT_FOUND,
        INVALID_FORMAT,
        MALFORMED
    }

    private final Reason reason;

    public ParcelRefused(Reason reason, String message) {
        super(message);
        this.reason = java.util.Objects.requireNonNull(reason, "reason");
    }

    public Reason reason() {
        return reason;
    }
}
