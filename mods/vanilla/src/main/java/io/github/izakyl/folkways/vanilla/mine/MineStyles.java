package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.BuildingStability;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.machine.api.MachineIndicators;
import io.github.izakyl.folkways.core.machine.api.Machines;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.Interests;
import io.github.izakyl.folkways.vanilla.machine.VanillaMachines;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Samples the mine metrics that drive the mine building profile and publishes the stable evaluation to
 * FacilityEffects. The mine has two independent axes: the style axis (wood vs mechanical) and the excavation mode
 * axis (shaft vs open pit). Structure and coverage ratios are measured over the mine's working cells, mechanical
 * capacity is read through the M15 read-only indicator query, and decoration/craft readings come from the zone's
 * probe bounds. Only current-block snapshots are measured; no historical growth fields are kept.
 */
final class MineStyles {

    static final ResourceLocation PROFILE = MineContent.PROFILE;

    /** Mechanisms the current implementation can actually back: M14 covers facility-local processing works. */
    static final Set<String> MECHANISMS = Set.of("M13", "M14", "M15", "M16", "M21");

    private static final Direction[] SUPPORT_DIRECTIONS = {
        Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    static final TagKey<Block> WOOD_STRUCTURE_TAG = blockTag("building/mine/wood_structure");
    static final TagKey<Block> ORE_TAG = blockTag("building/mine/ore");
    static final TagKey<Block> ACCESS_TAG = blockTag("building/mine/access");
    static final TagKey<Block> WORK_ROCK_TAG = blockTag("building/mine/work_rock");
    static final TagKey<Block> SMELT_STATION_TAG = blockTag("building/mine/smelt_station");
    static final TagKey<Block> FUEL_TAG = blockTag("building/mine/fuel");
    static final TagKey<Block> LAMP_TAG = blockTag("building/mine/lamp");
    static final TagKey<Item> ORE_ITEM_TAG = TagKey.create(Registries.ITEM,
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "building/mine/ore_items"));

    private static final Map<UUID, BuildingEvaluation> PUBLISHED = new ConcurrentHashMap<>();
    private static final FacilityEffectSource SOURCE = (facility, facilityType) -> {
        if (!MineContent.ID.equals(facilityType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(PUBLISHED.get(facility));
    };

    private final Map<UUID, ZoneStyle> styles = new LinkedHashMap<>();

    static FacilityEffectSource source() {
        return SOURCE;
    }

    static void installSource() {
        FacilityEffectSources.register(MineContent.ID, SOURCE);
    }

    static void publish(UUID facility, BuildingEvaluation evaluation) {
        PUBLISHED.put(facility, evaluation);
    }

    static void unpublish(UUID facility) {
        PUBLISHED.remove(facility);
        FacilityScenerySources.remove(MineContent.ID, facility);
    }

    static void clearPublished() {
        PUBLISHED.clear();
        FacilityScenerySources.clearFamily(MineContent.ID);
    }

    private static TagKey<Block> blockTag(String path) {
        return TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path));
    }

    /** The metric snapshot one mine sample produced. */
    record Metrics(BuildingMetrics self, int scannedCells, int cells, int storageBlocks) {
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

    /** Samples one mine zone when its watch or stability window asks for a rescan, and publishes the result. */
    Reading observe(ServerLevel level, ZoneView zone, List<BlockPos> stores) {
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
        if (state == null) {
            ZoneStyle created = new ZoneStyle(zone.id(), level.dimension(), profile, sampling);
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
        List<BlockPos> resolved = stores == null ? List.of() : stores;
        Metrics metrics = measure(level, zone, bounds, sampling, profile, resolved);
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
            FacilityScenerySources.publish(MineContent.ID, zone.id(), level.dimension(), zone.cells(),
                accepted);
        }
        state.dirty = accepted != raw;
        return new Reading(profile, metrics, grade, accepted);
    }

    /** Drops watches and published evaluations for zones that are no longer mine zones of this colony. */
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
            return List.of(Line.text(Component.translatable("folkways.mine.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return MineCardLines.lines(profile, state.published, state.latestMetrics.self(),
                state.published.grade());
        }
        Reading reading = read(level, zone, grade(level, zone), MECHANISMS);
        return MineCardLines.lines(profile, reading.evaluation(), reading.metrics().self(), reading.grade());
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

    /** The evaluation the panel and the detail read, or null when this mine's scenery cannot be read at all. */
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
        Metrics metrics = measure(level, zone, bounds, sampling, profile,
            MineStore.positions(level, zone.cells()));
        BuildingEvaluation evaluation = evaluate(profile, metrics.self(), grade, mechanisms);
        return new Reading(profile, metrics, grade, evaluation);
    }

