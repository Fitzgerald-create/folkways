package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;

/**
 * Marks the save format that may carry player-pinned road grades in the optional
 * {@code folkways_core:road_grades} kept bag of a colony. Every entry is optional: an older save has none and
 * every road follows the automatic grade from its width and length, so no stored data needs rewriting; pins are
 * added by players from here on.
 */
final class V31_RoadGrades implements Step {

    @Override
    public int target() {
        return 31;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
    }
}
