package io.github.izakyl.folkways.core.front.api;

import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

public interface ZoneView {

    UUID id();

    ResourceLocation delegation();

    ResourceKey<Level> dimension();

    WorldPos at(BlockPos cell);

    Set<BlockPos> cells();

    Settings settings();

    /** The settings of the zone's implicit default parcel: its old whole-zone settings unless it drew parcels. */
    default ParcelSettings parcelSettings() {
        return ParcelSettings.wrapping(settings());
    }

    /** This zone's parcels: the drawn parcels plus the implicit default parcel for cells they leave free. */
    default ZoneParts parts() {
        return ZoneParts.of(id(), delegation(), cells(), parcelSettings(), ParcelRoles.defaultRole(delegation()),
            List.of());
    }

    default Optional<Parcel> defaultParcel() {
        return parts().defaultParcel();
    }
}
