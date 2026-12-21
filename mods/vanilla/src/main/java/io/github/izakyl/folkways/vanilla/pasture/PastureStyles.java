package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.BuildingStability;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.feed.api.FeedTags;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.Interests;
import io.github.izakyl.folkways.vanilla.output.FacilityEffectSources;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.vanilla.output.FacilityCardSummary;
import java.util.ArrayDeque;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Samples the pasture metrics that drive the pasture building profile and publishes the stable evaluation to
 * FacilityEffects. Metrics aggregate over the facility's parcels and nearby basic facts; thresholds live in the
 * pasture.json data pack, while scanner parameters come from the profile's parameter map.
 */
final class PastureStyles {

    static final ResourceLocation PROFILE = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture");

    /** Mechanisms the current implementation can actually back in W15-W21. */
    static final Set<String> MECHANISMS = Set.of("M01", "M04", "M05", "M06", "M07", "M08", "M16", "M21");

    private static final Map<UUID, BuildingEvaluation> PUBLISHED = new ConcurrentHashMap<>();
    private static final FacilityEffectSource SOURCE = (facility, facilityType) -> {
        if (!PastureContent.PASTURE.equals(facilityType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(PUBLISHED.get(facility));
    };

    /** Supplies neighbor-scoped basic facts (apiary/farm neighbors and neighboring pen species). */
    interface Neighborhood {
        BuildingMetrics linked(ServerLevel level, ZoneView zone, BuildingProfile profile);

        Map<ResourceLocation, Integer> neighboringPenSpecies(ServerLevel level, ZoneView zone,
                BuildingProfile profile);

        Neighborhood NONE = new Neighborhood() {
            @Override
            public BuildingMetrics linked(ServerLevel level, ZoneView zone, BuildingProfile profile) {
                return BuildingMetrics.builder()
                    .metric("apiary_neighbors", 0, 1)
                    .metric("farm_neighbors", 0, 1)
                    .metric("neighbor_crop_cells", 0, 1)
                    .build();
            }

            @Override
            public Map<ResourceLocation, Integer> neighboringPenSpecies(ServerLevel level, ZoneView zone,
                    BuildingProfile profile) {
                return Map.of();
            }
        };
    }

    /** Reads the W18 premium-feed guarantee of one pasture zone. */
    interface Facts {
        QualityFeedRule feedRule(UUID zone);

        Facts NONE = zone -> QualityFeedRule.inactive();
    }

    private final Map<UUID, ZoneStyle> styles = new LinkedHashMap<>();

    static FacilityEffectSource source() {
        return SOURCE;
    }

    static void installSource() {
        FacilityEffectSources.register(PastureContent.PASTURE, SOURCE);
    }

    static void publish(UUID facility, BuildingEvaluation evaluation) {
        PUBLISHED.put(facility, evaluation);
    }

    static void unpublish(UUID facility) {
        PUBLISHED.remove(facility);
        FacilityScenerySources.remove(PastureContent.PASTURE, facility);
    }

    static void clearPublished() {
        PUBLISHED.clear();
        FacilityScenerySources.clearFamily(PastureContent.PASTURE);
    }

    /** The metric snapshot one pasture sample produced. */
    record Metrics(BuildingMetrics self, int scannedCells, int heads) {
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
        BuildingMetrics latestMetrics;
        BuildingMetrics latestLinked = BuildingMetrics.empty();
        Map<ResourceLocation, Integer> latestNeighborSpecies = Map.of();
        int latestGrade;
        boolean dirty = true;

        ZoneStyle(UUID id, ResourceKey<Level> dimension, BuildingProfile.Sampling sampling, BuildingProfile profile) {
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

    void observe(ServerLevel level, ZoneView zone) {
        observe(level, zone, Facts.NONE, Neighborhood.NONE);
    }

    /** Samples one zone when it has no state yet or its watch or neighbor facts marked it changed. */
    void observe(ServerLevel level, ZoneView zone, Facts facts, Neighborhood neighborhood) {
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
            ZoneStyle created = new ZoneStyle(zone.id(), level.dimension(), sampling, profile);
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
        }
        Neighborhood neighbors = neighborhood == null ? Neighborhood.NONE : neighborhood;
        Facts factsSource = facts == null ? Facts.NONE : facts;
        BuildingMetrics linked = neighbors.linked(level, zone, profile);
        if (linked == null) {
            linked = Neighborhood.NONE.linked(level, zone, profile);
        }
        Map<ResourceLocation, Integer> neighborSpecies = zone.parts().explicitParcels().isEmpty()
            ? neighbors.neighboringPenSpecies(level, zone, profile) : Map.of();
        if (neighborSpecies == null) {
            neighborSpecies = Map.of();
        }
        boolean neighborChanged = !state.latestLinked.all().equals(linked.all())
            || !state.latestNeighborSpecies.equals(neighborSpecies);
        if (neighborChanged) {
            state.dirty = true;
        }
        if (!state.dirty) {
            return;
        }
        Metrics metrics = measure(level, zone, bounds, sampling, profile, factsSource, neighborSpecies);
        if (metrics.scannedCells() == 0) {
            return;
        }
        int grade = grade(level, zone);
        BuildingEvaluation raw = evaluate(profile, metrics.self(), linked, grade, MECHANISMS);
        BuildingEvaluation accepted = state.stability.accept(raw);
        state.latestMetrics = metrics.self();
        state.latestLinked = linked;
        state.latestNeighborSpecies = neighborSpecies;
        state.latestGrade = grade;
        if (accepted != state.published) {
            state.published = accepted;
            publish(zone.id(), accepted);
            FacilityScenerySources.publish(PastureContent.PASTURE, zone.id(), level.dimension(), zone.cells(),
                accepted);
        }
        state.dirty = accepted != raw;
    }

    /** Drops watches and published evaluations for zones that are no longer pasture zones of this colony. */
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
        return lines(level, zone, Facts.NONE, Neighborhood.NONE);
    }

    List<Line> lines(ServerLevel level, ZoneView zone, Facts facts, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return List.of(Line.text(Component.translatable("folkways.pasture.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return PastureCardLines.lines(profile, state.published, state.latestMetrics, state.published.grade());
        }
        Reading reading = read(level, zone, profile, grade(level, zone), MECHANISMS, facts, neighborhood);
        return PastureCardLines.lines(profile, reading.evaluation(), reading.metrics().self(), reading.grade());
    }

    /**
     * The one compact scenery line this facility's panel shows: its own scenery value, the same one the unified
     * SCENERY publish registers, with the hover that names its sources and the surrounding and regional 0-100
     * readings. A value that cannot be read at all shows the dash rather than a false zero.
     */
    Line scenery(ServerLevel level, ZoneView zone, Facts facts, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        BuildingEvaluation evaluation = sceneryEvaluation(level, zone, profile, facts, neighborhood);
        return evaluation == null
            ? FacilityCardSummary.unreadableSceneryLine()
            : FacilityCardSummary.sceneryLine(profile, evaluation, level, zone.cells());
    }

    /** What this facility adds to the unified detail shell: its own scenery value and the sources it is made of. */
    FacilityDetail sceneryDetail(ServerLevel level, ZoneView zone, Facts facts, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        BuildingEvaluation evaluation = sceneryEvaluation(level, zone, profile, facts, neighborhood);
        return evaluation == null
            ? FacilityCardSummary.unreadableSceneryDetail()
            : FacilityCardSummary.sceneryDetail(profile, evaluation);
    }

    /** The evaluation the panel and the detail read, or null when this pasture's scenery cannot be read at all. */
    private BuildingEvaluation sceneryEvaluation(ServerLevel level, ZoneView zone, BuildingProfile profile,
            Facts facts, Neighborhood neighborhood) {
        if (profile == null || zone.cells().isEmpty() || zone.cells().stream().noneMatch(level::isLoaded)) {
            return null;
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return state.published;
        }
        try {
            return read(level, zone, profile, grade(level, zone), MECHANISMS, facts, neighborhood).evaluation();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms) {
        return read(level, zone, grade, mechanisms, Facts.NONE, Neighborhood.NONE);
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms, Facts facts,
            Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        return read(level, zone, profile, grade, mechanisms, facts, neighborhood);
    }

    private static Reading read(ServerLevel level, ZoneView zone, BuildingProfile profile, int grade,
            Collection<String> mechanisms, Facts facts, Neighborhood neighborhood) {
        BuildingProfile.Sampling sampling = profile.sampling();
        BoundingBox bounds = bounds(level, zone, sampling);
        Neighborhood neighbors = neighborhood == null ? Neighborhood.NONE : neighborhood;
        Facts factsSource = facts == null ? Facts.NONE : facts;
        BuildingMetrics linked = neighbors.linked(level, zone, profile);
        if (linked == null) {
            linked = Neighborhood.NONE.linked(level, zone, profile);
        }
        Map<ResourceLocation, Integer> neighborSpecies = zone.parts().explicitParcels().isEmpty()
            ? neighbors.neighboringPenSpecies(level, zone, profile) : Map.of();
        if (neighborSpecies == null) {
            neighborSpecies = Map.of();
        }
        Metrics metrics = measure(level, zone, bounds, sampling, profile, factsSource, neighborSpecies);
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

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        return measure(level, zone, bounds, sampling, profile, Facts.NONE, Map.of());
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling,
            BuildingProfile profile, Facts facts, Map<ResourceLocation, Integer> neighborSpecies) {
        ZoneParts parts = zone.parts();
        boolean partitioned = !parts.explicitParcels().isEmpty();
        Set<BlockPos> zoneCells = zone.cells();
        int scannedCells = 0;
        int shelteredCells = 0;
        int openGrassCells = 0;
        int flowers = 0;
        int hives = 0;
        int composters = 0;
        int waterSources = 0;
        int workstations = 0;
        int signsOrLamps = 0;
        int gates = 0;
        int scannedProbe = 0;
        Map<BlockPos, ResourceLocation> borderDecor = new LinkedHashMap<>();
        Set<BlockPos> decoratedBorder = new HashSet<>();
        for (BlockPos cell : zoneCells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            scannedCells++;
            Optional<Parcel> owner = parts.parcelAt(cell);
            boolean shelterParcel = owner.map(parcel -> ParcelRoles.SHELTER.equals(parcel.role())).orElse(false);
            boolean sheltered = shelterParcel || canopy(level, cell, sampling.coverHeight());
            if (sheltered) {
                shelteredCells++;
            } else if (grazeable(level, cell) || grazeable(level, cell.above())) {
                openGrassCells++;
            }
            boolean border = false;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!zoneCells.contains(cell.relative(side))) {
                    border = true;
                    break;
                }
            }
            if (border) {
                Optional<ResourceLocation> deco = decorationAt(level, cell);
                if (deco.isPresent()) {
                    borderDecor.put(cell.immutable(), deco.get());
                    decoratedBorder.add(cell.immutable());
                }
            }
        }
        int borderRun = longestRun(decoratedBorder);
        Set<ResourceLocation> distinctDeco = new LinkedHashSet<>(borderDecor.values());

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
                        if (state.is(Blocks.WATER) || state.getFluidState().is(FluidTags.WATER)) {
                            waterSources++;
                        }
                        if (isWorkstation(state)) {
                            workstations++;
                        }
                        if (isSignOrLamp(state)) {
                            signsOrLamps++;
                        }
                        if (Enclosure.doorway(state)) {
                            gates++;
                        }
                    }
                }
            }
        }

