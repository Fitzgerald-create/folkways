package io.github.izakyl.folkways.core.parcel.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * One parcel's crop plan: a single crop, a striped or checkerboard mix, a fallow bed or a rotation group member. Two
 * flags travel with the plan: whether planting prefers premium-marked seed, and whether the plan is a rotation. A
 * rotation carries one step length per crop step. The plan is data, stored with the colony's farming state and read
 * back across saves; rotation cycles and their progress are kept separately, so the same plan object stays immutable.
 */
public record CropPlan(Kind kind, List<ResourceLocation> crops, int rotationGroup, Trigger trigger,
        List<Integer> periods, boolean preferPremium) {

    public static final ResourceLocation FALLOW_CROP =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "fallow");
    public static final int MAX_CROPS = 4;
    public static final int MAX_GROUP = 63;
    public static final int MAX_PERIOD = 3650;
    public static final int FORMAT = 3;
    private static final int LEGACY_FORMAT_TWO = 2;
    private static final int LEGACY_FORMAT_ONE = 1;

    public enum Kind {
        SINGLE,
        MIX_STRIPES,
        MIX_CHECKER,
        ROTATION,
        FALLOW;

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

    /** A plan without premium-first planting, taking one uniform period for every rotation step. */
    public CropPlan(Kind kind, List<ResourceLocation> crops, int rotationGroup, Trigger trigger, int period) {
        this(kind, crops, rotationGroup, trigger, period, false);
    }

    /** The shape older callers and legacy saves use: one period for the whole rotation. */
    public CropPlan(Kind kind, List<ResourceLocation> crops, int rotationGroup, Trigger trigger, int period,
            boolean preferPremium) {
        this(kind, crops, rotationGroup, trigger, uniformPeriods(kind, crops, period), preferPremium);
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
        List<Integer> stepPeriods = List.of();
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
                if (periods == null || periods.size() != copied.size()) {
                    throw new IllegalArgumentException("a rotation plan needs one period per crop: " + copied.size()
                        + " crops, " + (periods == null ? "no" : periods.size()) + " periods");
                }
                List<Integer> checked = new ArrayList<>(copied.size());
                for (Integer period : periods) {
                    if (period == null || period < 1 || period > MAX_PERIOD) {
                        throw new IllegalArgumentException("crop plan period must be between 1 and " + MAX_PERIOD
                            + ": " + period);
                    }
                    checked.add(period);
                }
                stepPeriods = List.copyOf(checked);
            }
            case FALLOW -> {
                if (!copied.isEmpty()) {
                    throw new IllegalArgumentException("FALLOW plan takes no crops: " + copied);
                }
            }
        }
        crops = copied;
        periods = stepPeriods;
    }

    private static List<Integer> uniformPeriods(Kind kind, List<ResourceLocation> crops, int period) {
        if (period < 1 || period > MAX_PERIOD) {
            throw new IllegalArgumentException("crop plan period must be between 1 and " + MAX_PERIOD + ": " + period);
        }
        if (kind != Kind.ROTATION) {
            return List.of();
        }
        int size = crops == null ? 0 : crops.size();
        List<Integer> periods = new ArrayList<>(Math.max(0, size));
        for (int index = 0; index < size; index++) {
            periods.add(period);
        }
        return List.copyOf(periods);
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

    public static CropPlan rotation(List<ResourceLocation> crops, int group, Trigger trigger, List<Integer> periods) {
        return new CropPlan(Kind.ROTATION, crops, group, trigger, periods, false);
    }

    /** The same plan with premium-marked seed taken first when sowing. */
    public CropPlan withPreferPremium(boolean prefer) {
        return new CropPlan(kind, crops, rotationGroup, trigger, periods, prefer);
    }

    /** Whether this plan grows no crop at all (a resting bed). */
    public boolean rests() {
        return kind == Kind.FALLOW;
    }

    /** How long one rotation step lasts: the step's own harvests or days, wrapping over the plan's steps. */
    public int stepPeriod(int cycle) {
        return periods.isEmpty() ? 1 : periods.get(Math.floorMod(cycle, periods.size()));
    }

    /**
     * Which crop of the plan a cell of a rectangular box belongs to. Stripes run along the longer side of the box,
     * split into even bands; a checkerboard alternates cell by cell. Single crops and rotations use the one crop.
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

    /**
     * Assigns each actual cell of a parcel to one crop index of this plan, whatever shape the parcel has: a
     * non-rectangular plot, an L-shape, a hole or a parcel cut in two by a road. Every given cell gets exactly one
     * index; no cell outside the given set is ever considered. Stripes follow the occupied columns (or rows) of the
     * box and split them into contiguous bands balanced by the cells they really hold; a checkerboard alternates
     * over the box and, when a shape leaves a crop no cell although there are enough cells, hands one cell of a
     * repeated crop to it. Fallow plans assign no crop.
     */
    public Map<BlockPos, Integer> assignments(Collection<BlockPos> cells) {
        if (cells == null || cells.isEmpty() || kind == Kind.FALLOW) {
            return Map.of();
        }
        List<BlockPos> ordered = new ArrayList<>(cells);
        ordered.sort(Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ)
            .thenComparingInt(BlockPos::getY));
        int count = crops.size();
        Map<BlockPos, Integer> assigned = new LinkedHashMap<>();
        if (count <= 1 || (kind != Kind.MIX_STRIPES && kind != Kind.MIX_CHECKER)) {
            for (BlockPos cell : ordered) {
                assigned.put(cell, 0);
            }
            return Collections.unmodifiableMap(assigned);
        }
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : ordered) {
            minX = Math.min(minX, cell.getX());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        if (kind == Kind.MIX_CHECKER) {
            int[] counts = new int[count];
            for (BlockPos cell : ordered) {
                int index = Math.floorMod((cell.getX() - minX) + (cell.getZ() - minZ), count);
                assigned.put(cell, index);
                counts[index]++;
            }
            if (ordered.size() >= count) {
                for (int missing = 0; missing < count; missing++) {
                    if (counts[missing] > 0) {
                        continue;
                    }
                    for (BlockPos cell : ordered) {
                        int held = assigned.get(cell);
                        if (counts[held] > 1) {
                            assigned.put(cell, missing);
                            counts[held]--;
                            counts[missing]++;
                            break;
                        }
                    }
                }
            }
            return Collections.unmodifiableMap(assigned);
        }
        boolean alongX = maxX - minX >= maxZ - minZ;
        TreeMap<Integer, List<BlockPos>> columns = new TreeMap<>();
        for (BlockPos cell : ordered) {
            int across = alongX ? cell.getX() - minX : cell.getZ() - minZ;
            columns.computeIfAbsent(across, ignored -> new ArrayList<>()).add(cell);
        }
        if (columns.size() >= count) {
            int[] weights = new int[columns.size()];
            int column = 0;
            for (List<BlockPos> members : columns.values()) {
                weights[column++] = members.size();
            }
            int[] bounds = stripeBounds(weights, count);
            column = 0;
            for (List<BlockPos> members : columns.values()) {
                int band = 0;
                while (band < count - 1 && column >= bounds[band + 1]) {
                    band++;
                }
                for (BlockPos cell : members) {
                    assigned.put(cell, band);
                }
                column++;
            }
            return Collections.unmodifiableMap(assigned);
        }
        List<BlockPos> stripeOrdered = new ArrayList<>(ordered);
        if (alongX) {
            stripeOrdered.sort(Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ)
                .thenComparingInt(BlockPos::getY));
        } else {
            stripeOrdered.sort(Comparator.<BlockPos>comparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getX)
                .thenComparingInt(BlockPos::getY));
        }
        int total = stripeOrdered.size();
        for (int index = 0; index < total; index++) {
            int band = total < count ? index : Math.min(count - 1, (int) ((long) index * count / total));
            assigned.put(stripeOrdered.get(index), band);
        }
        return Collections.unmodifiableMap(assigned);
    }

    /** Splits sorted column weights into the given number of non-empty contiguous bands with the least imbalance. */
    private static int[] stripeBounds(int[] weights, int bands) {
        int columns = weights.length;
        int[] prefix = new int[columns + 1];
        for (int index = 0; index < columns; index++) {
            prefix[index + 1] = prefix[index] + weights[index];
        }
        long[][] best = new long[bands + 1][columns + 1];
        int[][] cut = new int[bands + 1][columns + 1];
        for (int group = 0; group <= bands; group++) {
            java.util.Arrays.fill(best[group], Long.MAX_VALUE / 4);
        }
        best[0][0] = 0;
        for (int group = 1; group <= bands; group++) {
            for (int end = group; end <= columns; end++) {
                for (int start = group - 1; start < end; start++) {
                    long cells = prefix[end] - prefix[start];
                    long cost = best[group - 1][start] + cells * cells;
                    if (cost < best[group][end]) {
                        best[group][end] = cost;
                        cut[group][end] = start;
                    }
                }
            }
        }
        int[] bounds = new int[bands + 1];
        bounds[bands] = columns;
        int end = columns;
        for (int group = bands; group >= 1; group--) {
            end = cut[group][end];
            bounds[group - 1] = end;
        }
        return bounds;
    }

    /**
     * The crop kinds a mixed plan actually puts on the given cells, in crop order; every other kind returns the
     * crops it can grow. A crop a tiny or broken shape leaves no cell for is not counted.
     */
    public List<ResourceLocation> assignedCrops(Collection<BlockPos> cells) {
        if (kind != Kind.MIX_STRIPES && kind != Kind.MIX_CHECKER) {
            return grownCrops();
        }
        Map<BlockPos, Integer> layout = assignments(cells);
        boolean[] used = new boolean[crops.size()];
        for (int index : layout.values()) {
            if (index >= 0 && index < used.length) {
                used[index] = true;
            }
        }
        List<ResourceLocation> grown = new ArrayList<>(crops.size());
        for (int index = 0; index < crops.size(); index++) {
            if (used[index] && !FALLOW_CROP.equals(crops.get(index))) {
                grown.add(crops.get(index));
            }
        }
        return List.copyOf(grown);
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
        ListTag stepList = new ListTag();
        for (int step : periods) {
            stepList.add(IntTag.valueOf(step));
        }
        tag.put("periods", stepList);
        tag.putBoolean("prefer_premium", preferPremium);
        return tag;
    }

    public static CropPlan load(CompoundTag tag) {
        int format = tag.getInt("format");
        if (format != FORMAT && format != LEGACY_FORMAT_TWO && format != LEGACY_FORMAT_ONE) {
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
        List<Integer> periods = new ArrayList<>();
        if (format == FORMAT && tag.contains("periods", Tag.TAG_LIST)) {
            for (Tag step : tag.getList("periods", Tag.TAG_INT)) {
                periods.add(((IntTag) step).getAsInt());
            }
        } else if (kind == Kind.ROTATION) {
            int period = tag.contains("period", Tag.TAG_INT) ? tag.getInt("period") : 1;
            for (int index = 0; index < crops.size(); index++) {
                periods.add(period);
            }
        }
        boolean preferPremium = tag.contains("prefer_premium", Tag.TAG_BYTE)
            && tag.getBoolean("prefer_premium");
        return new CropPlan(kind, crops, group, trigger, periods, preferPremium);
    }
}
