package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Step;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Moves every colony's crop-plan store to format 2: the retired nursery mode becomes a single crop keeping its
 * one crop, every plan records the premium-first sowing flag (off for old plans), the store is deduplicated by
 * zone and parcel keeping the last record, and rotation progress is left as it stands. Running it again changes
 * nothing.
 */
public final class V37_CropPlanModes implements Step {

    private static final String FARMING = "folkways_vanilla:farming";
    private static final String PLANS = "plans";
    private static final String FORMAT = "format";
    private static final String ENTRIES = "plans";
    private static final String ZONE = "zone";
    private static final String PARCEL = "parcel";
    private static final String PLAN = "plan";
    private static final String KIND = "kind";
    private static final String PREFER_PREMIUM = "prefer_premium";
    private static final String NURSERY = "nursery";
    private static final String SINGLE = "single";
    private static final int NEW_FORMAT = 2;

    @Override
    public int target() {
        return 37;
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
            if (plans.contains(FORMAT, Tag.TAG_INT) && plans.getInt(FORMAT) >= 3) {
                continue;
            }
            ListTag entries = plans.getList(ENTRIES, Tag.TAG_COMPOUND);
            Map<String, CompoundTag> unique = new LinkedHashMap<>();
            for (Tag item : entries) {
                CompoundTag entry = (CompoundTag) item;
                String zone = entry.hasUUID(ZONE) ? entry.getUUID(ZONE).toString() : entry.getString(ZONE);
                String key = zone + "|" + entry.getString(PARCEL);
                if (entry.contains(PLAN, Tag.TAG_COMPOUND)) {
                    CompoundTag plan = entry.getCompound(PLAN);
                    int planFormat = plan.contains(FORMAT, Tag.TAG_INT) ? plan.getInt(FORMAT) : 1;
                    if (planFormat < NEW_FORMAT) {
                        if (plan.contains(KIND, Tag.TAG_STRING) && NURSERY.equalsIgnoreCase(plan.getString(KIND))) {
                            plan.putString(KIND, SINGLE);
                        }
                        plan.putInt(FORMAT, NEW_FORMAT);
                        if (!plan.contains(PREFER_PREMIUM, Tag.TAG_BYTE)) {
                            plan.putBoolean(PREFER_PREMIUM, false);
                        }
                    }
                    entry.put(PLAN, plan);
                }
                unique.put(key, entry);
            }
            ListTag written = new ListTag();
            unique.values().forEach(written::add);
            plans.put(ENTRIES, written);
            plans.putInt(FORMAT, NEW_FORMAT);
            farming.put(PLANS, plans);
        }
    }
}
