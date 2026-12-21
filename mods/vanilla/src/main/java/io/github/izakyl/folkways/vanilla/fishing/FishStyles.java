package io.github.izakyl.folkways.vanilla.fishing;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.BuildingStability;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.facility.api.control.ItemPort;
import io.github.izakyl.folkways.core.facility.api.control.Port;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.inventory.api.port.StoreAccess;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.Interests;
import io.github.izakyl.folkways.core.world.api.Reach;
import io.github.izakyl.folkways.vanilla.output.FacilityEffectSources;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.vanilla.output.FacilityCardSummary;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Samples the fishery metrics that drive the fish building profile and publishes the stable evaluation to
 * FacilityEffects. The style axis compares clear fishing (small, shaded or seated, no sorting/preserving works)
 * against fishery work (three or more spots, or sorting/preserving works). Craft and beauty entries read the counts
 * of the waters, shores and decorations around the marked bank cells, while night fishing follows the world time.
 * Only current-block snapshots are measured; no growth or age fields are kept.
 */
final class FishStyles {

    static final ResourceLocation PROFILE = FishingContent.PROFILE;

    /** Mechanisms the current implementation backs: M14 processing (W30), M16 scopes and M21 main output. */
    static final Set<String> MECHANISMS = Set.of("M14", "M16", "M21");

    static final TagKey<Block> FLOWER_TAG = blockTag("building/fish/flower");
    static final TagKey<Block> LAMP_TAG = blockTag("building/fish/lamp");
    static final TagKey<Block> SEAT_TAG = blockTag("building/fish/seat");
    static final TagKey<Block> RAIL_TAG = blockTag("building/fish/rail");
    static final TagKey<Block> LIVING_WATER_TAG = blockTag("building/fish/living_water");
    static final TagKey<Block> SORT_STATION_TAG = blockTag("building/fish/sort_station");
    static final TagKey<Block> SAVING_TAG = blockTag("building/fish/saving_facility");

    private static final Map<UUID, BuildingEvaluation> PUBLISHED = new ConcurrentHashMap<>();
    private static final FacilityEffectSource SOURCE = (facility, facilityType) -> {
        if (!FishingContent.FISHERY.equals(facilityType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(PUBLISHED.get(facility));
    };

    private final Map<UUID, ZoneStyle> styles = new LinkedHashMap<>();

    static FacilityEffectSource source() {
        return SOURCE;
    }

    static void installSource() {
        FacilityEffectSources.register(FishingContent.FISHERY, SOURCE);
    }

    static void publish(UUID facility, BuildingEvaluation evaluation) {
        PUBLISHED.put(facility, evaluation);
    }

    static void unpublish(UUID facility) {
        PUBLISHED.remove(facility);
        FacilityScenerySources.remove(FishingContent.FISHERY, facility);
    }

    static void clearPublished() {
        PUBLISHED.clear();
        FacilityScenerySources.clearFamily(FishingContent.FISHERY);
    }

    private static TagKey<Block> blockTag(String path) {
        return TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path));
    }

    /** The metric snapshot one fishery sample produced. */
    record Metrics(BuildingMetrics self, int scannedCells, int cells, int spots) {
    }

    /** One evaluated reading: the profile, metrics, level and evaluation. */
    record Reading(BuildingProfile profile, Metrics metrics, int grade, BuildingEvaluation evaluation) {
    }

    private static final class ZoneStyle {
        final UUID id;
        final ResourceKey<Level> dimension;
        BuildingProfile profile;
        BuildingStability stability;
        int stableSamples;
        int probeReach;
        int coverHeight;
        BlockWatch.Handle watch;
        int minX;
        int minY;
        int minZ;
        int maxX;
        int maxY;
        int maxZ;
        boolean hasBox;
        BuildingEvaluation published;
        Metrics latestMetrics;
        int latestGrade;
        boolean night;
        boolean dirty = true;

        ZoneStyle(UUID id, ResourceKey<Level> dimension, BuildingProfile profile,
                BuildingProfile.Sampling sampling) {
            this.id = id;
            this.dimension = dimension;
            this.profile = profile;
            this.stableSamples = sampling.stableSamples();
            this.probeReach = sampling.probeReach();
            this.coverHeight = sampling.coverHeight();
            this.stability = new BuildingStability(stableSamples);
        }