        int sample = Math.max(1, scannedCells);
        int probeSample = Math.max(1, scannedProbe);
        int grazingCells = GrazingGround.grazeableCells(level, zone);
        Map<ResourceLocation, Integer> species = new LinkedHashMap<>(penSpeciesCounts(level, zone));
        if (!partitioned) {
            if (neighborSpecies != null) {
                neighborSpecies.forEach((id, count) -> species.merge(id, count, Integer::sum));
            }
        }
        int heads = species.values().stream().mapToInt(Integer::intValue).sum();
        int speciesKinds = species.size();
        int speciesMin = species.values().stream().mapToInt(Integer::intValue).min().orElse(0);
        double grazingPerHead = heads > 0 ? (double) grazingCells / heads : 0.0D;
        double shelteredRatio = scannedCells == 0 ? 0.0D : (double) shelteredCells / scannedCells;
        double openGrassRatio = scannedCells == 0 ? 0.0D : (double) openGrassCells / scannedCells;

        int feedStores = new FacilityFeedStore(level, zone).storagePositions().size();
        QualityFeedRule rule = facts == null ? QualityFeedRule.inactive() : facts.feedRule(zone.id());
        boolean premium = rule != null && rule.active();
        int premiumPens = premium ? 1 : 0;
        double premiumRatio = premium ? 1.0D : 0.0D;

