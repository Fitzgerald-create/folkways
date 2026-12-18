package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Gives every colony that keeps the build book an empty frozen-house record bag. Colonies without the build bag
 * have no build orders to freeze, so they need none; an existing bag is left as it is.
 */
final class V24_HouseFreezes implements Step {
    private static final String BUILD = "folkways_core:build";
    private static final String HOUSES = "folkways_core:houses";
    private static final String HOUSES_TAG = "houses";
    private static final String VERSION = "version";

    @Override
    public int target() {
        return 24;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
        for (Tag value : raw.getList("colonies", Tag.TAG_COMPOUND)) {
            CompoundTag keeps = ((CompoundTag) value).getCompound("keeps");
            if (!keeps.contains(BUILD, Tag.TAG_COMPOUND) || keeps.contains(HOUSES, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag houses = new CompoundTag();
            houses.putInt(VERSION, 1);
            houses.put(HOUSES_TAG, new ListTag());
            keeps.put(HOUSES, houses);
        }
    }
}
