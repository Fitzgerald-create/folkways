package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Gives every colony that already keeps farming state an empty crop-plan store. Old farms need no plan records: a
 * parcel without a stored plan keeps reading its crop from the zone settings.
 */
public final class V10_CropPlans implements Step {

    private static final String FARMING = "folkways_vanilla:farming";
    private static final String PLANS = "plans";
    private static final String FORMAT = "format";
    private static final String ENTRIES = "plans";
    private static final String ROTATIONS = "rotations";

    @Override
    public int target() {
        return 10;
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
            if (farming.contains(PLANS, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag plans = new CompoundTag();
            plans.putInt(FORMAT, 1);
            plans.put(ENTRIES, new ListTag());
            plans.put(ROTATIONS, new ListTag());
            farming.put(PLANS, plans);
        }
    }
}