    static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics self, int grade,
            Collection<String> mechanisms) {
        BuildingInput input = BuildingInput.builder(grade).self(self).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(profile, input);
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling,
            BuildingProfile profile, List<BlockPos> stores) {
        Set<BlockPos> zoneCells = zone.cells();
        List<BlockPos> ordered = new ArrayList<>(zoneCells);
        int scannedCells = 0;
        int roofedCells = 0;
        int woodCells = 0;
        int mechanicalCells = 0;
        int rockFaceCells = 0;
        int openRockCells = 0;
        int accessCells = 0;
        int minLight = 15;
        int totalSupport = 0;
        int woodSupport = 0;
        int woodBeams = 0;
        int mechanicalSupport = 0;
        Set<BlockPos> supportSeen = new HashSet<>();
        Set<BlockPos> oreSeen = new HashSet<>();
        Set<Integer> layers = new LinkedHashSet<>();
        Set<Integer> accessibleLayers = new LinkedHashSet<>();
        Set<Integer> openLayers = new LinkedHashSet<>();
        int coverHeight = Math.max(0, sampling.coverHeight());
        for (BlockPos cell : ordered) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            scannedCells++;
            layers.add(cell.getY());
            BlockState state = level.getBlockState(cell);
            if (state.is(WOOD_STRUCTURE_TAG)) {
                woodCells++;
            }
            if (state.is(VanillaMachines.MECHANICAL_TAG)) {
                mechanicalCells++;
            }
            boolean covered = covered(level, cell, coverHeight);
            if (covered) {
                roofedCells++;
            }
            boolean open = !covered;
            if (state.is(WORK_ROCK_TAG)) {
                if (open) {
                    rockFaceCells++;
                    openRockCells++;
                    openLayers.add(cell.getY());
                }
            }
            if (state.is(ORE_TAG)) {
                oreSeen.add(cell.immutable());
            }
            if (state.is(ACCESS_TAG)) {
                accessCells++;
                accessibleLayers.add(cell.getY());
            }
            BlockPos above = cell.above();
            if (level.isLoaded(above)) {
                BlockState up = level.getBlockState(above);
                if (up.is(ORE_TAG)) {
                    oreSeen.add(above.immutable());
                }
                if (up.is(ACCESS_TAG)) {
                    accessCells++;
                    accessibleLayers.add(cell.getY());
                }
            }
            minLight = Math.min(minLight, lightAt(level, cell));
            for (Direction direction : SUPPORT_DIRECTIONS) {
                BlockPos around = cell.relative(direction);
                if (zoneCells.contains(around) || !level.isLoaded(around)) {
                    continue;
                }
                if (!supportSeen.add(around.immutable())) {
                    continue;
                }
                totalSupport++;
                BlockState support = level.getBlockState(around);
                if (support.is(WOOD_STRUCTURE_TAG)) {
                    woodSupport++;
                    if (support.is(BlockTags.LOGS) || support.is(BlockTags.FENCES)) {
                        woodBeams++;
                    }
                } else if (support.is(VanillaMachines.MECHANICAL_TAG)) {
                    mechanicalSupport++;
                }
            }
        }