        void remember(BoundingBox box) {
            minX = box.minX();
            minY = box.minY();
            minZ = box.minZ();
            maxX = box.maxX();
            maxY = box.maxY();
            maxZ = box.maxZ();
            hasBox = true;
        }

        boolean sameBox(BoundingBox box) {
            return hasBox && minX == box.minX() && minY == box.minY() && minZ == box.minZ()
                && maxX == box.maxX() && maxY == box.maxY() && maxZ == box.maxZ();
        }

        void close() {
            if (watch != null) {
                watch.close();
                watch = null;
            }
        }
    }

    /** Samples one fishery zone when its watch, night state or stability window asks for a rescan. */
    Reading observe(ServerLevel level, ZoneView zone) {
        if (zone.cells().isEmpty()) {
            return null;
        }
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return null;
        }
        BuildingProfile.Sampling sampling = profile.sampling();
        BoundingBox bounds = bounds(level, zone, sampling);
        if (bounds == null) {
            return null;
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && !state.dimension.equals(level.dimension())) {
            state.close();
            unpublish(state.id);
            styles.remove(zone.id());
            state = null;
        }
        boolean night = isNight(level, profile);
        if (state == null) {
            ZoneStyle created = new ZoneStyle(zone.id(), level.dimension(), profile, sampling);
            created.night = night;
            created.watch = BlockWatch.watch(level, BlockWatch.Shape.box(bounds), Interests.BLOCK_TYPE,
                changes -> created.dirty = true);
            created.remember(bounds);
            styles.put(zone.id(), created);
            state = created;
        } else {
            if (state.profile != profile) {
                state.profile = profile;
                state.dirty = true;
            }
            if (state.night != night) {
                state.night = night;
                state.dirty = true;
            }
            boolean resample = state.stableSamples != sampling.stableSamples();
            boolean reshape = state.probeReach != sampling.probeReach()
                || state.coverHeight != sampling.coverHeight() || !state.sameBox(bounds);
            if (resample) {
                state.stableSamples = sampling.stableSamples();
                state.probeReach = sampling.probeReach();
                state.coverHeight = sampling.coverHeight();
                state.stability = new BuildingStability(sampling.stableSamples());
                state.dirty = true;
            }
            if (reshape) {
                if (state.watch == null) {
                    final ZoneStyle existing = state;
                    state.watch = BlockWatch.watch(level, BlockWatch.Shape.box(bounds), Interests.BLOCK_TYPE,
                        changes -> existing.dirty = true);
                } else {
                    state.watch.reshape(BlockWatch.Shape.box(bounds));
                }
                state.remember(bounds);
                state.dirty = true;
            }
            if (!state.dirty && state.published != null && state.latestMetrics != null) {
                return new Reading(profile, state.latestMetrics, state.latestGrade, state.published);
            }
        }
        Metrics metrics = measure(level, zone, bounds, sampling, profile);
        if (metrics.scannedCells() == 0) {
            if (state.latestMetrics != null && state.published != null) {
                return new Reading(profile, state.latestMetrics, state.latestGrade, state.published);
            }
            return null;
        }
        int grade = grade(level, zone);
        BuildingEvaluation raw = evaluate(profile, metrics.self(), grade, MECHANISMS);
        BuildingEvaluation accepted = state.stability.accept(raw);
        state.latestMetrics = metrics;
        state.latestGrade = grade;
        if (accepted != state.published) {
            state.published = accepted;
            publish(zone.id(), accepted);
            FacilityScenerySources.publish(FishingContent.FISHERY, zone.id(), level.dimension(), zone.cells(),
                accepted);
        }
        state.dirty = accepted != raw;
        return new Reading(profile, metrics, grade, accepted);
    }

    /** Drops watches and published evaluations for zones that are no longer fishery zones of this colony. */
    void retain(Collection<UUID> present) {
        styles.entrySet().removeIf(entry -> {
            if (present.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().close();
            unpublish(entry.getKey());
            return true;
        });
    }

    void close() {
        styles.values().forEach(state -> {
            state.close();
            unpublish(state.id);
        });
        styles.clear();
    }

    void markDirty(UUID zone) {
        ZoneStyle state = styles.get(zone);
        if (state != null) {
            state.dirty = true;
        }
    }

    BuildingEvaluation published(UUID zone) {
        ZoneStyle state = styles.get(zone);
        return state == null ? null : state.published;
    }

    List<Line> lines(ServerLevel level, ZoneView zone) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return List.of(Line.text(Component.translatable("folkways.fish.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return FishCardLines.lines(profile, state.published, state.latestMetrics.self(),
                state.published.grade());
        }
        Reading reading = read(level, zone, grade(level, zone), MECHANISMS);
        return FishCardLines.lines(profile, reading.evaluation(), reading.metrics().self(), reading.grade());
    }

    /**
     * The one compact scenery line this facility's panel shows: its own scenery value, the same one the unified
     * SCENERY publish registers, with the hover that names its sources and the surrounding and regional 0-100
     * readings. A value that cannot be read at all shows the dash rather than a false zero.
     */
    Line scenery(ServerLevel level, ZoneView zone) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        BuildingEvaluation evaluation = sceneryEvaluation(level, zone, profile);
        return evaluation == null
            ? FacilityCardSummary.unreadableSceneryLine()
            : FacilityCardSummary.sceneryLine(profile, evaluation, level, zone.cells());
    }

    /** What this facility adds to the unified detail shell: its own scenery value and the sources it is made of. */
    FacilityDetail sceneryDetail(ServerLevel level, ZoneView zone) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        BuildingEvaluation evaluation = sceneryEvaluation(level, zone, profile);
        return evaluation == null
            ? FacilityCardSummary.unreadableSceneryDetail()
            : FacilityCardSummary.sceneryDetail(profile, evaluation);
    }

    /** The evaluation the panel and the detail read, or null when this fishery's scenery cannot be read at all. */
    private BuildingEvaluation sceneryEvaluation(ServerLevel level, ZoneView zone, BuildingProfile profile) {
        if (profile == null || zone.cells().isEmpty() || zone.cells().stream().noneMatch(level::isLoaded)) {
            return null;
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return state.published;
        }
        try {
            return read(level, zone, grade(level, zone), MECHANISMS).evaluation();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        BuildingProfile.Sampling sampling = profile.sampling();
        BoundingBox bounds = bounds(level, zone, sampling);
        Metrics metrics = measure(level, zone, bounds, sampling, profile);
        BuildingEvaluation evaluation = evaluate(profile, metrics.self(), grade, mechanisms);
        return new Reading(profile, metrics, grade, evaluation);
    }

    static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics self, int grade,
            Collection<String> mechanisms) {
        BuildingInput input = BuildingInput.builder(grade).self(self).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(profile, input);
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling,
            BuildingProfile profile) {
        Set<BlockPos> zoneCells = zone.cells();
        int scannedCells = 0;
        int roofedCells = 0;
        int coverHeight = Math.max(0, sampling.coverHeight());
        for (BlockPos cell : zoneCells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            scannedCells++;
            if (covered(level, cell, coverHeight)) {
                roofedCells++;
            }
        }
        int depthMin = Math.max(1, profile.intParameter("fish.craft.deep_water_depth_min", 3));
        double lightRadius = Math.max(0.0D, profile.parameter("fish.craft.night_light_radius", 4.0D));
        double lightRadiusSqr = lightRadius * lightRadius;
        boolean processingMarksWork = profile.parameter("fish.style.processing_marks_work", 1.0D) > 0.5D;

        int seatBlocks = 0;
        int railBlocks = 0;
        int lampBlocks = 0;
        int signBlocks = 0;
        int sortingStations = 0;
        int preservingStations = 0;
        int livingWaterCells = 0;
        int decorationBlocks = 0;
        boolean flowerKind = false;
        boolean potKind = false;
        boolean lampKind = false;
        boolean signKind = false;
        Set<BlockPos> lamps = new LinkedHashSet<>();
        Set<BlockPos> decorPositions = new LinkedHashSet<>();
        Set<BlockPos> waters = new LinkedHashSet<>();
        Set<BlockPos> openWaters = new LinkedHashSet<>();
        Set<BlockPos> storeAnchors = new LinkedHashSet<>();
        int waterCells = 0;
        int openWaterCells = 0;
        int maxDepth = 0;
        int deepArea = 0;
        if (bounds != null) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                        pos.set(x, y, z);
                        if (!level.isLoaded(pos)) {
                            continue;
                        }
                        BlockState state = level.getBlockState(pos);
                        if (state.isAir()) {
                            continue;
                        }
                        if (Fisheries.surface(level, pos)) {
                            BlockPos water = pos.immutable();
                            waters.add(water);
                            waterCells++;
                            boolean open = !covered(level, water, coverHeight);
                            if (open) {
                                openWaterCells++;
                                openWaters.add(water);
                            }
                            int depth = 0;
                            for (int wy = y; wy >= level.getMinBuildHeight(); wy--) {
                                BlockPos below = new BlockPos(x, wy, z);
                                if (!level.isLoaded(below) || !level.getFluidState(below).is(FluidTags.WATER)) {
                                    break;
                                }
                                depth++;
                            }
                            maxDepth = Math.max(maxDepth, depth);
                            if (depth >= depthMin) {
                                deepArea++;
                            }
                        }
                        if (state.is(LIVING_WATER_TAG)) {
                            livingWaterCells++;
                        }
                        if (state.is(SEAT_TAG)) {
                            seatBlocks++;
                        }
                        if (state.is(RAIL_TAG)) {
                            railBlocks++;
                        }
                        if (state.is(SORT_STATION_TAG)) {
                            sortingStations++;
                        }
                        if (state.is(SAVING_TAG)) {
                            preservingStations++;
                        }
                        boolean flower = state.is(FLOWER_TAG);
                        boolean pot = state.getBlock() instanceof FlowerPotBlock;
                        boolean sign = state.getBlock() instanceof SignBlock;
                        boolean lamp = state.is(LAMP_TAG);
                        if (flower || pot || sign || lamp) {
                            BlockPos decor = pos.immutable();
                            decorationBlocks++;
                            decorPositions.add(decor);
                            if (flower) {
                                flowerKind = true;
                            }
                            if (pot) {
                                potKind = true;
                            }
                            if (sign) {
                                signBlocks++;
                                signKind = true;
                            }
                            if (lamp) {
                                lampKind = true;
                                lampBlocks++;
                                lamps.add(decor);
                            }
                        }
                        if (state.hasBlockEntity()) {
                            Optional<Container> container = Containers.at(level, pos);
                            if (container.isPresent()) {
                                storeAnchors.add(Containers.anchor(level, pos.immutable()));
                            } else {
                                Optional<ItemPort> port = StoreAccess.at(level, pos);
                                if (port.isPresent() && StoreAccess.usability(level, port.get()).usable()
                                        && port.get().operations().contains(Port.Operation.PUT)) {
                                    storeAnchors.add(pos.immutable());
                                }
                            }
                        }
                    }
                }
            }
        }
        int storageBlocks = storeAnchors.size();
        int decorationKinds = (flowerKind ? 1 : 0) + (potKind ? 1 : 0) + (lampKind ? 1 : 0)
            + (signKind ? 1 : 0);
        double waterOpenness = waterCells == 0 ? 0.0D : (double) openWaterCells / waterCells;
        int processingMarks = processingMarksWork ? sortingStations + preservingStations : 0;

        Set<BlockPos> footings = Fisheries.footingsOf(level, zoneCells);
        Set<BlockPos> spots = new LinkedHashSet<>();
        Set<BlockPos> openSpots = new LinkedHashSet<>();
        int shadedSpots = 0;
        for (BlockPos feet : footings) {
            boolean reaches = false;
            boolean open = false;
            for (BlockPos water : waters) {
                if (feet.distSqr(water) > 25.0D || !Reach.withinReach(feet, water)) {
                    continue;
                }
                if (!Fisheries.clearCast(level, feet, water)) {
                    continue;
                }
                reaches = true;
                if (openWaters.contains(water)) {
                    open = true;
                    break;
                }
            }
            if (!reaches) {
                continue;
            }
            spots.add(feet);
            if (open) {
                openSpots.add(feet);
            }
            if (covered(level, feet, coverHeight)) {
                shadedSpots++;
            }
        }
        int litSpots = 0;
        for (BlockPos spot : spots) {
            for (BlockPos lamp : lamps) {
                if (spot.distSqr(lamp) <= lightRadiusSqr) {
                    litSpots++;
                    break;
                }
            }
        }
        int nightReachable;
        boolean reachRequired = profile.parameter("fish.craft.night_reach_required", 1.0D) > 0.5D;
        if (!reachRequired || !spots.isEmpty()) {
            nightReachable = 1;
        } else {
            nightReachable = 0;
        }
        int sample = Math.max(1, scannedCells);
        int waterSample = Math.max(1, waterCells);
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("fish_cells", zoneCells.size(), sample)
            .metric("roofed_cells", roofedCells, sample)
            .metric("spots", spots.size(), sample)
            .metric("open_water_spots", openSpots.size(), sample)
            .metric("continuous_spots", longestRun(openSpots), sample)
            .metric("shaded_spots", shadedSpots, sample)
            .metric("seat_blocks", seatBlocks, sample)
            .metric("rail_blocks", railBlocks, sample)
            .metric("storage_blocks", storageBlocks, sample)
            .metric("sorting_stations", sortingStations, sample)
            .metric("preserving_stations", preservingStations, sample)
            .metric("processing_marks", processingMarks, sample)
            .metric("decoration_kinds", decorationKinds, sample)
            .metric("decoration_blocks", decorationBlocks, sample)
            .metric("shore_decor_run", longestRun(decorPositions), sample)
            .metric("lamp_blocks", lampBlocks, sample)
            .metric("sign_blocks", signBlocks, sample)
            .metric("lamp_run", longestRun(lamps), sample)
            .metric("lit_spots", litSpots, sample)
            .metric("water_cells", waterCells, waterSample)
            .metric("open_water_cells", openWaterCells, waterSample)
            .metric("water_openness", waterOpenness, waterSample)
            .metric("deep_water_depth", maxDepth, waterSample)
            .metric("deep_water_area", deepArea, waterSample)
            .metric("living_water_cells", livingWaterCells, waterSample)
            .metric("night_time", isNight(level, profile) ? 1 : 0, sample)
            .metric("night_reachable", nightReachable, sample)
            .build();
        return new Metrics(self, scannedCells, zoneCells.size(), spots.size());
    }

    private static boolean covered(ServerLevel level, BlockPos cell, int coverHeight) {
        int maxBuild = level.getMaxBuildHeight();
        int limit = Math.min(maxBuild - 1, cell.getY() + Math.max(1, coverHeight));
        for (int y = cell.getY() + 1; y <= limit; y++) {
            BlockPos at = new BlockPos(cell.getX(), y, cell.getZ());
            if (!level.isLoaded(at)) {
                return false;
            }
            BlockState state = level.getBlockState(at);
            if (state.isAir() || state.is(Blocks.BARRIER)) {
                continue;
            }
            if (!state.getCollisionShape(level, at).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNight(ServerLevel level, BuildingProfile profile) {
        long time = level.getDayTime() % 24_000L;
        if (time < 0L) {
            time += 24_000L;
        }
        int start = profile.intParameter("fish.craft.night_start_tick", 13_000);
        int end = profile.intParameter("fish.craft.night_end_tick", 23_000);
        if (start <= end) {
            return time >= start && time < end;
        }
        return time >= start || time < end;
    }

    private static int longestRun(Set<BlockPos> cells) {
        Set<BlockPos> unseen = new HashSet<>(cells);
        Deque<BlockPos> queue = new ArrayDeque<>();
        int largest = 0;
        while (!unseen.isEmpty()) {
            BlockPos start = unseen.iterator().next();
            unseen.remove(start);
            queue.add(start);
            int size = 0;
            while (!queue.isEmpty()) {
                BlockPos cell = queue.poll();
                size++;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos next = cell.relative(side);
                    if (unseen.remove(next)) {
                        queue.add(next);
                    }
                }
            }
            largest = Math.max(largest, size);
        }
        return largest;
    }

    static int grade(ServerLevel level, ZoneView zone) {
        int grade = 0;
        for (BlockPos cell : zone.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            grade = Math.max(grade, HousingRooms.facilityLevel(level, cell, FishingContent.FISHERY));
        }
        return grade;
    }

    /** The box watched for shore, water, decoration and station changes around a fishery zone. */
    static BoundingBox bounds(ServerLevel level, ZoneView zone, BuildingProfile.Sampling sampling) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : zone.cells()) {
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        if (minX > maxX) {
            return null;
        }
        int reach = sampling.probeReach();
        int above = Math.max(reach, sampling.coverHeight() + 4);
        int low = Math.max(level.getMinBuildHeight(), minY - Math.max(reach, 16));
        int high = Math.min(level.getMaxBuildHeight() - 1, maxY + 1 + above);
        return new BoundingBox(minX - reach, low, minZ - reach, maxX + reach, high, maxZ + reach);
    }
}
