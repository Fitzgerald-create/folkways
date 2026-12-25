package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Gives every existing farm-trait subarea record the experimental shed's daily premium seed counters: none taken
 * yet today, with no day recorded. Existing values, items and quality components are left exactly as they are;
 * running the step again changes nothing.
 */
public final class V39_ShedPremiumSeeds implements Step {

    private static final String FARMING = "folkways_vanilla:farming";
    private static final String TRAITS = "traits";
    private static final String SUBAREAS = "subareas";
    private static final String SHED_DAY = "shed_day";
    private static final String SHED_COUNT = "shed_count";

    @Override
    public int target() {
        return 39;
    }

    @Override
    public Surface surface() {
        return Surface.COLONY_REGISTRY;
    }

    @Override
    public void apply(CompoundTag raw) {
        for (Tag value : raw.getList("colonies", Tag.TAG_COMPOUND)) {
            CompoundTag keeps = ((CompoundTag) value).getCompound("keeps");
            if (!keeps.contains(FARMING, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag farming = keeps.getCompound(FARMING);
            if (!farming.contains(TRAITS, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag traits = farming.getCompound(TRAITS);
            ListTag subareas = traits.getList(SUBAREAS, Tag.TAG_COMPOUND);
            for (Tag item : subareas) {
                CompoundTag subarea = (CompoundTag) item;
                if (!subarea.contains(SHED_DAY, Tag.TAG_LONG)) {
                    subarea.putLong(SHED_DAY, -1L);
                }
                if (!subarea.contains(SHED_COUNT, Tag.TAG_INT)) {
                    subarea.putInt(SHED_COUNT, 0);
                }
            }
            traits.put(SUBAREAS, subareas);
            farming.put(TRAITS, traits);
        }
    }
}
