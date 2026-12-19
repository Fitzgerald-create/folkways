package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;

/**
 * Marks the save format that may carry manual subdistrict marks in the optional
 * {@code folkways_core:subdistrict_marks} kept bag of a colony. Every entry is optional: an older save has none and
 * reads as an empty mark set, so no stored data needs rewriting; manual marks are added by players from here on.
 */
final class V29_SubdistrictMarks implements Step {

    @Override
    public int target() {
        return 29;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
    }
}
