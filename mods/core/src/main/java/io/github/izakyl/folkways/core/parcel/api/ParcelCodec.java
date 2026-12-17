package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** Writes and reads one parcel. Unknown roles, unknown formats and nested parcels are refused. */
public final class ParcelCodec {

    public static final int FORMAT = 1;
    private static final String TAG_FORMAT = "format";
    private static final String TAG_ID = "id";
    private static final String TAG_ROLE = "role";
    private static final String TAG_CELLS = "cells";
    private static final String TAG_SETTINGS = "settings";
    private static final String TAG_NAME = "name";
    private static final String TAG_PARENT = "parent";

    private ParcelCodec() {
    }

    public static CompoundTag encode(Parcel parcel) {
        ParcelRole role = ParcelRoles.require(parcel.role());
        Writer writer = Writer.of();
        writer.integer(TAG_FORMAT, FORMAT);
        writer.string(TAG_ID, parcel.id());
        writer.id(TAG_ROLE, parcel.role());
        int[] packed = new int[parcel.cells().size() * 3];
        int at = 0;
        for (BlockPos cell : parcel.cells()) {
            packed[at++] = cell.getX();
            packed[at++] = cell.getY();
            packed[at++] = cell.getZ();
        }
        writer.intArray(TAG_CELLS, packed);
        writer.blob(TAG_SETTINGS, role.settingsCodec().encode(parcel.settings()));
        parcel.name().ifPresent(name -> writer.string(TAG_NAME, name));
        parcel.parentParcel().ifPresent(parent -> writer.string(TAG_PARENT, parent));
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
        CompoundTag settingsTag = reader.blob(TAG_SETTINGS).orElseGet(CompoundTag::new);
        ParcelSettings settings = role.settingsCodec().decode(settingsTag).conformedTo(role.schema());
        Optional<String> name = reader.string(TAG_NAME);
        if (reader.string(TAG_PARENT).isPresent()) {
            throw new ParcelRefused(ParcelRefused.Reason.NESTING_UNSUPPORTED,
                "parcel " + id + " names a parent parcel");
        }
        return new Parcel(id, roleId, cells, settings, name, Optional.empty());
    }
}
