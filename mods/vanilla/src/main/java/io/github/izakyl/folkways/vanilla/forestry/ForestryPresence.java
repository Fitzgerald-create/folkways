package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.FieldFence;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.api.Sweep;
import io.github.izakyl.folkways.core.facility.api.Facilities;
import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.Residents;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.vocation.api.Vocation;
import io.github.izakyl.folkways.core.vocation.api.Vocations;
import io.github.izakyl.folkways.core.world.api.Loaded;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryCard;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.forestry.stand.ForestryWork;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandInventory;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandScanner;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeRef;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeSpecies;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * The forestry facility's colony presence: scans every forestry zone for the five MVP work nodes, keeps the
 * one-time legacy sapling-farm migration and the felled sites waiting for renewal, and renders the facility card.
 */
public final class ForestryPresence implements HoldingKind {

    private static final String TAG_MADE = "made";
    private static final String TAG_PLANS = "plans";

    private static final Comparator<BlockPos> SCAN_ORDER =
        Comparator.comparingInt((BlockPos cell) -> cell.getY())
            .thenComparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getZ);

    record Summary(ResourceLocation species, int intensity, boolean renewal, int treeCount, int speciesKinds,
            int saplingCount, int standCells, int nurseryCells, int nurseryJobs, int replantJobs, int loggingJobs,
            int skidJobs, int renewalJobs, int selectionJobs, int buckJobs, int tidyJobs, int plannedHarvest,
            int plannedRetain, int plannedRenewal, int standingPercent, boolean recovering, int felledSites,
            int standSaplings, int health, int progress, int retainedTrees, int logPiles, int trailCells,
            int inspectJobs, boolean foresterAvailable, HarvestLimit harvestLimit, ReplantLimit replantLimit) {
    }

    /** Whether and why the plan offers felling work for a stand, shown on the card and visibility debug. */
    public enum HarvestLimit {
        ACTIVE,
        INTENSITY_ZERO,
        INTENSITY_QUOTA,
        NO_TREES,
        RETENTION_FLOOR,
        NO_TARGET_TREES;

        public String translationKey() {
            return "folkways.forestry.reason.harvest." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Whether and why the plan offers replanting work for a stand. */
    public enum ReplantLimit {
        ACTIVE,
        NATURAL_REGENERATION,
        DENSITY_ZERO,
        NO_OPEN_GROUND;

        public String translationKey() {
            return "folkways.forestry.reason.replant." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Structured work visibility: forester presence, plan limits and stand health/progress. */
    public record Visibility(boolean foresterAvailable, HarvestLimit harvest, ReplantLimit replant, int health,
            int progress, int pendingJobs) {
    }

    private final Colony colony;
    private final MinecraftServer server;
    private final Sweep sweep;
    private final PastDay made = new PastDay();
    private final ForestryPlans plans;
    private final StandScanner scanner = new StandScanner();
    private final Map<UUID, Integer> syncedIntensity = new HashMap<>();
    private final ForestryStyles styles = new ForestryStyles();
    private final ForestryChores nursery;
    private final ForestryChores replanting;
    private final ForestryChores logging;
    private final ForestryChores thinning;
    private final ForestryChores selection;
    private final ForestryChores skidding;
    private final ForestryChores bucking;
    private final ForestryChores renewal;
    private final ForestryChores tidying;
    private final ForestryChores inspecting;
    private final ForestryAtmosphere atmosphere = new ForestryAtmosphere();
    private final Map<UUID, Summary> summaries = new LinkedHashMap<>();

    ForestryPresence(Colony colony, MinecraftServer server) {
        this.colony = colony;
        this.server = server;
        PastDay.tally(colony, made);
        this.sweep = new Sweep(colony, ForestryContent.ID, 100);
        Reader kept = Reader.of(colony.kept(ForestryContent.ID));
        if (!kept.keys().isEmpty()) {
            kept.child(TAG_MADE).ifPresent(made::load);
        }
        this.plans = kept.blob(TAG_PLANS).map(ForestryPlans::load).orElseGet(ForestryPlans::new);
        for (UUID zone : plans.zonesWithPlans()) {
            syncedIntensity.put(zone, plans.plan(zone).harvestIntensity());
        }
        this.logging = new ForestryChores("logging", FellTree::new, sweep::nudge, made, chore -> {
            felled(chore, FellTree.class.getSimpleName());
        });
        this.thinning = new ForestryChores("thinning", ThinStand::new, sweep::nudge, made, chore -> {
            felled(chore, ThinStand.class.getSimpleName());
        });
        this.selection = new ForestryChores("selection", SelectTree::new, sweep::nudge, made, chore -> {
            plans.setSelected(chore.job().zone(), chore.job().cell(), true);
            keepState();
            sweep.nudge();
        });
        this.renewal = new ForestryChores("renewal", ReplenishStand::new, sweep::nudge, made, chore -> {
            plans.clearFelled(chore.job().zone(), chore.job().cell());
            plans.clearSelected(chore.job().zone(), chore.job().cell());
            scanner.invalidate(chore.job().zone());
            keepState();
            styles.markDirty(chore.job().zone());
            sweep.nudge();
        });
        this.tidying = new ForestryChores("tidying", TidyUnderstory::new, sweep::nudge, made, chore -> {
            scanner.invalidate(chore.job().zone());
            keepState();
            styles.markDirty(chore.job().zone());
            sweep.nudge();
        });
        this.nursery = new ForestryChores("nursery", NurseryNode::new, sweep::nudge, made, chore -> {
            keepState();
            styles.markDirty(chore.job().zone());
            sweep.nudge();
        });
        this.replanting = new ForestryChores("replanting", PlantSapling::new, sweep::nudge, made, chore -> {
            scanner.invalidate(chore.job().zone());
            keepState();
            styles.markDirty(chore.job().zone());
            sweep.nudge();
        });
        this.skidding = new ForestryChores("skidding", HaulLog::new, sweep::nudge, made);
        this.bucking = new ForestryChores("bucking", BuckLogs::new, sweep::nudge, made);
        this.inspecting = new ForestryChores("inspecting", InspectStandNode::new, sweep::nudge, made);
    }

    private void felled(ForestryNode.Chore chore, String kind) {
        plans.markFelled(chore.job().zone(), chore.job().cell());
        plans.clearSelected(chore.job().zone(), chore.job().cell());
        scanner.invalidate(chore.job().zone());
        keepState();
        styles.markDirty(chore.job().zone());
        sweep.nudge();
    }

    /** The facility-level management plan; every forest_stand parcel inherits it. */
    public StandPlan plan(UUID zone) {
        StandPlan stored = plans.plan(zone);
        return stored == null ? StandPlan.defaults() : stored;
    }

    /** Replaces the facility-level management plan and keeps the zone's intensity setting in step. */
    public void setPlan(UUID zone, StandPlan plan) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(plan, "plan");
        plans.setPlan(zone, plan);
        plans.markConfigured(zone);
        syncedIntensity.put(zone, plan.harvestIntensity());
        ColonyFront front = ColonyFront.of(colony);
        front.drawn(zone).ifPresent(settings -> front.setDrawn(zone, settings.with(ForestryContent.INTENSITY,
            new ColonySettings.Value.Count(plan.harvestIntensity()))));
        scanner.invalidate(zone);
        styles.markDirty(zone);
        keepState();
        sweep.nudge();
    }

    public Set<BlockPos> excludedCells(UUID zone) {
        return plans.excluded(zone);
    }

    public void setExcluded(UUID zone, BlockPos cell, boolean excluded) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(cell, "cell");
        plans.setExcluded(zone, cell, excluded);
        markerChanged(zone);
    }

    public void exclude(UUID zone, Set<BlockPos> cells, boolean excluded) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(cells, "cells");
        for (BlockPos cell : cells) {
            plans.setExcluded(zone, cell, excluded);
        }
        markerChanged(zone);
    }

    public Set<BlockPos> retainedTrees(UUID zone) {
        return plans.retained(zone);
    }

    /** Trees the plan marked for harvest by a SelectTree job, waiting to be felled. */
    public Set<BlockPos> selectedTrees(UUID zone) {
        return plans.selected(zone);
    }

    /** Whether the zone currently holds felled sites, renewal work or stand saplings awaiting regrowth. */
    public boolean inRecovery(UUID zone) {
        Summary summary = summaries.get(zone);
        return summary != null && summary.recovering();
    }

    /** Actual standing trees as a percentage of the stand's standing trees, felled sites and saplings. */
    public int standingPercent(UUID zone) {
        Summary summary = summaries.get(zone);
        return summary == null ? 0 : summary.standingPercent();
    }

    /** Current structural health of the stand, derived without tree age, maturity or survival rates. */
    public int health(UUID zone) {
        Summary summary = summaries.get(zone);
        return summary == null ? 0 : summary.health();
    }

    /** Share of the current audited plan work already done or cleared, from felled sites and queued work. */
    public int progress(UUID zone) {
        Summary summary = summaries.get(zone);
        return summary == null ? 0 : summary.progress();
    }

    /** Work visibility for debugging why a stand does or does not offer work right now. */
    public Visibility visibility(UUID zone) {
        Summary summary = summaries.get(zone);
        if (summary == null) {
            return new Visibility(false, HarvestLimit.NO_TREES, ReplantLimit.NO_OPEN_GROUND, 0, 0, 0);
        }
        int pending = summary.plannedHarvest() + summary.plannedRenewal() + summary.replantJobs();
        return new Visibility(summary.foresterAvailable(), summary.harvestLimit(), summary.replantLimit(),
            summary.health(), summary.progress(), pending);
    }

    private boolean foresterAvailable() {
        Vocation trade = Vocations.required(ForestryContent.VOCATION);
        for (Body body : Residents.of(colony, server)) {
            if (body.licences().of(trade).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTrail(BlockState state) {
        return ForestryStyles.isTrail(state);
    }

    static int health(int treeCount, int speciesKinds, int standSaplings, int felledSites,
            int standingPercent, int standCells, int nurseryCells, int saplingCount) {
        int stock = treeCount + standSaplings + felledSites;
        if (stock <= 0) {
            if (nurseryCells > 0) {
                return saplingCount > 0 ? 100 : 50;
            }
            return 0;
        }
        int health = 100;
        health -= (int) Math.round((100 - standingPercent) * 0.3D);
        if (felledSites > 0) {
            health -= 20;
        }
        if (speciesKinds <= 1 && (treeCount > 0 || standSaplings > 0)) {
            health -= 10;
        }
        return Math.clamp(health, 0, 100);
    }

    static int progress(int plannedHarvest, int plannedRenewal, int replantJobs, int felledSites) {
        int pending = plannedHarvest + plannedRenewal + replantJobs;
        if (pending <= 0) {
            return 100;
        }
        int done = Math.max(0, felledSites);
        return (int) Math.round(100.0D * done / (done + pending));
    }

    static HarvestLimit harvestLimit(StandPlan plan, int treeCount, int plannedHarvest) {
        if (plannedHarvest > 0) {
            return HarvestLimit.ACTIVE;
        }
        if (plan.harvestIntensity() <= 0) {
            return HarvestLimit.INTENSITY_ZERO;
        }
        if (treeCount <= 0) {
            return HarvestLimit.NO_TREES;
        }
        int quota = (int) Math.floor(treeCount * plan.harvestIntensity() / 100.0D + 1.0E-9D);
        if (quota <= 0) {
            return HarvestLimit.INTENSITY_QUOTA;
        }
        int minimum = treeCount <= 1 ? 0 : Math.max(FolkwaysVanillaConfig.forestryMinStanding(),
            (int) Math.ceil(treeCount * plan.retentionRate() - 1.0E-9D));
        if (treeCount - minimum <= 0) {
            return HarvestLimit.RETENTION_FLOOR;
        }
        return HarvestLimit.NO_TARGET_TREES;
    }

    static ReplantLimit replantLimit(StandPlan plan, int replantJobs) {
        if (replantJobs > 0) {
            return ReplantLimit.ACTIVE;
        }
        if (!plan.plantsByHand()) {
            return ReplantLimit.NATURAL_REGENERATION;
        }
        if (!(plan.plantingDensity() > 0.0D)) {
            return ReplantLimit.DENSITY_ZERO;
        }
        return ReplantLimit.NO_OPEN_GROUND;
    }

    private static Component currentWork(Summary summary) {
        List<Component> active = new ArrayList<>();
        addWork(active, "nursery", summary.nurseryJobs());
        addWork(active, "replanting", summary.replantJobs());
        addWork(active, "logging", summary.loggingJobs());
        addWork(active, "selecting", summary.selectionJobs());
        addWork(active, "bucking", summary.buckJobs());
        addWork(active, "skidding", summary.skidJobs());
        addWork(active, "renewal", summary.renewalJobs());
        addWork(active, "tidying_understory", summary.tidyJobs());
        addWork(active, "inspecting", summary.inspectJobs());
        if (active.isEmpty()) {
            return Component.translatable("folkways.forestry.card.current_work_none");
        }
        MutableComponent joined = Component.empty();
        for (int i = 0; i < active.size(); i++) {
            if (i > 0) {
                joined.append(Component.translatable("folkways.forestry.card.separator"));
            }
            joined.append(active.get(i));
        }
        return Component.translatable("folkways.forestry.card.current_work", joined);
    }

    private static void addWork(List<Component> into, String doing, int count) {
        if (count <= 0) {
            return;
        }
        into.add(Component.translatable("folkways.forestry.card.work_count",
            Component.translatable("folkways.doing.folkways_vanilla." + doing), count));
    }

    private static String healthLabel(int health) {
        if (health >= 75) {
            return "folkways.forestry.card.health_good";
        }
        if (health >= 50) {
            return "folkways.forestry.card.health_fair";
        }
        return "folkways.forestry.card.health_poor";
    }

    Summary summary(UUID zone) {
        return summaries.get(zone);
    }

    public void setRetained(UUID zone, BlockPos treeCell, boolean retained) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(treeCell, "treeCell");
        plans.setRetained(zone, treeCell, retained);
        markerChanged(zone);
    }

    private void markerChanged(UUID zone) {
        scanner.invalidate(zone);
        styles.markDirty(zone);
        keepState();
        sweep.nudge();
    }

    /** Current stand inventories of every forest_stand parcel of a facility, keyed by parcel id. */
    public List<StandInventory> standInventories(UUID zone) {
        return scanner.inventories(zone);
    }

    public Optional<StandInventory> standInventory(UUID zone, String parcelId) {
        return scanner.inventory(zone, parcelId);
    }

    public StandScanner scanner() {
        return scanner;
    }

    private StandPlan syncPlan(ZoneView zone, ResourceLocation species, int intensity, boolean renew) {
        if (intensity != StandPlan.DEFAULT_INTENSITY) {
            plans.markConfigured(zone.id());
        }
        StandPlan plan = plans.plan(zone.id());
        if (plan == null) {
            plan = seedPlan(species, intensity, renew);
            plans.setPlan(zone.id(), plan);
            syncedIntensity.put(zone.id(), intensity);
            return plan;
        }
        Integer last = syncedIntensity.put(zone.id(), intensity);
        if (last != null && last != intensity) {
            plan = plan.withIntensity(intensity).withRetention(retentionFor(intensity));
            plans.setPlan(zone.id(), plan);
            scanner.invalidate(zone.id());
            styles.markDirty(zone.id());
        }
        return plan;
    }

    /** Seeds a new facility plan from the zone settings and the data-pack style split and retention defaults. */
    private static StandPlan seedPlan(ResourceLocation species, int intensity, boolean renew) {
        return StandPlan.fromSettings(species, intensity, renew).withRetention(retentionFor(intensity));
    }

    /** The retention rate the data pack sets for an intensity: one rate for economic and one for scenic management. */
    private static double retentionFor(int intensity) {
        BuildingProfile profile = BuildingProfiles.of(ForestryStyles.PROFILE).orElse(null);
        if (profile == null) {
            return StandPlan.DEFAULT_RETENTION;
        }
        double split = profile.parameter("intensity_split", 0.5D);
        double ratio = Math.clamp(intensity, 0, 100) / 100.0D;
        double retention = ratio >= split
            ? profile.parameter("harvest.retention_economic", StandPlan.DEFAULT_RETENTION)
            : profile.parameter("harvest.retention_scenic", StandPlan.DEFAULT_RETENTION);
        return Math.clamp(retention, 0.0D, 1.0D);
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(ForestryContent.FORESTRY))
            .map(zone -> {
                List<Line> lines = new ArrayList<>(made.lines(zone, view));
                Summary summary = summaries.get(zone.id());
                if (summary != null) {
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.plan",
                        speciesName(summary.species()), summary.intensity())));
                    lines.add(Line.text(Component.translatable(summary.renewal()
                        ? "folkways.forestry.card.renew_on"
                        : "folkways.forestry.card.renew_off")));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.stand",
                        summary.treeCount(), summary.speciesKinds(), summary.saplingCount(),
                        summary.standCells(), summary.nurseryCells())));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.work",
                        summary.nurseryJobs(), summary.replantJobs(), summary.loggingJobs(),
                        summary.skidJobs(), summary.renewalJobs())));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.harvest_plan",
                        summary.plannedHarvest(), summary.plannedRetain(), summary.plannedRenewal())));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.standing_percent",
                        summary.standingPercent())));
                    lines.add(Line.text(Component.translatable(summary.recovering()
                        ? "folkways.forestry.card.recovery_active"
                        : "folkways.forestry.card.recovery_clear")));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.health",
                        summary.health(), Component.translatable(healthLabel(summary.health())))));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.plan_progress",
                        summary.progress())));
                    lines.add(Line.text(currentWork(summary)));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.atmosphere",
                        summary.retainedTrees(), summary.felledSites(), summary.logPiles(),
                        summary.trailCells())));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.why_harvest",
                        Component.translatable(summary.harvestLimit().translationKey()))));
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.why_replant",
                        Component.translatable(summary.replantLimit().translationKey()))));
                    if (!summary.foresterAvailable()) {
                        lines.add(Line.text(Component.translatable("folkways.forestry.card.no_forester")));
                    }
                }
                if (plans.migratedZone(zone.id())) {
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.migrated_zone")));
                }
                lines.addAll(styles.lines(view.level(), zone));
                FacilityMemoryCard.lines(held, view).ifPresent(lines::add);
                return List.copyOf(lines);
            }).orElseGet(List::of);
    }

    @Override
    public List<Line> panelLines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(ForestryContent.FORESTRY))
            .map(zone -> {
                List<Line> kept = new ArrayList<>(FacilityPanel.keep(lines(held, view), key ->
                    FacilityPanel.cardKey("folkways.forestry", key,
                        "folkways.forestry.card.why_harvest",
                        "folkways.forestry.card.why_replant",
                        "folkways.forestry.card.plan",
                        "folkways.forestry.card.renew_on",
                        "folkways.forestry.card.renew_off")
                        || key.equals("folkways.forestry.card.no_forester")
                        || key.equals("folkways.forestry.card.migrated_zone")));
                // Exactly one scenery line: this forest's own value; the surrounding and regional readings stay in
                // its hover and in the detail shell.
                kept.add(styles.scenery(view.level(), zone));
                return List.copyOf(kept);
            })
            .orElseGet(List::of);
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(ForestryContent.FORESTRY))
            .map(zone -> styles.sceneryDetail(view.level(), zone))
            .orElse(FacilityDetail.EMPTY);
    }

    private static Component speciesName(ResourceLocation species) {
        Item item = BuiltInRegistries.ITEM.get(ForestryTrees.canonical(species));
        return item == Items.AIR
            ? Component.literal(species.toString())
            : new ItemStack(item).getHoverName();
    }

    @Override
    public void completeField(ServerLevel level, ZoneView zone, Set<BlockPos> painted) {
        ResourceLocation species = zone.parcelSettings().isPresent(ForestryContent.CROP)
            ? zone.parcelSettings().choice(ForestryContent.CROP) : ForestryContent.OAK_SAPLING;
        if (!ForestryTrees.isSapling(species)) {
            return;
        }
        String rawPath = species.getPath();
        String path = ForestryTrees.canonical(species).getPath();
        boolean square = path.equals("dark_oak_sapling") || rawPath.endsWith("/square");
        int span = square ? 2 : 1;
        int radius = square || path.equals("spruce_sapling") || path.equals("jungle_sapling")
            || path.equals("cherry_sapling") || path.equals("acacia_sapling")
            || path.equals("mangrove_propagule") ? 4 : 3;
        int height = 9;
        int reach = Math.max(1, radius + span - 1);
        Set<Cell> fence = Districts.all(colony).stream().filter(district -> district.id().equals(zone.id()))
            .findFirst().map(FieldFence::ring).orElseGet(Set::of);
        List<BlockPos> ground = painted.stream().filter(cell -> Loaded.around(level, cell, reach))
            .filter(cell -> !Facilities.protectedAt(level, cell) && !Facilities.protectedAt(level, cell.above()))
            .sorted().toList();
        Set<BlockPos> allowed = new HashSet<>(ground);
        Set<BlockPos> sown = new HashSet<>();
        List<BlockPos> growable = new ArrayList<>();
        int treeCount = 0;
        for (BlockPos cell : ground) {
            List<BlockPos> stand = new ArrayList<>(span * span);
            for (int dx = 0; dx < span; dx++) {
                for (int dz = 0; dz < span; dz++) {
                    stand.add(cell.offset(dx, 0, dz));
                }
            }
            if (!allowed.containsAll(stand) || !zone.cells().containsAll(stand)) {
                continue;
            }
            if (stand.stream().anyMatch(soil -> !ForestryTrees.canPlant(level, soil, species))) {
                continue;
            }
            List<BlockPos> bases = stand.stream().map(BlockPos::above).toList();
            if (!treeHasRoom(level, bases, radius, height, sown)) {
                continue;
            }
            boolean planted = true;
            for (BlockPos soil : stand) {
                if (!ForestryTrees.place(level, soil, species)) {
                    planted = false;
                    break;
                }
            }
            if (!planted) {
                continue;
            }
            sown.addAll(bases);
            treeCount++;
            if (stand.stream().noneMatch(soil -> nearFence(soil, fence))) {
                growable.add(cell.above());
            }
        }
        // Sow everything first, so a newly grown canopy doesn't change the layout of the other stands.
        // Choose roughly a third of the stands, leaving the two inner rows by the fence as saplings.
        growable.sort(Comparator.comparingInt(base -> random(base).nextInt()));
        int toGrow = Math.min(growable.size(), (treeCount + 1) / 3);
        for (BlockPos base : growable.subList(0, toGrow)) {
            RandomSource random = random(base);
            BlockState state = level.getBlockState(base);
            if (state.getBlock() instanceof SaplingBlock sapling) {
                sapling.advanceTree(level, base, state, random);
                state = level.getBlockState(base);
                if (state.getBlock() == sapling) {
                    sapling.advanceTree(level, base, state, random);
                }
            }
        }
        scanner.invalidate(zone.id());
        styles.markDirty(zone.id());
        sweep.nudge();
    }

    private static boolean treeHasRoom(ServerLevel level, List<BlockPos> bases, int radius, int height,
            Set<BlockPos> sown) {
        for (BlockPos base : bases) {
            for (int up = 1; up < height; up++) {
                BlockState overhead = level.getBlockState(base.above(up));
                if (!overhead.isAir() && !overhead.is(BlockTags.REPLACEABLE_BY_TREES)) {
                    return false;
                }
            }
            for (BlockPos around : BlockPos.betweenClosed(
                    base.offset(-radius, 0, -radius), base.offset(radius, 0, radius))) {
                if (bases.contains(around)) {
                    continue;
                }
                BlockState beside = level.getBlockState(around);
                if (beside.is(BlockTags.LOGS) || beside.is(BlockTags.SAPLINGS)) {
                    return false;
                }
            }
            for (BlockPos taken : sown) {
                if (claims(base, taken, radius, height)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean claims(BlockPos base, BlockPos cell, int radius, int height) {
        return Math.abs(cell.getX() - base.getX()) <= radius
            && Math.abs(cell.getZ() - base.getZ()) <= radius
            && cell.getY() >= base.getY()
            && cell.getY() < base.getY() + height;
    }

    private static boolean nearFence(BlockPos soil, Set<Cell> fence) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (fence.contains(new Cell(soil.getX() + dx, soil.getZ() + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static RandomSource random(BlockPos cell) {
        return RandomSource.create(cell.asLong());
    }

    public void tick(MinecraftServer server) {
        sweep.tick(server, this::refresh, this::goals);
    }

    public void closed(Closing why) {
        styles.close();
        atmosphere.close();
        made.untally();
        List.of(nursery, replanting, logging, thinning, selection, skidding, bucking, renewal, tidying, inspecting)
            .forEach(ForestryChores::close);
        summaries.clear();
        scanner.forgetAll();
        keepState();
    }

    private void keepState() {
        boolean changed = made.consumeChanged();
        changed |= plans.changed();
        if (changed) {
            Writer writer = Writer.of().blob(TAG_MADE, made.save()).blob(TAG_PLANS, plans.save());
            colony.keep(ForestryContent.ID, writer.tag());
            plans.clearChanged();
        }
    }

    public List<Grown> goals(ColonyView view) {
        List<Grown> goals = new ArrayList<>();
        List<Grown> work = new ArrayList<>();
        nursery.goals(view.level(), work);
        replanting.goals(view.level(), work);
        logging.goals(view.level(), work);
        thinning.goals(view.level(), work);
        selection.goals(view.level(), work);
        skidding.goals(view.level(), work);
        bucking.goals(view.level(), work);
        renewal.goals(view.level(), work);
        tidying.goals(view.level(), work);
        inspecting.goals(view.level(), work);
        goals.addAll(work);
        return goals;
    }

    void refresh(MinecraftServer server) {
        if (!colony.inventory().snapshot().coverage().complete()) {
            colony.inventory().ensureObserved();
            return;
        }
        migrate(server);
        FrontView front = Fronts.of(colony);
        Set<UUID> present = new LinkedHashSet<>();
        Map<UUID, Set<BlockPos>> presentCells = new LinkedHashMap<>();
        List<ForestryJob> nurseryJobs = new ArrayList<>();
        List<ForestryJob> replantJobs = new ArrayList<>();
        List<ForestryJob> loggingJobs = new ArrayList<>();
        List<ForestryJob> thinningJobs = new ArrayList<>();
        List<ForestryJob> selectionJobs = new ArrayList<>();
        List<ForestryJob> skidJobs = new ArrayList<>();
        List<ForestryJob> buckJobs = new ArrayList<>();
        List<ForestryJob> renewalJobs = new ArrayList<>();
        List<ForestryJob> tidyJobs = new ArrayList<>();
        List<ForestryJob> inspectJobs = new ArrayList<>();
        Set<BlockPos> nurseryAllowed = new LinkedHashSet<>();
        Set<BlockPos> replantAllowed = new LinkedHashSet<>();
        Set<BlockPos> loggingAllowed = new LinkedHashSet<>();
        Set<BlockPos> thinningAllowed = new LinkedHashSet<>();
        Set<BlockPos> selectionAllowed = new LinkedHashSet<>();
        Set<BlockPos> skidAllowed = new LinkedHashSet<>();
        Set<BlockPos> buckAllowed = new LinkedHashSet<>();
        Set<BlockPos> renewalAllowed = new LinkedHashSet<>();
        Set<BlockPos> tidyAllowed = new LinkedHashSet<>();
        Set<BlockPos> inspectAllowed = new LinkedHashSet<>();
        Map<UUID, Summary> nextSummaries = new LinkedHashMap<>();
        Map<BlockPos, Boolean> footed = new HashMap<>();
        int scanBudget = FolkwaysVanillaConfig.forestryScanBudget();
        boolean foresterAvailable = foresterAvailable();
        for (ColonyView view : colony.views(server)) {
            ServerLevel level = view.level();
            for (ZoneView zone : front.zonesIn(level)) {
                if (!zone.delegation().equals(ForestryContent.FORESTRY)) {
                    continue;
                }
                present.add(zone.id());
                presentCells.put(zone.id(), Set.copyOf(zone.cells()));
                ZoneParts parts = zone.parts();
                ResourceLocation species = zone.parcelSettings().isPresent(ForestryContent.CROP)
                    ? zone.parcelSettings().choice(ForestryContent.CROP) : ForestryContent.OAK_SAPLING;
                int intensity = Math.clamp(zone.parcelSettings().isPresent(ForestryContent.INTENSITY)
                    ? zone.parcelSettings().count(ForestryContent.INTENSITY) : 50, 0, 100);
                boolean renew = !zone.parcelSettings().isPresent(ForestryContent.RENEW)
                    || zone.parcelSettings().flag(ForestryContent.RENEW);
                StandPlan plan = syncPlan(zone, species, intensity, renew);
                Set<BlockPos> excluded = plans.excluded(zone.id());
                Set<BlockPos> retained = plans.retained(zone.id());
                if (scanBudget > 0) {
                    scanner.advance(level, zone.id(), parts.byRole(ParcelRoles.FOREST_STAND), plan,
                        excluded, retained, scanBudget);
                    scanBudget -= Math.max(0, scanner.processedLastCall());
                }
                Set<BlockPos> felled = new LinkedHashSet<>(plans.felled(zone.id()));
                List<BlockPos> stores = ForestryStore.positions(level, zone.cells());
                List<BlockPos> ordered = zone.cells().stream().sorted(SCAN_ORDER).toList();
                int treeCount = 0;
                Set<ResourceLocation> kinds = new LinkedHashSet<>();
                int saplingCount = 0;
                int standSaplings = 0;
                int standCells = 0;
                int nurseryCells = 0;
                int felledSites = 0;
                Set<BlockPos> seenLogs = new HashSet<>();
                List<ForestryJob> zoneNursery = new ArrayList<>();
                List<ForestryJob> zoneReplant = new ArrayList<>();
                List<ForestryJob> zoneLogging = new ArrayList<>();
                List<ForestryJob> zoneThinning = new ArrayList<>();
                List<ForestryJob> zoneSelection = new ArrayList<>();
                List<ForestryJob> zoneSkid = new ArrayList<>();
                List<ForestryJob> zoneBuck = new ArrayList<>();
                List<ForestryJob> zoneRenewal = new ArrayList<>();
                List<ForestryJob> zoneTidy = new ArrayList<>();
                List<ForestryJob> zoneInspect = new ArrayList<>();
                Map<String, List<BlockPos>> plantEligible = new LinkedHashMap<>();
                Map<String, List<BlockPos>> renewEligible = new LinkedHashMap<>();
                List<BlockPos> recovered = new ArrayList<>();
                int logPiles = 0;
                int trailCells = 0;
                int minX = Integer.MAX_VALUE;
                int minY = Integer.MAX_VALUE;
                int minZ = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE;
                int maxY = Integer.MIN_VALUE;
                int maxZ = Integer.MIN_VALUE;
                BlockPos firstStandCell = null;
                String firstStandRole = "";
                String firstStandParcel = "";
                ResourceLocation seedSpecies = ForestryTrees.saplingId(species);
                for (BlockPos cell : ordered) {
                    if (!Loaded.around(level, cell, 2)) {
                        continue;
                    }
                    minX = Math.min(minX, cell.getX());
                    minY = Math.min(minY, cell.getY());
                    minZ = Math.min(minZ, cell.getZ());
                    maxX = Math.max(maxX, cell.getX());
                    maxY = Math.max(maxY, cell.getY());
                    maxZ = Math.max(maxZ, cell.getZ());
                    if (level.isLoaded(cell) && isTrail(level.getBlockState(cell))) {
                        trailCells++;
                    }
                    Parcel parcel = parts.parcelAt(cell).orElse(null);
                    boolean nurseryParcel = parcel != null && (ParcelRoles.FOREST_NURSERY.equals(parcel.role())
                        || ParcelRoles.PLANT_NURSERY.equals(parcel.role()));
                    String parcelRole = parcel == null ? "" : parcel.scopeRole();
                    String parcelId = parcel == null ? "" : parcel.scopeId();
                    if (nurseryParcel) {
                        nurseryCells++;
                    } else {
                        standCells++;
                    }
                    BlockPos base = cell.above();
                    boolean loadedBase = level.isLoaded(base);
                    BlockState standing = loadedBase ? level.getBlockState(base) : null;
                    boolean sapling = standing != null && ForestryTrees.isSapling(standing);
                    if (sapling) {
                        saplingCount++;
                        if (!nurseryParcel) {
                            standSaplings++;
                        }
                        kinds.add(ForestryTrees.canonical(BuiltInRegistries.BLOCK.getKey(standing.getBlock())));
                    }
                    Optional<ForestryTrees.Trunk> trunk = nurseryParcel
                        ? Optional.empty() : ForestryTrees.trunk(level, cell);
                    if (trunk.isPresent()) {
                        ForestryTrees.Trunk found = trunk.get();
                        if (found.cells().stream().noneMatch(seenLogs::contains)) {
                            seenLogs.addAll(found.cells());
                            treeCount++;
                            kinds.add(ForestryStyles.speciesOfLog(found.log()));
                        }
                    }
                    boolean blocked = Facilities.protectedAt(level, cell)
                        || (loadedBase && Facilities.protectedAt(level, base));
                    if (blocked) {
                        continue;
                    }
                    WorldPos ground = WorldPos.of(level, cell);
                    if (nurseryParcel) {
                        nurseryAllowed.add(cell);
                        if (!sapling && ForestryTrees.canPlant(level, cell, seedSpecies)) {
                            ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                                zoneNursery.add(new ForestryJob(zone.id(), seedSpecies, ground, List.of(cell),
                                    List.of(), stances, cell, cell, parcelRole, parcelId, stores)));
                        }
                        continue;
                    }
                    if (excluded.contains(cell)) {
                        continue;
                    }
                    inspectAllowed.add(cell);
                    if (firstStandCell == null) {
                        firstStandCell = cell;
                        firstStandRole = parcelRole;
                        firstStandParcel = parcelId;
                    }
                    loggingAllowed.add(cell);
                    thinningAllowed.add(cell);
                    selectionAllowed.add(cell);
                    replantAllowed.add(cell);
                    skidAllowed.add(cell);
                    buckAllowed.add(cell);
                    renewalAllowed.add(cell);
                    tidyAllowed.add(cell);
                    boolean isFelled = felled.contains(cell);
                    if (isFelled && loadedBase && (sapling || trunk.isPresent())) {
                        recovered.add(cell);
                        felled.remove(cell);
                        isFelled = false;
                    }
                    if (isFelled) {
                        felledSites++;
                    }
                    if (!isFelled && trunk.isEmpty() && !sapling && ForestryTrees.canPlant(level, cell, seedSpecies)) {
                        plantEligible.computeIfAbsent(parcelId, ignored -> new ArrayList<>()).add(cell);
                    }
                    if (isFelled && trunk.isEmpty() && !sapling && ForestryTrees.canPlant(level, cell, seedSpecies)) {
                        renewEligible.computeIfAbsent(parcelId, ignored -> new ArrayList<>()).add(cell);
                    }
                    if (standing != null && TreeSpecies.isUnderstory(standing)) {
                        ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                            zoneTidy.add(new ForestryJob(zone.id(), seedSpecies, ground, List.of(cell),
                                List.of(), stances, cell, cell, parcelRole, parcelId, stores)));
                    }
                    if (loadedBase) {
                        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, new AABB(base),
                            entity -> entity.isAlive() && !entity.isRemoved()
                                && entity.getItem().is(ItemTags.LOGS));
                        if (!items.isEmpty()) {
                            logPiles++;
                            BlockPos itemPos = items.getFirst().blockPosition();
                            if (isFelled) {
                                ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                                    zoneBuck.add(new ForestryJob(zone.id(), seedSpecies, ground, List.of(cell),
                                        List.of(), stances, cell, cell, parcelRole, parcelId, stores)));
                            } else {
                                ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                                    zoneSkid.add(new ForestryJob(zone.id(), seedSpecies, ground, List.of(itemPos),
                                        List.of(), stances, cell, itemPos, parcelRole, parcelId, stores)));
                            }
                        }
                    }
                }
                for (BlockPos cell : recovered) {
                    plans.clearFelled(zone.id(), cell);
                }
                int standingTrees = 0;
                int plannedHarvest = 0;
                for (Parcel parcel : parts.byRole(ParcelRoles.FOREST_STAND)) {
                    String parcelId = parcel.id();
                    String parcelRole = parcel.scopeRole();
                    StandInventory inventory = scanner.inventory(zone.id(), parcelId).orElse(null);
                    if (inventory != null) {
                        standingTrees += inventory.treeCount();
                        ForestryPlanning.HarvestSelection selection = ForestryPlanning.chooseHarvest(inventory, plan);
                        boolean thin = plan.harvestMethod().equals(ForestryWork.THINNING);
                        for (TreeRef tree : selection.chosen()) {
                            BlockPos root = tree.root();
                            if (felled.contains(root) || Facilities.protectedAt(level, root)
                                    || Facilities.protectedAt(level, tree.base())) {
                                continue;
                            }
                            String jobRole = parts.parcelAt(root).map(Parcel::scopeRole).orElse(parcelRole);
                            String jobParcel = parts.parcelAt(root).map(Parcel::scopeId).orElse(parcelId);
                            WorldPos ground = WorldPos.of(level, root);
                            ResourceLocation treeSpecies = tree.species().sapling();
                            List<BlockPos> trunkCells = tree.trunk();
                            List<BlockPos> canopy = tree.canopy();
                            boolean selected = plans.isSelected(zone.id(), root);
                            ForestryTrees.footings(level, tree.base(), footed).ifPresent(stances -> {
                                if (thin) {
                                    zoneThinning.add(new ForestryJob(zone.id(), treeSpecies, ground, trunkCells,
                                        canopy, stances, root, root, jobRole, jobParcel, stores));
                                } else {
                                    zoneLogging.add(new ForestryJob(zone.id(), treeSpecies, ground, trunkCells,
                                        canopy, stances, root, root, jobRole, jobParcel, stores));
                                }
                                if (!selected) {
                                    zoneSelection.add(new ForestryJob(zone.id(), treeSpecies, ground, trunkCells,
                                        canopy, stances, root, root, jobRole, jobParcel, stores));
                                }
                            });
                            plannedHarvest++;
                        }
                    }
                    List<BlockPos> plantCells = plantEligible.getOrDefault(parcelId, List.of());
                    for (ForestryPlanning.PlantSlot slot
                            : ForestryPlanning.planPlanting(parcel.cells(), excluded, plantCells, plan, seedSpecies)) {
                        BlockPos cell = slot.cell();
                        if (Facilities.protectedAt(level, cell) || Facilities.protectedAt(level, cell.above())
                                || !ForestryTrees.canPlant(level, cell, slot.species())) {
                            continue;
                        }
                        WorldPos ground = WorldPos.of(level, cell);
                        ForestryTrees.footings(level, cell.above(), footed).ifPresent(stances ->
                            zoneReplant.add(new ForestryJob(zone.id(), slot.species(), ground, List.of(cell),
                                List.of(), stances, cell, cell, parcelRole, parcelId, stores)));
                    }
                    List<BlockPos> renewCells = renewEligible.getOrDefault(parcelId, List.of());
                    for (ForestryPlanning.PlantSlot slot
                            : ForestryPlanning.planPlanting(parcel.cells(), excluded, renewCells, plan, seedSpecies)) {
                        BlockPos cell = slot.cell();
                        if (Facilities.protectedAt(level, cell) || Facilities.protectedAt(level, cell.above())
                                || !ForestryTrees.canPlant(level, cell, slot.species())) {
                            continue;
                        }
                        WorldPos ground = WorldPos.of(level, cell);
                        ForestryTrees.footings(level, cell.above(), footed).ifPresent(stances ->
                            zoneRenewal.add(new ForestryJob(zone.id(), slot.species(), ground, List.of(cell),
                                List.of(), stances, cell, cell, parcelRole, parcelId, stores)));
                    }
                }
                if (firstStandCell != null && (treeCount > 0 || felledSites > 0 || standSaplings > 0)) {
                    BlockPos patrol = firstStandCell;
                    String patrolRole = firstStandRole;
                    String patrolParcel = firstStandParcel;
                    WorldPos patrolGround = WorldPos.of(level, patrol);
                    ForestryTrees.footings(level, patrol.above(), footed).ifPresent(stances ->
                        zoneInspect.add(new ForestryJob(zone.id(), seedSpecies, patrolGround, List.of(patrol),
                            List.of(), stances, patrol, patrol, patrolRole, patrolParcel, stores)));
                }
                int harvestJobs = zoneLogging.size() + zoneThinning.size();
                int plannedRetain = Math.max(0, standingTrees - plannedHarvest);
                int stock = standingTrees + felledSites + standSaplings;
                int standingPercent = stock <= 0 ? 0 : (int) Math.round(100.0D * standingTrees / stock);
                boolean recovering = felledSites > 0 || !zoneRenewal.isEmpty() || standSaplings > 0;
                int health = health(treeCount, kinds.size(), standSaplings, felledSites, standingPercent,
                    standCells, nurseryCells, saplingCount);
                int progress = progress(plannedHarvest, zoneRenewal.size(), zoneReplant.size(), felledSites);
                int retainedTrees = (int) retained.stream().filter(zone.cells()::contains).count();
                HarvestLimit harvestLimit = harvestLimit(plan, treeCount, plannedHarvest);
                ReplantLimit replantLimit = replantLimit(plan, zoneReplant.size() + zoneRenewal.size());
                loggingJobs.addAll(zoneLogging);
                thinningJobs.addAll(zoneThinning);
                selectionJobs.addAll(zoneSelection);
                nurseryJobs.addAll(zoneNursery);
                replantJobs.addAll(zoneReplant);
                skidJobs.addAll(zoneSkid);
                buckJobs.addAll(zoneBuck);
                renewalJobs.addAll(zoneRenewal);
                tidyJobs.addAll(zoneTidy);
                inspectJobs.addAll(zoneInspect);
                nextSummaries.put(zone.id(), new Summary(species, intensity, renew, treeCount, kinds.size(),
                    saplingCount, standCells, nurseryCells, zoneNursery.size(), zoneReplant.size(),
                    harvestJobs, zoneSkid.size(), zoneRenewal.size(), zoneSelection.size(), zoneBuck.size(),
                    zoneTidy.size(), plannedHarvest, plannedRetain, zoneRenewal.size(), standingPercent,
                    recovering, felledSites, standSaplings, health, progress, retainedTrees, logPiles, trailCells,
                    zoneInspect.size(), foresterAvailable, harvestLimit, replantLimit));
                BlockPos center = minX <= maxX ? new BlockPos((minX + maxX) / 2, (minY + maxY) / 2,
                    (minZ + maxZ) / 2) : firstStandCell;
                if (center != null) {
                    atmosphere.cue(level, zone.id(), center,
                        treeCount > 0 || felledSites > 0 || logPiles > 0 || trailCells > 0 || standSaplings > 0);
                }
                styles.observe(level, zone, plans.isConfigured(zone.id()));
            }
        }
        styles.retain(present);
        atmosphere.retain(present);
        scanner.retain(present);
        plans.retainFelled(presentCells);
        plans.retainMarkers(presentCells);
        plans.retainSelected(presentCells);
        summaries.clear();
        summaries.putAll(nextSummaries);
        nursery.settle(nurseryJobs, nurseryAllowed);
        replanting.settle(replantJobs, replantAllowed);
        logging.settle(loggingJobs, loggingAllowed);
        thinning.settle(thinningJobs, thinningAllowed);
        selection.settle(selectionJobs, selectionAllowed);
        skidding.settle(skidJobs, skidAllowed);
        bucking.settle(buckJobs, buckAllowed);
        renewal.settle(renewalJobs, renewalAllowed);
        tidying.settle(tidyJobs, tidyAllowed);
        inspecting.settle(inspectJobs, inspectAllowed);
        announce(server);
        keepState();
    }

    private void migrate(MinecraftServer server) {
        if (!plans.migrationDone()) {
            List<ForestryPlans.Migrated> moved = new ArrayList<>();
            for (ColonyView view : colony.views(server)) {
                ServerLevel level = view.level();
                ColonyFront front = ColonyFront.of(colony);
                List<ZoneView> snapshot = new ArrayList<>(front.zonesIn(level));
                for (ZoneView zone : snapshot) {
                    if (!zone.delegation().equals(FarmingContent.PLOT)) {
                        continue;
                    }
                    if (!zone.parcelSettings().isPresent(ForestryContent.CROP)) {
                        continue;
                    }
                    ResourceLocation crop = zone.parcelSettings().choice(ForestryContent.CROP);
                    if (!ForestryTrees.isSapling(crop)) {
                        continue;
                    }
                    Set<BlockPos> cells = Set.copyOf(zone.cells());
                    if (cells.isEmpty() || !ForestryTrees.hasTree(level, cells)) {
                        continue;
                    }
                    ColonySettings settings = front.drawn(zone.id()).orElseGet(ColonySettings::empty);
                    List<Parcel> parcels = new ArrayList<>(zone.parts().explicitParcels());
                    front.erase(zone.id());
                    front.putZone(level, zone.id(), ForestryContent.FORESTRY, cells, settings);
                    for (Parcel parcel : parcels) {
                        ResourceLocation role = ParcelRoles.PLANT_NURSERY.equals(parcel.role())
                            ? ParcelRoles.FOREST_NURSERY : ParcelRoles.FOREST_STAND;
                        front.addParcel(level, zone.id(), parcel.withRole(role));
                    }
                    moved.add(new ForestryPlans.Migrated(zone.id(), level.dimension().location(),
                        ForestryTrees.canonical(crop), cells.size(), parcels.size()));
                }
            }
            plans.markMigrationDone(server.overworld().getGameTime(), moved);
            keepState();
        }
        announce(server);
    }

    private void announce(MinecraftServer server) {
        if (!plans.migrationDone() || plans.migrationCount() == 0 || plans.notified()) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }
        Component notice = Component.translatable("folkways.forestry.migration.notice",
            plans.migrationCount());
        for (ServerPlayer player : players) {
            player.sendSystemMessage(notice);
        }
        plans.markNotified();
        keepState();
    }
}
