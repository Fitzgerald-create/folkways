package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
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
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.world.api.Loaded;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.farming.Felling;
import io.github.izakyl.folkways.vanilla.forestry.stand.ForestryWork;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandInventory;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandScanner;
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

    private record Summary(ResourceLocation species, int intensity, boolean renewal, int treeCount, int speciesKinds,
            int saplingCount, int standCells, int nurseryCells, int nurseryJobs, int replantJobs, int loggingJobs,
            int skidJobs, int renewalJobs) {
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
    private final ForestryChores skidding;
    private final ForestryChores renewal;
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
        this.logging = new ForestryChores("logging", LoggingNode::new, sweep::nudge, made, chore -> {
            plans.markFelled(chore.job().zone(), chore.job().cell());
            keepState();
            styles.markDirty(chore.job().zone());
            sweep.nudge();
        });
        this.renewal = new ForestryChores("renewal", RenewalNode::new, sweep::nudge, made, chore -> {
            plans.clearFelled(chore.job().zone(), chore.job().cell());
            keepState();
            styles.markDirty(chore.job().zone());
            sweep.nudge();
        });
        this.nursery = new ForestryChores("nursery", NurseryNode::new, sweep::nudge, made);
        this.replanting = new ForestryChores("replanting", ReplantNode::new, sweep::nudge, made);
        this.skidding = new ForestryChores("skidding", SkidNode::new, sweep::nudge, made);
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
        StandPlan plan = plans.plan(zone.id());
        if (plan == null) {
            plan = StandPlan.fromSettings(species, intensity, renew);
            plans.setPlan(zone.id(), plan);
            syncedIntensity.put(zone.id(), intensity);
            return plan;
        }
        Integer last = syncedIntensity.put(zone.id(), intensity);
        if (last != null && last != intensity) {
            plan = plan.withIntensity(intensity);
            plans.setPlan(zone.id(), plan);
            scanner.invalidate(zone.id());
            styles.markDirty(zone.id());
        }
        return plan;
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
                }
                if (plans.migratedZone(zone.id())) {
                    lines.add(Line.text(Component.translatable("folkways.forestry.card.migrated_zone")));
                }
                lines.addAll(styles.lines(view.level(), zone));
                return List.copyOf(lines);
            }).orElseGet(List::of);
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
        made.untally();
        List.of(nursery, replanting, logging, skidding, renewal).forEach(ForestryChores::close);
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
        skidding.goals(view.level(), work);
        renewal.goals(view.level(), work);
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
        List<ForestryJob> skidJobs = new ArrayList<>();
        List<ForestryJob> renewalJobs = new ArrayList<>();
        Set<BlockPos> nurseryAllowed = new LinkedHashSet<>();
        Set<BlockPos> replantAllowed = new LinkedHashSet<>();
        Set<BlockPos> loggingAllowed = new LinkedHashSet<>();
        Set<BlockPos> skidAllowed = new LinkedHashSet<>();
        Set<BlockPos> renewalAllowed = new LinkedHashSet<>();
        Map<UUID, Summary> nextSummaries = new LinkedHashMap<>();
        Map<BlockPos, Boolean> footed = new HashMap<>();
        int scanBudget = FolkwaysVanillaConfig.forestryScanBudget();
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
                if (scanBudget > 0) {
                    scanner.advance(level, zone.id(), parts.byRole(ParcelRoles.FOREST_STAND), plan,
                        plans.excluded(zone.id()), plans.retained(zone.id()), scanBudget);
                    scanBudget -= Math.max(0, scanner.processedLastCall());
                }
                Set<BlockPos> felled = plans.felled(zone.id());
                List<BlockPos> ordered = zone.cells().stream().sorted(SCAN_ORDER).toList();
                int treeCount = 0;
                Set<ResourceLocation> kinds = new LinkedHashSet<>();
                int saplingCount = 0;
                int standCells = 0;
                int nurseryCells = 0;
                Set<BlockPos> seenLogs = new HashSet<>();
                List<ForestryJob> zoneNursery = new ArrayList<>();
                List<ForestryJob> zoneReplant = new ArrayList<>();
                List<ForestryJob> zoneLogging = new ArrayList<>();
                List<ForestryJob> zoneSkid = new ArrayList<>();
                List<ForestryJob> zoneRenewal = new ArrayList<>();
                for (BlockPos cell : ordered) {
                    if (!Loaded.around(level, cell, 2)) {
                        continue;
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
                        if (!sapling && ForestryTrees.canPlant(level, cell, species)) {
                            ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                                zoneNursery.add(new ForestryJob(zone.id(), species, ground, List.of(cell),
                                    List.of(), stances, cell, cell, parcelRole, parcelId)));
                        }
                        continue;
                    }
                    loggingAllowed.add(cell);
                    replantAllowed.add(cell);
                    skidAllowed.add(cell);
                    boolean isFelled = felled.contains(cell);
                    if (isFelled) {
                        renewalAllowed.add(cell);
                    }
                    if (trunk.isPresent() && !isFelled && ForestryTrees.matches(species, trunk.get().log())) {
                        ForestryTrees.Trunk found = trunk.get();
                        List<BlockPos> canopy = Felling.canopy(level, found.cells());
                        ForestryTrees.footings(level, found.base(), footed).ifPresent(stances ->
                            zoneLogging.add(new ForestryJob(zone.id(), species, ground,
                                found.cells(), canopy, stances, cell, found.base(), parcelRole, parcelId)));
                    }
                    if (!isFelled && trunk.isEmpty() && !sapling && ForestryTrees.canPlant(level, cell, species)) {
                        ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                            zoneReplant.add(new ForestryJob(zone.id(), species, ground, List.of(cell),
                                List.of(), stances, cell, cell, parcelRole, parcelId)));
                    }
                    if (isFelled && renew && trunk.isEmpty() && !sapling
                            && ForestryTrees.canPlant(level, cell, species)) {
                        ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                            zoneRenewal.add(new ForestryJob(zone.id(), species, ground, List.of(cell),
                                List.of(), stances, cell, cell, parcelRole, parcelId)));
                    }
                    if (loadedBase) {
                        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, new AABB(base),
                            entity -> entity.isAlive() && !entity.isRemoved()
                                && entity.getItem().is(ItemTags.LOGS));
                        if (!items.isEmpty()) {
                            BlockPos itemPos = items.getFirst().blockPosition();
                            ForestryTrees.footings(level, base, footed).ifPresent(stances ->
                                zoneSkid.add(new ForestryJob(zone.id(), species, ground, List.of(itemPos),
                                    List.of(), stances, cell, itemPos, parcelRole, parcelId)));
                        }
                    }
                }
                int keep = intensity <= 0 ? 0
                    : Math.min(zoneLogging.size(),
                        Math.max(1, (int) Math.ceil(zoneLogging.size() * intensity / 100.0D)));
                List<ForestryJob> chosen = zoneLogging.size() <= keep
                    ? zoneLogging : zoneLogging.subList(0, keep);
                loggingJobs.addAll(chosen);
                nurseryJobs.addAll(zoneNursery);
                replantJobs.addAll(zoneReplant);
                skidJobs.addAll(zoneSkid);
                renewalJobs.addAll(zoneRenewal);
                nextSummaries.put(zone.id(), new Summary(species, intensity, renew, treeCount, kinds.size(),
                    saplingCount, standCells, nurseryCells, zoneNursery.size(), zoneReplant.size(),
                    chosen.size(), zoneSkid.size(), zoneRenewal.size()));
                styles.observe(level, zone);
            }
        }
        styles.retain(present);
        scanner.retain(present);
        plans.retainFelled(presentCells);
        plans.retainMarkers(presentCells);
        summaries.clear();
        summaries.putAll(nextSummaries);
        nursery.settle(nurseryJobs, nurseryAllowed);
        replanting.settle(replantJobs, replantAllowed);
        logging.settle(loggingJobs, loggingAllowed);
        skidding.settle(skidJobs, skidAllowed);
        renewal.settle(renewalJobs, renewalAllowed);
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
                        front.addParcel(level, zone.id(), new Parcel(parcel.id(), role, parcel.cells(),
                            parcel.settings(), parcel.name(), parcel.parentParcel()));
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
