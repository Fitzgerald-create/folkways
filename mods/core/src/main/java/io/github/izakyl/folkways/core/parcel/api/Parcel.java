package io.github.izakyl.folkways.core.parcel.api;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * The one subarea model: a stable id, a role, the cells it covers, its settings, an optional name and kind, and the
 * owner it belongs to (a held zone or a district). Parcels are flat: a parcel naming a parent is refused.
 */
public record Parcel(String id, ResourceLocation role, Set<SubareaCell> subareaCells, ParcelSettings settings,
        Optional<String> name, Optional<String> parentParcel, Optional<ResourceLocation> kind,
        Optional<SubareaOwner> owner) {

    public Parcel {
        if (id == null || id.isBlank()) {
            throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "a parcel needs a non-blank id");
        }
        Objects.requireNonNull(role, "role");
        ParcelRoles.require(role);
        if (subareaCells == null || subareaCells.isEmpty()) {
            throw new ParcelRefused(ParcelRefused.Reason.EMPTY_CELLS, "parcel " + id + " covers no cells");
        }
        Set<SubareaCell> copied = new LinkedHashSet<>();
        for (SubareaCell cell : subareaCells) {
            if (cell == null) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " names a null cell");
            }
            copied.add(cell);
        }
        subareaCells = Collections.unmodifiableSet(copied);
        Objects.requireNonNull(settings, "settings");
        name = name == null ? Optional.empty() : name;
        if (name.isPresent() && name.get().isBlank()) {
            throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " has a blank name");
        }
        parentParcel = parentParcel == null ? Optional.empty() : parentParcel;
        if (parentParcel.isPresent()) {
            if (parentParcel.get().isBlank()) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " has a blank parent");
            }
            throw new ParcelRefused(ParcelRefused.Reason.NESTING_UNSUPPORTED,
                "parcel " + id + " can not sit under " + parentParcel.get());
        }
        kind = kind == null ? Optional.empty() : kind;
        owner = owner == null ? Optional.empty() : owner;
    }

    /** A parcel made from plain blocks, as held zone parcels are addressed: height kept, face unset. */
    public Parcel(String id, ResourceLocation role, Set<BlockPos> cells, ParcelSettings settings, Optional<String> name,
            Optional<String> parentParcel) {
        this(id, role, fromBlocks(cells), settings, name, parentParcel, Optional.empty(), Optional.empty());
    }

    public Parcel(String id, ResourceLocation role, Set<BlockPos> cells, ParcelSettings settings, Optional<String> name) {
        this(id, role, cells, settings, name, Optional.empty());
    }

    private static Set<SubareaCell> fromBlocks(Set<BlockPos> cells) {
        if (cells == null) {
            return null;
        }
        Set<SubareaCell> converted = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            if (cell == null) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "a parcel names a null cell");
            }
            converted.add(SubareaCell.of(cell));
        }
        return converted;
    }

    /** The distinct blocks this parcel covers, in cell order. */
    public Set<BlockPos> cells() {
        Set<BlockPos> blocks = new LinkedHashSet<>();
        for (SubareaCell cell : subareaCells) {
            blocks.add(cell.block());
        }
        return Collections.unmodifiableSet(blocks);
    }

    public Parcel withSettings(ParcelSettings next) {
        return new Parcel(id, role, subareaCells, next, name, parentParcel, kind, owner);
    }

    public Parcel withName(Optional<String> next) {
        return new Parcel(id, role, subareaCells, settings, next, parentParcel, kind, owner);
    }

    public Parcel withRole(ResourceLocation next) {
        return new Parcel(id, next, subareaCells, settings, name, parentParcel, kind, owner);
    }

    public Parcel withSubareaCells(Set<SubareaCell> next) {
        return new Parcel(id, role, next, settings, name, parentParcel, kind, owner);
    }

    public Parcel withKind(Optional<ResourceLocation> next) {
        return new Parcel(id, role, subareaCells, settings, name, parentParcel, next, owner);
    }

    public Parcel withOwner(Optional<SubareaOwner> next) {
        return new Parcel(id, role, subareaCells, settings, name, parentParcel, kind, next);
    }

    /** The cells of this parcel whose block remains inside a zone after it shrank. */
    public Optional<Parcel> clipTo(Set<BlockPos> kept) {
        Objects.requireNonNull(kept, "kept");
        Set<SubareaCell> remaining = new LinkedHashSet<>();
        for (SubareaCell cell : subareaCells) {
            if (kept.contains(cell.block())) {
                remaining.add(cell);
            }
        }
        return remaining.isEmpty() ? Optional.empty()
            : Optional.of(new Parcel(id, role, remaining, settings, name, parentParcel, kind, owner));
    }

    /** Matches the role a building effect's parcel scope checks. */
    public String scopeRole() {
        return role.toString();
    }

    /** Matches the id a building effect's parcel scope checks. */
    public String scopeId() {
        return id;
    }
}
