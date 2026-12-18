package io.github.izakyl.folkways.vanilla.forestry;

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
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.Interests;
import io.github.izakyl.folkways.vanilla.output.FacilityEffectSources;
import java.util.Collection;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Samples the forestry metrics that drive the forestry building profile and publishes the stable evaluation to
 * FacilityEffects. Only the stand's trees, saplings, nursery cells and plan intensity are read; no tree age,
 * survival rate or trunk diameter is measured or kept.
 */
final class ForestryStyles {

    static final ResourceLocation PROFILE = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forestry");

    /** Mechanisms the current implementation can actually back. */
    static final Set<String> MECHANISMS = Set.of("M01", "M09", "M10", "M11", "M12", "M16", "M17", "M21");

    private static final Map<UUID, BuildingEvaluation> PUBLISHED = new ConcurrentHashMap<>();
    private static final FacilityEffectSource SOURCE = (facility, facilityType) -> {
        if (!ForestryContent.FORESTRY.equals(facilityType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(PUBLISHED.get(facility));
    };

    private final Map<UUID, ZoneStyle> styles = new LinkedHashMap<>();

    static FacilityEffectSource source() {
        return SOURCE;
    }

    static void installSource() {
        FacilityEffectSources.register(ForestryContent.FORESTRY, SOURCE);
    }

    static void publish(UUID facility, BuildingEvaluation evaluation) {
        PUBLISHED.put(facility, evaluation);
    }

    static void unpublish(UUID facility) {
        PUBLISHED.remove(facility);
    }

    static void clearPublished() {
        PUBLISHED.clear();
    }

    /** The metric snapshot one forestry sample produced. */
    record Metrics(BuildingMetrics self, int scannedCells, int treeCount, int speciesKinds, int nurseryCells,
            int saplingCount) {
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
        int latestGrade;
        int latestIntensity = -1;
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
        int intensity = zone.parcelSettings().isPresent(ForestryContent.INTENSITY)
            ? zone.parcelSettings().count(ForestryContent.INTENSITY) : 50;
        if (state.latestIntensity != intensity) {
            state.latestIntensity = intensity;
            state.dirty = true;
        }
        if (!state.dirty) {
            return;
        }
        Metrics metrics = measure(level, zone, bounds, sampling, profile);
        if (metrics.scannedCells() == 0) {
            return;
        }
        int grade = grade(level, zone);
        BuildingEvaluation raw = evaluate(profile, metrics.self(), grade, MECHANISMS);
        BuildingEvaluation accepted = state.stability.accept(raw);
        state.latestMetrics = metrics.self();
        state.latestGrade = grade;
        if (accepted != state.published) {
            state.published = accepted;
            publish(zone.id(), accepted);
        }
        state.dirty = accepted != raw;
    }

    /** Drops watches and published evaluations for zones that are no longer forestry zones of this colony. */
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
            return List.of(Line.text(Component.translatable("folkways.forestry.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return ForestryCardLines.lines(profile, state.published, state.latestMetrics, state.published.grade());
        }
        Reading reading = read(level, zone, grade(level, zone), MECHANISMS);
        return ForestryCardLines.lines(profile, reading.evaluation(), reading.metrics().self(), reading.grade());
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
        return evaluate(profile, self, BuildingMetrics.empty(), grade, mechanisms);
    }

    static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics self, BuildingMetrics linked,
            int grade, Collection<String> mechanisms) {
        BuildingInput input = BuildingInput.builder(grade).self(self).linked(linked).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(profile, input);
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        return measure(level, zone, bounds, sampling, profile);
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling,
            BuildingProfile profile) {
        ZoneParts parts = zone.parts();
        int scannedCells = 0;
        int standCells = 0;
        int nurseryCells = 0;
        int saplingCount = 0;
        int treeCount = 0;
        Set<BlockPos> seenLogs = new HashSet<>();
        Set<ResourceLocation> kinds = new LinkedHashSet<>();
        for (BlockPos cell : zone.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            scannedCells++;
            Optional<Parcel> owner = parts.parcelAt(cell);
            boolean nursery = owner.map(parcel -> ParcelRoles.FOREST_NURSERY.equals(parcel.role())
                || ParcelRoles.PLANT_NURSERY.equals(parcel.role())).orElse(false);
            if (nursery) {
                nurseryCells++;
            } else {
                standCells++;
            }
            BlockPos base = cell.above();
            if (level.isLoaded(base)) {
                BlockState standing = level.getBlockState(base);
                if (ForestryTrees.isSapling(standing)) {
                    saplingCount++;
                    kinds.add(ForestryTrees.canonical(BuiltInRegistries.BLOCK.getKey(standing.getBlock())));
                }
            }
            if (!nursery) {
                Optional<ForestryTrees.Trunk> trunk = ForestryTrees.trunk(level, cell);
                if (trunk.isPresent()) {
                    ForestryTrees.Trunk found = trunk.get();
                    if (found.cells().stream().noneMatch(seenLogs::contains)) {
                        seenLogs.addAll(found.cells());
                        treeCount++;
                        kinds.add(speciesOfLog(found.log()));
                    }
                }
            }
        }
        int intensity = zone.parcelSettings().isPresent(ForestryContent.INTENSITY)
            ? zone.parcelSettings().count(ForestryContent.INTENSITY) : 50;
        double intensityRatio = Math.clamp(intensity, 0, 100) / 100.0D;
        int sample = Math.max(1, scannedCells);
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("intensity_ratio", intensityRatio, 1)
            .metric("tree_count", treeCount, sample)
            .metric("species_kinds", kinds.size(), sample)
            .metric("sapling_count", saplingCount, sample)
            .metric("nursery_cells", nurseryCells, sample)
            .metric("stand_cells", standCells, sample)
            .build();
        return new Metrics(self, scannedCells, treeCount, kinds.size(), nurseryCells, saplingCount);
    }

    static ResourceLocation speciesOfLog(ResourceLocation log) {
        String path = log.getPath();
        if (path.startsWith("stripped_")) {
            path = path.substring("stripped_".length());
        }
        if (path.equals("mangrove_log")) {
            return ResourceLocation.fromNamespaceAndPath(log.getNamespace(), "mangrove_propagule");
        }
        if (path.endsWith("_log")) {
            return ResourceLocation.fromNamespaceAndPath(log.getNamespace(),
                path.substring(0, path.length() - "_log".length()) + "_sapling");
        }
        if (path.endsWith("_wood")) {
            return ResourceLocation.fromNamespaceAndPath(log.getNamespace(),
                path.substring(0, path.length() - "_wood".length()) + "_sapling");
        }
        return log;
    }

    static int grade(ServerLevel level, ZoneView zone) {
        int grade = 0;
        for (BlockPos cell : zone.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            grade = Math.max(grade, HousingRooms.facilityLevel(level, cell, ForestryContent.FORESTRY));
        }
        return grade;
    }

    /** The box watched for trunks, saplings and nursery cells around a forestry zone. */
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
