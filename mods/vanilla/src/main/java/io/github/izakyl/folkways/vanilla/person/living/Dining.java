package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.work.support.WorkerTopics;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.inventory.api.InventorySnapshot;
import io.github.izakyl.folkways.core.inventory.api.Stash;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.Gait;
import io.github.izakyl.folkways.core.schedule.api.ScheduleClock;
import io.github.izakyl.folkways.core.schedule.api.ScheduleGate;
import io.github.izakyl.folkways.core.schedule.api.ScheduleKind;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Need;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.work.api.Urge;
import io.github.izakyl.folkways.core.work.api.WorkEffort;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.world.api.Footing;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.world.api.WorldSpaces;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.combat.ThreatMap;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.Level;

// Furniture is surveyed once per colony sweep. Food stays in the real table or world block across reloads.
final class Dining {
    private final Colony colony;
    private final LivingPresence living;
    private final DiningSupplies supplies;
    private final java.util.random.RandomGenerator random;
    private volatile List<Table> tables = List.of();
    private List<ZoneKey> geometry = List.of();
    private record ZoneRef(ResourceKey<Level> dimension, UUID id) { }
    private record ZoneSurvey(ZoneKey key, ServerLevel level, BlockWatch.Handle watch) { }
    private final Map<ZoneRef, ZoneSurvey> watches = new HashMap<>();
    private final Map<ZoneRef, Survey> surveyed = new HashMap<>();
    private volatile List<Pantry> pantries = List.of();
    private final Map<UUID, UUID> venues = new ConcurrentHashMap<>();
    private boolean geometryDirty = true;
    private final Map<WorldPos, Servings> servings = new HashMap<>();
    private final Map<WorldPos, UUID> seats = new ConcurrentHashMap<>();
    private final Map<Portion, UUID> portions = new ConcurrentHashMap<>();
    private final Map<UUID, BarDrink> drinks = new ConcurrentHashMap<>();
    private final Map<UUID, Meal> meals = new ConcurrentHashMap<>();
    private final Map<Refill, ItemSpec> refills = new ConcurrentHashMap<>();