        BuildingMetrics self = BuildingMetrics.builder()
            .metric("cells", scannedCells, sample)
            .metric("sheltered_cells", shelteredCells, sample)
            .metric("sheltered_ratio", shelteredRatio, sample)
            .metric("open_grass_cells", openGrassCells, sample)
            .metric("open_grass_ratio", openGrassRatio, sample)
            .metric("grazing_cells", grazingCells, sample)
            .metric("heads", heads, sample)
            .metric("grazing_area_per_head", grazingPerHead, sample)
            .metric("gates", gates, probeSample)
            .metric("water_sources", waterSources, probeSample)
            .metric("bee_hives", hives, probeSample)
            .metric("flower_cells", flowers, probeSample)
            .metric("compost_bins", composters, probeSample)
            .metric("workstations", workstations, probeSample)
            .metric("signs_or_lamps", signsOrLamps, probeSample)
            .metric("feed_stores", feedStores, probeSample)
            .metric("premium_feed_pens", premiumPens, 1)
            .metric("premium_feed_ratio", premiumRatio, 1)
            .metric("pen_species_kinds", speciesKinds, sample)
            .metric("pen_species_min", speciesMin, sample)
            .metric("border_deco_kinds", distinctDeco.size(), sample)
            .metric("border_deco_run", borderRun, sample)
            .build();
        return new Metrics(self, scannedCells, heads);
    }

    static Map<ResourceLocation, Integer> penSpeciesCounts(ServerLevel level, ZoneView zone) {
        Map<ResourceLocation, Integer> counts = new LinkedHashMap<>();
        Set<UUID> seen = new HashSet<>();
        for (Parcel parcel : PastureTargeting.penParcels(zone)) {
            for (Animal beast : level.getEntitiesOfClass(Animal.class,
                    PastureTargeting.bounds(level, zone, parcel),
                    animal -> animal.isAlive() && !animal.isRemoved())) {
                if (beast.getTags().contains(PastureContent.CLAIMED)) {
                    continue;
                }
                if (!PastureTargeting.contains(level, zone, parcel, WalkRoutes.feet(beast))) {
                    continue;
                }
                ResourceLocation species = PastureTargeting.speciesOf(beast);
                if (Livestock.named(species).isEmpty()) {
                    continue;
                }
                if (seen.add(beast.getUUID())) {
                    counts.merge(species, 1, Integer::sum);
                }
            }
        }
        return counts;
    }

    private static boolean grazeable(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).is(FeedTags.GRAZEABLE);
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
            if (state.is(BlockTags.FLOWERS) || state.is(BlockTags.LEAVES)
                    || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.AZALEA)
                    || state.is(Blocks.FLOWERING_AZALEA) || isSignOrLamp(state)) {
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
                for (Direction side : Direction.Plane.HORIZONTAL) {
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
            grade = Math.max(grade, HousingRooms.facilityLevel(level, cell, PastureContent.PASTURE));
        }
        return grade;
    }

    /** The box watched for cover, grazeable cells, decorations and probe facts around a pasture zone. */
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
        int limit = Math.min(maxBuild - 1, base.getY() + coverHeight);
        for (int y = base.getY() + 1; y <= limit; y++) {
            BlockPos at = new BlockPos(base.getX(), y, base.getZ());
            if (!level.isLoaded(at)) {
                break;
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
}
