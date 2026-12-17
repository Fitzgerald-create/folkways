package io.github.izakyl.folkways.core.parcel.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * The parcels of one zone in one level: the parcels the book drew and, for any cells they leave free, the zone's
 * implicit default parcel read from the zone's own settings. Old single-zone saves are read this way unchanged.
 */
public final class ZoneParts {

    public static final String DEFAULT_ID = "default";
    public static final int MAX_PARCELS = 64;

    private final UUID zoneId;
    private final ResourceLocation delegation;
    private final ResourceLocation defaultRole;
    private final Set<BlockPos> zoneCells;
    private final ParcelSettings defaultSettings;
    private final List<Parcel> explicit;
    private final Map<String, Parcel> explicitById;
    private final Parcel defaultParcel;
    private final List<Parcel> all;
    private final Map<String, Parcel> byId;
    private final Map<BlockPos, Parcel> byCell;

    private ZoneParts(UUID zoneId, ResourceLocation delegation, ResourceLocation defaultRole, Set<BlockPos> zoneCells,
            ParcelSettings defaultSettings, List<Parcel> explicit, Map<String, Parcel> explicitById,
            Parcel defaultParcel, List<Parcel> all, Map<String, Parcel> byId, Map<BlockPos, Parcel> byCell) {
        this.zoneId = zoneId;
        this.delegation = delegation;
        this.defaultRole = defaultRole;
        this.zoneCells = zoneCells;
        this.defaultSettings = defaultSettings;
        this.explicit = explicit;
        this.explicitById = explicitById;
        this.defaultParcel = defaultParcel;
        this.all = all;
        this.byId = byId;
        this.byCell = byCell;
    }

