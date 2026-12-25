package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Gives every existing farm keep the separate farm-event state blob: an empty format-one store with no zones yet.
 * Existing made, plan and trait state, values, items and quality components are left exactly as they are; running
 * the step again changes nothing.
 */
public final class V40_FarmEvents implements Step {

    private static final String FARMING = "folkways_vanilla:farming";
    private static final String EVENTS = "events";
    private static final String FORMAT = "format";

    @Override
    public int target() {
        return 40;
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
            if (farming.contains(EVENTS, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag events = new CompoundTag();
            events.putInt(FORMAT, 1);
            farming.put(EVENTS, events);
        }
    }
}
