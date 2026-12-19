package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;

/**
 * Marks the save format that may carry the optional facility recent-memory bag of a colony. Every field in the bag
 * is optional: a save written before this version has none and reads as an empty memory, so no stored data needs
 * rewriting.
 */
final class V28_FacilityMemory implements Step {

    @Override
    public int target() {
        return 28;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
    }
}