    public static ZoneParts of(UUID zoneId, ResourceLocation delegation, Set<BlockPos> zoneCells,
            ParcelSettings defaultSettings, ResourceLocation defaultRole, Collection<Parcel> explicit) {
        Objects.requireNonNull(zoneId, "zoneId");
        Objects.requireNonNull(delegation, "delegation");
        Objects.requireNonNull(zoneCells, "zoneCells");
        Objects.requireNonNull(defaultSettings, "defaultSettings");
        Objects.requireNonNull(defaultRole, "defaultRole");
        ParcelRoles.require(defaultRole);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos cell : zoneCells) {
            Objects.requireNonNull(cell, "cell");
            cells.add(cell.immutable());
        }
        Set<BlockPos> immutableCells = Collections.unmodifiableSet(cells);
        Collection<Parcel> given = explicit == null ? List.of() : explicit;
        List<Parcel> parts = new ArrayList<>(given.size());
        Map<String, Parcel> byExplicitId = new LinkedHashMap<>();
        Map<BlockPos, Parcel> claimed = new LinkedHashMap<>();
        for (Parcel parcel : given) {
            Objects.requireNonNull(parcel, "parcel");
            if (parcel.id().equals(DEFAULT_ID)) {
                throw new ParcelRefused(ParcelRefused.Reason.RESERVED_ID,
                    "the id '" + DEFAULT_ID + "' belongs to the zone's implicit default parcel");
            }
            if (byExplicitId.containsKey(parcel.id())) {
                throw new ParcelRefused(ParcelRefused.Reason.DUPLICATE_ID, "parcel " + parcel.id() + " appears twice");
            }
            ParcelRole role = ParcelRoles.require(parcel.role());
            ParcelSettings settled = parcel.settings().conformedTo(role.schema());
            Parcel normalized = new Parcel(parcel.id(), parcel.role(), parcel.cells(), settled, parcel.name(),
                parcel.parentParcel());
            for (BlockPos cell : normalized.cells()) {
                if (!immutableCells.contains(cell)) {
                    throw new ParcelRefused(ParcelRefused.Reason.OUT_OF_BOUNDS,
                        "parcel " + normalized.id() + " covers a cell outside its zone: " + cell);
                }
                Parcel prior = claimed.putIfAbsent(cell, normalized);
                if (prior != null) {
                    throw new ParcelRefused(ParcelRefused.Reason.OVERLAP,
                        "parcels " + prior.id() + " and " + normalized.id() + " both cover " + cell);
                }
            }
            parts.add(normalized);
            byExplicitId.put(normalized.id(), normalized);
        }
        Set<BlockPos> free = new LinkedHashSet<>(immutableCells);
        free.removeAll(claimed.keySet());
        Parcel implicit = null;
        if (!immutableCells.isEmpty() && !free.isEmpty()) {
            ParcelRole role = ParcelRoles.require(defaultRole);
            ParcelSettings settled = defaultSettings.conformedTo(role.schema());
            implicit = new Parcel(DEFAULT_ID, defaultRole, free, settled, Optional.empty(), Optional.empty());
        }
        int total = parts.size() + (implicit == null ? 0 : 1);
        if (total > MAX_PARCELS) {
            throw new ParcelRefused(ParcelRefused.Reason.TOO_MANY,
                "a zone may hold at most " + MAX_PARCELS + " parcels, not " + total);
        }
        List<Parcel> allParts = new ArrayList<>(parts);
        if (implicit != null) {
            allParts.add(implicit);
        }
        Map<String, Parcel> ids = new LinkedHashMap<>();
        for (Parcel parcel : allParts) {
            ids.put(parcel.id(), parcel);
        }
        Map<BlockPos, Parcel> locations = new LinkedHashMap<>();
        for (Parcel parcel : allParts) {
            for (BlockPos cell : parcel.cells()) {
                locations.put(cell, parcel);
            }
        }
        return new ZoneParts(zoneId, delegation, defaultRole, immutableCells, defaultSettings,
            List.copyOf(parts), Collections.unmodifiableMap(byExplicitId), implicit, List.copyOf(allParts),
            Collections.unmodifiableMap(ids), Collections.unmodifiableMap(locations));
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
        return zoneCells;
    }

    public ParcelSettings defaultSettings() {
        return defaultSettings;
    }

    /** The parcels the book drew, in the order they were added. */
    public List<Parcel> explicitParcels() {
        return explicit;
    }

    /** Every parcel of the zone, the implicit default parcel last when it covers any cell. */
    public List<Parcel> parcels() {
        return all;
    }

    public Optional<Parcel> defaultParcel() {
        return Optional.ofNullable(defaultParcel);
    }

    public Optional<Parcel> parcel(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    public Optional<Parcel> parcelAt(BlockPos cell) {
        Objects.requireNonNull(cell, "cell");
        return Optional.ofNullable(byCell.get(cell.immutable()));
    }

    public List<Parcel> byRole(ResourceLocation role) {
        Objects.requireNonNull(role, "role");
        return all.stream().filter(parcel -> parcel.role().equals(role)).toList();
    }

    /** The cells not yet taken by an explicit parcel; the implicit default parcel covers them. */
    public Set<BlockPos> unassignedCells() {
        return defaultParcel == null ? Set.of() : defaultParcel.cells();
    }

    public ZoneParts createParcel(Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        if (parcel.id().equals(DEFAULT_ID)) {
            throw new ParcelRefused(ParcelRefused.Reason.RESERVED_ID,
                "the id '" + DEFAULT_ID + "' belongs to the zone's implicit default parcel");
        }
        if (explicitById.containsKey(parcel.id())) {
            throw new ParcelRefused(ParcelRefused.Reason.DUPLICATE_ID, "parcel " + parcel.id() + " already exists");
        }
        List<Parcel> next = new ArrayList<>(explicit);
        next.add(parcel);
        return of(zoneId, delegation, zoneCells, defaultSettings, defaultRole, next);
    }

    public ZoneParts replaceParcel(Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        if (parcel.id().equals(DEFAULT_ID)) {
            throw new ParcelRefused(ParcelRefused.Reason.RESERVED_ID,
                "the id '" + DEFAULT_ID + "' belongs to the zone's implicit default parcel");
        }
        if (!explicitById.containsKey(parcel.id())) {
            throw new ParcelRefused(ParcelRefused.Reason.NOT_FOUND, "no parcel named " + parcel.id());
        }
        List<Parcel> next = new ArrayList<>(explicit.size());
        for (Parcel held : explicit) {
            next.add(held.id().equals(parcel.id()) ? parcel : held);
        }
        return of(zoneId, delegation, zoneCells, defaultSettings, defaultRole, next);
    }

    public ZoneParts removeParcel(String id) {
        Objects.requireNonNull(id, "id");
        if (id.equals(DEFAULT_ID) || !explicitById.containsKey(id)) {
            throw new ParcelRefused(ParcelRefused.Reason.NOT_FOUND, "no explicit parcel named " + id);
        }
        List<Parcel> next = new ArrayList<>(explicit.size() - 1);
        for (Parcel held : explicit) {
            if (!held.id().equals(id)) {
                next.add(held);
            }
        }
        return of(zoneId, delegation, zoneCells, defaultSettings, defaultRole, next);
    }

    /** The same parcels after the zone's cells change: cells that left are clipped off and empty parcels dropped. */
    public ZoneParts clipTo(Set<BlockPos> cells) {
        Objects.requireNonNull(cells, "cells");
        List<Parcel> clipped = new ArrayList<>();
        for (Parcel parcel : explicit) {
            parcel.clipTo(cells).ifPresent(clipped::add);
        }
        return of(zoneId, delegation, cells, defaultSettings, defaultRole, clipped);
    }
}
