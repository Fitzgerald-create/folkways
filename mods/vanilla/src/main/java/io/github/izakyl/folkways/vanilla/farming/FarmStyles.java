package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.BuildingStability;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.building.effect.api.FacilitySubareaEvaluations;
import io.github.izakyl.folkways.vanilla.output.FacilityEffectSources;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.core.scenery.api.FacilitySceneryValue;
import io.github.izakyl.folkways.vanilla.output.FacilityCardSummary;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.TraitEffectText;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.street.api.StreetAdjacentBonuses;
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
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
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
    /** Per-subarea scenery of each zone's latest sample: own value and points added to the farm's area scenery. */
    private static final Map<UUID, Map<String, SubareaScenery>> SUBAREA_SCENERY = new ConcurrentHashMap<>();
    /** Per-subarea metrics of each zone's latest sample, so trait detail lines read without a rescan. */
    private static final Map<UUID, Map<String, BuildingMetrics>> SUBAREA_METRICS = new ConcurrentHashMap<>();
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
            .metric("pasture_neighbors", 0, 1)
            .metric("other_facilities", 0, 1)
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
        SUBAREA_SCENERY.remove(facility);
        SUBAREA_METRICS.remove(facility);
        FacilitySubareaEvaluations.clear(facility, FarmingContent.PLOT);
        FacilityScenerySources.remove(FarmingContent.PLOT, facility);
    }

    static void clearPublished() {
        PUBLISHED.clear();
        SUBAREA_SCENERY.clear();
        SUBAREA_METRICS.clear();
        FacilitySubareaEvaluations.reset();
        FacilityScenerySources.clearFamily(FarmingContent.PLOT);
    }

    /** The metric snapshot one farm sample produced. */
    record Metrics(BuildingMetrics self, int cropCells, int coveredCrops, int scannedCells, int hives, int flowers) {
    }

    /** One evaluated reading: the profile, metrics, level and evaluation. */
    record Reading(BuildingProfile profile, Metrics metrics, int grade, BuildingEvaluation evaluation) {
    }

    /** One farm sample's published facts, including what the farm events read each sweep. */
    record Observation(int grade, BuildingEvaluation evaluation, BuildingMetrics metrics,
            Map<String, BuildingEvaluation> subareas, List<Parcel> parcels,
            Map<String, FarmTraitMetrics.SubareaScan> scans, BuildingMetrics linked,
            int lamps, int fences, int litCrops, double baseScenery) {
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
        Map<String, BuildingEvaluation> latestSubareas = Map.of();
        FacilitySceneryValue.Reading latestScenery;
        Observation latestObservation;
        Map<String, Double> latestSceneryRaw;
        boolean latestSceneryKeyed;
        double latestEventScenery;
        long configRevision;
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

    /** Samples one zone when it has no state yet or its watch marked it changed, and returns its latest read. */
    void observe(ServerLevel level, ZoneView zone) {
        observe(level, zone, null, Neighborhood.NONE, null);
    }

    void observe(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        observe(level, zone, plans, neighborhood, null);
    }

    Observation observe(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood,
            FarmTraitState traits) {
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
            ZoneStyle created = new ZoneStyle(zone.id(), level.dimension(), sampling);
            created.configRevision = FarmEventConfig.revision();
            created.watch = BlockWatch.watch(level, BlockWatch.Shape.box(bounds),
                Interests.BLOCK_TYPE | Interests.CROP,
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
                    state.watch = BlockWatch.watch(level, BlockWatch.Shape.box(bounds),
                        Interests.BLOCK_TYPE | Interests.CROP,
                        changes -> existing.dirty = true);
                } else {
                    state.watch.reshape(BlockWatch.Shape.box(bounds));
                }
                state.remember(bounds);
                state.dirty = true;
            }
            if (state.configRevision != FarmEventConfig.revision()) {
                state.configRevision = FarmEventConfig.revision();
                state.dirty = true;
            }
        }
        int grade = grade(level, zone);
        if (!state.dirty && (state.latestObservation == null || grade == state.latestGrade)) {
            return state.latestObservation;
        }
        Neighborhood neighbors = neighborhood == null ? Neighborhood.NONE : neighborhood;
        long today = level.getDayTime() / 24000L;
        Sampled sampled = sample(level, zone, profile, grade, MECHANISMS, plans, neighbors, traits,
            state.published, today);
        if (sampled == null) {
            // Keep waiting for the plot's chunks to load; the previous result (if any) stays published.
            return state.latestObservation;
        }
        BuildingEvaluation raw = sampled.evaluation();
        BuildingEvaluation accepted = state.stability.accept(raw);
        state.latestMetrics = sampled.metrics();
        state.latestGrade = grade;
        state.latestSubareas = sampled.subareas();
        SUBAREA_METRICS.put(zone.id(), sampled.subareaMetrics());
        SceneryRaw scenery = sceneryRaw(accepted, sampled.subareas(),
            sampled.parcels(), sampled.scans(), plans, zone);
        state.latestSceneryRaw = scenery.raw();
        state.latestSceneryKeyed = scenery.keyed();
        state.latestScenery = sceneryOf(accepted, scenery.raw(), scenery.keyed(), state.latestEventScenery);
        SUBAREA_SCENERY.put(zone.id(), subareaScenery(sampled.subareas(), scenery.subareas()));
        state.latestObservation = new Observation(grade, accepted, sampled.metrics(), sampled.subareas(),
            sampled.parcels(), sampled.scans(), sampled.linked(), sampled.lamps(), sampled.fences(),
            sampled.litCrops(), FacilityScenerySources.ownScenery(total(scenery.raw())));
        FacilitySubareaEvaluations.replace(zone.id(), FarmingContent.PLOT, sampled.subareas());
        if (accepted != state.published) {
            state.published = accepted;
            publish(zone.id(), accepted);
        }
        FacilityScenerySources.publish(FarmingContent.PLOT, Set.of(), zone.id(), level.dimension(),
            FacilityScenerySources.anchor(zone.cells()), state.latestScenery.total());
        StreetAdjacentBonuses.changed();
        state.dirty = accepted != raw;
        return state.latestObservation;
    }

    /**
     * Republishes one farm's scenery with the day's event scenery added. The event scenery rides as its own keyed
     * source above the farm's own static scenery, still under the unified SCENERY ceiling, so adjacent roads read it
     * through the same unified publish and the detail shell names it.
     */
    void updateEventScenery(ServerLevel level, ZoneView zone, double eventScenery) {
        ZoneStyle state = styles.get(zone.id());
        if (state == null || state.published == null || state.latestSceneryRaw == null
                || !state.dimension.equals(level.dimension())) {
            return;
        }
        double value = Math.max(0.0D, eventScenery);
        if (Math.abs(value - state.latestEventScenery) < 1.0E-9D) {
            return;
        }
        state.latestEventScenery = value;
        state.latestScenery = sceneryOf(state.published, state.latestSceneryRaw, state.latestSceneryKeyed,
            value);
        FacilityScenerySources.publish(FarmingContent.PLOT, Set.of(), zone.id(), level.dimension(),
            FacilityScenerySources.anchor(zone.cells()), state.latestScenery.total());
        StreetAdjacentBonuses.changed();
    }

    private record Base(Map<String, BuildingMetrics.Sample> values, int cropCells, int coveredCrops,
            int scannedCells, int hives, int flowers, int growingCells, int lamps, int fences, int litCrops) {
    }

    private record Sampled(BuildingMetrics metrics, int cropCells, int coveredCrops, int scannedCells, int hives,
            int flowers, BuildingEvaluation evaluation, Map<String, BuildingEvaluation> subareas,
            Map<String, BuildingMetrics> subareaMetrics, List<Parcel> parcels,
            Map<String, FarmTraitMetrics.SubareaScan> scans, BuildingMetrics linked,
            int lamps, int fences, int litCrops) {
    }

    /**
     * One full sample of a farm: the area scan, every explicit subarea's own scan and evaluation, the day
     * settlement of the persisted trait state, and the area evaluation with the new area metrics merged in.
     */
    private static Sampled sample(ServerLevel level, ZoneView zone, BuildingProfile profile, int grade,
            Collection<String> mechanisms, FarmPlans plans, Neighborhood neighborhood, FarmTraitState traits,
            BuildingEvaluation known, long today) {
        BuildingProfile.Sampling sampling = profile.sampling();
        BoundingBox bounds = bounds(level, zone, sampling);
        int reach = Math.max(0, Math.min(8,
            profile == null ? 2 : profile.intParameter("irrigation_reach", 2)));
        if (known != null) {
            int bonus = (int) Math.round(Math.max(0.0D,
                FacilityEffects.atFacility(known).applied(FacilityEffectKeys.IRRIGATION_REACH)));
            reach = Math.max(0, Math.min(8, reach + bonus));
        }
        int irrigationReach = reach;
        int lightMin = Math.max(0, Math.min(15, profile == null ? 8 : profile.intParameter("light_min", 8)));
        Base base = scanBase(level, zone, bounds, sampling, profile, plans, irrigationReach);
        if (base.scannedCells() == 0) {
            return null;
        }
        long now = level.getGameTime();
        List<Parcel> parcels = zone.parts().explicitParcels();
        Map<String, FarmTraitMetrics.SubareaScan> scans = new LinkedHashMap<>();
        Map<String, Boolean> warm = new LinkedHashMap<>();
        for (Parcel parcel : parcels) {
            if (traits != null) {
                traits.ensureSubarea(parcel.id(), today);
            }
            FarmTraitMetrics.SubareaScan scan = FarmTraitMetrics.subarea(level, parcel, irrigationReach, lightMin,
                sampling.coverHeight());
            scans.put(parcel.id(), scan);
            warm.put(parcel.id(), scan.warm);
        }
        if (traits != null) {
            traits.settleDay(today, now, base.growingCells() >= 64, warm);
        }
        Map<String, BuildingEvaluation> subareas = new LinkedHashMap<>();
        Map<String, BuildingMetrics> subareaMetrics = new LinkedHashMap<>();
        for (FarmTraitMetrics.SubareaScan scan : scans.values()) {
            String id = scan.parcel.id();
            int ageDays = traits == null ? 0 : traits.ageDays(id, today);
            boolean warmSteady = traits == null ? scan.warm : traits.warmSteady(id, now, scan.warm);
            BuildingMetrics own = scan.metrics(ageDays, warmSteady);
            subareaMetrics.put(id, own);
            BuildingInput input = BuildingInput.builder(grade).self(own).mechanisms(mechanisms).build();
            subareas.put(id, BuildingEvaluator.evaluateSubarea(profile, input));
        }
        Map<String, BuildingMetrics.Sample> all = new LinkedHashMap<>(base.values());
        all.putAll(FarmTraitMetrics.area(level, zone, profile, parcels, subareas, scans, traits));
        BuildingMetrics self = FarmTraitMetrics.build(all);
        BuildingMetrics linked = neighborhood.linked(level, zone, profile);
        if (linked == null) {
            linked = Neighborhood.NONE.linked(level, zone, profile);
        }
        BuildingEvaluation evaluation = evaluate(profile, self, linked, grade, mechanisms);
        return new Sampled(self, base.cropCells(), base.coveredCrops(), base.scannedCells(), base.hives(),
            base.flowers(), evaluation, subareas, subareaMetrics, parcels, scans, linked, base.lamps(),
            base.fences(), base.litCrops());
    }

    /** One subarea's own scenery value and the points it adds to the farm area's own scenery sources. */
    record SubareaScenery(double own, double farmBonus) {

        SubareaScenery {
            own = finiteNonNegative(own);
            farmBonus = finiteNonNegative(farmBonus);
        }

        private static double finiteNonNegative(double value) {
            return Double.isFinite(value) && value > 0.0D ? value : 0.0D;
        }
    }

    private record SceneryRaw(Map<String, Double> raw, boolean keyed, Map<String, Double> subareas) {
    }

    /**
     * The farm's own scenery sources: the area evaluation's scenery effects, every subarea evaluation's scenery
     * effects, one point per qualifying homestead subarea and each parcel's configured crop-plan scenery. Every
     * parcel of the zone — explicit or the implicit default — counts its plan once. The points each subarea
     * contributes to these sources are kept beside the total, so a subarea's panel can show its own scenery and the
     * bonus it gives the farm without recounting anything.
     */
    private static SceneryRaw sceneryRaw(BuildingEvaluation area, Map<String, BuildingEvaluation> subareas,
            List<Parcel> parcels, Map<String, FarmTraitMetrics.SubareaScan> scans, FarmPlans plans, ZoneView zone) {
        Map<String, Double> raw = new LinkedHashMap<>();
        Map<String, Double> bySubarea = new LinkedHashMap<>();
        boolean keyed = collectScenery(area, raw);
        for (Map.Entry<String, BuildingEvaluation> entry : subareas.entrySet()) {
            Map<String, Double> own = new LinkedHashMap<>();
            keyed |= collectScenery(entry.getValue(), own);
            for (Map.Entry<String, Double> source : own.entrySet()) {
                raw.merge(source.getKey(), source.getValue(), Double::sum);
            }
            double points = total(own);
            if (points > 0.0D) {
                bySubarea.merge(entry.getKey(), points, Double::sum);
            }
        }
        ResourceLocation homesteadId =
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.homestead");
        for (Parcel parcel : parcels) {
            if (parcel.kind().filter(homesteadId::equals).isEmpty()) {
                continue;
            }
            FarmTraitMetrics.SubareaScan scan = scans.get(parcel.id());
            if (scan != null && scan.coveredCrops >= 1 && scan.ownWorkstations >= 1
                    && scan.ownContainers >= 1 && scan.ownSigns >= 1) {
                raw.merge("folkways.subarea.state.farm.homestead", 1.0D, Double::sum);
                bySubarea.merge(parcel.id(), 1.0D, Double::sum);
                keyed = true;
            }
        }
        if (plans != null && zone != null) {
            for (Parcel parcel : zone.parts().parcels()) {
                if (!FarmPlans.farmParcel(parcel)) {
                    continue;
                }
                CropPlan plan = FarmPlans.resolve(plans, zone.id(), zone, parcel);
                double points = FarmCropPlanEffects.scenery(plan.kind());
                if (points > 0.0D) {
                    raw.merge("folkways.crop_plan." + plan.kind().name().toLowerCase(java.util.Locale.ROOT),
                        points, Double::sum);
                    bySubarea.merge(parcel.id(), points, Double::sum);
                    keyed = true;
                }
            }
        }
        return new SceneryRaw(raw, keyed, bySubarea);
    }

    /** Each subarea's own scenery value from its evaluation and the points it adds to the area scenery. */
    private static Map<String, SubareaScenery> subareaScenery(Map<String, BuildingEvaluation> subareas,
            Map<String, Double> bySubarea) {
        Map<String, SubareaScenery> out = new LinkedHashMap<>();
        for (Map.Entry<String, BuildingEvaluation> entry : subareas.entrySet()) {
            double own = FacilityScenerySources.ownScenery(entry.getValue());
            double bonus = bySubarea.getOrDefault(entry.getKey(), 0.0D);
            out.put(entry.getKey(), new SubareaScenery(own, bonus));
        }
        return Map.copyOf(out);
    }

    /** The farm's own scenery under the one SCENERY ceiling, with the day's event scenery as its own source. */
    private static FacilitySceneryValue.Reading sceneryOf(BuildingEvaluation area, Map<String, Double> raw,
            boolean keyed, double eventScenery) {
        double extra = Math.max(0.0D, eventScenery);
        if (extra <= 0.0D) {
            return keyed ? FacilitySceneryValue.of(FacilityScenerySources.ownScenery(total(raw)), raw)
                : FacilitySceneryValue.of(area);
        }
        Map<String, Double> withEvent = new LinkedHashMap<>(raw);
        withEvent.put("folkways.farm.event", extra);
        return FacilitySceneryValue.of(FacilityScenerySources.ownScenery(total(withEvent)), withEvent);
    }

    private static double total(Map<String, Double> raw) {
        double sum = 0.0D;
        for (double points : raw.values()) {
            sum += points;
        }
        return sum;
    }

    private static boolean collectScenery(BuildingEvaluation evaluation, Map<String, Double> raw) {
        boolean keyed = false;
        for (BuildingEvaluation.Contribution contribution : evaluation.contributions()) {
            BuildingEffect effect = contribution.effect();
            if (!FacilityEffectKeys.SCENERY.equals(effect.stat())) {
                continue;
            }
            FacilityEffectKeys.validate(effect);
            keyed = true;
            if (effect.operation() == BuildingEffect.Operation.ADD) {
                raw.merge(contribution.sourceId(), effect.value(), Double::sum);
            }
        }
        return keyed;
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

    /**
     * The short upgrade read of a farm zone for the view from above's card: its level, its current mainline and the
     * space criteria the next level lacks. It reads the same evaluation the farm's own card does and never fails the
     * caller when the space has not been surveyed yet.
     */
    Optional<HoldingKind.Upgrade> upgrade(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood,
            FarmTraitState traits) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return Optional.empty();
        }
        BuildingEvaluation evaluation;
        int grade;
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            evaluation = state.published;
            grade = state.published.grade();
        } else {
            Reading reading = read(level, zone, profile, grade(level, zone), MECHANISMS, plans,
                neighborhood == null ? Neighborhood.NONE : neighborhood, traits);
            evaluation = reading.evaluation();
            grade = reading.grade();
        }
        Component mainline = mainline(profile, evaluation.style());
        Optional<HousingRooms.Cached> space = farmSpace(level, zone);
        if (space.isEmpty()) {
            return Optional.of(new HoldingKind.Upgrade(grade, mainline, false, false, List.of()));
        }
        HousingRooms.Cached found = space.get();
        int tier = found.room().grade().tier;
        OptionalInt nextTier = HousingRooms.nextLevelTier(tier);
        List<HousingRooms.Shortfall> shortfalls = nextTier.isPresent()
            ? HousingRooms.shortfalls(found.criteria(), nextTier.getAsInt()) : List.of();
        return Optional.of(new HoldingKind.Upgrade(found.room().grade().level(), mainline, true, nextTier.isEmpty(),
            shortfalls));
    }

    /** The mainline line of a farm evaluation, in the same words as the farm's own card. */
    private static Component mainline(BuildingProfile profile, BuildingEvaluation.Axis style) {
        return switch (style.status()) {
            case MATCHED -> Component.translatable("folkways.farm.card.style_active",
                FarmCardLines.name(profile, style.matched().orElseThrow()));
            case UNDETERMINED -> Component.translatable("folkways.farm.card.style_undetermined");
            case CONFLICT -> Component.translatable("folkways.farm.card.style_conflict",
                joinNames(profile, style.candidates()));
        };
    }

    private static Component joinNames(BuildingProfile profile, List<String> ids) {
        MutableComponent joined = Component.empty();
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                joined.append(Component.translatable("folkways.farm.card.separator"));
            }
            joined.append(FarmCardLines.name(profile, ids.get(index)));
        }
        return joined;
    }

    /** The highest graded farm space covering the zone's ground, whose criteria scores earn its grade. */
    private static Optional<HousingRooms.Cached> farmSpace(ServerLevel level, ZoneView zone) {
        HousingRooms.Cached best = null;
        for (BlockPos cell : zone.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            Optional<HousingRooms.Cached> found = HousingRooms.facilitySpace(level, cell, FarmingContent.PLOT);
            if (found.isPresent() && (best == null
                    || found.get().room().grade().tier > best.room().grade().tier)) {
                best = found.get();
            }
        }
        return Optional.ofNullable(best);
    }

    /** The card lines for a farm zone, sampled on demand when no sweep has run yet. */
    List<Line> lines(ServerLevel level, ZoneView zone) {
        return lines(level, zone, null, Neighborhood.NONE, null);
    }

    List<Line> lines(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        return lines(level, zone, plans, neighborhood, null);
    }

    List<Line> lines(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood,
            FarmTraitState traits) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return List.of(Line.text(Component.translatable("folkways.farm.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return FarmCardLines.lines(profile, state.published, state.latestMetrics, state.published.grade());
        }
        Reading reading = read(level, zone, profile, grade(level, zone), MECHANISMS, plans, neighborhood, traits);
        return FarmCardLines.lines(profile, reading.evaluation(), reading.metrics().self(), reading.grade());
    }

    /** The panel lines for a farm zone: its unlocked traits and merged effects only, sampled on demand. */
    List<Line> panelLines(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        return panelLines(level, zone, plans, neighborhood, null);
    }

    List<Line> panelLines(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood,
            FarmTraitState traits) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return List.of(Line.text(Component.translatable("folkways.farm.card.unavailable")));
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.dimension.equals(level.dimension())) {
            return FarmCardLines.panelLines(profile, state.published);
        }
        Reading reading = read(level, zone, profile, grade(level, zone), MECHANISMS, plans, neighborhood, traits);
        return FarmCardLines.panelLines(profile, reading.evaluation());
    }

    /**
     * The one compact scenery line this facility's panel shows: its own scenery value, the same one the unified
     * SCENERY publish registers, with the hover that names its sources and the surrounding and regional 0-100
     * readings. A value that cannot be read at all shows the dash rather than a false zero.
     */
    Line scenery(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        return scenery(level, zone, plans, neighborhood, null);
    }

    Line scenery(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood,
            FarmTraitState traits) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        FacilitySceneryValue.Reading reading = sceneryReading(level, zone, profile, plans, neighborhood, traits);
        return reading == null
            ? FacilityCardSummary.unreadableSceneryLine()
            : FacilityCardSummary.sceneryLine(profile, reading, level, zone.cells());
    }

    /** What this facility adds to the unified detail shell: its own scenery value and the sources it is made of. */
    FacilityDetail sceneryDetail(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood) {
        return sceneryDetail(level, zone, plans, neighborhood, null);
    }

    FacilityDetail sceneryDetail(ServerLevel level, ZoneView zone, FarmPlans plans, Neighborhood neighborhood,
            FarmTraitState traits) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        FacilitySceneryValue.Reading reading = sceneryReading(level, zone, profile, plans, neighborhood, traits);
        return reading == null
            ? FacilityCardSummary.unreadableSceneryDetail()
            : FacilityCardSummary.sceneryDetail(profile, reading);
    }

    /** The scenery reading the panel and the detail show, or null when it cannot be read at all. */
    private FacilitySceneryValue.Reading sceneryReading(ServerLevel level, ZoneView zone, BuildingProfile profile,
            FarmPlans plans, Neighborhood neighborhood, FarmTraitState traits) {
        if (profile == null || zone.cells().isEmpty() || zone.cells().stream().noneMatch(level::isLoaded)) {
            return null;
        }
        ZoneStyle state = styles.get(zone.id());
        if (state != null && state.published != null && state.latestMetrics != null
                && state.latestScenery != null && state.dimension.equals(level.dimension())) {
            return state.latestScenery;
        }
        try {
            long today = level.getDayTime() / 24000L;
            Sampled sampled = sample(level, zone, profile, grade(level, zone), MECHANISMS, plans,
                neighborhood == null ? Neighborhood.NONE : neighborhood, traits, null, today);
            if (sampled == null) {
                return null;
            }
            SceneryRaw raw = sceneryRaw(sampled.evaluation(), sampled.subareas(),
                sampled.parcels(), sampled.scans(), plans, zone);
            return sceneryOf(sampled.evaluation(), raw.raw(), raw.keyed(), FarmEventEffects.scenery(zone.id()));
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        return read(level, zone, profile, grade, mechanisms, null, Neighborhood.NONE, null);
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms,
            FarmPlans plans, Neighborhood neighborhood) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        return read(level, zone, profile, grade, mechanisms, plans,
            neighborhood == null ? Neighborhood.NONE : neighborhood, null);
    }

    private static Reading read(ServerLevel level, ZoneView zone, BuildingProfile profile, int grade,
            Collection<String> mechanisms, FarmPlans plans, Neighborhood neighborhood, FarmTraitState traits) {
        long today = level.getDayTime() / 24000L;
        Sampled sampled = sample(level, zone, profile, grade, mechanisms, plans,
            neighborhood == null ? Neighborhood.NONE : neighborhood, traits, null, today);
        if (sampled == null) {
            BuildingMetrics empty = BuildingMetrics.empty();
            return new Reading(profile, new Metrics(empty, 0, 0, 0, 0, 0), grade,
                evaluate(profile, empty, grade, mechanisms));
        }
        Metrics metrics = new Metrics(sampled.metrics(), sampled.cropCells(), sampled.coveredCrops(),
            sampled.scannedCells(), sampled.hives(), sampled.flowers());
        return new Reading(profile, metrics, grade, sampled.evaluation());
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

    private static Base scanBase(ServerLevel level, ZoneView zone, BoundingBox bounds,
            BuildingProfile.Sampling sampling, BuildingProfile profile, FarmPlans plans, int irrigationReach) {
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
        int growingCells = 0;
        Set<ResourceLocation> growingKinds = new LinkedHashSet<>();
        int pathCells = 0;
        int hydrated = 0;
        int irrigated = 0;
        int lit = 0;
        int litCrops = 0;
        int lamps = 0;
        int fences = 0;
        int eventLightMin = Math.max(0, Math.min(15,
            FarmEventConfig.current().params("C-20").integer("light_min", 8)));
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
            if (isLamp(baseState) || isLamp(groundState)) {
                lamps++;
            }
            if (isFence(baseState) || isFence(groundState)) {
                fences++;
            }
            Optional<ResourceLocation> kind = kindOf(baseState);
            if (kind.isEmpty()) {
                continue;
            }
            cropCells++;
            cropGrounds.add(ground.immutable());
            ownKinds.add(kind.get());
            parcelKinds.computeIfAbsent(ownerId, ignored -> new LinkedHashSet<>()).add(kind.get());
            cropKindAt.put(ground.immutable(), kind.get());
            if (growing(baseState)) {
                growingCells++;
                growingKinds.add(kind.get());
            }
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
            // The lamp-night event reads the light the crop actually receives now: block light and sky light after
            // the night sky darkening, so unlit crops do not count after dusk.
            if (level.getMaxLocalRawBrightness(base) >= eventLightMin) {
                litCrops++;
            }
            minLight = Math.min(minLight, brightness);
        }
        // Planned crops of this farm's own parcels count as kinds; a mixed parcel counts only crops a cell gets.
        for (int index = 0; index < parcelPlans.size(); index++) {
            CropPlan plan = parcelPlans.get(index);
            if (plan.kind() == CropPlan.Kind.MIX_STRIPES || plan.kind() == CropPlan.Kind.MIX_CHECKER) {
                ownKinds.addAll(plan.assignedCrops(farmParcels.get(index).cells()));
            } else {
                ownKinds.addAll(plan.grownCrops());
            }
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

        Map<String, BuildingMetrics.Sample> values = new LinkedHashMap<>();
        values.put("crop_cells", new BuildingMetrics.Sample(cropCells, scannedCells));
        values.put("canopy_ratio", new BuildingMetrics.Sample(canopyRatio, cropCells));
        values.put("bee_hives", new BuildingMetrics.Sample(hives, scannedProbe));
        values.put("flower_cells", new BuildingMetrics.Sample(flowers, scannedProbe));
        values.put("crop_coverage", new BuildingMetrics.Sample(cropCoverage, scannedCells));
        values.put("contiguous_cells", new BuildingMetrics.Sample(contiguous, scannedCells));
        values.put("path_cells", new BuildingMetrics.Sample(pathCells, scannedCells));
        values.put("hydration_ratio", new BuildingMetrics.Sample(hydrationRatio, cropCells));
        values.put("irrigation_coverage", new BuildingMetrics.Sample(irrigationCoverage, cropCells));
        values.put("light_coverage", new BuildingMetrics.Sample(lightCoverage, cropCells));
        values.put("light_level", new BuildingMetrics.Sample(lightLevel, cropCells));
        values.put("compost_bins", new BuildingMetrics.Sample(composters, scannedProbe));
        values.put("crop_kinds", new BuildingMetrics.Sample(kinds.size(), Math.max(1, scannedCells)));
        values.put("growing_crop_kinds", new BuildingMetrics.Sample(growingKinds.size(), Math.max(1, scannedCells)));
        values.put("seed_storage", new BuildingMetrics.Sample(containers, scannedProbe));
        values.put("seed_beds", new BuildingMetrics.Sample(seedBeds, scannedCells));
        values.put("crop_beds", new BuildingMetrics.Sample(cropBeds, scannedCells));
        values.put("fallow_beds", new BuildingMetrics.Sample(fallowBeds, scannedCells));
        values.put("intercrop_kinds", new BuildingMetrics.Sample(intercrop, Math.max(1, scannedCells)));
        values.put("heat_sources", new BuildingMetrics.Sample(heat, scannedProbe));
        values.put("water_sources", new BuildingMetrics.Sample(waterSources, scannedProbe));
        values.put("workstations", new BuildingMetrics.Sample(workstations, scannedProbe));
        values.put("signs_or_lamps", new BuildingMetrics.Sample(signsOrLamps, scannedProbe));
        values.put("hay_storage", new BuildingMetrics.Sample(hay, scannedProbe));
        values.put("containers", new BuildingMetrics.Sample(containers, scannedProbe));
        values.put("sheltered_cells", new BuildingMetrics.Sample(coveredCrops, cropCells));
        values.put("border_deco_kinds", new BuildingMetrics.Sample(distinctDeco.size(), Math.max(1, scannedCells)));
        values.put("border_deco_run", new BuildingMetrics.Sample(borderRun, Math.max(1, scannedCells)));
        return new Base(values, cropCells, coveredCrops, scannedCells, hives, flowers, growingCells,
            lamps, fences, litCrops);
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
                parcelActive.addAll(plan.assignedCrops(parcel.cells()));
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

    static int contiguousCells(Set<BlockPos> cropGrounds) {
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

    static boolean nearWater(ServerLevel level, BlockPos ground, int reach) {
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

    static Optional<ResourceLocation> decorationAt(ServerLevel level, BlockPos cell) {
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

    static int longestRun(Set<BlockPos> cells) {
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

    /**
     * The crop cells of a farm zone that receive at least {@code minimum} light right now, counting block light and
     * sky light after the night sky darkening. Read at the moment it is needed instead of from the last sample, so
     * a standing field follows dusk and dawn without a block change.
     */
    static int litCrops(ServerLevel level, ZoneView zone, int minimum) {
        int lit = 0;
        for (BlockPos ground : zone.cells()) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            BlockPos base = ground.above();
            if (!level.isLoaded(base)) {
                continue;
            }
            if (kindOf(level.getBlockState(base)).isPresent()
                    && level.getMaxLocalRawBrightness(base) >= minimum) {
                lit++;
            }
        }
        return lit;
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

    /** Whether a standing crop is still growing: not yet ripe, or a young tree, cane, cactus or berry bush. */
    static boolean growing(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof CropBlock crop) {
            return !crop.isMaxAge(state);
        }
        if (block instanceof StemBlock) {
            return true;
        }
        if (block instanceof AttachedStemBlock) {
            return false;
        }
        if (state.is(Blocks.SWEET_BERRY_BUSH)) {
            return state.getValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE) < 3;
        }
        if (state.is(Blocks.NETHER_WART)) {
            return state.getValue(net.minecraft.world.level.block.NetherWartBlock.AGE) < 3;
        }
        if (state.is(Blocks.COCOA)) {
            return state.getValue(net.minecraft.world.level.block.CocoaBlock.AGE) < 2;
        }
        return crop(state);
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

    static boolean isPath(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.DIRT_PATH || block == Blocks.GRAVEL || block == Blocks.COBBLESTONE
            || block == Blocks.STONE_BRICKS || block == Blocks.BRICKS || state.is(BlockTags.PLANKS);
    }

    static boolean isHeat(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.CAMPFIRE || block == Blocks.SOUL_CAMPFIRE || block == Blocks.LAVA
            || block == Blocks.MAGMA_BLOCK || block == Blocks.FURNACE || block == Blocks.BLAST_FURNACE
            || block == Blocks.SMOKER;
    }

    static boolean isContainer(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block == Blocks.BARREL
            || block instanceof BarrelBlock;
    }

    static boolean isWorkstation(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.CRAFTING_TABLE || block == Blocks.SMITHING_TABLE || block == Blocks.STONECUTTER
            || block == Blocks.LOOM || block == Blocks.CARTOGRAPHY_TABLE || block == Blocks.FLETCHING_TABLE
            || block == Blocks.GRINDSTONE || block == Blocks.ANVIL || block == Blocks.CHIPPED_ANVIL
            || block == Blocks.DAMAGED_ANVIL;
    }

    static boolean isSignOrLamp(BlockState state) {
        Block block = state.getBlock();
        return block instanceof SignBlock || block == Blocks.LANTERN || block == Blocks.SOUL_LANTERN
            || block == Blocks.TORCH || block == Blocks.WALL_TORCH || block == Blocks.SOUL_TORCH
            || block == Blocks.SOUL_WALL_TORCH || state.is(BlockTags.CANDLES);
    }

    /** A lamp only: torches, lanterns and candles count for the night-watch events; signs do not. */
    static boolean isLamp(BlockState state) {
        Block block = state.getBlock();
        return !(block instanceof SignBlock) && (block == Blocks.LANTERN || block == Blocks.SOUL_LANTERN
            || block == Blocks.TORCH || block == Blocks.WALL_TORCH || block == Blocks.SOUL_TORCH
            || block == Blocks.SOUL_WALL_TORCH || state.is(BlockTags.CANDLES) || block == Blocks.CANDLE);
    }

    /** Fences and fence gates, the farm's enclosure segments. */
    static boolean isFence(BlockState state) {
        return state.is(BlockTags.FENCES) || state.is(BlockTags.FENCE_GATES);
    }

    static boolean canopy(ServerLevel level, BlockPos base, int coverHeight) {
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

    /** One displayed trait chain of a subarea: its highest active node, that node's tier and the chain length. */
    record TraitRow(String chain, String node, int tier, int total) {
    }

    /**
     * The read-only trait summary of one subarea: its current style, displayed chains, locked chains, the merged
     * effects its unlocked traits give and the condition lines of its next locked tiers.
     */
    record SubareaTraits(String subarea, Optional<String> style, List<TraitRow> traits, int locked,
            Optional<String> next, Optional<SubareaScenery> scenery, List<TraitEffectText.Effect> effects,
            List<Line> lockedLines) {
    }

    /**
     * The current trait summary of one subarea of a farm, read from its latest published subarea evaluation: each
     * chain shows only its highest active tier, an unlocked chain shows nothing, counts as locked and tells which
     * tier comes next with the condition it still fails. Real-time and never stored.
     */
    static Optional<SubareaTraits> subareaTraits(UUID zone, String parcelId) {
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null || zone == null || parcelId == null) {
            return Optional.empty();
        }
        BuildingEvaluation evaluation = FacilityEffects.subareaEvaluation(zone, FarmingContent.PLOT, parcelId)
            .orElse(null);
        if (evaluation == null) {
            return Optional.empty();
        }
        String style = evaluation.style().status() == BuildingEvaluation.AxisStatus.MATCHED
            ? evaluation.style().matched().orElse(null) : null;
        List<TraitRow> rows = new ArrayList<>();
        List<String> activeNodes = new ArrayList<>();
        List<Line> lockedLines = new ArrayList<>();
        BuildingMetrics metrics = SUBAREA_METRICS.getOrDefault(zone, Map.of())
            .getOrDefault(parcelId, BuildingMetrics.empty());
        int locked = 0;
        String next = null;
        if (style != null) {
            for (BuildingProfile.Chain chain : profile.chains()) {
                if (!chain.panel().equals(style)) {
                    continue;
                }
                String bestNode = null;
                int bestTier = 0;
                int nextStep = -1;
                for (int i = 0; i < chain.steps().size(); i++) {
                    String node = chain.steps().get(i);
                    boolean active = evaluation.entry(node)
                        .map(entry -> entry.status() == BuildingEvaluation.EntryStatus.ACTIVE).orElse(false);
                    if (active) {
                        bestNode = node;
                        bestTier = i + 1;
                        activeNodes.add(node);
                    } else if (nextStep < 0) {
                        nextStep = i;
                    }
                }
                if (bestNode != null) {
                    rows.add(new TraitRow(chain.id(), bestNode, bestTier, chain.steps().size()));
                } else {
                    locked++;
                    if (next == null) {
                        next = chain.steps().getFirst();
                    }
                }
                if (nextStep >= 0) {
                    lockedLines.add(Line.text(FarmCardLines.lockedTier(profile, chain.steps().get(nextStep),
                        nextStep + 1, chain.steps().size(), metrics)));
                }
            }
        }
        List<TraitEffectText.Effect> effects = activeNodes.isEmpty() ? List.of()
            : TraitEffectText.effects(FacilityEffects.traitLedger(evaluation, activeNodes));
        SubareaScenery scenery = SUBAREA_SCENERY.getOrDefault(zone, Map.of()).get(parcelId);
        if (scenery == null) {
            scenery = new SubareaScenery(FacilityScenerySources.ownScenery(evaluation), 0.0D);
        }
        return Optional.of(new SubareaTraits(parcelId, Optional.ofNullable(style), List.copyOf(rows), locked,
            Optional.ofNullable(next), Optional.of(scenery), effects, List.copyOf(lockedLines)));
    }
}
