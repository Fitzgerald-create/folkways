package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;

/**
 * Marks the save format that may carry the optional route geometry of a road building. The field is optional: a
 * building saved before this version has none, reads as an unresolved road and keeps everything else it had, so no
 * stored data needs rewriting.
 */
final class V26_StreetRoutes implements Step {

    @Override
    public int target() {
        return 26;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
    }
}
