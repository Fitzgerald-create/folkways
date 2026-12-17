package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.BuildingStability;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.core.world.api.Interests;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Samples the farm metrics that drive the farm building profile and publishes the stable evaluation to
 * {@link FacilityEffects}. Metrics are only rescanned when the block watch reports a type change (or a chunk
 * reload), while style switches wait for the profile's stable sample window.
 */
final class FarmStyles {

    static final ResourceLocation PROFILE = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");

    /** Mechanisms the current implementation can actually back; W14 adds M03 and the remaining farm entries. */
    static final Set<String> MECHANISMS = Set.of("M01", "M16", "M21");

    private static final Map<UUID, BuildingEvaluation> PUBLISHED = new ConcurrentHashMap<>();
    private static final FacilityEffectSource SOURCE = (facility, facilityType) -> {
        if (!FarmingContent.PLOT.equals(facilityType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(PUBLISHED.get(facility));
    };

    private final Map<UUID, ZoneStyle> styles = new LinkedHashMap<>();

    static FacilityEffectSource source() {
        return SOURCE;
    }

    static void installSource() {
        FacilityEffects.source(SOURCE);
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
        Metrics metrics = measure(level, zone, bounds, sampling);
        if (metrics.scannedCells() == 0) {
            // Keep waiting for the plot's chunks to load; the previous result (if any) stays published.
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
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return List.of(Line.text(Component.translatable("folkways.farm.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return FarmCardLines.lines(profile, state.published, state.latestMetrics, state.published.grade());
        }
        Reading reading = read(level, zone, profile, grade(level, zone), MECHANISMS);
        return FarmCardLines.lines(profile, reading.evaluation(), reading.metrics().self(), reading.grade());
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        return read(level, zone, profile, grade, mechanisms);
    }

    private static Reading read(ServerLevel level, ZoneView zone, BuildingProfile profile, int grade,
            Collection<String> mechanisms) {
        Metrics metrics = measure(level, zone, bounds(level, zone, profile.sampling()), profile.sampling());
        BuildingEvaluation evaluation = evaluate(profile, metrics.self(), grade, mechanisms);
        return new Reading(profile, metrics, grade, evaluation);
    }

    static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics self, int grade,
            Collection<String> mechanisms) {
        BuildingInput input = BuildingInput.builder(grade).self(self).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(profile, input);
    }

    static Metrics measure(ServerLevel level, ZoneView zone, BoundingBox bounds, BuildingProfile.Sampling sampling) {
        int scannedCells = 0;
        int cropCells = 0;
        int coveredCrops = 0;
        for (BlockPos ground : zone.cells()) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            BlockPos base = ground.above();
            if (!level.isLoaded(base)) {
                continue;
            }
            scannedCells++;
            if (!crop(level.getBlockState(base))) {
                continue;
            }
            cropCells++;
            if (canopy(level, base, sampling.coverHeight())) {
                coveredCrops++;
            }
        }
        int hives = 0;
        int flowers = 0;
        int scannedProbe = 0;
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
                    }
                }
            }
        }
        double canopyRatio = cropCells == 0 ? 0.0D : (double) coveredCrops / cropCells;
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("crop_cells", cropCells, scannedCells)
            .metric("canopy_ratio", canopyRatio, cropCells)
            .metric("bee_hives", hives, scannedProbe)
            .metric("flower_cells", flowers, scannedProbe)
            .build();
        return new Metrics(self, cropCells, coveredCrops, scannedCells, hives, flowers);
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
