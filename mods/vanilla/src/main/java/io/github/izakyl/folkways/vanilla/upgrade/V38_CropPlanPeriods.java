package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Moves every colony's crop-plan store to format 3: each rotation plan's single period becomes one period per crop
 * step, every step taking the old period, while non-rotation plans record no per-step periods and the old period
 * key is removed. Store and plans are stamped format 3 and rotation progress is left as it stands. Running it again
 * changes nothing.
 */
public final class V38_CropPlanPeriods implements Step {

    private static final String FARMING = "folkways_vanilla:farming";
    private static final String PLANS = "plans";
    private static final String FORMAT = "format";
    private static final String ENTRIES = "plans";
    private static final String PLAN = "plan";
    private static final String KIND = "kind";
    private static final String CROPS = "crops";
    private static final String PERIOD = "period";
    private static final String PERIODS = "periods";
    private static final String ROTATION = "rotation";
    private static final int NEW_FORMAT = 3;

    @Override
    public int target() {
        return 38;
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
            if (!farming.contains(PLANS, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag plans = farming.getCompound(PLANS);
            ListTag entries = plans.getList(ENTRIES, Tag.TAG_COMPOUND);
            for (Tag item : entries) {
                CompoundTag entry = (CompoundTag) item;
                if (!entry.contains(PLAN, Tag.TAG_COMPOUND)) {
                    continue;
                }
                CompoundTag plan = entry.getCompound(PLAN);
                boolean rotation = plan.contains(KIND, Tag.TAG_STRING)
                    && ROTATION.equalsIgnoreCase(plan.getString(KIND));
                ListTag periods = new ListTag();
                if (rotation) {
                    int planFormat = plan.contains(FORMAT, Tag.TAG_INT) ? plan.getInt(FORMAT) : 1;
                    if (planFormat >= NEW_FORMAT && plan.contains(PERIODS, Tag.TAG_LIST)) {
                        for (Tag step : plan.getList(PERIODS, Tag.TAG_INT)) {
                            periods.add(IntTag.valueOf(((IntTag) step).getAsInt()));
                        }
                    } else {
                        int period = plan.contains(PERIOD, Tag.TAG_INT) ? Math.max(1, plan.getInt(PERIOD)) : 1;
                        int crops = plan.getList(CROPS, Tag.TAG_STRING).size();
                        for (int index = 0; index < crops; index++) {
                            periods.add(IntTag.valueOf(period));
                        }
                    }
                }
                plan.remove(PERIOD);
                plan.put(PERIODS, periods);
                plan.putInt(FORMAT, NEW_FORMAT);
                entry.put(PLAN, plan);
            }
            plans.put(ENTRIES, entries);
            plans.putInt(FORMAT, NEW_FORMAT);
            farming.put(PLANS, plans);
        }
    }
}
