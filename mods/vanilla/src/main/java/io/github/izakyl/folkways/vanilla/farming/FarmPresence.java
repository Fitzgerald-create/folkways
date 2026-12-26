package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.FieldFence;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.api.LooseGoods;
import io.github.izakyl.folkways.core.colony.api.Sweep;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelCropPlans;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.core.world.api.Loaded;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.compost.SeedReserves;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryCard;
import io.github.izakyl.folkways.vanilla.output.FacilityProductionDays;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import io.github.izakyl.folkways.vanilla.world.GeometryCache;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

public final class FarmPresence implements HoldingKind {

    private static final String TAG_MADE = "made";
    private static final String TAG_PLANS = "plans";
    private static final String TAG_TRAITS = "traits";
    private static final String TAG_EVENTS = "events";

    // Plots with different harvest or clearing choices are worked as different fields.
    private record FieldKey(ResourceKey<Level> dimension, ResourceLocation crop, ResourceLocation harvest,
            Tillage.Clearing clearing) {
    }

    private record ZoneKey(UUID id, ResourceKey<Level> dimension) { }

    private record ParcelKey(UUID zone, String parcel, ResourceLocation crop) { }

    private record Capacity(Set<BlockPos> cells, ResourceLocation crop, long sweep, Map<Item, Long> seeds) { }

    private record CropSlot(Parcel parcel, CropPlan plan, ResourceLocation cropId, Set<BlockPos> cells) { }

    private final Map<ZoneKey, Capacity> capacities = new LinkedHashMap<>();
    private final Colony colony;
    private final MinecraftServer server;

    private final Sweep sweep;

    private final Map<FieldKey, Field> fields = new LinkedHashMap<>();
    private final Map<FieldKey, List<ZoneView>> zones = new LinkedHashMap<>();

    private final Map<ParcelKey, BonemealBudget> budgets = new LinkedHashMap<>();
    private final Map<UUID, BonemealBudget.Allowance> allowances = new LinkedHashMap<>();

    private final FarmStyles styles = new FarmStyles();

    private final FarmPlans plans;

    private final FarmTraitState traits;

    private final FarmEventState events;

    private final Map<UUID, FarmStyles.Observation> observations = new LinkedHashMap<>();

    private final PastDay made = new PastDay();

    private long sweeps;

