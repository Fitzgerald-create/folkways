package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** Writes and reads one unified parcel. Unknown roles, unknown formats and nested parcels are refused. */
public final class ParcelCodec {

    public static final int FORMAT = 2;
    private static final String TAG_FORMAT = "format";
    private static final String TAG_ID = "id";
    private static final String TAG_ROLE = "role";
    private static final String TAG_CELLS = "cells";
    private static final String TAG_SURFACES = "surfaces";
    private static final String TAG_SETTINGS = "settings";
    private static final String TAG_NAME = "name";
    private static final String TAG_PARENT = "parent";
    private static final String TAG_KIND = "kind";
    private static final String TAG_OWNER = "owner";
    private static final String TAG_OWNER_ID = "owner_id";

    private ParcelCodec() {
    }

    public static CompoundTag encode(Parcel parcel) {
        ParcelRole role = ParcelRoles.require(parcel.role());
        Writer writer = Writer.of();
        writer.integer(TAG_FORMAT, FORMAT);
        writer.string(TAG_ID, parcel.id());
        writer.id(TAG_ROLE, parcel.role());
        Set<BlockPos> blocks = new TreeSet<>(parcel.cells());
        int[] packed = new int[blocks.size() * 3];
        int at = 0;
        for (BlockPos cell : blocks) {
            packed[at++] = cell.getX();
            packed[at++] = cell.getY();
            packed[at++] = cell.getZ();
        }
        writer.intArray(TAG_CELLS, packed);
        Set<SubareaCell> faces = new TreeSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            cell.face().ifPresent(face -> faces.add(new SubareaCell(cell.block(), Optional.of(face))));
        }
        if (!faces.isEmpty()) {
            int[] surfaceData = new int[faces.size() * 4];
            at = 0;
            for (SubareaCell cell : faces) {
                surfaceData[at++] = cell.block().getX();
                surfaceData[at++] = cell.block().getY();
                surfaceData[at++] = cell.block().getZ();
                surfaceData[at++] = cell.face().orElseThrow().get3DDataValue();
            }
            writer.intArray(TAG_SURFACES, surfaceData);
        }
        writer.blob(TAG_SETTINGS, role.settingsCodec().encode(parcel.settings()));
        parcel.name().ifPresent(name -> writer.string(TAG_NAME, name));
        parcel.parentParcel().ifPresent(parent -> writer.string(TAG_PARENT, parent));
        parcel.kind().ifPresent(kind -> writer.id(TAG_KIND, kind));
        parcel.owner().ifPresent(owner -> {
            writer.string(TAG_OWNER, owner.kind().tag());
            writer.uuid(TAG_OWNER_ID, owner.id());
        });
        return writer.tag();
    }

    public static Parcel decode(CompoundTag tag) {
        return decode(Reader.of(tag));
    }

    public static Parcel decode(Reader reader) {
        int format = reader.integer(TAG_FORMAT).orElseThrow(() -> new ParcelRefused(
            ParcelRefused.Reason.INVALID_FORMAT, "a parcel has no format"));
        if (format != FORMAT) {
            throw new ParcelRefused(ParcelRefused.Reason.INVALID_FORMAT, "unsupported parcel format " + format);
        }
        String id = reader.string(TAG_ID).orElseThrow(() -> new ParcelRefused(
            ParcelRefused.Reason.MALFORMED, "a parcel has no id"));
        ResourceLocation roleId = reader.id(TAG_ROLE).orElseThrow(() -> new ParcelRefused(
            ParcelRefused.Reason.MALFORMED, "parcel " + id + " has no role"));
        ParcelRole role = ParcelRoles.require(roleId);
        int[] packed = reader.intArray(TAG_CELLS).orElseThrow(() -> new ParcelRefused(
            ParcelRefused.Reason.MALFORMED, "parcel " + id + " has no cells"));
        if (packed.length == 0 || packed.length % 3 != 0) {
            throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " has malformed cells");
        }
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int at = 0; at < packed.length; at += 3) {
            BlockPos cell = new BlockPos(packed[at], packed[at + 1], packed[at + 2]);
            if (!cells.add(cell)) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " names a cell twice");
            }
        }
        Map<BlockPos, Set<Direction>> facesByBlock = new LinkedHashMap<>();
        Optional<int[]> surfaceData = reader.intArray(TAG_SURFACES);
        if (surfaceData.isPresent()) {
            int[] surfaces = surfaceData.get();
            if (surfaces.length % 4 != 0) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " has malformed surfaces");
            }
            for (int at = 0; at < surfaces.length; at += 4) {
                BlockPos block = new BlockPos(surfaces[at], surfaces[at + 1], surfaces[at + 2]);
                if (!cells.contains(block)) {
                    throw new ParcelRefused(ParcelRefused.Reason.MALFORMED,
                        "parcel " + id + " gives a face to a cell it does not cover");
                }
                int faceValue = surfaces[at + 3];
                if (faceValue < 0 || faceValue > 5) {
                    throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " has an unknown face");
                }
                Direction face = Direction.from3DDataValue(faceValue);
                if (!facesByBlock.computeIfAbsent(block, ignored -> new LinkedHashSet<>()).add(face)) {
                    throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " names a surface twice");
                }
            }
        }
        Set<SubareaCell> subareaCells = new LinkedHashSet<>();
        for (BlockPos block : cells) {
            Set<Direction> faces = facesByBlock.get(block);
            if (faces == null || faces.isEmpty()) {
                subareaCells.add(SubareaCell.of(block));
            } else {
                for (Direction face : faces) {
                    subareaCells.add(SubareaCell.of(block, face));
                }
            }
        }
        CompoundTag settingsTag = reader.blob(TAG_SETTINGS).orElseGet(CompoundTag::new);
        ParcelSettings settings = role.settingsCodec().decode(settingsTag).conformedTo(role.schema());
        Optional<String> name = reader.string(TAG_NAME);
        if (reader.string(TAG_PARENT).isPresent()) {
            throw new ParcelRefused(ParcelRefused.Reason.NESTING_UNSUPPORTED,
                "parcel " + id + " names a parent parcel");
        }
        Optional<ResourceLocation> kind = reader.id(TAG_KIND);
        Optional<String> ownerKind = reader.string(TAG_OWNER);
        Optional<java.util.UUID> ownerId = reader.uuid(TAG_OWNER_ID);
        Optional<SubareaOwner> owner;
        if (ownerKind.isPresent() || ownerId.isPresent()) {
            if (ownerKind.isEmpty() || ownerId.isEmpty()) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " has a partial owner");
            }
            try {
                owner = Optional.of(new SubareaOwner(SubareaOwner.Kind.parse(ownerKind.get()), ownerId.get()));
            } catch (IllegalArgumentException invalid) {
                throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "parcel " + id + " has an unknown owner");
            }
        } else {
            owner = Optional.empty();
        }
        return new Parcel(id, roleId, subareaCells, settings, name, Optional.empty(), kind, owner);
    }
}
