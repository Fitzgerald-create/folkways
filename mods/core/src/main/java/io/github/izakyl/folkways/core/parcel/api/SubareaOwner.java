package io.github.izakyl.folkways.core.parcel.api;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** What a unified subarea belongs to: a held zone or a district without a held zone. */
public record SubareaOwner(Kind kind, UUID id) {

    public enum Kind {
        HELD_ZONE,
        DISTRICT;

        public String tag() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Kind parse(String written) {
            return valueOf(written.trim().toUpperCase(Locale.ROOT));
        }
    }

    public SubareaOwner {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
    }

    public static SubareaOwner heldZone(UUID id) {
        return new SubareaOwner(Kind.HELD_ZONE, id);
    }

    public static SubareaOwner district(UUID id) {
        return new SubareaOwner(Kind.DISTRICT, id);
    }

    public boolean heldZone() {
        return kind == Kind.HELD_ZONE;
    }

    public boolean district() {
        return kind == Kind.DISTRICT;
    }
}
