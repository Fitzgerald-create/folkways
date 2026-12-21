package io.github.izakyl.folkways.core.parcel.api;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * The parcels of one held zone in one level: the explicit records plus, for any cells they leave free, the zone's
 * implicit default parcel read from the zone's own settings. This is the held zone's view of the unified subarea
 * model; district subareas without a held zone are read through the same {@link Parcel} and {@link SubareaSet}.
 */
public final class ZoneParts {

    public static final String DEFAULT_ID = SubareaSet.DEFAULT_ID;
    public static final int MAX_PARCELS = SubareaSet.MAX_SUBAREAS;

    private final UUID zoneId;
    private final ResourceLocation delegation;
    private final ResourceLocation defaultRole;
    private final ParcelSettings defaultSettings;
    private final SubareaSet set;

    private ZoneParts(UUID zoneId, ResourceLocation delegation, ResourceLocation defaultRole,
            ParcelSettings defaultSettings, SubareaSet set) {
        this.zoneId = zoneId;
        this.delegation = delegation;
        this.defaultRole = defaultRole;
        this.defaultSettings = defaultSettings;
        this.set = set;
    }

    public static ZoneParts of(UUID zoneId, ResourceLocation delegation, Set<BlockPos> zoneCells,
            ParcelSettings defaultSettings, ResourceLocation defaultRole, Collection<Parcel> explicit) {
        Objects.requireNonNull(zoneId, "zoneId");
        Objects.requireNonNull(delegation, "delegation");
        Objects.requireNonNull(zoneCells, "zoneCells");
        Objects.requireNonNull(defaultSettings, "defaultSettings");
        Objects.requireNonNull(defaultRole, "defaultRole");
        Set<SubareaCell> bounds = new java.util.LinkedHashSet<>();
        for (BlockPos cell : zoneCells) {
            Objects.requireNonNull(cell, "cell");
            bounds.add(SubareaCell.of(cell));
        }
        SubareaSet set = SubareaSet.of(SubareaOwner.heldZone(zoneId), defaultRole, defaultSettings, bounds, explicit);
        return new ZoneParts(zoneId, delegation, defaultRole, defaultSettings, set);
    }

    public UUID zoneId() {
        return zoneId;
    }

    public ResourceLocation delegation() {
        return delegation;
    }

    public ResourceLocation defaultRole() {
        return defaultRole;
    }

    public Set<BlockPos> zoneCells() {
        return set.blocks();
    }

    public ParcelSettings defaultSettings() {
        return defaultSettings;
    }

    /** The parcels the book drew, in the order they were added. */
    public List<Parcel> explicitParcels() {
        return set.explicitParcels();
    }

    /** Every parcel of the zone, the implicit default parcel last when it covers any cell. */
    public List<Parcel> parcels() {
        return set.parcels();
    }

    public Optional<Parcel> defaultParcel() {
        return set.defaultParcel();
    }

    public Optional<Parcel> parcel(String id) {
        return set.parcel(id);
    }

    public Optional<Parcel> parcelAt(BlockPos cell) {
        return set.parcelAt(cell);
    }

    public List<Parcel> byRole(ResourceLocation role) {
        return set.byRole(role);
    }

    /** The cells not yet taken by an explicit parcel; the implicit default parcel covers them. */
    public Set<BlockPos> unassignedCells() {
        return set.unassignedCells();
    }

    public ZoneParts createParcel(Parcel parcel) {
        return next(set.createParcel(parcel));
    }

    public ZoneParts replaceParcel(Parcel parcel) {
        return next(set.replaceParcel(parcel));
    }

    public ZoneParts removeParcel(String id) {
        return next(set.removeParcel(id));
    }

    /** The same parcels after the zone's cells change: cells that left are clipped off and empty parcels dropped. */
    public ZoneParts clipTo(Set<BlockPos> cells) {
        return next(set.clipTo(cells));
    }

    private ZoneParts next(SubareaSet next) {
        return new ZoneParts(zoneId, delegation, defaultRole, defaultSettings, next);
    }
}
