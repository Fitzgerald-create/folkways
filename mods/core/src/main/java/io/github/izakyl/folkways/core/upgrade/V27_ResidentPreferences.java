package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;

/**
 * Marks the save format that may carry the optional temporary facility preference of a resident. The field is
 * optional: a save written before this version has none and reads as having no temporary preference, so no stored
 * data needs rewriting.
 */
final class V27_ResidentPreferences implements Step {

    @Override
    public int target() {
        return 27;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
    }
}
