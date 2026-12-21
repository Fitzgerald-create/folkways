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
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * The unified subareas of one owner in one level: the explicit records and, for any bound cells they leave free,
 * one implicit default group. A block belongs to at most one subarea. The same container backs held zone parcels and
 * district subareas without a held zone, so both are read through one model.
 */
public final class SubareaSet {

    public static final String DEFAULT_ID = "default";
    public static final int MAX_SUBAREAS = 64;

    private final SubareaOwner owner;
    private final ResourceLocation defaultRole;
    private final ParcelSettings defaultSettings;
    private final Set<SubareaCell> bounds;
    private final Set<BlockPos> boundBlocks;
    private final List<Parcel> explicit;
    private final Map<String, Parcel> explicitById;
    private final Parcel defaultParcel;
    private final List<Parcel> all;
    private final Map<String, Parcel> byId;
    private final Map<BlockPos, Parcel> byBlock;

    private SubareaSet(SubareaOwner owner, ResourceLocation defaultRole, ParcelSettings defaultSettings,
            Set<SubareaCell> bounds, Set<BlockPos> boundBlocks, List<Parcel> explicit,
            Map<String, Parcel> explicitById, Parcel defaultParcel, List<Parcel> all, Map<String, Parcel> byId,
            Map<BlockPos, Parcel> byBlock) {
        this.owner = owner;
        this.defaultRole = defaultRole;
        this.defaultSettings = defaultSettings;
        this.bounds = bounds;
        this.boundBlocks = boundBlocks;
        this.explicit = explicit;
        this.explicitById = explicitById;
        this.defaultParcel = defaultParcel;
        this.all = all;
        this.byId = byId;
        this.byBlock = byBlock;
    }

