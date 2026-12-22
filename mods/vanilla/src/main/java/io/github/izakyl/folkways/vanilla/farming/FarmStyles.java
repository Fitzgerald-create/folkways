package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.BuildingStability;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.vanilla.output.FacilityEffectSources;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.vanilla.output.FacilityCardSummary;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.Interests;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Samples the farm metrics that drive the farm building profile and publishes the stable evaluation to
 * {@link FacilityEffects}. Metrics are only rescanned when the block watch reports a type change (or a chunk
 * reload), while style switches wait for the profile's stable sample window. Threshold values live in the profile
 * data pack; scanner parameters (irrigation reach, light minimum) are read from the profile's parameter map.
 */
final class FarmStyles {

    static final ResourceLocation PROFILE = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");

    /** Mechanisms the current implementation can actually back; M10 (understory canopy scan) arrives in W23. */
    static final Set<String> MECHANISMS = Set.of("M01", "M03", "M16", "M21");

    private static final Map<UUID, BuildingEvaluation> PUBLISHED = new ConcurrentHashMap<>();
    private static final FacilityEffectSource SOURCE = (facility, facilityType) -> {
        if (!FarmingContent.PLOT.equals(facilityType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(PUBLISHED.get(facility));
    };

    /** Supplies neighbor-scoped metrics (linked apiary, nearby livestock) for one farm sample. */
    interface Neighborhood {
        BuildingMetrics linked(ServerLevel level, ZoneView zone, BuildingProfile profile);

        Neighborhood NONE = (level, zone, profile) -> BuildingMetrics.builder()
            .metric("apiary_neighbors", 0, 1)
            .metric("nearby_livestock", 0, 1)
            .build();
    }

    private final Map<UUID, ZoneStyle> styles = new LinkedHashMap<>();

    static FacilityEffectSource source() {
        return SOURCE;
    }

    static void installSource() {
        FacilityEffectSources.register(FarmingContent.PLOT, SOURCE);
    }

    static void publish(UUID facility, BuildingEvaluation evaluation) {
        PUBLISHED.put(facility, evaluation);
    }

    static void unpublish(UUID facility) {
        PUBLISHED.remove(facility);
        FacilityScenerySources.remove(FarmingContent.PLOT, facility);
    }

    static void clearPublished() {
        PUBLISHED.clear();
        FacilityScenerySources.clearFamily(FarmingContent.PLOT);
    }

    /** The metric snapshot one farm sample produced. */
    record Metrics(BuildingMetrics self, int cropCells, int coveredCrops, int scannedCells, int hives, int flowers) {
    }

    /** One evaluated reading: the profile, metrics, level and evaluation. */
    record Reading(BuildingProfile profile, Metrics metrics, int grade, BuildingEvaluation evaluation) {
    }

    private static final class ZoneStyle {
        final UUID id;
        final ResourceKey<Level> dimension;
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
        BuildingMetrics latestMetrics;
        int latestGrade;
        boolean dirty = true;

        ZoneStyle(UUID id, ResourceKey<Level> dimension, BuildingProfile.Sampling sampling) {
            this.id = id;
            this.dimension = dimension;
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

    /** Samples one zone when it has no state yet or its watch marked it changed, and publishes the result. */
    void observe(ServerLevel level, ZoneView zone) {
        observe(level, zone, null, Neighborhood.NONE);
    }

    void observe(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        if (zone.cells().isEmpty()) {
            return;
        }
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return;
        }
        BuildingProfile.Sampling sampling = profile.sampling();
        BoundingBox bounds = bounds(level, zone, sampling);
        if (bounds == null) {
            return;
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && !state.dimension.equals(level.dimension())) {
            state.close();
            unpublish(state.id);
            styles.remove(zone.id());
            state = null;
        }
        if (state == null) {
            ZoneStyle created = new ZoneStyle(zone.id(), level.dimension(), sampling);
            created.watch = BlockWatch.watch(level, BlockWatch.Shape.box(bounds), Interests.BLOCK_TYPE,
                changes -> created.dirty = true);
            created.remember(bounds);
            styles.put(zone.id(), created);
            state = created;
        } else {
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
        }
        if (!state.dirty) {
            return;
        }
        Neighborhood neighbors = neighborhood == null ? Neighborhood.NONE : neighborhood;
        Metrics metrics = measure(level, zone, bounds, sampling, profile, plans, neighbors);
        if (metrics.scannedCells() == 0) {
            // Keep waiting for the plot's chunks to load; the previous result (if any) stays published.
            return;
        }
        BuildingMetrics linked = neighbors.linked(level, zone, profile);
        if (linked == null) {
            linked = Neighborhood.NONE.linked(level, zone, profile);
        }
        int grade = grade(level, zone);
        BuildingEvaluation raw = evaluate(profile, metrics.self(), linked, grade, MECHANISMS);
        BuildingEvaluation accepted = state.stability.accept(raw);
        state.latestMetrics = metrics.self();
        state.latestGrade = grade;
        if (accepted != state.published) {
            state.published = accepted;
            publish(zone.id(), accepted);
            FacilityScenerySources.publish(FarmingContent.PLOT, zone.id(), level.dimension(), zone.cells(),
                accepted);
        }
        state.dirty = accepted != raw;
    }

    /** Drops watches and published evaluations for zones that are no longer farm plots of this colony. */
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

    /** The card lines for a farm zone, sampled on demand when no sweep has run yet. */
    List<Line> lines(ServerLevel level, ZoneView zone) {
        return lines(level, zone, null, Neighborhood.NONE);
    }

    List<Line> lines(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return List.of(Line.text(Component.translatable("folkways.farm.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return FarmCardLines.lines(profile, state.published, state.latestMetrics, state.published.grade());
        }
        Reading reading = read(level, zone, profile, grade(level, zone), MECHANISMS, plans, neighborhood);
        return FarmCardLines.lines(profile, reading.evaluation(), reading.metrics().self(), reading.grade());
    }

    /**
     * The one compact scenery line this facility's panel shows: its own scenery value, the same one the unified
     * SCENERY publish registers, with the hover that names its sources and the surrounding and regional 0-100
     * readings. A value that cannot be read at all shows the dash rather than a false zero.
     */
    Line scenery(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        BuildingEvaluation evaluation = sceneryEvaluation(level, zone, profile, plans, neighborhood);
        return evaluation == null
            ? FacilityCardSummary.unreadableSceneryLine()
            : FacilityCardSummary.sceneryLine(profile, evaluation, level, zone.cells());
    }

    /** What this facility adds to the unified detail shell: its own scenery value and the sources it is made of. */
    FacilityDetail sceneryDetail(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        BuildingEvaluation evaluation = sceneryEvaluation(level, zone, profile, plans, neighborhood);
        return evaluation == null
            ? FacilityCardSummary.unreadableSceneryDetail()
            : FacilityCardSummary.sceneryDetail(profile, evaluation);
    }

    /** The evaluation the panel and the detail read, or null when this farm's scenery cannot be read at all. */
    private BuildingEvaluation sceneryEvaluation(ServerLevel level, ZoneView zone, BuildingProfile profile,
            FarmPlans plans, Neighborhood neighborhood) {
        if (profile == null || zone.cells().isEmpty() || zone.cells().stream().noneMatch(level::isLoaded)) {
            return null;
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return state.published;
        }
        try {
            return read(level, zone, profile, grade(level, zone), MECHANISMS, plans, neighborhood).evaluation();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        return read(level, zone, profile, grade, mechanisms, null, Neighborhood.NONE);
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms,
            FarmPlans plans, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        return read(level, zone, profile, grade, mechanisms, plans,
            neighborhood == null ? Neighborhood.NONE : neighborhood);
    }

    private static Reading read(ServerLevel level, ZoneView zone, BuildingProfile profile, int grade,
            Collection<String> mechanisms, FarmPlans plans, Neighborhood neighborhood) {
        BuildingProfile.Sampling sampling = profile.sampling();
        BoundingBox bounds = bounds(level, zone, sampling);
        Metrics metrics = measure(level, zone, bounds, sampling, profile, plans,
            neighborhood == null ? Neighborhood.NONE : neighborhood);
        BuildingMetrics linked = neighborhood == null ? Neighborhood.NONE.linked(level, zone, profile)
            : neighborhood.linked(level, zone, profile);
        if (linked == null) {
            linked = Neighborhood.NONE.linked(level, zone, profile);
        }
        BuildingEvaluation evaluation = evaluate(profile, metrics.self(), linked, grade, mechanisms);
        return new Reading(profile, metrics, grade, evaluation);
    }

    static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics self, int grade,
            Collection<String> mechanisms) {
        return evaluate(profile, self, BuildingMetrics.empty(), grade, mechanisms);
    }

    static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics self, BuildingMetrics linked,
            int grade, Collection<String> mechanisms) {
        BuildingInput input = BuildingInput.builder(grade).self(self).linked(linked).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(profile, input);
    }

    /**
     * Reads the current style of one subarea from its own cells only: the same crop test and canopy scan with the
     * profile's sampling cover height as {@link #measure}, judged by the profile's own style conditions. Nothing is
     * published, cached or written, and the whole district's measurement is never touched.
     */
    static Optional<String> subareaStyle(ServerLevel level, Parcel subarea, SubareaKindConfig.CurrentStyle asked) {
        BuildingProfile profile = asked == null ? null : asked.profile().flatMap(BuildingProfiles::of).orElse(null);
        if (level == null || subarea == null || profile == null) {
            return Optional.empty();
        }
        int coverHeight = profile.sampling().coverHeight();
        Set<BlockPos> grounds = new LinkedHashSet<>();
        for (SubareaCell cell : subarea.subareaCells()) {
            grounds.add(cell.block());
        }
        int scannedCells = 0;
        int cropCells = 0;
        int coveredCrops = 0;
        for (BlockPos ground : grounds) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            BlockPos base = ground.above();
            if (!level.isLoaded(base)) {
                continue;
            }
            scannedCells++;
            if (kindOf(level.getBlockState(base)).isEmpty()) {
                continue;
            }
            cropCells++;
            if (canopy(level, base, coverHeight)) {
                coveredCrops++;
            }
        }
        double canopyRatio = cropCells == 0 ? 0.0D : (double) coveredCrops / cropCells;
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("crop_cells", cropCells, scannedCells)
            .metric("canopy_ratio", canopyRatio, cropCells)
            .build();
        BuildingEvaluation evaluation = evaluate(profile, self, 0, MECHANISMS);
        return evaluation.style().status() == BuildingEvaluation.AxisStatus.MATCHED
            ? evaluation.style().matched() : Optional.empty();
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        return measure(level, zone, bounds, sampling, profile, null, Neighborhood.NONE);
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling,
            BuildingProfile profile, FarmPlans plans, Neighborhood neighborhood) {
        int irrigationReach = Math.max(0, Math.min(8,
            profile == null ? 2 : profile.intParameter("irrigation_reach", 2)));
        int lightMin = Math.max(0, Math.min(15, profile == null ? 8 : profile.intParameter("light_min", 8)));
        ZoneParts parts = zone.parts();
        boolean partitioned = !parts.explicitParcels().isEmpty();
        List<Parcel> farmParcels = new ArrayList<>();
        List<CropPlan> parcelPlans = new ArrayList<>();
        boolean explicitPlan = false;
        Map<String, CropPlan> planById = new LinkedHashMap<>();
        for (Parcel parcel : parts.parcels()) {
            if (!isFarmParcel(parcel)) {
                continue;
            }
            CropPlan stored = plans == null ? null : plans.plan(zone.id(), parcel.id());
            if (stored != null) {
                explicitPlan = true;
            }
            CropPlan plan = stored != null ? stored : FarmPlans.derived(zone, parcel);
            farmParcels.add(parcel);
            parcelPlans.add(plan);
            planById.put(parcel.id(), plan);
        }
        Map<String, Optional<ResourceLocation>> activeRotation = activeRotation(level, zone.id(), parts, farmParcels,
            parcelPlans, planById, plans);

        int scannedCells = 0;
        int cropCells = 0;
        int coveredCrops = 0;
        int pathCells = 0;
        int hydrated = 0;
        int irrigated = 0;
        int lit = 0;
        int minLight = Integer.MAX_VALUE;
        Set<BlockPos> cropGrounds = new HashSet<>();
        Set<ResourceLocation> ownKinds = new LinkedHashSet<>();
        Map<String, Set<ResourceLocation>> parcelKinds = new HashMap<>();
        Map<BlockPos, String> cellParcel = new HashMap<>();
        Map<BlockPos, ResourceLocation> cropKindAt = new HashMap<>();
        for (BlockPos ground : zone.cells()) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            BlockPos base = ground.above();
            if (!level.isLoaded(base)) {
                continue;
            }
            scannedCells++;
            Optional<Parcel> ownerPart = parts.parcelAt(ground);
            String ownerId = ownerPart.map(Parcel::id).orElse("");
            cellParcel.put(ground, ownerId);
            BlockState groundState = level.getBlockState(ground);
            if (isPath(groundState)) {
                pathCells++;
            }
            BlockState baseState = level.getBlockState(base);
            Optional<ResourceLocation> kind = kindOf(baseState);
            if (kind.isEmpty()) {
                continue;
            }
            cropCells++;
            cropGrounds.add(ground.immutable());
            ownKinds.add(kind.get());
            parcelKinds.computeIfAbsent(ownerId, ignored -> new LinkedHashSet<>()).add(kind.get());
            cropKindAt.put(ground.immutable(), kind.get());
            if (canopy(level, base, sampling.coverHeight())) {
                coveredCrops++;
            }
            boolean water = nearWater(level, ground, irrigationReach);
            if (water) {
                irrigated++;
            }
            boolean moist = groundState.getBlock() instanceof FarmBlock farm
                && groundState.getValue(FarmBlock.MOISTURE) >= 6;
            if (water || moist) {
                hydrated++;
            }
            int brightness = Math.max(level.getBrightness(LightLayer.BLOCK, base),
                level.getBrightness(LightLayer.SKY, base));
            if (brightness >= lightMin) {
                lit++;
            }
            minLight = Math.min(minLight, brightness);
        }
        // Planned crops of this farm's own parcels count as kinds; a legacy zone also counts neighboring crops.
        for (CropPlan plan : parcelPlans) {
            ownKinds.addAll(plan.grownCrops());
        }

        int hives = 0;
        int flowers = 0;
        int composters = 0;
        int heat = 0;
        int waterSources = 0;
        int containers = 0;
        int workstations = 0;
        int signsOrLamps = 0;
        int hay = 0;
        int scannedProbe = 0;
        Set<ResourceLocation> probeKinds = new LinkedHashSet<>();
        Map<BlockPos, ResourceLocation> borderDecor = new LinkedHashMap<>();
        Set<BlockPos> zoneCells = zone.cells();
        Set<BlockPos> decoratedBorder = new HashSet<>();
        if (bounds != null) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                        pos.set(x, y, z);
                        if (!level.isLoaded(pos)) {
                            continue;
                        }
                        scannedProbe++;
                        BlockState state = level.getBlockState(pos);
                        if (state.is(Blocks.BEEHIVE) || state.is(Blocks.BEE_NEST)) {
                            hives++;
                        }
                        if (state.is(BlockTags.FLOWERS)) {
                            flowers++;
                        }
                        if (state.is(Blocks.COMPOSTER)) {
                            composters++;
                        }
                        if (isHeat(state)) {
                            heat++;
                        }
                        if (state.is(Blocks.WATER) || state.getFluidState().is(FluidTags.WATER)) {
                            waterSources++;
                        }
                        if (isContainer(state)) {
                            containers++;
                        }
                        if (isWorkstation(state)) {
                            workstations++;
                        }
                        if (isSignOrLamp(state)) {
                            signsOrLamps++;
                        }
                        if (state.is(Blocks.HAY_BLOCK)) {
                            hay++;
                        }
                        kindOf(state).ifPresent(probeKinds::add);
                    }
                }
            }
        }
        // Border decorations sit on or above the zone's edge cells; count kinds and the longest joined run.
        for (BlockPos cell : zoneCells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            boolean border = false;
            for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                if (!zoneCells.contains(cell.relative(side))) {
                    border = true;
                    break;
                }
            }
            if (!border) {
                continue;
            }
            Optional<ResourceLocation> deco = decorationAt(level, cell);
            if (deco.isPresent()) {
                borderDecor.put(cell.immutable(), deco.get());
                decoratedBorder.add(cell.immutable());
            }
        }
        int borderRun = longestRun(decoratedBorder);
        Set<ResourceLocation> distinctDeco = new LinkedHashSet<>(borderDecor.values());

        int cropBeds = 0;
        int fallowBeds = 0;
        int seedBeds = 0;
        for (int i = 0; i < farmParcels.size(); i++) {
            Parcel parcel = farmParcels.get(i);
            CropPlan plan = parcelPlans.get(i);
            boolean hasPlanted = !parcelKinds.getOrDefault(parcel.id(), Set.of()).isEmpty();
            boolean rests = plan.kind() == CropPlan.Kind.FALLOW
                || plan.kind() == CropPlan.Kind.ROTATION
                    && activeRotation.getOrDefault(parcel.id(), Optional.empty()).isEmpty();
            if (rests) {
                fallowBeds++;
            } else {
                cropBeds++;
                if (hasPlanted || !plan.grownCrops().isEmpty()) {
                    seedBeds++;
                }
            }
            if (plan.kind() == CropPlan.Kind.FALLOW) {
                // already counted
            }
        }
        if (farmParcels.isEmpty() && !zone.cells().isEmpty()) {
            cropBeds = 1;
            seedBeds = cropCells > 0 ? 1 : 0;
        }

        Set<ResourceLocation> kinds = new LinkedHashSet<>(ownKinds);
        if (!partitioned && !explicitPlan) {
            kinds.addAll(probeKinds);
        }
        int intercrop = intercropKinds(level, zone.id(), parts, farmParcels, parcelPlans, planById, parcelKinds,
            activeRotation, kinds, partitioned);

        double canopyRatio = cropCells == 0 ? 0.0D : (double) coveredCrops / cropCells;
        double cropCoverage = scannedCells == 0 ? 0.0D : (double) cropCells / scannedCells;
        double hydrationRatio = cropCells == 0 ? 0.0D : (double) hydrated / cropCells;
        double irrigationCoverage = cropCells == 0 ? 0.0D : (double) irrigated / cropCells;
        double lightCoverage = cropCells == 0 ? 0.0D : (double) lit / cropCells;
        int lightLevel = cropCells == 0 ? 0 : minLight;
        int contiguous = contiguousCells(cropGrounds);

        BuildingMetrics self = BuildingMetrics.builder()
            .metric("crop_cells", cropCells, scannedCells)
            .metric("canopy_ratio", canopyRatio, cropCells)
            .metric("bee_hives", hives, scannedProbe)
            .metric("flower_cells", flowers, scannedProbe)
            .metric("crop_coverage", cropCoverage, scannedCells)
            .metric("contiguous_cells", contiguous, scannedCells)
            .metric("path_cells", pathCells, scannedCells)
            .metric("hydration_ratio", hydrationRatio, cropCells)
            .metric("irrigation_coverage", irrigationCoverage, cropCells)
            .metric("light_coverage", lightCoverage, cropCells)
            .metric("light_level", lightLevel, cropCells)
            .metric("compost_bins", composters, scannedProbe)
            .metric("crop_kinds", kinds.size(), Math.max(1, scannedCells))
            .metric("seed_storage", containers, scannedProbe)
            .metric("seed_beds", seedBeds, scannedCells)
            .metric("crop_beds", cropBeds, scannedCells)
            .metric("fallow_beds", fallowBeds, scannedCells)
            .metric("intercrop_kinds", intercrop, Math.max(1, scannedCells))
            .metric("heat_sources", heat, scannedProbe)
            .metric("water_sources", waterSources, scannedProbe)
            .metric("workstations", workstations, scannedProbe)
            .metric("signs_or_lamps", signsOrLamps, scannedProbe)
            .metric("hay_storage", hay, scannedProbe)
            .metric("containers", containers, scannedProbe)
            .metric("sheltered_cells", coveredCrops, cropCells)
            .metric("border_deco_kinds", distinctDeco.size(), Math.max(1, scannedCells))
            .metric("border_deco_run", borderRun, Math.max(1, scannedCells))
            .build();
        return new Metrics(self, cropCells, coveredCrops, scannedCells, hives, flowers);
    }

    private static boolean isFarmParcel(Parcel parcel) {
        ResourceLocation role = parcel.role();
        return ParcelRoles.CROP_PLOT.equals(role) || ParcelRoles.PLANT_NURSERY.equals(role)
            || ParcelRoles.FALLOW.equals(role);
    }

    private static Map<String, Optional<ResourceLocation>> activeRotation(ServerLevel level, UUID zoneId,
            ZoneParts parts, List<Parcel> farmParcels, List<CropPlan> plans, Map<String, CropPlan> planById,
            FarmPlans store) {
        Map<String, Optional<ResourceLocation>> active = new HashMap<>();
        Map<Integer, List<String>> groups = new LinkedHashMap<>();
        for (Parcel parcel : farmParcels) {
            CropPlan plan = planById.get(parcel.id());
            if (plan != null && plan.kind() == CropPlan.Kind.ROTATION) {
                groups.computeIfAbsent(plan.rotationGroup(), ignored -> new ArrayList<>()).add(parcel.id());
            }
        }
        for (Map.Entry<Integer, List<String>> entry : groups.entrySet()) {
            List<String> members = entry.getValue();
            members.sort(Comparator.naturalOrder());
            int group = entry.getKey();
            int cycle = store == null ? 0 : store.cycle(zoneId, group);
            for (int i = 0; i < members.size(); i++) {
                CropPlan plan = planById.get(members.get(i));
                active.put(members.get(i), plan.rotationCrop(cycle, i));
            }
        }
        return active;
    }

    private static int intercropKinds(ServerLevel level, UUID zoneId, ZoneParts parts, List<Parcel> farmParcels,
            List<CropPlan> parcelPlans, Map<String, CropPlan> planById,
            Map<String, Set<ResourceLocation>> parcelKinds,
            Map<String, Optional<ResourceLocation>> activeRotation, Set<ResourceLocation> legacyKinds,
            boolean partitioned) {
        if (!partitioned && farmParcels.size() <= 1 && !hasExplicitMix(parcelPlans)) {
            return legacyKinds.size();
        }
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < farmParcels.size(); i++) {
            index.put(farmParcels.get(i).id(), i);
        }
        Map<String, Set<ResourceLocation>> kinds = new LinkedHashMap<>();
        for (int i = 0; i < farmParcels.size(); i++) {
            Parcel parcel = farmParcels.get(i);
            CropPlan plan = parcelPlans.get(i);
            Set<ResourceLocation> parcelActive = new LinkedHashSet<>();
            Set<ResourceLocation> planted = parcelKinds.getOrDefault(parcel.id(), Set.of());
            if (plan.kind() == CropPlan.Kind.MIX_STRIPES || plan.kind() == CropPlan.Kind.MIX_CHECKER) {
                parcelActive.addAll(plan.grownCrops());
                parcelActive.addAll(planted);
            } else if (plan.kind() == CropPlan.Kind.ROTATION) {
                Optional<ResourceLocation> crop = activeRotation.getOrDefault(parcel.id(), Optional.empty());
                if (!planted.isEmpty()) {
                    parcelActive.addAll(planted);
                } else {
                    crop.ifPresent(parcelActive::add);
                }
            } else if (plan.kind() == CropPlan.Kind.FALLOW) {
                // resting
            } else {
                if (!planted.isEmpty()) {
                    parcelActive.addAll(planted);
                } else {
                    parcelActive.addAll(plan.grownCrops());
                }
            }
            kinds.put(parcel.id(), parcelActive);
        }
        // Join adjacent parcels; each connected group of adjacent parcels grows its crops interleaved.
        Map<String, String> parent = new LinkedHashMap<>();
        for (String id : kinds.keySet()) {
            parent.put(id, id);
        }
        Map<BlockPos, String> cellOwner = new HashMap<>();
        for (Parcel parcel : farmParcels) {
            for (BlockPos cell : parcel.cells()) {
                cellOwner.put(cell.immutable(), parcel.id());
            }
        }
        for (Map.Entry<BlockPos, String> entry : cellOwner.entrySet()) {
            BlockPos cell = entry.getKey();
            String owner = entry.getValue();
            for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                String other = cellOwner.get(cell.relative(side));
                if (other != null && !other.equals(owner)) {
                    union(parent, owner, other);
                }
            }
        }
        Map<String, Set<ResourceLocation>> groups = new LinkedHashMap<>();
        for (Map.Entry<String, Set<ResourceLocation>> entry : kinds.entrySet()) {
            String root = find(parent, entry.getKey());
            groups.computeIfAbsent(root, ignored -> new LinkedHashSet<>()).addAll(entry.getValue());
        }
        int most = 0;
        for (Set<ResourceLocation> groupKinds : groups.values()) {
            most = Math.max(most, groupKinds.size());
        }
        return most;
    }

    private static boolean hasExplicitMix(List<CropPlan> plans) {
        for (CropPlan plan : plans) {
            if (plan.kind() == CropPlan.Kind.MIX_STRIPES || plan.kind() == CropPlan.Kind.MIX_CHECKER) {
                return true;
            }
        }
        return false;
    }

    private static String find(Map<String, String> parent, String id) {
        String current = id;
        while (!parent.get(current).equals(current)) {
            parent.put(current, parent.get(parent.get(current)));
            current = parent.get(current);
        }
        return current;
    }

    private static void union(Map<String, String> parent, String first, String second) {
        String a = find(parent, first);
        String b = find(parent, second);
        if (!a.equals(b)) {
            parent.put(a, b);
        }
    }

    private static int contiguousCells(Set<BlockPos> cropGrounds) {
        Set<BlockPos> unseen = new HashSet<>(cropGrounds);
        int largest = 0;
        Deque<BlockPos> queue = new ArrayDeque<>();
        while (!unseen.isEmpty()) {
            BlockPos start = unseen.iterator().next();
            unseen.remove(start);
            queue.add(start);
            int size = 0;
            while (!queue.isEmpty()) {
                BlockPos cell = queue.poll();
                size++;
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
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

    private static boolean nearWater(ServerLevel level, BlockPos ground, int reach) {
        if (reach <= 0) {
            return false;
        }
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos at = ground.offset(dx, dy, dz);
                    if (!level.isLoaded(at)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(at);
                    if (state.is(Blocks.WATER) || state.getFluidState().is(FluidTags.WATER)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Optional<ResourceLocation> decorationAt(ServerLevel level, BlockPos cell) {
        for (BlockPos at : List.of(cell.above(), cell)) {
            if (!level.isLoaded(at)) {
                continue;
            }
            BlockState state = level.getBlockState(at);
            if (state.isAir()) {
                continue;
            }
            if (state.is(BlockTags.FLOWERS) || isSignOrLamp(state)) {
                return Optional.of(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
            }
        }
        return Optional.empty();
    }

    private static int longestRun(Set<BlockPos> cells) {
        Set<BlockPos> unseen = new HashSet<>(cells);
        Deque<BlockPos> queue = new ArrayDeque<>();
        int longest = 0;
        while (!unseen.isEmpty()) {
            BlockPos start = unseen.iterator().next();
            unseen.remove(start);
            queue.add(start);
            int size = 0;
            while (!queue.isEmpty()) {
                BlockPos cell = queue.poll();
                size++;
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    BlockPos next = cell.relative(side);
                    if (unseen.remove(next)) {
                        queue.add(next);
                    }
                }
            }
            longest = Math.max(longest, size);
        }
        return longest;
    }

    static int grade(ServerLevel level, ZoneView zone) {
        int grade = 0;
        for (BlockPos cell : zone.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            grade = Math.max(grade, HousingRooms.facilityLevel(level, cell, FarmingContent.PLOT));
        }
        return grade;
    }

    /** The box watched for crop, cover and nearby beehive/flower changes around a zone. */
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

    static boolean crop(BlockState state) {
        Block block = state.getBlock();
        return block instanceof CropBlock || block instanceof StemBlock || block instanceof AttachedStemBlock
            || block instanceof SaplingBlock || state.is(BlockTags.CROPS) || state.is(BlockTags.SAPLINGS)
            || state.is(Blocks.SUGAR_CANE) || state.is(Blocks.BAMBOO) || state.is(Blocks.CACTUS)
            || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.NETHER_WART) || state.is(Blocks.COCOA);
    }

    static Optional<ResourceLocation> kindOf(BlockState state) {
        if (!crop(state)) {
            return Optional.empty();
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String path = id.getPath();
        if (path.startsWith("attached_")) {
            path = path.substring("attached_".length());
        }
        if (path.endsWith("_stem")) {
            path = path.substring(0, path.length() - "_stem".length());
        }
        return Optional.of(id.withPath(path));
    }

    private static boolean isPath(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.DIRT_PATH || block == Blocks.GRAVEL || block == Blocks.COBBLESTONE
            || block == Blocks.STONE_BRICKS || block == Blocks.BRICKS || state.is(BlockTags.PLANKS);
    }

    private static boolean isHeat(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.CAMPFIRE || block == Blocks.SOUL_CAMPFIRE || block == Blocks.LAVA
            || block == Blocks.MAGMA_BLOCK || block == Blocks.FURNACE || block == Blocks.BLAST_FURNACE
            || block == Blocks.SMOKER;
    }

    private static boolean isContainer(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block == Blocks.BARREL
            || block instanceof BarrelBlock;
    }

    private static boolean isWorkstation(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.CRAFTING_TABLE || block == Blocks.SMITHING_TABLE || block == Blocks.STONECUTTER
            || block == Blocks.LOOM || block == Blocks.CARTOGRAPHY_TABLE || block == Blocks.FLETCHING_TABLE
            || block == Blocks.GRINDSTONE || block == Blocks.ANVIL || block == Blocks.CHIPPED_ANVIL
            || block == Blocks.DAMAGED_ANVIL;
    }

    private static boolean isSignOrLamp(BlockState state) {
        Block block = state.getBlock();
        return block instanceof SignBlock || block == Blocks.LANTERN || block == Blocks.SOUL_LANTERN
            || block == Blocks.TORCH || block == Blocks.WALL_TORCH || block == Blocks.SOUL_TORCH
            || block == Blocks.SOUL_WALL_TORCH || state.is(BlockTags.CANDLES);
    }

    private static boolean canopy(ServerLevel level, BlockPos base, int coverHeight) {
        int maxBuild = level.getMaxBuildHeight();
        int top = base.getY();
        for (int y = base.getY() + 1; y < maxBuild && y <= base.getY() + 16; y++) {
            BlockPos at = new BlockPos(base.getX(), y, base.getZ());
            if (!level.isLoaded(at) || !crop(level.getBlockState(at))) {
                break;
            }
            top = y;
        }
        int limit = Math.min(maxBuild - 1, top + coverHeight);
        for (int y = top + 1; y <= limit; y++) {
            BlockPos at = new BlockPos(base.getX(), y, base.getZ());
            if (!level.isLoaded(at)) {
                break;
            }
            BlockState state = level.getBlockState(at);
            if (state.isAir() || state.is(Blocks.BARRIER)) {
                // Barriers are invisible technical blocks (test arenas use them as walls and ceilings).
                continue;
            }
            if (!state.getCollisionShape(level, at).isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
