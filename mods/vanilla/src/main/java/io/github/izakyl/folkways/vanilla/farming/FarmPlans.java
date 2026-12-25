package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The colony's persisted crop plans and rotation progress. Plans are keyed by zone and parcel id; a parcel without a
 * stored plan falls back to its zone settings, so old single-zone farms read unchanged. Rotation progress lives in
 * the same store, so a cycle survives a save and reload.
 */
final class FarmPlans {

    static final int FORMAT = 3;
    private static final int LEGACY_FORMAT_TWO = 2;
    private static final int LEGACY_FORMAT_ONE = 1;
    private static final Logger LOGGER = LoggerFactory.getLogger("folkways-farming");
    private static final String TAG_FORMAT = "format";
    private static final String TAG_PLANS = "plans";
    private static final String TAG_ROTATIONS = "rotations";
    private static final String TAG_ZONE = "zone";
    private static final String TAG_PARCEL = "parcel";
    private static final String TAG_PLAN = "plan";
    private static final String TAG_GROUP = "group";
    private static final String TAG_CYCLE = "cycle";
    private static final String TAG_PROGRESS = "progress";
    private static final String TAG_DAY = "day";

    private record PlanKey(UUID zone, String parcel) { }

    private record RotationKey(UUID zone, int group) { }

    private static final class Rotation {
        int cycle;
        int progress;
        long day = Long.MIN_VALUE;

        Rotation copy() {
            Rotation copy = new Rotation();
            copy.cycle = cycle;
            copy.progress = progress;
            copy.day = day;
            return copy;
        }
    }

    private final Map<PlanKey, CropPlan> plans = new LinkedHashMap<>();
    private final Map<RotationKey, Rotation> rotations = new LinkedHashMap<>();
    private boolean changed;

    FarmPlans() {
    }

    static FarmPlans load(CompoundTag tag) {
        FarmPlans loaded = new FarmPlans();
        Reader reader = Reader.of(tag);
        int format = reader.integer(TAG_FORMAT).orElseThrow(
            () -> new IllegalArgumentException("farming plan store has no format"));
        if (format != FORMAT && format != LEGACY_FORMAT_TWO && format != LEGACY_FORMAT_ONE) {
            throw new IllegalArgumentException("unsupported farming plan store format " + format);
        }
        for (Reader entry : reader.children(TAG_PLANS)) {
            try {
                UUID zone = entry.uuid(TAG_ZONE).orElseThrow(
                    () -> new IllegalArgumentException("a crop plan has no zone"));
                String parcel = entry.string(TAG_PARCEL).orElseThrow(
                    () -> new IllegalArgumentException("a crop plan has no parcel"));
                CompoundTag planTag = entry.blob(TAG_PLAN).orElseThrow(
                    () -> new IllegalArgumentException("a crop plan entry has no plan"));
                PlanKey key = new PlanKey(zone, parcel);
                CropPlan plan = CropPlan.load(planTag);
                if (loaded.plans.put(key, plan) != null) {
                    LOGGER.warn("Keeping the last of two crop plans for zone {} parcel {}", zone, parcel);
                }
            } catch (RuntimeException unreadable) {
                LOGGER.warn("Dropping an unreadable crop plan entry: {}", unreadable.getMessage());
            }
        }
        for (Reader entry : reader.children(TAG_ROTATIONS)) {
            UUID zone = entry.uuid(TAG_ZONE).orElseThrow(
                () -> new IllegalArgumentException("a rotation state has no zone"));
            int group = entry.integer(TAG_GROUP).orElseThrow(
                () -> new IllegalArgumentException("a rotation state has no group"));
            Rotation rotation = new Rotation();
            rotation.cycle = entry.integer(TAG_CYCLE).orElse(0);
            rotation.progress = entry.integer(TAG_PROGRESS).orElse(0);
            rotation.day = entry.longValue(TAG_DAY).orElse(Long.MIN_VALUE);
            loaded.rotations.put(new RotationKey(zone, group), rotation);
        }
        loaded.changed = false;
        return loaded;
    }

    CompoundTag save() {
        Writer writer = Writer.of();
        writer.integer(TAG_FORMAT, FORMAT);
        List<CompoundTag> planEntries = plans.entrySet().stream().map(entry -> {
            Writer item = Writer.of();
            item.uuid(TAG_ZONE, entry.getKey().zone());
            item.string(TAG_PARCEL, entry.getKey().parcel());
            item.blob(TAG_PLAN, entry.getValue().save());
            return item.tag();
        }).toList();
        writer.children(TAG_PLANS, planEntries, tag -> tag);
        List<CompoundTag> rotationEntries = rotations.entrySet().stream().map(entry -> {
            Writer item = Writer.of();
            item.uuid(TAG_ZONE, entry.getKey().zone());
            item.integer(TAG_GROUP, entry.getKey().group());
            item.integer(TAG_CYCLE, entry.getValue().cycle);
            item.integer(TAG_PROGRESS, entry.getValue().progress);
            if (entry.getValue().day != Long.MIN_VALUE) {
                item.longValue(TAG_DAY, entry.getValue().day);
            }
            return item.tag();
        }).toList();
        writer.children(TAG_ROTATIONS, rotationEntries, tag -> tag);
        return writer.tag();
    }