    record Seat(BlockPos chair, BlockPos approach) { }
    private static final int MAX_TABLE_CELLS = 128;
    static final int MAX_DINING_ZONE_CELLS = 4096;
    // A dining venue is a walk and a meal: farther than this, a resident eats what it carries instead.
    private static final int VENUE_REACH = 48;
    // How many venue tables one choice may ask the pathfinder about.
    private static final int VENUE_PROBES = 3;
    // How long a meal holds its seat and its portion while the resident walks to it.
    private static final int MEAL_TRAVEL_TICKS = 500;
    /** The tag a leisure facility family carries to be a place a resident may eat in. */
    static final ResourceLocation VENUE_TAG = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "dining");
    /** A dining area's table serves its own menu; a venue's table serves whatever food it really holds. */
    record Table(ServerLevel level, UUID zone, BlockPos at, Optional<ItemSpec> menu, int target,
                 Set<BlockPos> tops, List<Seat> seats, List<BlockPos> approaches, boolean display, boolean provider) { }
    private static final int PLACED = -1;
    private record Portion(WorldPos at, int slot) { }
    private record Choice(Table table, Seat seat, BlockPos source, int slot, InventorySnapshot.Version version,
                          ItemStack expected) { }
    /** A storage container inside a dining venue: where a venue meal really takes its food from. */
    private record Pantry(ServerLevel level, UUID zone, BlockPos at) { }
    /** What one zone's survey found: the tables it sets, and for a venue the storage it keeps. */
    private record Survey(List<Table> tables, List<Pantry> pantries) { }
    private record Servings(InventorySnapshot.Version version, Optional<ItemSpec> menu, List<Integer> slots) { }
    private record ZoneKey(ResourceKey<Level> dimension, UUID id, Set<BlockPos> cells, Optional<ItemSpec> food,
                           Optional<ItemSpec> drink, int target, Set<Long> loaded) { }
    private record Refill(Portion portion, UUID zone, ItemSpec menu, int target) { }

    private static Refill refill(Table table, int slot) {
        return new Refill(new Portion(WorldPos.of(table.level, table.at), slot), table.zone,
            table.menu.orElseThrow(() -> new IllegalStateException("a venue table is never restocked")), table.target);
    }

    Dining(Colony colony, LivingPresence living) { this(colony, living, new java.util.Random()); }

    Dining(Colony colony, LivingPresence living, java.util.random.RandomGenerator random) {
        this.colony = colony;
        this.living = living;
        this.random = random;
        this.supplies = new DiningSupplies(colony, random);
    }

    void refresh(MinecraftServer server) {
        for (ColonyView view : colony.views(server)) {
            for (var resident : view.residents()) {
                if (meals.values().stream().noneMatch(meal -> meal.who.resident().id().equals(resident.id()))
                        && drinks.values().stream().noneMatch(drink -> drink.who.resident().id().equals(resident.id()))
                        && view.level().getEntity(resident.id()) instanceof Mob body) { DiningTables.stand(body); }
            }
        }
        List<ZoneKey> next = geometry(server);
        if (!geometryDirty && geometry.equals(next) && !DiningTables.unknownGeometry()) {
            supplies.observe();
            return;
        }
        geometryDirty = false;
        geometry = next;
        Set<ZoneRef> active = new HashSet<>();
        for (ZoneKey key : next) {
            if (!key.cells().isEmpty() && key.cells().size() <= MAX_DINING_ZONE_CELLS) {
                active.add(new ZoneRef(key.dimension(), key.id()));
            }
        }
        watches.entrySet().removeIf(entry -> {
            if (active.contains(entry.getKey())) {
                return false;
            }
            entry.getValue().watch().close();
            surveyed.remove(entry.getKey());
            return true;
        });
        if (DiningTables.unknownGeometry()) {
            surveyed.clear();
        }
        supplies.refresh(server);
        supplies.observe();
        List<Table> found = new ArrayList<>();
        List<Pantry> foundPantries = new ArrayList<>();
        Set<WorldPos> seen = new HashSet<>();
        for (ColonyView view : colony.views(server)) {
            ServerLevel level = view.level();
            for (ZoneView zone : Fronts.of(colony).zonesIn(level)) {
                if (!dining(zone)) { continue; }
                ZoneRef ref = new ZoneRef(level.dimension(), zone.id());
                ZoneKey key = next.stream().filter(candidate -> candidate.dimension().equals(ref.dimension())
                    && candidate.id().equals(ref.id())).findFirst().orElse(null);
                if (key == null || zone.cells().isEmpty() || zone.cells().size() > MAX_DINING_ZONE_CELLS) {
                    continue;
                }
                ZoneSurvey previous = watches.get(ref);
                if (previous == null || previous.level() != level) {
                    if (previous != null) {
                        previous.watch().close();
                    }
                    var watch = BlockWatch.immediate(level, shape(zone), DiningTables.geometryInterest(),
                        changes -> invalidate(ref));
                    watches.put(ref, new ZoneSurvey(key, level, watch));
                    surveyed.remove(ref);
                } else if (!previous.key().equals(key)) {
                    if (!previous.key().cells().equals(key.cells())) {
                        previous.watch().reshape(shape(zone));
                    }
                    watches.put(ref, new ZoneSurvey(key, level, previous.watch()));
                    surveyed.remove(ref);
                }
                Survey local = surveyed.computeIfAbsent(ref, ignored -> survey(level, zone));
                foundPantries.addAll(local.pantries());
                Set<Set<BlockPos>> rejected = new HashSet<>();
                for (Table table : local.tables()) {
                    if (seen.contains(WorldPos.of(level, table.at()))) {
                        rejected.add(table.tops());
                    }
                }
                for (Table table : local.tables()) {
                    if (!rejected.contains(table.tops()) && seen.add(WorldPos.of(level, table.at()))) {
                        found.add(table);
                    }
                }
            }
        }
        for (Table previous : tables) {
            if (unavailable(previous.level, previous.at) && current(previous)
                    && seen.add(WorldPos.of(previous.level, previous.at))) {
                found.add(previous);
            }
        }
        tables = List.copyOf(found);
        pantries = List.copyOf(foundPantries);
        servings.keySet().retainAll(tables.stream().map(table -> WorldPos.of(table.level, table.at)).toList());
        for (ServerLevel level : server.getAllLevels()) {
            colony.inventory().observe(DiningInventory.ID, level, tables.stream()
                .filter(table -> table.level == level && table.display && !table.provider)
                .map(table -> WorldPos.of(level, table.at)).toList());
            DiningInventory.update(colony, level, tables.stream()
                .filter(table -> table.level == level && table.display && table.provider)
                .map(table -> WorldPos.of(level, table.at))
                .sorted(Comparator.comparing(at -> at.toString())).toList(), complete(level));
        }
        refills.keySet().removeIf(refill -> tables.stream().filter(table -> table.menu.isPresent())
            .noneMatch(table -> refill.equals(refill(table, refill.portion.slot))));
    }

    private static BlockWatch.Shape shape(ZoneView zone) {
        Set<BlockPos> dependencies = new HashSet<>();
        int adapter = DiningTables.geometryRadius() - 3;
        for (BlockPos mark : zone.cells()) {
            for (BlockPos furniture : List.of(mark, mark.above())) {
                BlockPos.betweenClosed(furniture.offset(-adapter, -adapter, -adapter),
                    furniture.offset(adapter, adapter, adapter)).forEach(at -> dependencies.add(at.immutable()));
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos adjacent = furniture.relative(side);
                    footingReads(dependencies, adjacent);
                    if (includes(zone, adjacent)) {
                        for (Direction aisle : Direction.Plane.HORIZONTAL) {
                            footingReads(dependencies, adjacent.relative(aisle));
                        }
                    }
                }
            }
        }
        return BlockWatch.Shape.cells(dependencies);
    }

    private static void footingReads(Set<BlockPos> cells, BlockPos feet) {
        cells.add(feet.below());
        cells.add(feet);
        cells.add(feet.above());
    }

    private void invalidate(ZoneRef zone) {
        surveyed.remove(zone);
        for (Table table : tables) {
            if (table.zone().equals(zone.id()) && table.level().dimension().equals(zone.dimension())) {
                servings.remove(WorldPos.of(table.level(), table.at()));
            }
        }
        geometryDirty = true;
    }

    private Survey survey(ServerLevel level, ZoneView zone) {
        List<Table> found = new ArrayList<>();
        Optional<ItemSpec> food = menu(zone);
        if (food.isEmpty() && !venue(zone)) {
            return new Survey(List.of(), List.of());
        }
        Set<BlockPos> candidates = tableCells(level, zone);
        Set<BlockPos> remaining = new HashSet<>(candidates);
        while (!remaining.isEmpty()) {
            BlockPos first = remaining.iterator().next();
            Set<BlockPos> tops = component(first, candidates);
            remaining.removeAll(tops);
            if (tops.size() > MAX_TABLE_CELLS) {
                continue;
            }
            var chairs = new LinkedHashMap<BlockPos, Seat>();
            for (BlockPos at : tops) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos chair = at.relative(side);
                    if (tops.contains(chair) || !includes(zone, chair) || !level.isLoaded(chair)
                            || !DiningTables.chair(level, chair)) {
                        continue;
                    }
                    // Every physical chair appears once, even when it borders several table cells.
                    // Prefer the aisle directly behind the chair, not the gap shared with
                    // another chair along the same table. Side approaches still work against walls.
                    var aisles = new ArrayList<Direction>();
                    aisles.add(side);
                    for (Direction aisle : Direction.Plane.HORIZONTAL) {
                        if (aisle != side) { aisles.add(aisle); }
                    }
                    for (Direction aisle : aisles) {
                        BlockPos approach = chair.relative(aisle);
                        if (!tops.contains(approach) && level.isLoaded(approach)
                                && Footing.withFeetAt(level, approach) && level.getFluidState(approach).isEmpty()) {
                            chairs.putIfAbsent(chair.immutable(), new Seat(chair.immutable(), approach.immutable()));
                            break;
                        }
                    }
                }
            }
            if (!chairs.isEmpty()) {
                List<Seat> seats = List.copyOf(chairs.values());
                Set<BlockPos> approaches = new HashSet<>();
                seats.forEach(seat -> approaches.add(seat.approach));
                for (BlockPos at : tops) {
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        BlockPos edge = at.relative(side);
                        if (!tops.contains(edge) && level.isLoaded(edge) && Footing.withFeetAt(level, edge)
                                && level.getFluidState(edge).isEmpty()) {
                            approaches.add(edge.immutable());
                        }
                    }
                }
                for (BlockPos at : tops) {
                    found.add(new Table(level, zone.id(), at, food, servings(zone), tops, seats,
                        List.copyOf(approaches), DiningTables.inventory(level, at).isPresent(),
                        Containers.at(level, at).isEmpty()));
                }
            }
        }
        return new Survey(List.copyOf(found), venue(zone) ? stores(level, zone) : List.of());
    }

    /**
     * The storage containers a venue really keeps inside its own zone. A dining table is not one of them: a venue
     * meal takes its food from the venue's own storage, never from a display and never from a plate. A chest whose
     * loot table has not rolled yet is left alone, because eating from it would create food out of nothing.
     */
    private static List<Pantry> stores(ServerLevel level, ZoneView zone) {
        if (zone.cells().size() > MAX_DINING_ZONE_CELLS) { return List.of(); }
        List<Pantry> found = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        for (BlockPos floor : zone.cells()) {
            for (BlockPos at : List.of(floor, floor.above())) {
                BlockPos cell = at.immutable();
                if (!seen.add(cell) || !level.isLoaded(cell) || DiningTables.table(level, cell)) { continue; }
                if (Containers.at(level, cell).filter(Containers::known).isPresent()) {
                    found.add(new Pantry(level, zone.id(), cell));
                }
            }
        }
        return List.copyOf(found);
    }

    private boolean unavailable(ServerLevel level, BlockPos at) {
        return !level.isLoaded(at) || colony.inventory().snapshot().store(WorldPos.of(level, at))
            .filter(store -> store.state() == InventorySnapshot.State.UNLOADED).isPresent();
    }

    private boolean complete(ServerLevel level) {
        for (ZoneView zone : Fronts.of(colony).zonesIn(level)) {
            if (!dining(zone)) { continue; }
            if (!venue(zone) && zone.settings().items(LivingContent.DINING_FOOD.key()).isEmpty()
                    && zone.settings().items(LivingContent.DINING_DRINK.key()).isEmpty()) { continue; }
            for (BlockPos cell : zone.cells()) {
                if (!level.isLoaded(cell) || !level.isLoaded(cell.above())) { return false; }
            }
        }
        return true;
    }

    private List<ZoneKey> geometry(MinecraftServer server) {
        List<ZoneKey> result = new ArrayList<>();
        for (ColonyView view : colony.views(server)) {
            for (ZoneView zone : Fronts.of(colony).zonesIn(view.level())) {
                if (!dining(zone)) { continue; }
                Set<Long> chunks = new HashSet<>();
                for (BlockPos cell : zone.cells()) {
                    int radius = DiningTables.geometryRadius();
                    for (int x = (cell.getX() - radius) >> 4; x <= (cell.getX() + radius) >> 4; x++) {
                        for (int z = (cell.getZ() - radius) >> 4; z <= (cell.getZ() + radius) >> 4; z++) {
                            if (view.level().hasChunk(x, z)) { chunks.add(ChunkPos.asLong(x, z)); }
                        }
                    }
                }
                result.add(new ZoneKey(view.level().dimension(), zone.id(), Set.copyOf(zone.cells()),
                    menu(zone), zone.settings().items(LivingContent.DINING_DRINK.key()),
                    servings(zone), Set.copyOf(chunks)));
            }
        }
        result.sort(Comparator.comparing((ZoneKey key) -> key.dimension.location().toString())
            .thenComparing(ZoneKey::id));
        return List.copyOf(result);
    }

    /** A zone a resident may eat in: a dining area, or a public venue whose family is tagged for dining. */
    private static boolean dining(ZoneView zone) {
        return zone.delegation().equals(LivingContent.DINING) || venue(zone);
    }

    /** Whether this zone is a leisure facility the colony holds whose family data is tagged for dining. */
    private static boolean venue(ZoneView zone) {
        return LeisureFamilies.of(zone.delegation()).filter(family -> family.implemented())
            .map(family -> family.tags().contains(VENUE_TAG)).orElse(false);
    }

    /** What a zone's tables serve: a dining area's own menu, or nothing at all for a venue that keeps none. */
    private static Optional<ItemSpec> menu(ZoneView zone) {
        return venue(zone) ? Optional.empty() : zone.settings().items(LivingContent.DINING_FOOD.key());
    }

    /** How many servings a zone's table is set for; a venue keeps no menu, so it serves only what is there. */
    private static int servings(ZoneView zone) {
        return venue(zone) ? 1 : Math.clamp(zone.settings().count(LivingContent.DINING_SERVINGS.key()), 1, 4);
    }

    /** Whether this table serves this stack: its menu, or any real food at all for a venue that keeps none. */
    private static boolean onMenu(Table table, ItemStack stack) {
        return table.menu.map(menu -> Goods.matches(stack, menu)).orElseGet(() -> edible(stack, null));
    }

    /** Whether this zone still serves the table: its dining menu, or the venue it is for a table that keeps none. */
    private static boolean serves(ZoneView zone, Table table) {
        return table.menu.map(menu -> zone.delegation().equals(LivingContent.DINING)
                && servings(zone) == table.target
                && zone.settings().items(LivingContent.DINING_FOOD.key()).filter(menu::equals).isPresent())
            .orElseGet(() -> venue(zone));
    }

    private static Set<BlockPos> tableCells(ServerLevel level, ZoneView zone) {
        // Inspect only explicitly marked cells and the furniture immediately above their floor.
        if (zone.cells().size() > MAX_DINING_ZONE_CELLS) { return Set.of(); }
        Set<BlockPos> cells = new HashSet<>();
        for (BlockPos floor : zone.cells()) for (BlockPos at : List.of(floor, floor.above())) {
            if (level.isLoaded(at) && DiningTables.table(level, at)) cells.add(at.immutable());
        }
        return cells;
    }

    private static Set<BlockPos> component(BlockPos first, Set<BlockPos> candidates) {
        if (!candidates.contains(first)) { return Set.of(); }
        Set<BlockPos> found = new HashSet<>();
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        found.add(first); pending.add(first);
        while (!pending.isEmpty()) {
            BlockPos at = pending.remove();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = at.relative(side);
                if (candidates.contains(next) && found.add(next)) pending.add(next);
            }
        }
        return Set.copyOf(found);
    }

    List<Grown> goals(ColonyView view) {
        if (geometryDirty) { refresh(view.level().getServer()); }
        List<Grown> wanted = new ArrayList<>(supplies.goals(view));
        Set<Refill> pending = new HashSet<>();
        Set<WorldPos> unknown = new HashSet<>();
        var snapshot = colony.inventory().snapshot();
        for (Table table : tables) {
            // A venue is never restocked: it serves the food the colony already put on its tables.
            if (table.menu.isEmpty() || table.level != view.level() || !current(table)) { continue; }
            var display = snapshot.store(WorldPos.of(view.level(), table.at)).orElse(null);
            if (table.display && (display == null || display.state() != InventorySnapshot.State.OBSERVED)) {
                colony.inventory().ensureObserved(Stash.at(WorldPos.of(view.level(), table.at)));
                unknown.add(WorldPos.of(view.level(), table.at));
                continue;
            }
            int count = table.display ? display.slots().size() : 1;
            int target = table.display ? Math.min(table.target, count) : 1;
            int remaining = table.display && placedServing(table).isPresent()
                ? target - 1 - (int) display.slots().stream().limit(target)
                    .filter(slot -> !slot.stackCopy().isEmpty()).count() : target;
            for (int slot = 0; slot < count; slot++) {
                if (slot >= target || remaining <= 0) { continue; }
                List<ItemSpec> accepted = accepted(table);
                if (accepted.isEmpty()) { continue; }
                if (table.display ? !display.slots().get(slot).stackCopy().isEmpty()
                        : !view.level().getBlockState(table.at.above()).isAir()) { continue; }
                Refill refill = refill(table, slot);
                pending.add(refill);
                // Pick a dish before planning, so cheap recipes cannot monopolize a multi-food menu.
                // Keep that choice through repeated sweeps until this physical serving is delivered.
                ItemSpec food = refills.compute(refill, (key, chosen) -> chosen != null && accepted.contains(chosen)
                    ? chosen : accepted.get(random.nextInt(accepted.size())));
                wanted.add(Grown.of(new SetTable(table, slot, food, table.display ? display.version() : null)).atFacility(table.zone));
                remaining--;
            }
        }
        refills.keySet().removeIf(refill -> refill.portion.at.in(view.level())
            && !unknown.contains(refill.portion.at) && !pending.contains(refill));
        return List.copyOf(wanted);
    }

    Optional<Urge> urge(Worker who, ColonyView view, double weight, boolean preempts) {
        // The urge must remain offered while its seat and portion belong to this resident, including while mounted.
        Optional<Meal> active = meals.values().stream().filter(meal -> !meal.finished
            && meal.who.resident().id().equals(who.resident().id())).findFirst();
        if (active.isPresent()) {
            Meal meal = active.get();
            return Optional.of(new Urge(LivingPresence.EAT, weight, preempts, () -> meal));
        }
        if (unsafe(who.body()) || who.body().isPassenger()) { return Optional.empty(); }
        List<Choice> available = choices(who, view, weight);
        if (available.isEmpty()) { return Optional.empty(); }
        return Optional.of(new Urge(LivingPresence.EAT, weight, preempts, () -> {
            List<Choice> current = choices(who, view, weight);
            for (Choice choice : current) {
                UUID token = UUID.randomUUID();
                WorldPos seat = WorldPos.of(view.level(), choice.seat.chair);
                Portion portion = new Portion(WorldPos.of(view.level(), choice.source), choice.slot);
                if (seats.putIfAbsent(seat, token) != null) { continue; }
                if (portions.putIfAbsent(portion, token) != null) { seats.remove(seat, token); continue; }
                // One meal at a time in any single venue; a dining area keeps the seats it always had.
                if (choice.table.menu.isEmpty() && venues.putIfAbsent(choice.table.zone(), token) != null) {
                    seats.remove(seat, token);
                    portions.remove(portion, token);
                    continue;
                }
                Meal meal = new Meal(token, who, choice);
                meals.put(token, meal);
                return meal;
            }
            return new EatAction(view.level(), living, who.resident().id(), who.body().blockPosition());
        }));
    }

    private List<Choice> choices(Worker who, ColonyView view, double weight) {
        if (geometryDirty) { refresh(view.level().getServer()); }
        ServerLevel level = view.level();
        var snapshot = colony.inventory().snapshot();
        BlockPos from = WorldSpaces.at(who.body()).block(level);
        List<Choice> choices = new ArrayList<>();
        for (Table table : tables) {
            if (table.level != level || table.menu.isEmpty() || !current(table)) { continue; }
            // A dining area is where the resident already eats; it stays as close as it always was.
            if (table.tops.stream().noneMatch(at -> at.distSqr(from) <= 16 * 16)) { continue; }
            choices.addAll(servings(who, level, snapshot, table, table.seats));
        }
        choices.addAll(venueChoices(who, view, from, weight));
        choices.sort(Comparator.comparingDouble((Choice choice) -> choice.seat.approach.distSqr(from))
            .thenComparingDouble(choice -> choice.seat.chair.distSqr(from))
            .thenComparingDouble(choice -> choice.table.at.distSqr(choice.seat.chair)));
        return choices;
    }

    /** Every serving this table really holds that this resident would eat, on the seats given. */
    private List<Choice> servings(Worker who, ServerLevel level, InventorySnapshot snapshot, Table table,
            List<Seat> offered) {
        List<Choice> choices = new ArrayList<>();
        var display = snapshot.store(WorldPos.of(level, table.at)).orElse(null);
        if (table.display && (display == null || display.state() != InventorySnapshot.State.OBSERVED)) {
            colony.inventory().ensureObserved(Stash.at(WorldPos.of(level, table.at)));
            display = null;
        }
        List<Integer> candidates = new ArrayList<>();
        candidates.add(PLACED);
        if (display != null && table.display) { candidates.addAll(servingSlots(table, display)); }
        for (int slot : candidates) {
            if (portions.containsKey(new Portion(WorldPos.of(level, table.at), slot))) { continue; }
            Optional<DiningFoods.Serving> serving = slot == PLACED
                ? serving(table, slot, who) : serving(table, display.slots().get(slot).stackCopy(), who);
            if (serving.isEmpty() || !wouldEat(who, table, serving.get())) { continue; }
            for (Seat seat : offered) {
                if (!seats.containsKey(WorldPos.of(level, seat.chair))
                        && DiningTables.available(level, seat.chair, who.body())) {
                    choices.add(new Choice(table, seat, table.at, slot, slot == PLACED ? null : display.version(),
                        slot == PLACED ? ItemStack.EMPTY : display.slots().get(slot).stackCopy()));
                }
            }
        }
        return choices;
    }

    /**
     * The meals on offer at the dining venues the colony holds, nearest first. A venue serves what its own storage
     * containers really hold: nothing has to be set out on its tables, and nothing is ever restocked for it. A venue
     * is a destination only in a leisure slot or in the work slot's own fallback, never in the night and never for an
     * emergency meal, which eats what is at hand instead of setting out early. It is chosen only when the live
     * navigation really walks to a seat and only when the walk and the meal both fit in what is left of the slot;
     * without one the resident eats what it carries, exactly as it did before. Nothing is forced and nothing is
     * moved for it.
     */
    private List<Choice> venueChoices(Worker who, ColonyView view, BlockPos from, double weight) {
        ServerLevel level = view.level();
        Optional<ScheduleKind> slot = ScheduleGate.now(colony, level, who.resident());
        if (slot.isEmpty() || slot.get() == ScheduleKind.SLEEP || weight >= Urge.NOW) { return List.of(); }
        int meal = FolkwaysVanillaConfig.diningMealTicks();
        int left = ScheduleClock.SLOT_TICKS - (int) Math.floorMod(level.getDayTime(), (long) ScheduleClock.SLOT_TICKS);
        List<Table> reachable = new ArrayList<>();
        for (Table table : tables) {
            if (table.menu.isPresent() || table.level != level || !current(table)) { continue; }
            double apart = nearest(table, from);
            if (apart <= VENUE_REACH && Gait.ticksToWalk(apart) + meal <= left) { reachable.add(table); }
        }
        reachable.sort(Comparator.comparingDouble((Table table) -> nearest(table, from))
            .thenComparingLong(table -> table.at.asLong()));
        List<Choice> choices = new ArrayList<>();
        int probes = 0;
        for (Table table : reachable) {
            if (probes >= VENUE_PROBES) { break; }
            // One meal at a time in any single venue, and a venue that keeps no storage feeds nobody.
            if (venues.containsKey(table.zone())) { continue; }
            List<Pantry> stores = pantries.stream()
                .filter(pantry -> pantry.level() == level && pantry.zone().equals(table.zone())).toList();
            if (stores.isEmpty()) { continue; }
            Optional<Seat> seat = table.seats.stream()
                .filter(candidate -> !seats.containsKey(WorldPos.of(level, candidate.chair))
                    && DiningTables.available(level, candidate.chair, who.body()))
                .min(Comparator.comparingDouble((Seat candidate) -> candidate.approach.distSqr(from)));
            if (seat.isEmpty()) { continue; }
            probes++;
            // The meal holds its seat and portion for a fixed window, so a walk that cannot fit in it is no
            // destination: the resident would arrive to find its own meal gone.
            if (!walkable(who, seat.get().approach, Math.min(left - meal, MEAL_TRAVEL_TICKS))) { continue; }
            choices.addAll(pantryChoices(who, level, table, seat.get(), stores));
        }
        return choices;
    }

    /** Every serving a venue's own storage really holds that this resident would eat, on the seat given. */
    private List<Choice> pantryChoices(Worker who, ServerLevel level, Table table, Seat seat, List<Pantry> stores) {
        List<Choice> choices = new ArrayList<>();
        for (Pantry pantry : stores) {
            // A chunk that is not loaded offers nothing, and nobody has to observe this store for it to be read.
            Container stock = Containers.at(level, pantry.at()).orElse(null);
            if (stock == null || !Containers.known(stock)) { continue; }
            WorldPos at = WorldPos.of(level, pantry.at());
            for (int slot = 0; slot < stock.getContainerSize(); slot++) {
                ItemStack stack = stock.getItem(slot);
                if (stack.isEmpty() || portions.containsKey(new Portion(at, slot))) { continue; }
                Optional<DiningFoods.Serving> serving = serving(table, stack, who);
                if (serving.isEmpty() || !wouldEat(who, table, serving.get())) { continue; }
                choices.add(new Choice(table, seat, pantry.at(), slot, null, stack.copy()));
            }
        }
        return choices;
    }

    /** The container a choice really takes its serving from: a table's own display, or a venue's storage. */
    private static Optional<Container> stock(ServerLevel level, Choice choice) {
        return choice.source.equals(choice.table.at)
            ? DiningTables.inventory(level, choice.table.at)
            : Containers.at(level, choice.source);
    }

    /** Whether the live navigation really walks to this cell within the ticks given. */
    private static boolean walkable(Worker who, BlockPos at, int ticks) {
        Path path = who.body().getNavigation().createPath(Set.of(at), 0);
        // The probe asks the live navigation; the walk itself starts its own route from scratch.
        who.body().getNavigation().stop();
        // A path that only gets as near as it can is no way in: only a route that really ends on the cell counts.
        if (path == null || !path.canReach() || !path.getEndNode().asBlockPos().equals(at)) { return false; }
        return Gait.ticksToWalk(length(path)) <= ticks;
    }

    private static double length(Path path) {
        double total = 0.0D;
        for (int index = 1; index < path.getNodeCount(); index++) {
            total += Math.sqrt(path.getNodePos(index - 1).distSqr(path.getNodePos(index)));
        }
        return total;
    }

    /** How far the nearest seat of this table stands from here. */
    private static double nearest(Table table, BlockPos from) {
        return table.seats.stream().mapToDouble(seat -> Math.sqrt(seat.approach.distSqr(from)))
            .min().orElseGet(() -> Math.sqrt(table.at.distSqr(from)));
    }

    /**
     * Whether this resident would eat this serving. A dining area serves its own menu, so only the belly decides;
     * a venue that keeps no menu serves only what the colony's own food rules allow its residents to eat.
     */
    private boolean wouldEat(Worker who, Table table, DiningFoods.Serving serving) {
        UUID id = who.resident().id();
        return living.wouldEat(id, serving.food())
            && (table.menu.isPresent() || living.wouldEat(id, serving.item(), serving.food()));
    }

    private List<Integer> servingSlots(Table table, InventorySnapshot.Store display) {
        WorldPos at = WorldPos.of(table.level, table.at);
        Servings cached = servings.get(at);
        if (cached != null && cached.version.equals(display.version()) && cached.menu.equals(table.menu)) {
            return cached.slots;
        }
        List<Integer> slots = new ArrayList<>();
        for (int slot = 0; slot < display.slots().size(); slot++) {
            ItemStack stack = display.slots().get(slot).stackCopy();
            if (!stack.isEmpty() && onMenu(table, stack)) { slots.add(slot); }
        }
        servings.put(at, new Servings(display.version(), table.menu, List.copyOf(slots)));
        return slots;
    }

    private Optional<DiningFoods.Serving> serving(Table table, ItemStack stack, Worker who) {
        FoodProperties food = stack.isEmpty() ? null : stack.getFoodProperties(who.body());
        return food == null || !onMenu(table, stack) ? Optional.empty()
            : Optional.of(new DiningFoods.Serving(stack.copyWithCount(1), food));
    }

    private Optional<DiningFoods.Serving> serving(Table table, int slot, Worker who) {
        if (slot == PLACED) {
            return placedServing(table);
        }
        return DiningTables.inventory(table.level, table.at)
            .filter(display -> slot < display.getContainerSize())
            .flatMap(display -> serving(table, display.getItem(slot), who));
    }

    /** What this choice really offers right now, read from the container it reserved its portion in. */
    private Optional<DiningFoods.Serving> serving(Choice choice, Worker who) {
        if (choice.slot == PLACED) {
            return placedServing(choice.table);
        }
        return stock(choice.table.level, choice)
            .filter(display -> choice.slot < display.getContainerSize())
            .flatMap(display -> serving(choice.table, display.getItem(choice.slot), who));
    }

    private boolean current(Table table) {
        return Fronts.of(colony).zonesIn(table.level).stream()
            .anyMatch(zone -> zone.id().equals(table.zone) && includes(zone, table.at) && serves(zone, table));
    }

    private boolean valid(Table table) {
        return table.level.isLoaded(table.at) && DiningTables.table(table.level, table.at)
            && Fronts.of(colony).zonesIn(table.level).stream().anyMatch(zone -> zone.id().equals(table.zone)
                && includes(zone, table.at) && serves(zone, table) && sameTops(table, zone));
    }

    private static boolean sameTops(Table table, ZoneView zone) {
        if (zone.cells().size() > MAX_DINING_ZONE_CELLS) { return false; }
        // The surveyed component was connected. An unchanged member set and unchanged boundary
        // prove it still is, without repeatedly scanning the whole dining zone for every diner.
        for (BlockPos top : table.tops) {
            if (!includes(zone, top) || !table.level.isLoaded(top) || !DiningTables.table(table.level, top)) { return false; }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = top.relative(side);
                if (!table.tops.contains(next) && includes(zone, next) && table.level.isLoaded(next)
                        && DiningTables.table(table.level, next)) { return false; }
            }
        }
        return true;
    }

    private boolean valid(Table table, Seat seat) {
        return table.level.isLoaded(seat.chair) && DiningTables.chair(table.level, seat.chair)
            && table.level.isLoaded(seat.approach) && Footing.withFeetAt(table.level, seat.approach)
            && Fronts.of(colony).zonesIn(table.level).stream().anyMatch(zone -> zone.id().equals(table.zone)
                && includes(zone, seat.chair));
    }

    private static boolean includes(ZoneView zone, BlockPos furniture) {
        return zone.cells().contains(furniture) || zone.cells().contains(furniture.below());
    }

    static boolean edible(ItemStack stack, Mob body) {
        FoodProperties food = stack.isEmpty() ? null : stack.getFoodProperties(body);
        return food != null && food.nutrition() > 0;
    }

    private static List<ItemSpec> accepted(Table table) {
        boolean display = table.display;
        return table.menu.map(Goods::members).orElseGet(Set::of).stream().map(item -> item.getDefaultInstance())
            .filter(stack -> display ? edible(stack, null) : DiningFoods.placeable(stack))
            .map(stack -> ItemSpec.of(BuiltInRegistries.ITEM.getKey(stack.getItem()))).toList();
    }

    private static Optional<DiningFoods.Serving> placedServing(Table table) {
        return DiningFoods.serving(table.level, table.at.above())
            .filter(portion -> onMenu(table, portion.item()));
    }

    private static boolean displayFull(Table table, Container display) {
        if (placedServing(table).isEmpty()) { return false; }
        // A placed meal counts as one serving, independently of the native slots.
        int count = 1;
        for (int slot = 0; slot < Math.min(table.target, display.getContainerSize()); slot++) {
            if (!display.getItem(slot).isEmpty()) { count++; }
        }
        return count >= table.target;
    }

    private Direction dishFacing(Table table) {
        BlockPos chair = table.seats.stream().filter(seat -> valid(table, seat))
            .min(Comparator.comparingDouble(seat -> seat.chair.distSqr(table.at))).orElseThrow().chair;
        return Direction.getNearest(chair.getX() - table.at.getX(), 0, chair.getZ() - table.at.getZ());
    }

    private boolean unsafe(Mob body) {
        return !body.isAlive() || body.isOnFire() || body.getLastHurtByMob() != null
            && body.tickCount - body.getLastHurtByMobTimestamp() < 100
            || ThreatMap.of(colony).nearest(body, 6).isPresent();
    }

    void tick(MinecraftServer server) {
        for (BarDrink drink : List.copyOf(drinks.values())) {
            if (drink.refusal(drink.cabinet.level()).isPresent() || drink.cabinet.level().getGameTime() > drink.expires) { drink.finish(); }
        }
        for (Meal meal : List.copyOf(meals.values())) {
            if (!meal.present()
                    || meal.choice.table.level.getGameTime() > meal.expires
                    || server.getTickCount() % 10 == 0 && (!valid(meal.choice.table)
                        || !valid(meal.choice.table, meal.choice.seat) || unsafe(meal.who.body())
                        || !DiningTables.available(meal.choice.table.level, meal.choice.seat.chair, meal.who.body()))) { meal.finish(); }
        }
    }

    void clear() {
        List.copyOf(drinks.values()).forEach(BarDrink::finish);
        List.copyOf(meals.values()).forEach(Meal::finish);
        tables.stream().map(Table::level).distinct().forEach(level -> {
            colony.inventory().observe(DiningInventory.ID, level, List.of());
            DiningInventory.update(colony, level, List.of(), true);
        });
        DiningInventory.forget(colony);
        watches.values().forEach(watch -> watch.watch().close());
        watches.clear();
        surveyed.clear();
        geometry = List.of();
        geometryDirty = true;
        servings.clear();
        tables = List.of();
        pantries = List.of();
        venues.clear();
        refills.clear();
        supplies.clear();
    }

    List<Line> lines(ZoneView zone, ColonyView view) {
        List<Table> here = tables.stream().filter(table -> table.zone.equals(zone.id())).toList();
        long count = here.stream().map(Table::tops).distinct().count();
        long chairs = here.stream().flatMap(table -> table.seats.stream()).map(Seat::chair).distinct().count();
        return List.of(Line.text(Component.translatable("folkways.dining.summary", count, chairs)));
    }

    /** A stocked service counter with an adjacent chair offers drinks independently of meals. */
    Optional<Urge> drinking(Worker who, ColonyView view) {
        if (geometryDirty) { refresh(view.level().getServer()); }
        Optional<BarDrink> active = drinks.values().stream().filter(drink -> drink.who.body() == who.body()).findFirst();
        if (active.isPresent()) { return Optional.of(new Urge(LivingPresence.EAT, Urge.SPARE, false, active::get)); }
        if (unsafe(who.body()) || who.body().isPassenger()) { return Optional.empty(); }
        var history = who.body().getPersistentData();
        if (history.contains("folkways_vanilla:last_table_drink")
                && view.level().getGameTime() - history.getLong("folkways_vanilla:last_table_drink") < Mood.DAY / 4) { return Optional.empty(); }
        for (var cabinet : supplies.cabinets().stream().sorted(Comparator.comparingDouble(one -> one.at().distSqr(who.body().blockPosition()))).toList()) {
            if (cabinet.level() != view.level() || cabinet.at().distSqr(who.body().blockPosition()) > 16 * 16
                    || !supplies.current(cabinet)) { continue; }
            var stock = supplies.stock(cabinet);
            for (Seat seat : cabinet.seats()) {
                BlockPos chair = seat.chair;
                BlockPos approach = seat.approach;
                if (!barChair(cabinet, chair, who)) { continue; }
                for (int i = 0; i < stock.size(); i++) {
                    int slot = i;
                    ItemStack serving = stock.get(slot);
                    Portion portion = new Portion(WorldPos.of(view.level(), cabinet.at()), slot);
                    if (serving.isEmpty() || !Goods.matches(serving, cabinet.menu()) || !DiningDrinks.accepts(serving)
                            || portions.containsKey(portion)) { continue; }
                    ItemStack bottle = serving.copyWithCount(1);
                    return Optional.of(new Urge(LivingPresence.EAT, Urge.SPARE, false, () -> {
                        UUID token = UUID.randomUUID();
                        WorldPos chairPos = WorldPos.of(view.level(), chair);
                        if (seats.putIfAbsent(chairPos, token) != null) { return unavailableBar(cabinet, approach); }
                        if (portions.putIfAbsent(portion, token) != null) {
                            seats.remove(chairPos, token);
                            return unavailableBar(cabinet, approach);
                        }
                        BarDrink drink = new BarDrink(token, who, cabinet, seat, slot, bottle);
                        drinks.put(token, drink);
                        return drink;
                    }));
                }
            }
        }
        return Optional.empty();
    }

    private static Node unavailableBar(DiningSupplies.Cabinet cabinet, BlockPos approach) {
        return new Node() {
            private final NodeSpec spec = NodeSpec.of(UUID.randomUUID(), LivingContent.ID, WorkSite.at(cabinet.level(), cabinet.at()),
                Stances.at(cabinet.level(), approach), Workload.Once.of(1)).effort(WorkEffort.NONE)
                .doing(LivingContent.DINING_DRINKING).focus(cabinet.at()).done();
            public NodeSpec spec() { return spec; }
            public Optional<io.github.izakyl.folkways.core.resident.api.RefusalKind> planned(ServerLevel level) {
                return Optional.of(LivingRefusal.NOTHING_TO_EAT);
            }
            public Outcome commit(ServerLevel level, Worker worker) { return Outcome.failed(LivingRefusal.NOTHING_TO_EAT); }
        };
    }

    private boolean barChair(DiningSupplies.Cabinet cabinet, BlockPos chair, Worker who) {
        return !seats.containsKey(WorldPos.of(cabinet.level(), chair)) && DiningTables.chair(cabinet.level(), chair)
            && DiningTables.available(cabinet.level(), chair, who.body())
            && Fronts.of(colony).zonesIn(cabinet.level()).stream().anyMatch(zone -> zone.id().equals(cabinet.zone()) && includes(zone, chair));
    }

    private final class BarDrink implements Node {
        final UUID token;
        final Worker who;
        final DiningSupplies.Cabinet cabinet;
        final Seat seat;
        final int slot;
        final ItemStack bottle;
        final NodeSpec spec;
        final long expires;
        boolean finished;
        boolean served;
        BarDrink(UUID token, Worker who, DiningSupplies.Cabinet cabinet, Seat seat, int slot, ItemStack bottle) {
            this.token = token; this.who = who; this.cabinet = cabinet; this.seat = seat;
            this.slot = slot; this.bottle = bottle;
            int duration = FolkwaysVanillaConfig.diningMealTicks();
            expires = cabinet.level().getGameTime() + 500 + duration;
            spec = NodeSpec.of(token, LivingContent.ID, WorkSite.at(cabinet.level(), cabinet.at()),
                Stances.at(cabinet.level(), seat.approach), Workload.Once.of(duration))
                .effort(WorkEffort.NONE).doing(LivingContent.DINING_DRINKING).focus(cabinet.at())
                .gesture(new WorkGesture() {
                    public void perform(net.minecraft.world.entity.LivingEntity body, int tick, BlockPos focus) {
                        if (refusal(cabinet.level()).isPresent()) { finish(); return; }
                        if (!body.isPassenger()) { DiningTables.sit(cabinet.level(), seat.chair, who.body()); }
                        if (body instanceof ResidentEntity person) { person.leisureMotion("drinking"); }
                        body.getPersistentData().putBoolean("folkways_vanilla:dining_drinking", true);
                        io.github.izakyl.folkways.core.resident.api.Bodies.of(who.body()).ifPresent(actor -> actor.presentHeldItem(bottle));
                        who.body().getLookControl().setLookAt(cabinet.at().getX() + .5, cabinet.at().getY() + 1, cabinet.at().getZ() + .5);
                    }
                    public void release(net.minecraft.world.entity.LivingEntity body) { finish(); }
                }).done();
        }
        public NodeSpec spec() { return spec; }

        public Optional<io.github.izakyl.folkways.core.resident.api.RefusalKind> planned(ServerLevel level) {
            return refusal(level);
        }

        public Optional<io.github.izakyl.folkways.core.resident.api.RefusalKind> refusal(ServerLevel level) {
            // The reservation is released as soon as the drink is consumed, before settlement.
            if (served) {
                return Optional.empty();
            }
            var stock = supplies.stock(cabinet);
            boolean serving = slot < stock.size() && !stock.get(slot).isEmpty()
                && ItemStack.isSameItemSameComponents(stock.get(slot), bottle);
            return finished || level != cabinet.level() || who.body().level() != level || !who.body().isAlive()
                || who.body().isRemoved() || level.getEntity(who.body().getUUID()) != who.body() || unsafe(who.body())
                || !supplies.current(cabinet) || level.isLoaded(cabinet.at()) && !DiningDrinks.hasSupply(level, cabinet.at())
                || !DiningTables.chair(level, seat.chair)
                || !DiningTables.available(level, seat.chair, who.body())
                || !level.isLoaded(seat.approach) || !Footing.withFeetAt(level, seat.approach)
                || Fronts.of(colony).zonesIn(level).stream()
                    .noneMatch(zone -> zone.id().equals(cabinet.zone()) && includes(zone, seat.chair))
                || !serving
                ? Optional.of(LivingRefusal.NOTHING_TO_EAT) : Optional.empty();
        }

        public Outcome commit(ServerLevel level, Worker worker) {
            try {
                if (finished || worker.body() != who.body() || refusal(level).isPresent()) {
                    return Outcome.failed(LivingRefusal.NOTHING_TO_EAT);
                }
                Container stock = DiningDrinks.supply(level, cabinet.at()).orElse(null);
                if (stock == null || slot >= stock.getContainerSize() || stock.getItem(slot).isEmpty()
                        || !ItemStack.isSameItemSameComponents(stock.getItem(slot), bottle)) {
                    supplies.observe(cabinet, stock);
                    return Outcome.failed(LivingRefusal.NOTHING_TO_EAT);
                }
                int before = who.body().getPersistentData().getInt("folkways_vanilla:table_drinks");
                List<ItemStack> left = DiningDrinks.consume(level, who.body(), stock, slot);
                supplies.observe(cabinet, stock);
                if (who.body().getPersistentData().getInt("folkways_vanilla:table_drinks") == before) { return Outcome.failed(LivingRefusal.NOTHING_TO_EAT); }
                served = true;
                living.drank(who.resident().id(), level.getGameTime());
                return new Outcome.Done(List.of(), left, Optional.empty());
            } finally { finish(); }
        }
        public void released(ServerLevel level, Worker worker, Ending how) { finish(); }
        public void ended(ServerLevel level, Ending how) { finish(); }
        synchronized void finish() {
            if (finished) { return; }
            finished = true;
            seats.remove(WorldPos.of(cabinet.level(), seat.chair), token);
            portions.remove(new Portion(WorldPos.of(cabinet.level(), cabinet.at()), slot), token);
            drinks.remove(token, this);
            Runnable stand = () -> {
                DiningTables.stand(who.body());
                who.body().getPersistentData().remove("folkways_vanilla:dining_drinking");
                io.github.izakyl.folkways.core.resident.api.Bodies.of(who.body()).ifPresent(actor -> actor.clearHandPresentation());
                if (who.body() instanceof ResidentEntity person && person.leisureMotion().equals("drinking")) { person.leisureMotion(""); }
            };
            if (cabinet.level().getServer().isSameThread()) { stand.run(); } else { cabinet.level().getServer().execute(stand); }
        }
    }

    private final class SetTable implements Node {
        final Table table;
        final int slot;
        final ItemSpec food;
        final NodeSpec spec;
        final InventorySnapshot.Version observed;
        SetTable(Table table, int slot, ItemSpec food, InventorySnapshot.Version observed) {
            this.table = table; this.slot = slot; this.food = food; this.observed = observed;
            UUID id = UUID.nameUUIDFromBytes(("dining/" + table.zone + "/" + table.at + "/" + slot + "/" + food.describe() + "/" + table.tops.stream().sorted(BlockPos::compareTo).toList() + "/" + table.target)
                .getBytes(StandardCharsets.UTF_8));
            spec = NodeSpec.of(id, LivingContent.ID, WorkSite.at(table.level, table.at),
                Stances.of(table.level, table.approaches).orElseThrow(), Workload.Once.of(20))
                .needs(new Need(food, 1)).doing(LivingContent.SETTING_TABLE, food).focus(table.at).done();
        }
        @Override public NodeSpec spec() { return spec; }
        @Override public Outcome commit(ServerLevel level, Worker who) {
            List<ItemStack> back = new ArrayList<>(who.supplied().stream().map(ItemStack::copy).toList());
            if (level != table.level || who.body().level() != level
                    || !valid(table) || table.seats.stream().noneMatch(seat -> valid(table, seat))
                    || table.approaches.stream().noneMatch(at -> level.isLoaded(at) && Footing.withFeetAt(level, at)
                        && level.getFluidState(at).isEmpty())) {
                return new Outcome.Done(List.of(), List.of(), Optional.empty(), back);
            }
            Optional<Container> display = DiningTables.inventory(level, table.at);
            if (display.isPresent() ? slot >= display.get().getContainerSize() || slot >= table.target || displayFull(table, display.get())
                    || !display.get().getItem(slot).isEmpty() : !level.getBlockState(table.at.above()).isAir()) {
                if (observed != null) {
                    colony.inventoryFeedback().stale(Stash.at(WorldPos.of(level, table.at)), observed);
                }
                return new Outcome.Done(List.of(), List.of(), Optional.empty(), back);
            }
            for (ItemStack stack : back) {
                if (stack.isEmpty() || !Goods.matches(stack, food)) { continue; }
                if (display.isPresent()) {
                    if (!edible(stack, who.body()) || !display.get().canPlaceItem(slot, stack)) { continue; }
                    ItemStack actual = stack.copyWithCount(1);
                    if (!DiningTables.placeFood(level, table.at, actual, dishFacing(table))) {
                        display.get().setItem(slot, actual);
                        display.get().setChanged();
                        colony.inventoryFeedback().changed(Stash.at(WorldPos.of(level, table.at)));
                    }
                    stack.shrink(1);
                } else {
                    ItemStack actual = stack.copyWithCount(1);
                    if (!DiningFoods.place(level, table.at.above(), actual)) { continue; }
                    stack.shrink(1);
                }
                refills.remove(refill(table, slot), food);
                return new Outcome.Done(List.of(), List.of(), Optional.empty(), back.stream().filter(item -> !item.isEmpty()).toList());
            }
            return Outcome.failed(LivingRefusal.NOTHING_TO_EAT);
        }
    }

    private final class Meal implements Node {
        final UUID token;
        final Worker who;
        final Choice choice;
        final long expires;
        final NodeSpec spec;
        volatile boolean finished;
        private boolean served;
        Meal(UUID token, Worker who, Choice choice) {
            this.token = token; this.who = who; this.choice = choice;
            int duration = FolkwaysVanillaConfig.diningMealTicks();
            expires = choice.table.level.getGameTime() + MEAL_TRAVEL_TICKS + duration;
            spec = NodeSpec.of(token, LivingContent.ID, WorkSite.at(choice.table.level, choice.table.at),
                Stances.at(choice.table.level, choice.seat.approach), Workload.Once.of(duration))
                .effort(WorkEffort.NONE).doing(LivingContent.DINING_EATING).focus(choice.table.at)
                .gesture(new WorkGesture() {
                    @Override public void perform(net.minecraft.world.entity.LivingEntity body, int tick, BlockPos focus) {
                        if (finished || !Meal.this.present() || unsafe(who.body())) { finish(); return; }
                        if (!body.isPassenger()) { DiningTables.sit(choice.table.level, choice.seat.chair, who.body()); }
                        if (body instanceof ResidentEntity person) { person.leisureMotion("dining"); }
                        who.body().getLookControl().setLookAt(choice.table.at.getX() + 0.5, choice.table.at.getY() + 1, choice.table.at.getZ() + 0.5);
                    }
                    @Override public void release(net.minecraft.world.entity.LivingEntity body) { finish(); }
                }).done();
        }
        @Override public NodeSpec spec() { return spec; }
        boolean present() {
            Mob body = who.body();
            ServerLevel level = choice.table.level;
            return body.level() == level && body.isAlive() && !body.isRemoved()
                && level.getEntity(body.getUUID()) == body;
        }
        @Override
        public Optional<io.github.izakyl.folkways.core.resident.api.RefusalKind> planned(ServerLevel level) {
            return refusal(level);
        }

        @Override public Optional<io.github.izakyl.folkways.core.resident.api.RefusalKind> refusal(ServerLevel level) {
            if (served) {
                return Optional.empty();
            }
            return level != choice.table.level || finished || !present()
                    || !valid(choice.table) || !valid(choice.table, choice.seat) || unsafe(who.body())
                    || !DiningTables.available(level, choice.seat.chair, who.body())
                ? Optional.of(LivingRefusal.NOTHING_TO_EAT) : Optional.empty();
        }
        @Override public Outcome commit(ServerLevel level, Worker eater) {
            if (finished || refusal(level).isPresent() || eater.body() != who.body()) {
                finish(); return Outcome.failed(LivingRefusal.NOTHING_TO_EAT);
            }
            // The serving is taken from whatever really holds it now: a table's own display, or a venue's storage.
            Container holder = choice.slot == PLACED ? null : stock(level, choice).orElse(null);
            if (choice.slot != PLACED && (holder == null || choice.slot >= holder.getContainerSize()
                    || !ItemStack.isSameItemSameComponents(holder.getItem(choice.slot), choice.expected))) {
                if (choice.version != null) {
                    colony.inventoryFeedback().stale(Stash.at(WorldPos.of(level, choice.source)), choice.version);
                }
                finish();
                return Outcome.failed(LivingRefusal.NOTHING_TO_EAT);
            }
            Optional<DiningFoods.Serving> portion = serving(choice, eater);
            if (portion.isEmpty() || !wouldEat(eater, choice.table, portion.get())) {
                finish(); return Outcome.failed(LivingRefusal.NOTHING_TO_EAT);
            }
            try {
                Outcome outcome;
                if (choice.slot != PLACED) {
                    outcome = EatAction.consume(level, eater, living, holder, choice.slot);
                    colony.inventoryFeedback().changed(Stash.at(WorldPos.of(level, choice.source)));
                } else {
                    List<ItemStack> left = DiningFoods.eat(level, choice.table.at.above(), eater);
                    living.ate(eater.resident().id(), portion.get().food(), portion.get().item(), level.getGameTime());
                    outcome = new Outcome.Done(List.of(), left, Optional.empty());
                }
                if (outcome instanceof Outcome.Done) {
                    WorkerTopics.items(level, eater, ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "dined"), WorldPos.of(level, choice.table.at),
                        List.of(portion.get().item().copyWithCount(1)));
                    served = true;
                    living.dined(eater.resident().id(), level.getGameTime(),
                        living.diningMood(level, choice.table.at));
                }
                return outcome;
            } finally { finish(); }
        }
        @Override public void released(ServerLevel level, Worker worker, Ending how) { finish(); }
        @Override public void ended(ServerLevel level, Ending how) { finish(); }
        synchronized void finish() {
            if (finished) { return; }
            finished = true;
            seats.remove(WorldPos.of(choice.table.level, choice.seat.chair), token);
            portions.remove(new Portion(WorldPos.of(choice.table.level, choice.source), choice.slot), token);
            venues.remove(choice.table.zone(), token);
            meals.remove(token, this);
            Runnable stand = () -> {
                DiningTables.stand(who.body());
                who.body().getPersistentData().remove("folkways_vanilla:dining_drinking");
                io.github.izakyl.folkways.core.resident.api.Bodies.of(who.body()).ifPresent(body -> body.clearHandPresentation());
                if (who.body() instanceof ResidentEntity person && person.leisureMotion().equals("dining")) { person.leisureMotion(""); }
            };
            MinecraftServer server = choice.table.level.getServer();
            if (server.isSameThread()) { stand.run(); } else { server.execute(stand); }
        }
    }
}