    public static SubareaSet of(SubareaOwner owner, ResourceLocation defaultRole, ParcelSettings defaultSettings,
            Set<SubareaCell> bounds, Collection<Parcel> explicit) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(defaultRole, "defaultRole");
        ParcelRoles.require(defaultRole);
        Objects.requireNonNull(defaultSettings, "defaultSettings");
        Objects.requireNonNull(bounds, "bounds");
        Set<SubareaCell> boundCells = new LinkedHashSet<>();
        Set<BlockPos> boundBlocks = new LinkedHashSet<>();
        for (SubareaCell cell : bounds) {
            Objects.requireNonNull(cell, "subarea cell");
            boundCells.add(cell);
            boundBlocks.add(cell.block());
        }
        Set<SubareaCell> immutableBounds = Collections.unmodifiableSet(boundCells);
        Set<BlockPos> immutableBlocks = Collections.unmodifiableSet(boundBlocks);
        Collection<Parcel> given = explicit == null ? List.of() : explicit;
        List<Parcel> parts = new ArrayList<>(given.size());
        Map<String, Parcel> byExplicitId = new LinkedHashMap<>();
        Map<BlockPos, Parcel> claimed = new LinkedHashMap<>();
        for (Parcel parcel : given) {
            Objects.requireNonNull(parcel, "parcel");
            if (parcel.id().equals(DEFAULT_ID)) {
                throw new ParcelRefused(ParcelRefused.Reason.RESERVED_ID,
                    "the id '" + DEFAULT_ID + "' belongs to the implicit default subarea");
            }
            if (byExplicitId.containsKey(parcel.id())) {
                throw new ParcelRefused(ParcelRefused.Reason.DUPLICATE_ID, "parcel " + parcel.id() + " appears twice");
            }
            ParcelRole role = ParcelRoles.require(parcel.role());
            ParcelSettings settled = parcel.settings().conformedTo(role.schema());
            Parcel normalized = new Parcel(parcel.id(), parcel.role(), parcel.subareaCells(), settled,
                parcel.name(), parcel.parentParcel(), parcel.kind(), Optional.of(owner));
            for (SubareaCell cell : normalized.subareaCells()) {
                if (!immutableBlocks.contains(cell.block())) {
                    throw new ParcelRefused(ParcelRefused.Reason.OUT_OF_BOUNDS,
                        "parcel " + normalized.id() + " covers a cell outside its owner: " + cell.block());
                }
                Parcel prior = claimed.putIfAbsent(cell.block(), normalized);
                if (prior != null && !prior.id().equals(normalized.id())) {
                    throw new ParcelRefused(ParcelRefused.Reason.OVERLAP,
                        "parcels " + prior.id() + " and " + normalized.id() + " both cover " + cell.block());
                }
            }
            parts.add(normalized);
            byExplicitId.put(normalized.id(), normalized);
        }
        Set<SubareaCell> free = new LinkedHashSet<>();
        for (SubareaCell cell : immutableBounds) {
            if (!claimed.containsKey(cell.block())) {
                free.add(cell);
            }
        }
        Parcel implicit = null;
        if (!immutableBounds.isEmpty() && !free.isEmpty()) {
            ParcelRole role = ParcelRoles.require(defaultRole);
            ParcelSettings settled = defaultSettings.conformedTo(role.schema());
            implicit = new Parcel(DEFAULT_ID, defaultRole, free, settled, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(owner));
        }
        int total = parts.size() + (implicit == null ? 0 : 1);
        if (total > MAX_SUBAREAS) {
            throw new ParcelRefused(ParcelRefused.Reason.TOO_MANY,
                "an owner may hold at most " + MAX_SUBAREAS + " subareas, not " + total);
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
            for (BlockPos block : parcel.cells()) {
                locations.put(block, parcel);
            }
        }
        return new SubareaSet(owner, defaultRole, defaultSettings, immutableBounds, immutableBlocks,
            List.copyOf(parts), Collections.unmodifiableMap(byExplicitId), implicit, List.copyOf(allParts),
            Collections.unmodifiableMap(ids), Collections.unmodifiableMap(locations));
    }

    public SubareaOwner owner() {
        return owner;
    }

    public ResourceLocation defaultRole() {
        return defaultRole;
    }

    public ParcelSettings defaultSettings() {
        return defaultSettings;
    }

    public Set<SubareaCell> bounds() {
        return bounds;
    }

    public Set<BlockPos> blocks() {
        return boundBlocks;
    }

    public List<Parcel> explicitParcels() {
        return explicit;
    }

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
        return Optional.ofNullable(byBlock.get(cell.immutable()));
    }

    public List<Parcel> byRole(ResourceLocation role) {
        Objects.requireNonNull(role, "role");
        return all.stream().filter(parcel -> parcel.role().equals(role)).toList();
    }

    public Set<BlockPos> unassignedCells() {
        return defaultParcel == null ? Set.of() : defaultParcel.cells();
    }

    public SubareaSet createParcel(Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        if (parcel.id().equals(DEFAULT_ID)) {
            throw new ParcelRefused(ParcelRefused.Reason.RESERVED_ID,
                "the id '" + DEFAULT_ID + "' belongs to the implicit default subarea");
        }
        if (explicitById.containsKey(parcel.id())) {
            throw new ParcelRefused(ParcelRefused.Reason.DUPLICATE_ID, "parcel " + parcel.id() + " already exists");
        }
        List<Parcel> next = new ArrayList<>(explicit);
        next.add(parcel);
        return of(owner, defaultRole, defaultSettings, bounds, next);
    }

    public SubareaSet replaceParcel(Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        if (parcel.id().equals(DEFAULT_ID)) {
            throw new ParcelRefused(ParcelRefused.Reason.RESERVED_ID,
                "the id '" + DEFAULT_ID + "' belongs to the implicit default subarea");
        }
        if (!explicitById.containsKey(parcel.id())) {
            throw new ParcelRefused(ParcelRefused.Reason.NOT_FOUND, "no parcel named " + parcel.id());
        }
        List<Parcel> next = new ArrayList<>(explicit.size());
        for (Parcel held : explicit) {
            next.add(held.id().equals(parcel.id()) ? parcel : held);
        }
        return of(owner, defaultRole, defaultSettings, bounds, next);
    }

    public SubareaSet removeParcel(String id) {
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
        return of(owner, defaultRole, defaultSettings, bounds, next);
    }

    public SubareaSet clipTo(Set<BlockPos> kept) {
        Objects.requireNonNull(kept, "kept");
        Set<SubareaCell> clippedBounds = new LinkedHashSet<>();
        Set<BlockPos> covered = new LinkedHashSet<>();
        for (SubareaCell cell : bounds) {
            if (kept.contains(cell.block())) {
                clippedBounds.add(cell);
                covered.add(cell.block());
            }
        }
        for (BlockPos block : kept) {
            if (Objects.nonNull(block) && !covered.contains(block)) {
                clippedBounds.add(SubareaCell.of(block));
            }
        }
        List<Parcel> clipped = new ArrayList<>();
        for (Parcel parcel : explicit) {
            parcel.clipTo(kept).ifPresent(clipped::add);
        }
        return of(owner, defaultRole, defaultSettings, clippedBounds, clipped);
    }
}
