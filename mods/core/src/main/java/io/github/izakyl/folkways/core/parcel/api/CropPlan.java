package io.github.izakyl.folkways.core.parcel.api;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * One parcel's crop plan: a single crop, a striped or checkerboard mix, a fallow bed or a rotation group member. Two
 * flags travel with the plan: whether planting prefers premium-marked seed, and whether the plan is a rotation. The
 * plan is data, stored with the colony's farming state and read back across saves; rotation cycles and their
 * progress are kept separately, so the same plan object stays immutable.
 */
public record CropPlan(Kind kind, List<ResourceLocation> crops, int rotationGroup, Trigger trigger, int period,
        boolean preferPremium) {

    public static final ResourceLocation FALLOW_CROP =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "fallow");
    public static final int MAX_CROPS = 4;
    public static final int MAX_GROUP = 63;
    public static final int MAX_PERIOD = 3650;
    public static final int FORMAT = 2;
    private static final int LEGACY_FORMAT = 1;

    public enum Kind {
        SINGLE,
        MIX_STRIPES,
        MIX_CHECKER,
        FALLOW,
        ROTATION;

        public static Kind parse(String value) {
            for (Kind kind : values()) {
                if (kind.name().equalsIgnoreCase(value)) {
                    return kind;
                }
            }
            throw new IllegalArgumentException("unknown crop plan kind '" + value + "'");
        }
    }

    public enum Trigger {
        HARVEST,
        DAYS;

        public static Trigger parse(String value) {
            for (Trigger trigger : values()) {
                if (trigger.name().equalsIgnoreCase(value)) {
                    return trigger;
                }
            }
            throw new IllegalArgumentException("unknown crop plan trigger '" + value + "'");
        }
    }

    /** A plan without premium-first planting; the shape older callers and legacy saves use. */
    public CropPlan(Kind kind, List<ResourceLocation> crops, int rotationGroup, Trigger trigger, int period) {
        this(kind, crops, rotationGroup, trigger, period, false);
    }

    public CropPlan {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(crops, "crops");
        Objects.requireNonNull(trigger, "trigger");
        List<ResourceLocation> copied = List.copyOf(crops);
        if (copied.size() > MAX_CROPS) {
            throw new IllegalArgumentException("a crop plan holds at most " + MAX_CROPS + " crops: " + copied.size());
        }
        Set<ResourceLocation> unique = new LinkedHashSet<>(copied);
        if (unique.size() != copied.size()) {
            throw new IllegalArgumentException("a crop plan must not repeat a crop: " + copied);
        }
        for (ResourceLocation crop : copied) {
            if (crop == null) {
                throw new IllegalArgumentException("a crop plan must not name a null crop");
            }
        }
        if (rotationGroup < 0 || rotationGroup > MAX_GROUP) {
            throw new IllegalArgumentException("rotation group must be between 0 and " + MAX_GROUP + ": "
                + rotationGroup);
        }
        if (period < 1 || period > MAX_PERIOD) {
            throw new IllegalArgumentException("crop plan period must be between 1 and " + MAX_PERIOD + ": " + period);
        }
        switch (kind) {
            case SINGLE -> {
                if (copied.size() != 1) {
                    throw new IllegalArgumentException(kind + " plan needs exactly one crop: " + copied);
                }
            }
            case MIX_STRIPES, MIX_CHECKER -> {
                if (copied.size() < 2) {
                    throw new IllegalArgumentException(kind + " plan needs at least two crops: " + copied);
                }
            }
            case ROTATION -> {
                if (copied.isEmpty()) {
                    throw new IllegalArgumentException("ROTATION plan needs at least one crop");
                }
            }
            case FALLOW -> {
                if (!copied.isEmpty()) {
                    throw new IllegalArgumentException("FALLOW plan takes no crops: " + copied);
                }
            }
        }
        crops = copied;
    }

    public static CropPlan single(ResourceLocation crop) {
        return new CropPlan(Kind.SINGLE, List.of(crop), 0, Trigger.HARVEST, 1);
    }

    public static CropPlan mixStripes(List<ResourceLocation> crops) {
        return new CropPlan(Kind.MIX_STRIPES, crops, 0, Trigger.HARVEST, 1);
    }

    public static CropPlan mixChecker(List<ResourceLocation> crops) {
        return new CropPlan(Kind.MIX_CHECKER, crops, 0, Trigger.HARVEST, 1);
    }

    public static CropPlan fallow() {
        return new CropPlan(Kind.FALLOW, List.of(), 0, Trigger.HARVEST, 1);
    }

    public static CropPlan rotation(List<ResourceLocation> crops, int group, Trigger trigger, int period) {
        return new CropPlan(Kind.ROTATION, crops, group, trigger, period);
    }

    /** The same plan with premium-marked seed taken first when sowing. */
    public CropPlan withPreferPremium(boolean prefer) {
        return new CropPlan(kind, crops, rotationGroup, trigger, period, prefer);
    }

    /** Whether this plan grows no crop at all (a resting bed). */
    public boolean rests() {
        return kind == Kind.FALLOW;
    }

    /**
     * Which crop of the plan a cell belongs to. Stripes run along the longer side of the parcel's box, split into
     * even bands; a checkerboard alternates cell by cell. Single crops and rotations use the one crop.
     */
    public int patternIndex(int dx, int dz, int width, int depth) {
        int count = crops.size();
        if (count <= 1) {
            return 0;
        }
        if (kind == Kind.MIX_CHECKER) {
            return Math.floorMod(dx + dz, count);
        }
        if (kind == Kind.MIX_STRIPES) {
            int across = width >= depth ? dx : dz;
            int span = Math.max(1, width >= depth ? width : depth);
            int index = (int) Math.floor((double) across * count / span);
            return Math.max(0, Math.min(count - 1, index));
        }
        return 0;
    }

    public int patternIndex(BlockPos cell, int minX, int minZ, int width, int depth) {
        return patternIndex(cell.getX() - minX, cell.getZ() - minZ, width, depth);
    }

    /** The crop a rotation member grows in the given cycle, or empty when this cycle rests. */
    public Optional<ResourceLocation> rotationCrop(int cycle, int parcelOffset) {
        if (kind != Kind.ROTATION) {
            return Optional.empty();
        }
        ResourceLocation crop = crops.get(Math.floorMod(cycle + parcelOffset, crops.size()));
        return FALLOW_CROP.equals(crop) ? Optional.empty() : Optional.of(crop);
    }

    /** The crop kinds this plan can grow, excluding the fallow marker. */
    public List<ResourceLocation> grownCrops() {
        List<ResourceLocation> grown = new ArrayList<>(crops.size());
        for (ResourceLocation crop : crops) {
            if (!FALLOW_CROP.equals(crop)) {
                grown.add(crop);
            }
        }
        return List.copyOf(grown);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("format", FORMAT);
        tag.putString("kind", kind.name());
        ListTag list = new ListTag();
        for (ResourceLocation crop : crops) {
            list.add(StringTag.valueOf(crop.toString()));
        }
        tag.put("crops", list);
        tag.putInt("rotation_group", rotationGroup);
        tag.putString("trigger", trigger.name());
        tag.putInt("period", period);
        tag.putBoolean("prefer_premium", preferPremium);
        return tag;
    }

    public static CropPlan load(CompoundTag tag) {
        int format = tag.getInt("format");
        if (format != FORMAT && format != LEGACY_FORMAT) {
            throw new IllegalArgumentException("unsupported crop plan format " + format);
        }
        if (!tag.contains("kind", Tag.TAG_STRING)) {
            throw new IllegalArgumentException("a crop plan needs a kind");
        }
        Kind kind = Kind.parse(tag.getString("kind"));
        List<ResourceLocation> crops = new ArrayList<>();
        for (Tag entry : tag.getList("crops", Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(entry.getAsString());
            if (id == null) {
                throw new IllegalArgumentException("crop plan names an invalid crop '" + entry.getAsString() + "'");
            }
            crops.add(id);
        }
        Trigger trigger = tag.contains("trigger", Tag.TAG_STRING)
            ? Trigger.parse(tag.getString("trigger")) : Trigger.HARVEST;
        int group = tag.contains("rotation_group", Tag.TAG_INT) ? tag.getInt("rotation_group") : 0;
        int period = tag.contains("period", Tag.TAG_INT) ? tag.getInt("period") : 1;
        boolean preferPremium = tag.contains("prefer_premium", Tag.TAG_BYTE)
            && tag.getBoolean("prefer_premium");
        return new CropPlan(kind, crops, group, trigger, period, preferPremium);
    }
}
