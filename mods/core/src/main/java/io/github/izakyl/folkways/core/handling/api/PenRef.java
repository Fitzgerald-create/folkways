package io.github.izakyl.folkways.core.handling.api;

import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * A pen a resident may take an animal to: the zone that holds it, the parcel that names it and the parcel's role.
 * The role is always a parcel role; the pen function is read from the parcel's settings when the pen is checked.
 */
public record PenRef(UUID zone, String parcel, ResourceLocation role) {

    public PenRef {
        Objects.requireNonNull(zone, "zone");
        if (parcel == null || parcel.isBlank()) {
            throw new IllegalArgumentException("a pen reference needs a parcel id");
        }
        Objects.requireNonNull(role, "role");
    }

    public static PenRef of(ZoneView zone, Parcel parcel) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(parcel, "parcel");
        return new PenRef(zone.id(), parcel.id(), parcel.role());
    }

    public static PenRef of(UUID zone, Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        return new PenRef(zone, parcel.id(), parcel.role());
    }

    /** Whether the referenced parcel has the pen role. */
    public boolean isPen() {
        return ParcelRoles.PEN.equals(role);
    }

    /** Resolves this reference against a zone's current parts, if the zone and parcel still exist. */
    public java.util.Optional<Parcel> parcel(ZoneView zone) {
        if (zone == null || !zone.id().equals(this.zone)) {
            return java.util.Optional.empty();
        }
        ZoneParts parts = zone.parts();
        return parts.parcel(parcel).filter(part -> part.role().equals(role));
    }
}
