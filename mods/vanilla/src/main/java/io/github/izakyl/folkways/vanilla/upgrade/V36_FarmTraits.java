package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Gives every colony that already keeps farming state an empty farm-trait store. Trait chains are re-evaluated
 * live and nothing about them is saved; the store only holds day counters and daily limits, which start at zero
 * for old saves and count forward from the upgrade day.
 */
public final class V36_FarmTraits implements Step {

    private static final String FARMING = "folkways_vanilla:farming";
    private static final String TRAITS = "traits";
    private static final String FORMAT = "format";
    private static final String AREA = "area";
    private static final String SUBAREAS = "subareas";
    private static final String GROW_DAY = "grow_day";
    private static final String GROW_STREAK = "grow_streak";
    private static final String FIRST_DAY = "first_day";
    private static final String FIRST_DONE = "first_done";

    @Override
    public int target() {
        return 36;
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
            if (farming.contains(TRAITS, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag traits = new CompoundTag();
            traits.putInt(FORMAT, 1);
            CompoundTag area = new CompoundTag();
            area.putLong(GROW_DAY, 0L);
            area.putInt(GROW_STREAK, 0);
            area.putLong(FIRST_DAY, -1L);
            area.putBoolean(FIRST_DONE, false);
            traits.put(AREA, area);
            traits.put(SUBAREAS, new ListTag());
            farming.put(TRAITS, traits);
        }
    }
}
