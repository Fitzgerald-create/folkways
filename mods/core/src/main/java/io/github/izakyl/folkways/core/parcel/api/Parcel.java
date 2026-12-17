package io.github.izakyl.folkways.core.parcel.api;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * A part of a zone with one use: a stable id, a role, the cells it covers, its settings and an optional name. Parcels
 * are flat, so {@code parentParcel} is kept for the shape of the record but a parcel that names one is refused.
 */
public record Parcel(String id, ResourceLocation role, Set<BlockPos> cells, ParcelSettings settings,
        Optional<String> name, Optional<String> parentParcel) {

    public Parcel {
        if (id == null || id.isBlank()) {
            throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "a parcel needs a non-blank id");
        }
        Objects.requireNonNull(role, "role");
        ParcelRoles.require(role);
        if (cells == null || cells.isEmpty()) {
            throw new ParcelRefused(ParcelRefused.Reason.EMPTY_CELLS, "parcel " + id + " covers no cells");
        }
        Set<BlockPos> copied = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            if (cell == null) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " names a null cell");
            }
            copied.add(cell.immutable());
        }
        cells = Collections.unmodifiableSet(copied);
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
    }

    public Parcel(String id, ResourceLocation role, Set<BlockPos> cells, ParcelSettings settings, Optional<String> name) {
        this(id, role, cells, settings, name, Optional.empty());
    }

    public Parcel withSettings(ParcelSettings next) {
        return new Parcel(id, role, cells, next, name, parentParcel);
    }

    public Parcel withName(Optional<String> next) {
        return new Parcel(id, role, cells, settings, next, parentParcel);
    }

    public Parcel withRole(ResourceLocation next) {
        return new Parcel(id, next, cells, settings, name, parentParcel);
    }

    /** The cells of this parcel that remain inside a zone after it shrank. */
    public Optional<Parcel> clipTo(Set<BlockPos> kept) {
        Objects.requireNonNull(kept, "kept");
        Set<BlockPos> remaining = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            if (kept.contains(cell)) {
                remaining.add(cell);
            }
        }
        return remaining.isEmpty() ? Optional.empty()
            : Optional.of(new Parcel(id, role, remaining, settings, name, parentParcel));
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
