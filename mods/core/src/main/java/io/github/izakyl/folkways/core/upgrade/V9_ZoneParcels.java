package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Gives every colony that keeps the book's facility parameters an empty parcel list. Old single-zone saves need no
 * parcel records: a zone without drawn parcels reads its whole area as one implicit default parcel.
 */
public final class V9_ZoneParcels implements Step {
    private static final String FACILITIES = "folkways_core:facilities";
    private static final String PARCELS = "parcels";

    @Override
    public int target() {
        return 9;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
        for (Tag value : raw.getList("colonies", Tag.TAG_COMPOUND)) {
            CompoundTag keeps = ((CompoundTag) value).getCompound("keeps");
            if (!keeps.contains(FACILITIES, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag facilities = keeps.getCompound(FACILITIES);
            if (!facilities.contains(PARCELS, Tag.TAG_LIST)) {
                facilities.put(PARCELS, new ListTag());
            }
        }
    }
}