    FarmPresence(Colony colony, MinecraftServer server) {
        this.colony = colony;
        this.server = server;
        PastDay.tally(colony, made);
        this.sweep = new Sweep(colony, FarmingContent.ID, 100);
        Reader kept = Reader.of(colony.kept(FarmingContent.ID));
        if (!kept.keys().isEmpty()) {
            kept.child(TAG_MADE).ifPresent(made::load);
        }
        this.plans = kept.blob(TAG_PLANS).map(FarmPlans::load).orElseGet(FarmPlans::new);
        this.traits = kept.blob(TAG_TRAITS).map(FarmTraitState::load).orElseGet(FarmTraitState::new);
        this.events = kept.blob(TAG_EVENTS).map(FarmEventState::load).orElseGet(FarmEventState::new);
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(FarmingContent.PLOT))
            .map(zone -> {
                List<Line> lines = new ArrayList<>(made.lines(zone, view));
                int cap = zone.parcelSettings().count(FarmingContent.BONE_MEAL_PER_DAY.key());
                if (cap > 0) {
                    BonemealBudget.Allowance allowance = allowances.get(zone.id());
                    int used = allowance == null ? 0 : allowance.used(view.level());
                    lines.add(Line.text(Component.translatable(
                        "folkways.farm.bone_meal_today", used, cap)));
                }
                lines.addAll(styles.lines(view.level(), zone, plans, this::linkedMetrics, traits));
                lines.addAll(eventLines(view.level(), zone));
                FacilityMemoryCard.lines(held, view).ifPresent(lines::add);
                return List.copyOf(lines);
            }).orElseGet(List::of);
    }

    @Override
    public List<Line> panelLines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(FarmingContent.PLOT))
            .map(zone -> {
                List<Line> raw = new ArrayList<>(
                    styles.panelLines(view.level(), zone, plans, this::linkedMetrics, traits));
                raw.addAll(eventLines(view.level(), zone));
                List<Line> lines = new ArrayList<>(FacilityPanel.keep(raw,
                    key -> FacilityPanel.cardKey("folkways.farm", key)));
                // Exactly one scenery line: this farm's own value; the surrounding and regional readings stay in
                // its hover and in the detail shell.
                lines.add(styles.scenery(view.level(), zone, plans, this::linkedMetrics, traits));
                return List.copyOf(lines);
            })
            .orElseGet(List::of);
    }

    /**
     * The colony book's detail of a farm: the full trait detail (including locked tiers, conditions and merged
     * effects), the same event lines and the one compact scenery line its panel shows.
     */
    @Override
    public List<Line> detailLines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(FarmingContent.PLOT))
            .map(zone -> {
                List<Line> raw = new ArrayList<>(
                    styles.lines(view.level(), zone, plans, this::linkedMetrics, traits));
                raw.addAll(eventLines(view.level(), zone));
                List<Line> lines = new ArrayList<>(FacilityPanel.keep(raw,
                    key -> FacilityPanel.cardKey("folkways.farm", key)));
                lines.add(styles.scenery(view.level(), zone, plans, this::linkedMetrics, traits));
                return List.copyOf(lines);
            })
            .orElseGet(List::of);
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(FarmingContent.PLOT))
            .map(zone -> styles.sceneryDetail(view.level(), zone, plans, this::linkedMetrics, traits))
            .orElse(FacilityDetail.EMPTY);
    }

    /**
     * A farm is not planted by painting it: the painted field stands as its outline alone, and its ground is
     * worked subarea by subarea, each one as it is given a state.
     */
    @Override
    public void completeSubareas(ServerLevel level, ZoneView zone, List<Parcel> subareas) {
        Set<Cell> fence = Districts.all(colony).stream().filter(district -> district.id().equals(zone.id()))
            .findFirst().map(FieldFence::ring).orElseGet(Set::of);
        for (CropSlot slot : resolveSlots(zone, subareas)) {
            slot.cells().stream().filter(level::isLoaded).findFirst()
                .flatMap(at -> Crop.of(level, at, slot.cropId()))
                .ifPresent(crop -> FieldPrinting.complete(level, slot.cells(), slot.cells(), crop, fence,
                    new Tillage.Clearing(flag(zone, slot.parcel(), FarmingContent.CLEAR_GRASS.key()),
                        flag(zone, slot.parcel(), FarmingContent.CLEAR_FLOWERS.key()))));
        }
        sweep.nudge();
    }

    /** Whether these subareas' ground is planted at once: only cropping states that lay out a crop slot are. */
    @Override
    public boolean plantsSubareas(ZoneView zone, List<Parcel> subareas) {
        return !resolveSlots(zone, subareas).isEmpty();
    }

    /** The short upgrade read of a farm zone for the view from above's district card. */
    @Override
    public Optional<HoldingKind.Upgrade> upgrade(ServerLevel level, ZoneView zone) {
        if (!zone.delegation().equals(FarmingContent.PLOT)) {
            return Optional.empty();
        }
        return styles.upgrade(level, zone, plans, this::linkedMetrics, traits);
    }

    public void tick(MinecraftServer server) {
        sweep.tick(server, this::refresh, this::goals);
    }

    void refresh(MinecraftServer server) {
        if (!colony.inventory().snapshot().coverage().complete()) {
            colony.inventory().ensureObserved();
            return;
        }
        long stamp = ++sweeps;
        FrontView front = Fronts.of(colony);
        Set<FieldKey> chosen = new LinkedHashSet<>();
        zones.clear();
        Set<UUID> present = new LinkedHashSet<>();
        Map<UUID, FarmStyles.Observation> nextObservations = new LinkedHashMap<>();
        Map<UUID, ZoneView> plotViews = new LinkedHashMap<>();
        Map<UUID, ServerLevel> plotLevels = new LinkedHashMap<>();
        Set<String> presentSubareas = new LinkedHashSet<>();
        Map<UUID, Set<String>> presentPlans = new LinkedHashMap<>();
        Set<ParcelKey> presentBudgets = new LinkedHashSet<>();
        for (ColonyView view : colony.views(server)) {
            ServerLevel level = view.level();
            for (ZoneView plot : front.zonesIn(level)) {
                if (!plot.delegation().equals(FarmingContent.PLOT)) {
                    continue;
                }
                present.add(plot.id());
                ZoneParts parts = plot.parts();
                List<Parcel> farmParcels = worked(parts);
                boolean moved = advanceDayRotations(level, plot, farmParcels);
                if (moved) {
                    styles.markDirty(plot.id());
                }
                Set<String> parcelIds = new LinkedHashSet<>();
                for (Parcel parcel : farmParcels) {
                    parcelIds.add(parcel.id());
                }
                presentPlans.put(plot.id(), parcelIds);
                List<CropSlot> slots = resolveSlots(plot, farmParcels);
                Map<String, CropPlan.Kind> kindsByParcel = new LinkedHashMap<>();
                for (Parcel parcel : parts.parcels()) {
                    if (!FarmPlans.farmParcel(parcel)) {
                        continue;
                    }
                    kindsByParcel.put(parcel.id(), FarmPlans.resolve(plans, plot.id(), plot, parcel).kind());
                }
                FarmCropPlanEffects.publish(plot.id(), kindsByParcel);
                for (Parcel parcel : parts.explicitParcels()) {
                    presentSubareas.add(parcel.id());
                }
                FarmStyles.Observation observation = styles.observe(level, plot, plans, this::linkedMetrics,
                    traits);
                if (observation != null) {
                    nextObservations.put(plot.id(), observation);
                }
                plotViews.put(plot.id(), plot);
                plotLevels.put(plot.id(), level);
                for (CropSlot slot : slots) {
                    Optional<BlockPos> anywhere = slot.cells().stream().filter(level::isLoaded).findFirst();
                    if (anywhere.isEmpty()) {
                        continue;
                    }
                    Optional<Crop> parsed = Crop.of(level, anywhere.get(), slot.cropId());
                    if (parsed.isEmpty()) {
                        continue;
                    }
                    Crop crop = parsed.get();
                    if (crop.behavior().isPresent()) {
                        List<Item> seeds = crop.behavior().get().seeds();
                        Item preferred = seeds.stream()
                            .filter(seed -> Fronts.of(colony).stocked(level.getServer(), ItemSpec.of(seed)) > 0)
                            .findFirst().orElse(seeds.getFirst());
                        crop = crop.using(preferred);
                    }
                    ResourceLocation harvest = choice(plot, slot.parcel(), FarmingContent.HARVEST_MODE,
                        HarvestMethods.PICK);
                    crop = crop.harvesting(harvest);
                    Tillage.Clearing clearing = new Tillage.Clearing(
                        flag(plot, slot.parcel(), FarmingContent.CLEAR_GRASS.key()),
                        flag(plot, slot.parcel(), FarmingContent.CLEAR_FLOWERS.key()));
                    FieldKey key = new FieldKey(level.dimension(), slot.cropId(), harvest, clearing);
                    Field field = fields.get(key);
                    if (field == null) {
                        field = new Field(crop, clearing, WorldPos.of(level, anywhere.get()), sweep::nudge,
                            made, this::harvestCompleted);
                        fields.put(key, field);
                    }
                    ParcelKey budgetKey = new ParcelKey(plot.id(), slot.parcel().id(), slot.cropId());
                    BonemealBudget.Allowance allowance = allowances.computeIfAbsent(plot.id(),
                        ignored -> new BonemealBudget.Allowance());
                    BonemealBudget budget = budgets.computeIfAbsent(budgetKey,
                        ignored -> new BonemealBudget(sweep::nudge, made, allowance));
                    budget.cap(count(plot, slot.parcel(), FarmingContent.BONE_MEAL_PER_DAY.key()));
                    field.scan(level, plot, slot.cells(), crop, stamp, budget, slot.parcel().scopeRole(),
                        slot.parcel().id(), slot.plan().kind(), slot.plan().preferPremium());
                    chosen.add(key);
                    zones.computeIfAbsent(key, ignored -> new ArrayList<>()).add(plot);
                    presentBudgets.add(budgetKey);
                }
            }
        }
        styles.retain(present);
        traits.retain(presentSubareas);
        plans.retain(presentPlans);
        FarmCropPlanEffects.retain(present);
        Set<UUID> active = new LinkedHashSet<>();
        zones.values().forEach(plots -> plots.forEach(zone -> active.add(zone.id())));
        budgets.entrySet().removeIf(entry -> {
            if (!presentBudgets.contains(entry.getKey())) {
                entry.getValue().close();
                return true;
            }
            return false;
        });
        allowances.keySet().retainAll(present);
        retireAllBut(chosen);
        for (Field field : fields.values()) {
            field.settle(stamp);
        }
        Set<String> busyParcels = busyParcels();
        for (UUID id : present) {
            ZoneView plot = plotViews.get(id);
            ServerLevel level = plotLevels.get(id);
            FarmStyles.Observation observation = nextObservations.get(id);
            if (plot == null || level == null || observation == null) {
                continue;
            }
            long today = level.getDayTime() / 24000L;
            FarmEvents.Facts facts = factsFor(level, plot, observation, busyParcels);
            FarmEventState.Zone zoneState = events.zone(id, today);
            FarmEvents.settle(zoneState, FarmEventConfig.current(), facts, rewardsFor(level, plot));
            FarmEventEffects.Active eventActive = FarmEvents.active(zoneState);
            FarmEventEffects.publish(id, eventActive);
            styles.updateEventScenery(level, plot, eventActive.scenery());
        }
        observations.clear();
        observations.putAll(nextObservations);
        events.retain(present);
        FarmEventEffects.retain(present);
        keepState();
    }

    public void closed(Closing why) {
        styles.close();
        FarmCropPlanEffects.clear();
        FarmEventEffects.clear();
        made.untally();
        budgets.values().forEach(BonemealBudget::close);
        budgets.clear();
        allowances.clear();
        retireAllBut(Set.of());
        keepState();
    }

    private void keepState() {
        boolean changed = made.consumeChanged();
        changed |= plans.changed();
        changed |= traits.changed();
        changed |= events.changed();
        if (changed) {
            Writer writer = Writer.of().blob(TAG_MADE, made.save()).blob(TAG_PLANS, plans.save())
                .blob(TAG_TRAITS, traits.save()).blob(TAG_EVENTS, events.save());
            colony.keep(FarmingContent.ID, writer.tag());
            plans.clearChanged();
            traits.clearChanged();
            events.clearChanged();
        }
    }

    private void harvestCompleted(FarmNode.Chore chore) {
        Optional<UUID> zone = chore.facility();
        String parcel = chore.job().parcelId();
        if (zone.isEmpty() || parcel.isEmpty()) {
            return;
        }
        plans.advanceHarvest(zone.get(), parcel);
        if (plans.changed()) {
            keepState();
            styles.markDirty(zone.get());
            sweep.nudge();
        }
        Optional<ServerLevel> level = chore.job().ground().level(server);
        FarmStyles.Observation observation = observations.get(zone.get());
        if (level.isEmpty() || observation == null) {
            return;
        }
        ServerLevel at = level.get();
        ZoneView plot = null;
        for (ZoneView candidate : Fronts.of(colony).zonesIn(at)) {
            if (candidate.id().equals(zone.get()) && candidate.delegation().equals(FarmingContent.PLOT)) {
                plot = candidate;
                break;
            }
        }
        if (plot == null) {
            return;
        }
        long today = at.getDayTime() / 24000L;
        int cells = Math.max(1, chore.job().cells().size());
        FarmEvents.Facts facts = factsFor(at, plot, observation, busyParcels());
        FarmEventState.Zone zoneState = events.zone(zone.get(), today);
        boolean fired = FarmEvents.harvested(zoneState, FarmEventConfig.current(), facts, cells,
            rewardsFor(at, plot));
        if (fired) {
            FarmEventEffects.Active active = FarmEvents.active(zoneState);
            FarmEventEffects.publish(zone.get(), active);
            styles.updateEventScenery(at, plot, active.scenery());
            sweep.nudge();
        }
        if (events.changed()) {
            keepState();
        }
    }

    private List<Line> eventLines(ServerLevel level, ZoneView zone) {
        FarmStyles.Observation observation = observations.get(zone.id());
        int grade = observation != null ? observation.grade() : FarmStyles.grade(level, zone);
        FarmEventConfig.Settings config = FarmEventConfig.current();
        int lightMin = config.params("C-20").integer("light_min", 8);
        FarmEventLines.Probe probe = observation == null ? null
            : new FarmEventLines.Probe(observation.lamps(), observation.fences(),
                FarmStyles.litCrops(level, zone, lightMin), level.getDayTime() % 24000L,
                config.params("C-20").integer("at", 13000));
        return FarmEventLines.lines(grade, config, events.get(zone.id()),
            level.getDayTime() / 24000L, probe);
    }

    private Set<String> busyParcels() {
        Set<String> busy = new LinkedHashSet<>();
        for (Field field : fields.values()) {
            for (FieldChores chores : field.chores()) {
                for (Job job : chores.busyJobs()) {
                    if (job.hasParcel()) {
                        busy.add(job.parcelId());
                    }
                }
            }
        }
        return busy;
    }

    private static int neighborRadius(BuildingProfile profile) {
        int radius = Math.max(0, Math.min(64, profile == null ? 16 : profile.intParameter("neighbor_radius", 16)));
        FarmEventConfig.Settings config = FarmEventConfig.current();
        int configured = Math.max(config.params("C-14").integer("neighbor_radius", 16),
            Math.max(config.params("C-15").integer("neighbor_radius", 16),
                Math.max(config.params("C-19").integer("neighbor_radius", 16),
                    config.params("C-21").integer("neighbor_radius", 16))));
        return Math.max(radius, Math.max(0, Math.min(64, configured)));
    }

    private static double metric(BuildingMetrics metrics, String name) {
        return metrics == null ? 0.0D : metrics.of(name).map(BuildingMetrics.Sample::value).orElse(0.0D);
    }

    private FarmEvents.Facts factsFor(ServerLevel level, ZoneView plot, FarmStyles.Observation observation,
            Set<String> busyParcels) {
        long today = level.getDayTime() / 24000L;
        BuildingMetrics linked = observation.linked() == null ? BuildingMetrics.empty() : observation.linked();
        int apiaryNeighbors = (int) Math.round(metric(linked, "apiary_neighbors"));
        int nearbyLivestock = (int) Math.round(metric(linked, "nearby_livestock"));
        int pastureNeighbors = (int) Math.round(metric(linked, "pasture_neighbors"));
        int otherFacilities = (int) Math.round(metric(linked, "other_facilities"));
        int producingNeighbors = 0;
        BuildingProfile profile = BuildingProfiles.of(FarmStyles.PROFILE).orElse(null);
        int radius = neighborRadius(profile);
        BoundingBox bounds = box(plot);
        if (bounds != null && radius > 0) {
            for (ZoneView other : Fronts.of(colony).zonesIn(level)) {
                if (other.id().equals(plot.id())) {
                    continue;
                }
                BoundingBox otherBox = box(other);
                if (otherBox == null) {
                    continue;
                }
                int dx = gap(bounds.minX(), bounds.maxX(), otherBox.minX(), otherBox.maxX());
                int dz = gap(bounds.minZ(), bounds.maxZ(), otherBox.minZ(), otherBox.maxZ());
                if (dx <= radius && dz <= radius
                        && FacilityProductionDays.producedToday(level, other.id(), today)) {
                    producingNeighbors++;
                }
            }
        }
        int busySubareas = 0;
        for (Parcel parcel : plot.parts().explicitParcels()) {
            if (busyParcels.contains(parcel.id())) {
                busySubareas++;
            }
        }
        Set<Cell> roadColumns = Districts.roads(colony, level);
        boolean roadAdjacent = false;
        for (BlockPos block : plot.cells()) {
            Cell own = new Cell(block.getX(), block.getZ());
            if (roadColumns.contains(own)) {
                roadAdjacent = true;
                break;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (roadColumns.contains(own.move(side))) {
                    roadAdjacent = true;
                    break;
                }
            }
            if (roadAdjacent) {
                break;
            }
        }
        // The lamp-night event reads the night light the crops receive right now, not the day's last sample.
        int litCrops = FarmStyles.litCrops(level, plot,
            FarmEventConfig.current().params("C-20").integer("light_min", 8));
        return new FarmEvents.Facts(observation.grade(), observation.evaluation(), observation.subareas(),
            observation.scans(), observation.parcels(), observation.metrics(), apiaryNeighbors, nearbyLivestock,
            pastureNeighbors, otherFacilities, producingNeighbors, roadAdjacent, busySubareas,
            FacilityProductionDays.producedToday(level, plot.id(), today), observation.baseScenery(),
            observation.lamps(), observation.fences(), litCrops, today,
            level.getDayTime() % 24000L, level.getGameTime());
    }

    private FarmEvents.Rewards rewardsFor(ServerLevel level, ZoneView plot) {
        return new FarmEvents.Rewards() {
            @Override
            public void produce(int count) {
                drop(level, plot, produceProto(level, plot), count);
            }

            @Override
            public void bonemeal(int count) {
                drop(level, plot, new ItemStack(Items.BONE_MEAL), count);
            }
        };
    }

    private ItemStack produceProto(ServerLevel level, ZoneView plot) {
        try {
            ResourceLocation cropId = null;
            for (Parcel parcel : plot.parts().explicitParcels()) {
                if (!FarmPlans.farmParcel(parcel)) {
                    continue;
                }
                CropPlan plan = FarmPlans.resolve(plans, plot.id(), plot, parcel);
                if (!plan.grownCrops().isEmpty()) {
                    cropId = plan.grownCrops().getFirst();
                    break;
                }
            }
            if (cropId == null) {
                cropId = plot.parcelSettings().choice(FarmingContent.CROP);
            }
            Optional<BlockPos> loaded = plot.cells().stream().filter(level::isLoaded).findFirst();
            if (cropId != null && loaded.isPresent()) {
                Optional<Crop> parsed = Crop.of(level, loaded.get(), cropId);
                if (parsed.isPresent()) {
                    Crop crop = parsed.get();
                    Block fruit = crop.fruit();
                    for (ItemStack stack : Block.getDrops(fruit.defaultBlockState(), level, loaded.get(), null)) {
                        if (!stack.isEmpty() && (!stack.is(crop.seed())
                                || stack.has(DataComponents.FOOD))) {
                            ItemStack copy = stack.copyWithCount(1);
                            QualityApi.clear(copy);
                            return copy;
                        }
                    }
                    ItemStack item = new ItemStack(fruit.asItem());
                    if (!item.isEmpty()) {
                        return item;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to wheat when the plot's crop cannot be read.
        }
        return new ItemStack(Items.WHEAT);
    }

    private void drop(ServerLevel level, ZoneView plot, ItemStack proto, int count) {
        if (count <= 0 || proto.isEmpty() || plot.cells().isEmpty()) {
            return;
        }
        BlockPos anchor = FacilityScenerySources.anchor(plot.cells());
        int top = Integer.MIN_VALUE;
        for (BlockPos cell : plot.cells()) {
            top = Math.max(top, cell.getY());
        }
        double x = anchor.getX() + 0.5D;
        double y = top + 2.0D;
        double z = anchor.getZ() + 0.5D;
        int left = count;
        int max = Math.max(1, proto.getMaxStackSize());
        while (left > 0) {
            int take = Math.min(left, max);
            ItemEntity item = new ItemEntity(level, x, y, z, proto.copyWithCount(take));
            item.setDefaultPickUpDelay();
            level.addFreshEntity(item);
            LooseGoods.left(colony.id(), item);
            left -= take;
        }
    }

    /**
     * The parcels residents work: the farm's own subareas, never the ground a farm leaves undivided. A farm is
     * worked subarea by subarea, so ground only grows what a subarea was marked for.
     */
    private static List<Parcel> worked(ZoneParts parts) {
        return parts.explicitParcels().stream().filter(FarmPlans::farmParcel).toList();
    }

    private static Set<BlockPos> workedCells(ZoneView zone) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        worked(zone.parts()).forEach(parcel -> cells.addAll(parcel.cells()));
        return Set.copyOf(cells);
    }

    private boolean advanceDayRotations(ServerLevel level, ZoneView zone, List<Parcel> farmParcels) {
        long today = level.getDayTime() / 24000;
        Map<Integer, CropPlan> dayPlans = new LinkedHashMap<>();
        for (Parcel parcel : farmParcels) {
            CropPlan plan = FarmPlans.resolve(plans, zone.id(), zone, parcel);
            if (plan.kind() == CropPlan.Kind.ROTATION && plan.trigger() == CropPlan.Trigger.DAYS) {
                dayPlans.putIfAbsent(plan.rotationGroup(), plan);
            }
        }
        boolean cycleMoved = false;
        for (Map.Entry<Integer, CropPlan> entry : dayPlans.entrySet()) {
            cycleMoved |= plans.advanceDays(zone.id(), entry.getKey(), entry.getValue(), today);
        }
        return cycleMoved;
    }

    // Every crop slot one farm zone grows this sweep: each agricultural parcel by its plan and pattern.
    private List<CropSlot> resolveSlots(ZoneView zone, List<Parcel> parcels) {
        List<Parcel> farmParcels = new ArrayList<>();
        Map<String, CropPlan> planById = new LinkedHashMap<>();
        for (Parcel parcel : parcels) {
            if (!FarmPlans.farmParcel(parcel)) {
                continue;
            }
            farmParcels.add(parcel);
            planById.put(parcel.id(), FarmPlans.resolve(plans, zone.id(), zone, parcel));
        }
        Map<String, Integer> offsets = rotationOffsets(farmParcels, planById);
        List<CropSlot> slots = new ArrayList<>();
        for (Parcel parcel : farmParcels) {
            CropPlan plan = planById.get(parcel.id());
            switch (plan.kind()) {
                case FALLOW -> { }
                case SINGLE -> slots.add(new CropSlot(parcel, plan, plan.crops().getFirst(), parcel.cells()));
                case MIX_STRIPES, MIX_CHECKER -> {
                    Map<ResourceLocation, Set<BlockPos>> byCrop = new LinkedHashMap<>();
                    for (Map.Entry<BlockPos, Integer> assignment : plan.assignments(parcel.cells()).entrySet()) {
                        ResourceLocation cropId = plan.crops().get(assignment.getValue());
                        byCrop.computeIfAbsent(cropId, ignored -> new LinkedHashSet<>()).add(assignment.getKey());
                    }
                    byCrop.forEach((cropId, cells) ->
                        slots.add(new CropSlot(parcel, plan, cropId, Set.copyOf(cells))));
                }
                case ROTATION -> {
                    int cycle = plans.cycle(zone.id(), plan.rotationGroup());
                    int offset = offsets.getOrDefault(parcel.id(), 0);
                    plan.rotationCrop(cycle, offset).ifPresent(cropId ->
                        slots.add(new CropSlot(parcel, plan, cropId, parcel.cells())));
                }
            }
        }
        return slots;
    }

    private static Map<String, Integer> rotationOffsets(List<Parcel> farmParcels,
            Map<String, CropPlan> planById) {
        Map<Integer, List<String>> groups = new LinkedHashMap<>();
        for (Parcel parcel : farmParcels) {
            CropPlan plan = planById.get(parcel.id());
            if (plan.kind() == CropPlan.Kind.ROTATION) {
                groups.computeIfAbsent(plan.rotationGroup(), ignored -> new ArrayList<>()).add(parcel.id());
            }
        }
        Map<String, Integer> offsets = new HashMap<>();
        for (List<String> members : groups.values()) {
            members.sort(Comparator.naturalOrder());
            for (int i = 0; i < members.size(); i++) {
                offsets.put(members.get(i), i);
            }
        }
        return offsets;
    }

    private BuildingMetrics linkedMetrics(ServerLevel level, ZoneView zone, BuildingProfile profile) {
        int neighborRadius = neighborRadius(profile);
        int livestockRadius = Math.max(0, Math.min(64,
            profile == null ? 16 : profile.intParameter("livestock_radius", 16)));
        BoundingBox bounds = box(zone);
        int apiaries = 0;
        int pastures = 0;
        int others = 0;
        if (bounds != null && neighborRadius > 0) {
            for (ZoneView other : Fronts.of(colony).zonesIn(level)) {
                if (other.id().equals(zone.id())) {
                    continue;
                }
                BoundingBox box = box(other);
                if (box == null) {
                    continue;
                }
                int dx = gap(bounds.minX(), bounds.maxX(), box.minX(), box.maxX());
                int dz = gap(bounds.minZ(), bounds.maxZ(), box.minZ(), box.maxZ());
                if (dx <= neighborRadius && dz <= neighborRadius) {
                    others++;
                    if (other.delegation().equals(PastureContent.APIARY)) {
                        apiaries++;
                    }
                    if (other.delegation().equals(PastureContent.PASTURE)) {
                        pastures++;
                    }
                }
            }
        }
        int livestock = 0;
        if (bounds != null && livestockRadius > 0) {
            AABB area = new AABB(bounds.minX() - livestockRadius, bounds.minY() - livestockRadius,
                bounds.minZ() - livestockRadius, bounds.maxX() + 1 + livestockRadius,
                bounds.maxY() + 1 + livestockRadius, bounds.maxZ() + 1 + livestockRadius);
            livestock = level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class, area,
                net.minecraft.world.entity.Entity::isAlive).size();
        }
        return BuildingMetrics.builder()
            .metric("apiary_neighbors", apiaries, 1)
            .metric("nearby_livestock", livestock, 1)
            .metric("pasture_neighbors", pastures, 1)
            .metric("other_facilities", others, 1)
            .build();
    }

    private static BoundingBox box(ZoneView zone) {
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
        return minX > maxX ? null : new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static int gap(int minA, int maxA, int minB, int maxB) {
        if (maxA < minB) {
            return minB - maxA;
        }
        if (maxB < minA) {
            return minA - maxB;
        }
        return 0;
    }

    private void retireAllBut(Set<FieldKey> chosen) {
        fields.entrySet().removeIf(entry -> {
            if (chosen.contains(entry.getKey())) return false;
            entry.getValue().close();
            return true;
        });
    }

    private static ResourceLocation choice(ZoneView zone, Parcel parcel, String key, ResourceLocation fallback) {
        ParcelSettings own = parcel.settings();
        if (own.isPresent(key)) {
            return own.choice(key);
        }
        ParcelSettings zoneSettings = zone.parcelSettings();
        if (zoneSettings.isPresent(key)) {
            return zoneSettings.choice(key);
        }
        return fallback;
    }

    private static boolean flag(ZoneView zone, Parcel parcel, String key) {
        ParcelSettings own = parcel.settings();
        if (own.isPresent(key)) {
            return own.flag(key);
        }
        return zone.parcelSettings().flag(key);
    }

    private static int count(ZoneView zone, Parcel parcel, String key) {
        ParcelSettings own = parcel.settings();
        if (own.isPresent(key)) {
            return own.count(key);
        }
        return zone.parcelSettings().count(key);
    }

    /** How one parcel's plan stands now: its rotation cycle, progress and group offset. */
    Optional<ParcelCropPlans.Status> planStatus(ZoneView zone, Parcel parcel) {
        boolean explicit = zone.parts().explicitParcels().stream()
            .anyMatch(own -> own.id().equals(parcel.id()));
        if (!explicit || !FarmPlans.farmParcel(parcel)) {
            return Optional.empty();
        }
        CropPlan stored = plans.plan(zone.id(), parcel.id());
        CropPlan plan = stored != null ? stored : FarmPlans.derived(zone, parcel);
        if (plan.kind() != CropPlan.Kind.ROTATION) {
            return Optional.of(new ParcelCropPlans.Status(plan, 0, 0, 0));
        }
        int group = plan.rotationGroup();
        return Optional.of(new ParcelCropPlans.Status(plan, plans.cycle(zone.id(), group),
            plans.progress(zone.id(), group), rotationOffset(zone, parcel, group)));
    }

    /** The offset a rotation member takes in its group: its place when the group's parcels are ordered by id. */
    private int rotationOffset(ZoneView zone, Parcel parcel, int group) {
        List<String> members = new ArrayList<>();
        for (Parcel member : worked(zone.parts())) {
            CropPlan plan = FarmPlans.resolve(plans, zone.id(), zone, member);
            if (plan.kind() == CropPlan.Kind.ROTATION && plan.rotationGroup() == group) {
                members.add(member.id());
            }
        }
        members.sort(Comparator.naturalOrder());
        return Math.max(0, members.indexOf(parcel.id()));
    }

    /** The read-only trait summary of one subarea of a farm, read from its latest published evaluation. */
    public java.util.Optional<FarmStyles.SubareaTraits> subareaTraits(UUID zone, String parcelId) {
        return FarmStyles.subareaTraits(zone, parcelId);
    }

    /** The experimental shed quota used by one subarea today. */
    public int shedUsed(String parcelId, long today) {
        return traits.shedUsed(parcelId, today);
    }

    /** The trait store of the colony owning a farm zone present in this level. */
    static Optional<FarmTraitState> traitsFor(ServerLevel level, UUID zone) {
        for (Colony owner : Colonies.all(level.getServer())) {
            Optional<FarmPresence> found = owner.service(FarmingContent.ID, FarmPresence.class);
            if (found.isEmpty()) {
                continue;
            }
            for (ZoneView view : Fronts.of(owner).zonesIn(level)) {
                if (view.id().equals(zone) && view.delegation().equals(FarmingContent.PLOT)) {
                    return Optional.of(found.get().traits);
                }
            }
        }
        return Optional.empty();
    }

    /** The explicit subarea of a farm zone that contains one block position, when there is one. */
    public static Optional<String> parcelAt(ServerLevel level, Colony owner, UUID zone, BlockPos pos) {
        for (ZoneView view : Fronts.of(owner).zonesIn(level)) {
            if (!view.id().equals(zone) || !view.delegation().equals(FarmingContent.PLOT)) {
                continue;
            }
            for (Parcel parcel : view.parts().explicitParcels()) {
                if (parcel.cells().contains(pos)) {
                    return Optional.of(parcel.id());
                }
            }
        }
        return Optional.empty();
    }

    /** A farm subarea containing one block position: its zone, parcel role and parcel id. */
    record Site(UUID facility, String role, String parcelId) {
    }

    /** The farm subarea of this level containing a block position, across the loader's colonies. */
    public static Optional<Site> siteAt(ServerLevel level, BlockPos pos) {
        for (Colony owner : Colonies.all(level.getServer())) {
            for (ZoneView view : Fronts.of(owner).zonesIn(level)) {
                if (!view.delegation().equals(FarmingContent.PLOT) || !view.cells().contains(pos)) {
                    continue;
                }
                for (Parcel parcel : view.parts().explicitParcels()) {
                    if (parcel.cells().contains(pos)) {
                        return Optional.of(new Site(view.id(), parcel.scopeRole(), parcel.id()));
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** The stored crop plan of a parcel, or null when it follows the zone settings. */
    CropPlan storedPlan(UUID zone, String parcel) {
        return plans.plan(zone, parcel);
    }

    /** Stores one parcel's crop plan and marks it for persistence. */
    void setPlan(UUID zone, String parcel, CropPlan plan) {
        plans.putPlan(zone, parcel, plan);
        keepState();
        styles.markDirty(zone);
        sweep.nudge();
    }

    int rotationCycle(UUID zone, int group) {
        return plans.cycle(zone, group);
    }

    int rotationProgress(UUID zone, int group) {
        return plans.progress(zone, group);
    }

    /**
     * The seeds every farm plot growing this seed needs to be sown in full once more, whatever already stands in it;
     * empty when no plot grows it.
     */
    public static java.util.OptionalLong seedCapacity(Colony colony, Item seed) {
        return colony.service(FarmingContent.ID, FarmPresence.class)
            .map(presence -> presence.capacity(SeedReserves.canonical(seed))).orElse(java.util.OptionalLong.empty());
    }

    private java.util.OptionalLong capacity(Item seed) {
        long total = 0;
        boolean grown = false;
        Set<ZoneKey> present = new LinkedHashSet<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (ZoneView zone : Fronts.of(colony).zonesIn(level)) {
                if (!zone.delegation().equals(FarmingContent.PLOT)) continue;
                ZoneKey key = new ZoneKey(zone.id(), level.dimension());
                present.add(key);
                ResourceLocation crop = zone.parcelSettings().choice(FarmingContent.CROP);
                Set<BlockPos> cells = workedCells(zone);
                Capacity cached = capacities.get(key);
                boolean same = cached != null && cached.cells().equals(cells)
                    && java.util.Objects.equals(cached.crop(), crop);
                // Recount once per farm sweep, and only where every block it reads is loaded: an unloaded plot keeps
                // its last count, and one never counted is left out until it loads.
                if (!same || cached.sweep() != sweeps) {
                    Optional<Map<Item, Long>> counted = fullCapacity(level, crop, cells);
                    if (counted.isPresent()) {
                        cached = new Capacity(cells, crop, sweeps, counted.get());
                        capacities.put(key, cached);
                    } else if (!same) {
                        capacities.remove(key);
                        continue;
                    }
                }
                Long seeds = cached.seeds().get(seed);
                if (seeds != null) {
                    grown = true;
                    total += seeds;
                }
            }
        }
        capacities.keySet().retainAll(present);
        return grown ? java.util.OptionalLong.of(total) : java.util.OptionalLong.empty();
    }

    // Count every stand the worked ground lays out, whether bare, prepared, planted or grown: what is sown does not matter.
    private static Optional<Map<Item, Long>> fullCapacity(ServerLevel level, ResourceLocation chosen,
            Set<BlockPos> cells) {
        if (cells.isEmpty()) return Optional.of(Map.of());
        Optional<BlockPos> loaded = cells.stream().filter(level::isLoaded).findFirst();
        if (loaded.isEmpty()) return Optional.empty();
        BlockPos anywhere = loaded.get();
        Optional<Crop> parsed = Crop.of(level, anywhere, chosen);
        if (parsed.isEmpty()) return Optional.of(Map.of());
        Crop crop = parsed.get();
        if (!cells.stream().allMatch(cell -> Loaded.around(level, cell, crop.reach()))) return Optional.empty();
        Plot plot = Plot.of(cells);
        Set<BlockPos> sown = new LinkedHashSet<>();
        Map<Item, Long> seeds = new LinkedHashMap<>();
        // A plot too small for a single stand still grows this seed: it keeps none rather than all.
        seeds.put(SeedReserves.canonical(crop.seed()), 0L);
        Map<Integer, Long> stands = new LinkedHashMap<>();
        for (BlockPos ground : cells.stream().sorted(Field.SCAN_ORDER).toList()) {
            List<BlockPos> stand = plot.standAt(level, crop, ground);
            if (stand.isEmpty()) continue;
            if (crop.habit() instanceof Habit.Tree tree && stand.stream().anyMatch(cell ->
                    treeOccupied(tree, cell.above(), sown))) continue;
            stand.forEach(cell -> sown.add(cell.above()));
            seeds.merge(SeedReserves.canonical(crop.seed()), (long) stand.size(), Long::sum);
            stands.merge(stand.size(), 1L, Long::sum);
        }
        crop.behavior().ifPresent(behavior -> {
            Set<Item> catalogue = CropSeeds.catalogue(level, anywhere);
            stands.forEach((size, count) -> {
                for (var need : behavior.plantingMaterials(size)) {
                    catalogue.stream().filter(item -> Goods.matches(item.getDefaultInstance(), need.spec()))
                        .map(SeedReserves::canonical).distinct()
                        .forEach(item -> seeds.merge(item, count * need.count(), Long::sum));
                }
            });
        });
        return Optional.of(Map.copyOf(seeds));
    }

    private static boolean treeOccupied(Habit.Tree tree, BlockPos base, Set<BlockPos> sown) {
        for (BlockPos cell : BlockPos.betweenClosed(base.offset(-tree.radius(), 0, -tree.radius()),
                base.offset(tree.radius(), tree.height() - 1, tree.radius()))) {
            if (sown.contains(cell)) return true;
        }
        return false;
    }

    List<CropSeeds.Sowing> sowingPlans(ServerLevel level) {
        return fields.values().stream().flatMap(field -> field.sowingPlans(level).stream()).toList();
    }

    public List<Grown> goals(ColonyView view) {
        List<Grown> goals = new ArrayList<>();
        fields.forEach((key, field) -> {
            List<Grown> work = new ArrayList<>();
            field.chores().forEach(chores -> chores.goals(view.level(), work));
            for (Grown goal : work) {
                var ground = goal.nodes().getFirst().spec().site().where();
                var owner = zones.getOrDefault(key, List.of()).stream()
                    .filter(zone -> ground.in(view.level()) && zone.cells().contains(ground.block(view.level())))
                    .map(ZoneView::id).findFirst();
                goals.add(owner.map(goal::atFacility).orElse(goal));
            }
        });
        return goals;
    }
}
