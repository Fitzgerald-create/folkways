package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;

/**
 * Marks the save format that may carry per-node corner radii on a marked path or line. Every radii field is
 * optional: a path saved before this version has none, reads as sharp corners, and keeps the exact shape it had,
 * so no stored data needs rewriting.
 */
final class V25_PathRadii implements Step {

    @Override
    public int target() {
        return 25;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
    }
}