    boolean changed() {
        return changed;
    }

    void clearChanged() {
        changed = false;
    }

    /** Whether the farm zone uses agricultural parcels (crop plots, fallow beds or plant nurseries). */
    static boolean farmParcel(Parcel parcel) {
        // A state that declares no agricultural role (storage, homestead) grows no crop and is never worked, even
        // where the parcel kept its earlier crop-plot role.
        Optional<SubareaKindConfig> state = parcel.kind().flatMap(SubareaKindConfigs::of);
        if (state.isPresent() && state.get().role().isEmpty()) {
            return false;
        }
        var role = parcel.role();
        return ParcelRoles.CROP_PLOT.equals(role) || ParcelRoles.PLANT_NURSERY.equals(role)
            || ParcelRoles.FALLOW.equals(role);
    }

    /** The crop a parcel grows when it keeps no explicit plan: its own choice, else the zone's choice. */
    static ResourceLocation cropOf(ZoneView zone, Parcel parcel) {
        ParcelSettings settings = parcel.settings();
        if (settings.isPresent(FarmingContent.CROP)) {
            return settings.choice(FarmingContent.CROP);
        }
        return zone.parcelSettings().choice(FarmingContent.CROP);
    }

    /** The plan a parcel takes when none was stored for it. */
    static CropPlan derived(ZoneView zone, Parcel parcel) {
        if (ParcelRoles.FALLOW.equals(parcel.role())) {
            return CropPlan.fallow();
        }
        ResourceLocation crop = cropOf(zone, parcel);
        return CropPlan.single(crop);
    }

    static CropPlan resolve(FarmPlans store, UUID zoneId, ZoneView zone, Parcel parcel) {
        CropPlan stored = store == null ? null : store.plan(zoneId, parcel.id());
        return stored != null ? stored : derived(zone, parcel);
    }

    CropPlan plan(UUID zone, String parcelId) {
        return plans.get(new PlanKey(zone, parcelId));
    }

    void putPlan(UUID zone, String parcelId, CropPlan plan) {
        CropPlan prior = plans.put(new PlanKey(zone, parcelId), plan);
        if (!plan.equals(prior)) {
            changed = true;
        }
    }

    /** Drops plans and rotation progress for zones or parcels that no longer exist. */
    void retain(Map<UUID, Set<String>> present) {
        boolean removed = plans.keySet().removeIf(key -> !present.getOrDefault(key.zone(), Set.of())
            .contains(key.parcel()));
        Set<UUID> zones = present.keySet();
        removed |= rotations.keySet().removeIf(key -> !zones.contains(key.zone()));
        if (removed) {
            changed = true;
        }
    }

    int cycle(UUID zone, int group) {
        Rotation rotation = rotations.get(new RotationKey(zone, group));
        return rotation == null ? 0 : rotation.cycle;
    }

    int progress(UUID zone, int group) {
        Rotation rotation = rotations.get(new RotationKey(zone, group));
        return rotation == null ? 0 : rotation.progress;
    }

    /** Advances a harvest-driven rotation group by one completed harvest. Returns whether the cycle moved on. */
    boolean advanceHarvest(UUID zone, String parcelId) {
        CropPlan plan = plans.get(new PlanKey(zone, parcelId));
        if (plan == null || plan.kind() != CropPlan.Kind.ROTATION || plan.trigger() != CropPlan.Trigger.HARVEST) {
            return false;
        }
        Rotation rotation = rotations.computeIfAbsent(new RotationKey(zone, plan.rotationGroup()), ignored -> new Rotation());
        rotation.progress++;
        boolean moved = false;
        while (rotation.progress >= plan.stepPeriod(rotation.cycle)) {
            rotation.progress -= plan.stepPeriod(rotation.cycle);
            rotation.cycle++;
            moved = true;
        }
        changed = true;
        return moved;
    }

    /**
     * Advances a day-driven rotation group to the current game day. A group touched for the first time starts its
     * count at that day; each later day adds one step and a full step turns the cycle, using each crop step's own
     * length.
     */
    boolean advanceDays(UUID zone, int group, CropPlan plan, long today) {
        Rotation rotation = rotations.computeIfAbsent(new RotationKey(zone, group), ignored -> new Rotation());
        if (rotation.day == Long.MIN_VALUE) {
            rotation.day = today;
            changed = true;
            return false;
        }
        if (today <= rotation.day) {
            return false;
        }
        long days = today - rotation.day;
        rotation.day = today;
        rotation.progress += (int) Math.min(Integer.MAX_VALUE, days);
        boolean moved = false;
        while (rotation.progress >= plan.stepPeriod(rotation.cycle)) {
            rotation.progress -= plan.stepPeriod(rotation.cycle);
            rotation.cycle++;
            moved = true;
        }
        changed = true;
        return moved;
    }

}