        int craftStations = 0;
        int fuelSources = 0;
        int workstations = 0;
        int signsOrLamps = 0;
        int oreMarkers = 0;
        Set<BlockPos> lamps = new LinkedHashSet<>();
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
                        if (state.is(SMELT_STATION_TAG)) {
                            craftStations++;
                        }
                        if (state.is(FUEL_TAG)) {
                            fuelSources++;
                        }
                        if (isWorkstation(state)) {
                            workstations++;
                        }
                        if (isSignOrLamp(state)) {
                            signsOrLamps++;
                        }
                        if (state.getBlock() instanceof SignBlock) {
                            oreMarkers++;
                        }
                        if (state.is(LAMP_TAG)) {
                            lamps.add(pos.immutable());
                        }
                    }
                }
            }
        }

        int oreStorage = 0;
        for (BlockPos store : stores) {
            if (!level.isLoaded(store)) {
                continue;
            }
            Optional<Container> container = Containers.at(level, store);
            if (container.isEmpty()) {
                continue;
            }
            Container found = container.get();
            for (int slot = 0; slot < found.getContainerSize(); slot++) {
                ItemStack stack = found.getItem(slot);
                if (!stack.isEmpty() && stack.is(ORE_ITEM_TAG)) {
                    oreStorage++;
                    break;
                }
            }
        }

        MachineIndicators indicators = Machines.indicators(level, zoneCells);
        double mechanicalUnits = Math.max(mechanicalCells,
            indicators.power() + indicators.transmission() + indicators.actuators());
        double mechanicalCapacity = indicators.power() + indicators.transmission() + indicators.actuators()
            + indicators.workArea();
        double woodRatio = scannedCells == 0 ? 0.0D : (double) woodCells / scannedCells;
        double mechanicalRatio = scannedCells == 0 ? 0.0D
            : Math.clamp(mechanicalUnits / scannedCells, 0.0D, 1.0D);
        double skyExposureRatio = scannedCells == 0 ? 0.0D
            : (double) (scannedCells - roofedCells) / scannedCells;
        double roofCoverRatio = scannedCells == 0 ? 0.0D : (double) roofedCells / scannedCells;
        double supportDensity = totalSupport == 0 ? 0.0D : (double) woodSupport / totalSupport;
        int lightLevel = scannedCells == 0 ? 0 : minLight;
        int sample = Math.max(1, scannedCells);
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("mine_cells", zoneCells.size(), sample)
            .metric("storage_blocks", stores.size(), sample)
            .metric("wood_cells", woodCells, sample)
            .metric("wood_ratio", woodRatio, sample)
            .metric("mechanical_cells", mechanicalCells, sample)
            .metric("mechanical_ratio", mechanicalRatio, sample)
            .metric("roofed_cells", roofedCells, sample)
            .metric("roof_cover_ratio", roofCoverRatio, sample)
            .metric("sky_exposure_ratio", skyExposureRatio, sample)
            .metric("mine_layers", layers.size(), sample)
            .metric("shaft_depth", layers.size(), sample)
            .metric("open_levels", openLayers.size(), sample)
            .metric("accessible_layers", accessibleLayers.size(), sample)
            .metric("access_cells", accessCells, sample)
            .metric("rock_face_cells", rockFaceCells, sample)
            .metric("open_rock_cells", openRockCells, sample)
            .metric("exposed_veins", oreSeen.size(), sample)
            .metric("ore_storage", oreStorage, sample)
            .metric("ore_markers", oreMarkers, sample)
            .metric("wood_support_density", supportDensity, Math.max(1, totalSupport))
            .metric("wood_support_blocks", woodSupport, sample)
            .metric("wood_beams", woodBeams, sample)
            .metric("support_blocks", woodSupport + mechanicalSupport, sample)
            .metric("light_level", lightLevel, sample)
            .metric("machine_power", indicators.power(), sample)
            .metric("machine_transmission", indicators.transmission(), sample)
            .metric("machine_actuators", indicators.actuators(), sample)
            .metric("machine_work_area", indicators.workArea(), sample)
            .metric("mechanical_capacity", mechanicalCapacity, sample)
            .metric("craft_stations", craftStations, sample)
            .metric("fuel_sources", fuelSources, sample)
            .metric("workstations", workstations, sample)
            .metric("signs_or_lamps", signsOrLamps, sample)
            .metric("lamp_run", longestRun(lamps), sample)
            .build();
        return new Metrics(self, scannedCells, zoneCells.size(), stores.size());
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

    private static int lightAt(ServerLevel level, BlockPos cell) {
        int light = Math.max(level.getBrightness(LightLayer.BLOCK, cell),
            level.getBrightness(LightLayer.SKY, cell));
        BlockPos above = cell.above();
        if (level.isLoaded(above)) {
            light = Math.max(light, Math.max(level.getBrightness(LightLayer.BLOCK, above),
                level.getBrightness(LightLayer.SKY, above)));
        }
        return light;
    }

    private static boolean isWorkstation(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.CRAFTING_TABLE || block == Blocks.SMITHING_TABLE || block == Blocks.STONECUTTER
            || block == Blocks.LOOM || block == Blocks.CARTOGRAPHY_TABLE || block == Blocks.FLETCHING_TABLE
            || block == Blocks.GRINDSTONE || block == Blocks.ANVIL || block == Blocks.CHIPPED_ANVIL
            || block == Blocks.DAMAGED_ANVIL;
    }

    private static boolean isSignOrLamp(BlockState state) {
        return state.getBlock() instanceof SignBlock || state.is(LAMP_TAG);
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
            grade = Math.max(grade, HousingRooms.facilityLevel(level, cell, MineContent.ID));
        }
        return grade;
    }

    /** The box watched for structure, cover, support and decoration changes around a mine zone. */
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
        int low = Math.max(level.getMinBuildHeight(), minY - reach);
        int high = Math.min(level.getMaxBuildHeight() - 1, maxY + 1 + above);
        return new BoundingBox(minX - reach, low, minZ - reach, maxX + reach, high, maxZ + reach);
    }
}
