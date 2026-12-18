package io.github.izakyl.folkways.vanilla.forestry.stand;

import io.github.izakyl.folkways.core.parcel.api.Parcel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Scans {@code forest_stand} parcels into {@link StandInventory} snapshots. Work is incremental per stand cell and
 * grouped by chunk: each call examines at most the given cell budget, carrying a cursor across calls, so a large
 * forest is never walked in one tick. Trees are recognized only when rooted on the ground with a connected log trunk
 * and a connected natural leaf canopy; structures without both are not trees. Excluded cells and retained markers
 * are read on every pass.
 */
public final class StandScanner {

    private static final int MAX_TRUNK_CELLS = 512;
    private static final int MAX_CANOPY_CELLS = 256;
    private static final int LEAF_REACH = LeavesBlock.DECAY_DISTANCE - 1;
    private static final int MAX_CYCLES_PER_SCAN = 4096;

    private static final Comparator<BlockPos> CELL_ORDER =
        Comparator.comparingInt((BlockPos pos) -> pos.getX() >> 4)
            .thenComparingInt(pos -> pos.getZ() >> 4)
            .thenComparingInt(BlockPos::getY)
            .thenComparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getZ);

    private static final Comparator<BlockPos> TREE_ORDER =
        Comparator.comparingInt((BlockPos pos) -> pos.getY())
            .thenComparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getZ);

    private record Key(ResourceKey<Level> dimension, UUID facility, String parcelId) {
    }

    private final Map<Key, State> states = new LinkedHashMap<>();
    private final Map<UUID, Integer> nextParcel = new LinkedHashMap<>();
    private int processedLastCall;

    /** A scan state for one stand parcel: a cursor over chunk-ordered cells plus the partial reading. */
    private static final class State {
        final List<BlockPos> cells;
        final StandPlan plan;
        final Set<BlockPos> excluded;
        final Set<BlockPos> retained;
        int cursor;
        int scanned;
        int evaluated;
        int saplingCount;
        final List<TreeRef> trees = new ArrayList<>();
        final Map<ResourceLocation, Integer> speciesCounts = new LinkedHashMap<>();
        final Map<ResourceLocation, Integer> saplingCounts = new LinkedHashMap<>();
        final Map<ResourceLocation, Integer> understoryCounts = new LinkedHashMap<>();
        StandInventory latest;
        StandInventory current;

        State(List<BlockPos> cells, StandPlan plan, Set<BlockPos> excluded, Set<BlockPos> retained) {
            this.cells = cells;
            this.plan = plan;
            this.excluded = Set.copyOf(excluded);
            this.retained = Set.copyOf(retained);
        }

        boolean matches(List<BlockPos> nextCells, StandPlan nextPlan, Set<BlockPos> nextExcluded,
                Set<BlockPos> nextRetained) {
            return cells.equals(nextCells) && plan.equals(nextPlan) && excluded.equals(nextExcluded)
                && retained.equals(nextRetained);
        }

        void resetAccumulators() {
            cursor = 0;
            scanned = 0;
            evaluated = 0;
            saplingCount = 0;
            trees.clear();
            speciesCounts.clear();
            saplingCounts.clear();
            understoryCounts.clear();
        }
    }

    public StandScanner() {
    }

    public int processedLastCall() {
        return processedLastCall;
    }

    public int cellBudget() {
        return Math.max(1, 64);
    }

    public StandInventory scan(ServerLevel level, Parcel parcel, StandPlan plan, int budget) {
        return scan(level, new UUID(0L, 0L), parcel, plan, Set.of(), Set.of(), budget);
    }

    public StandInventory scan(ServerLevel level, Parcel parcel, StandPlan plan, Set<BlockPos> excluded,
            Set<BlockPos> retained, int budget) {
        return scan(level, new UUID(0L, 0L), parcel, plan, excluded, retained, budget);
    }

    public StandInventory scan(ServerLevel level, UUID facility, Parcel parcel, StandPlan plan, int budget) {
        return scan(level, facility, parcel, plan, Set.of(), Set.of(), budget);
    }

    /**
     * Advances the parcel's scan by at most {@code budget} cells and returns the best current snapshot: the last
     * completed reading while a new cycle is still running, or a partial reading during the first cycle.
     */
    public StandInventory scan(ServerLevel level, UUID facility, Parcel parcel, StandPlan plan, Set<BlockPos> excluded,
            Set<BlockPos> retained, int budget) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(parcel, "parcel");
        Objects.requireNonNull(plan, "plan");
        Set<BlockPos> excludedSet = excluded == null ? Set.of() : excluded;
        Set<BlockPos> retainedSet = retained == null ? Set.of() : retained;
        List<BlockPos> cells = orderedCells(parcel.cells());
        Key key = new Key(level.dimension(), facility, parcel.id());
        State state = states.get(key);
        if (state == null || !state.matches(cells, plan, excludedSet, retainedSet)) {
            state = new State(cells, plan, excludedSet, retainedSet);
            states.put(key, state);
        }
        int processed = 0;
        if (cells.isEmpty()) {
            StandInventory empty = snapshot(level.dimension(), facility, parcel, cells.size(), state, true);
            state.latest = empty;
            state.current = empty;
            processedLastCall = 0;
            return empty;
        }
        if (budget > 0) {
            int end = Math.min(cells.size(), state.cursor + budget);
            while (state.cursor < end) {
                BlockPos cell = cells.get(state.cursor++);
                processed++;
                sampleCell(level, cell, state);
            }
            if (state.cursor >= cells.size()) {
                StandInventory complete = snapshot(level.dimension(), facility, parcel, cells.size(), state, true);
                state.latest = complete;
                state.current = complete;
                state.resetAccumulators();
            } else {
                state.current = snapshot(level.dimension(), facility, parcel, cells.size(), state, false);
            }
        } else if (state.latest == null) {
            state.current = snapshot(level.dimension(), facility, parcel, cells.size(), state, false);
        }
        processedLastCall = processed;
        if (state.latest != null) {
            return state.latest;
        }
        return state.current;
    }

    /**
     * Runs the parcel to a completed reading from a fresh cursor. Intended for tests and one-off queries; the live
     * facility path uses the budgeted {@link #scan} calls instead.
     */
    public StandInventory scanComplete(ServerLevel level, UUID facility, Parcel parcel, StandPlan plan,
            Set<BlockPos> excluded, Set<BlockPos> retained) {
        Objects.requireNonNull(parcel, "parcel");
        Key key = new Key(level.dimension(), facility, parcel.id());
        states.remove(key);
        int budget = Math.max(1, parcel.cells().size());
        StandInventory result = null;
        for (int runs = 0; runs < MAX_CYCLES_PER_SCAN; runs++) {
            result = scan(level, facility, parcel, plan, excluded, retained, budget);
            if (result.complete()) {
                return result;
            }
        }
        return result == null ? scan(level, facility, parcel, plan, excluded, retained, 0) : result;
    }

    public StandInventory scanComplete(ServerLevel level, Parcel parcel, StandPlan plan, Set<BlockPos> excluded,
            Set<BlockPos> retained) {
        return scanComplete(level, new UUID(0L, 0L), parcel, plan, excluded, retained);
    }

    /**
     * Advances every stand parcel of one facility round-robin within one shared budget, so a large forest with many
     * stands spreads its scan over several sweeps instead of scanning everything at once.
     */
    public List<StandInventory> advance(ServerLevel level, UUID facility, List<Parcel> parcels, StandPlan plan,
            Set<BlockPos> excluded, Set<BlockPos> retained, int budget) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(plan, "plan");
        List<Parcel> stands = parcels == null ? List.of() : parcels.stream()
            .filter(Objects::nonNull).toList();
        if (stands.isEmpty()) {
            processedLastCall = 0;
            return inventories(facility);
        }
        int remaining = Math.max(0, budget);
        int count = stands.size();
        int start = Math.floorMod(nextParcel.getOrDefault(facility, 0), count);
        int visited = 0;
        while (visited < count && remaining > 0) {
            int index = (start + visited) % count;
            Parcel parcel = stands.get(index);
            int left = count - visited;
            int share = Math.max(1, remaining / left);
            share = Math.min(share, remaining);
            scan(level, facility, parcel, plan, excluded, retained, share);
            int spent = Math.max(1, processedLastCall);
            remaining -= Math.min(share, spent);
            visited++;
        }
        nextParcel.put(facility, (start + Math.max(1, visited)) % count);
        processedLastCall = budget - remaining;
        return inventories(facility);
    }

    public Optional<StandInventory> inventory(UUID facility, String parcelId) {
        for (Map.Entry<Key, State> entry : states.entrySet()) {
            Key key = entry.getKey();
            if (key.facility().equals(facility) && key.parcelId().equals(parcelId)) {
                State state = entry.getValue();
                if (state.current != null) {
                    return Optional.of(state.current);
                }
            }
        }
        return Optional.empty();
    }

    public Optional<StandInventory> inventory(ServerLevel level, UUID facility, String parcelId) {
        Key key = new Key(level.dimension(), facility, parcelId);
        State state = states.get(key);
        return state == null || state.current == null ? Optional.empty() : Optional.of(state.current);
    }

    public List<StandInventory> inventories(UUID facility) {
        List<StandInventory> found = new ArrayList<>();
        for (Map.Entry<Key, State> entry : states.entrySet()) {
            if (entry.getKey().facility().equals(facility) && entry.getValue().current != null) {
                found.add(entry.getValue().current);
            }
        }
        found.sort(Comparator.comparing(StandInventory::parcelId));
        return List.copyOf(found);
    }

    public List<StandInventory> allInventories() {
        List<StandInventory> found = new ArrayList<>();
        for (State state : states.values()) {
            if (state.current != null) {
                found.add(state.current);
            }
        }
        return List.copyOf(found);
    }

    /** Whether the parcel has a completed reading (not merely a partial first pass). */
    public boolean complete(UUID facility, String parcelId) {
        for (Map.Entry<Key, State> entry : states.entrySet()) {
            if (entry.getKey().facility().equals(facility) && entry.getKey().parcelId().equals(parcelId)) {
                State state = entry.getValue();
                return state.latest != null && state.latest.complete();
            }
        }
        return false;
    }

    public void invalidate(UUID facility) {
        states.keySet().removeIf(key -> key.facility().equals(facility));
        nextParcel.remove(facility);
    }

    public void invalidate(UUID facility, String parcelId) {
        states.keySet().removeIf(key -> key.facility().equals(facility) && key.parcelId().equals(parcelId));
    }

    public void retain(Set<UUID> present) {
        states.keySet().removeIf(key -> !present.contains(key.facility()));
        nextParcel.keySet().retainAll(present);
    }

    public void forget(UUID facility) {
        invalidate(facility);
    }

    public void forgetAll() {
        states.clear();
        nextParcel.clear();
        processedLastCall = 0;
    }

    private static List<BlockPos> orderedCells(Set<BlockPos> cells) {
        List<BlockPos> ordered = new ArrayList<>(cells.size());
        for (BlockPos cell : cells) {
            ordered.add(Objects.requireNonNull(cell, "cell").immutable());
        }
        ordered.sort(CELL_ORDER);
        return List.copyOf(ordered);
    }

    private void sampleCell(ServerLevel level, BlockPos cell, State state) {
        state.scanned++;
        if (state.excluded.contains(cell)) {
            return;
        }
        if (!level.isLoaded(cell)) {
            return;
        }
        BlockPos base = cell.above();
        if (!level.isLoaded(base)) {
            return;
        }
        state.evaluated++;
        BlockState standing = level.getBlockState(base);
        if (TreeSpecies.isLog(standing)) {
            detectTree(level, cell, state.retained).ifPresent(tree -> {
                state.trees.add(tree);
                state.speciesCounts.merge(tree.speciesId(), 1, Integer::sum);
            });
        } else if (TreeSpecies.isSapling(standing)) {
            state.saplingCount++;
            ResourceLocation species = TreeSpecies.ofSapling(standing).map(TreeSpecies::id)
                .orElseGet(() -> TreeSpecies.canonicalSpeciesId(
                    BuiltInRegistries.BLOCK.getKey(standing.getBlock())));
            state.saplingCounts.merge(species, 1, Integer::sum);
        } else if (TreeSpecies.isUnderstory(standing)) {
            ResourceLocation kind = TreeSpecies.understoryId(standing);
            state.understoryCounts.merge(kind, 1, Integer::sum);
        }
    }

    private Optional<TreeRef> detectTree(ServerLevel level, BlockPos ground, Set<BlockPos> retained) {
        BlockPos base = ground.above();
        if (!canRoot(level, ground)) {
            return Optional.empty();
        }
        BlockState baseState = level.getBlockState(base);
        Optional<TreeSpecies> speciesFound = TreeSpecies.ofLog(baseState);
        if (speciesFound.isEmpty()) {
            return Optional.empty();
        }
        TreeSpecies species = speciesFound.get();
        Set<BlockPos> trunk = connectedTrunk(level, base, species);
        if (trunk.isEmpty()) {
            return Optional.empty();
        }
        List<BlockPos> rootedBases = new ArrayList<>();
        for (BlockPos log : trunk) {
            BlockPos below = log.below();
            if (!trunk.contains(below) && canRoot(level, below)) {
                rootedBases.add(log);
            }
        }
        if (rootedBases.isEmpty()) {
            return Optional.empty();
        }
        BlockPos canonical = rootedBases.stream().min(TREE_ORDER).orElse(base);
        if (!canonical.equals(base)) {
            return Optional.empty();
        }
        List<BlockPos> canopy = canopy(level, trunk, species);
        if (canopy.isEmpty()) {
            return Optional.empty();
        }
        int maxLogY = trunk.stream().mapToInt(BlockPos::getY).max().orElse(base.getY());
        int maxLeafY = canopy.stream().mapToInt(BlockPos::getY).max().orElse(maxLogY);
        int trunkHeight = Math.max(1, maxLogY - ground.getY());
        int height = Math.max(trunkHeight, Math.max(maxLogY, maxLeafY) - ground.getY());
        int canopyLayers = (int) canopy.stream().mapToInt(BlockPos::getY).distinct().count();
        boolean markedRetained = false;
        if (retained.contains(ground) || retained.contains(base)) {
            markedRetained = true;
        } else {
            for (BlockPos log : trunk) {
                if (retained.contains(log)) {
                    markedRetained = true;
                    break;
                }
            }
        }
        return Optional.of(new TreeRef(species, ground, base, List.copyOf(trunk), canopy, trunkHeight, height,
            Math.max(1, canopyLayers), markedRetained));
    }

    private static boolean canRoot(ServerLevel level, BlockPos ground) {
        if (!level.isLoaded(ground)) {
            return false;
        }
        BlockState state = level.getBlockState(ground);
        return !state.isAir() && state.getFluidState().isEmpty() && !state.canBeReplaced()
            && !TreeSpecies.isLog(state);
    }

    private static Set<BlockPos> connectedTrunk(ServerLevel level, BlockPos base, TreeSpecies species) {
        Set<BlockPos> trunk = new LinkedHashSet<>();
        Deque<BlockPos> frontier = new ArrayDeque<>();
        trunk.add(base);
        frontier.add(base);
        while (!frontier.isEmpty() && trunk.size() < MAX_TRUNK_CELLS) {
            BlockPos cell = frontier.removeFirst();
            for (Direction side : Direction.values()) {
                BlockPos next = cell.relative(side);
                if (trunk.contains(next) || !level.hasChunkAt(next)) {
                    continue;
                }
                BlockState state = level.getBlockState(next);
                if (!TreeSpecies.isLog(state)) {
                    continue;
                }
                Optional<TreeSpecies> other = TreeSpecies.ofLog(state);
                if (other.isEmpty() || !sameSpecies(other.get(), species)) {
                    continue;
                }
                trunk.add(next.immutable());
                frontier.addLast(next.immutable());
            }
        }
        return trunk;
    }

    private static List<BlockPos> canopy(ServerLevel level, Set<BlockPos> trunk, TreeSpecies species) {
        Set<BlockPos> seen = new LinkedHashSet<>(trunk);
        List<BlockPos> leaves = new ArrayList<>();
        List<BlockPos> ring = new ArrayList<>(trunk);
        for (int step = 1; step <= LEAF_REACH && !ring.isEmpty() && leaves.size() < MAX_CANOPY_CELLS; step++) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos cell : ring) {
                for (Direction side : Direction.values()) {
                    BlockPos leaf = cell.relative(side);
                    if (!seen.add(leaf) || !level.hasChunkAt(leaf)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(leaf);
                    if (!isCanopyLeaf(state, species, step)) {
                        continue;
                    }
                    leaves.add(leaf.immutable());
                    next.add(leaf.immutable());
                    if (leaves.size() >= MAX_CANOPY_CELLS) {
                        break;
                    }
                }
                if (leaves.size() >= MAX_CANOPY_CELLS) {
                    break;
                }
            }
            ring = next;
        }
        return List.copyOf(leaves);
    }

    private static boolean isCanopyLeaf(BlockState state, TreeSpecies species, int step) {
        if (!TreeSpecies.isLeaf(state)) {
            return false;
        }
        Optional<TreeSpecies> leafSpecies = TreeSpecies.ofLeaf(state);
        if (leafSpecies.isPresent() && !sameSpecies(leafSpecies.get(), species)) {
            return false;
        }
        if (state.hasProperty(LeavesBlock.PERSISTENT) && state.getValue(LeavesBlock.PERSISTENT)) {
            return false;
        }
        if (state.hasProperty(LeavesBlock.DISTANCE) && step > state.getValue(LeavesBlock.DISTANCE)) {
            return false;
        }
        return true;
    }

    private static boolean sameSpecies(TreeSpecies left, TreeSpecies right) {
        return TreeSpecies.canonicalSpeciesId(left.id()).equals(TreeSpecies.canonicalSpeciesId(right.id()));
    }

    private static StandInventory snapshot(ResourceKey<Level> dimension, UUID facility, Parcel parcel,
            int standCells, State state, boolean complete) {
        List<TreeRef> trees = new ArrayList<>(state.trees);
        trees.sort(Comparator.comparing(TreeRef::root, TREE_ORDER));
        Map<ResourceLocation, Integer> composition = sortedCounts(state.speciesCounts);
        Map<ResourceLocation, Integer> saplingComposition = sortedCounts(state.saplingCounts);
        Map<ResourceLocation, Integer> understory = sortedCounts(state.understoryCounts);
        int treeCount = trees.size();
        double totalHeight = 0.0D;
        int maxHeight = 0;
        Set<Integer> leafLevels = new LinkedHashSet<>();
        int hasLeaf = 0;
        for (TreeRef tree : trees) {
            totalHeight += tree.height();
            maxHeight = Math.max(maxHeight, tree.height());
            if (tree.hasCanopy()) {
                hasLeaf++;
            }
            for (BlockPos leaf : tree.canopy()) {
                leafLevels.add(leaf.getY() - tree.root().getY());
            }
        }
        double averageHeight = treeCount == 0 ? 0.0D : totalHeight / treeCount;
        int canopyLayers = leafLevels.size();
        int effective = complete ? Math.max(0, standCells - countExcludedIn(parcel, state.excluded))
            : state.evaluated;
        double density = effective <= 0 ? 0.0D : (double) treeCount / effective;
        List<TreeRef> harvestable = new ArrayList<>();
        for (TreeRef tree : trees) {
            if (!tree.retained() && state.plan.targets(tree.species()) && !state.plan.keeps(tree.species())) {
                harvestable.add(tree);
            }
        }
        int saplingCount = state.saplingCount;
        return new StandInventory(dimension.location(), facility, parcel.id(), standCells, state.scanned,
            complete, trees, composition, saplingCount, saplingComposition, density, averageHeight, maxHeight,
            canopyLayers, understory, understory.values().stream().mapToInt(Integer::intValue).sum(),
            treeCount > 0, hasLeaf > 0, saplingCount > 0, harvestable, state.excluded, state.retained);
    }

    private static int countExcludedIn(Parcel parcel, Set<BlockPos> excluded) {
        if (excluded.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (BlockPos cell : parcel.cells()) {
            if (excluded.contains(cell)) {
                count++;
            }
        }
        return count;
    }

    private static Map<ResourceLocation, Integer> sortedCounts(Map<ResourceLocation, Integer> counts) {
        List<Map.Entry<ResourceLocation, Integer>> entries = new ArrayList<>(counts.entrySet());
        entries.sort((left, right) -> {
            int byCount = Integer.compare(right.getValue(), left.getValue());
            return byCount != 0 ? byCount : left.getKey().toString().compareTo(right.getKey().toString());
        });
        Map<ResourceLocation, Integer> sorted = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, Integer> entry : entries) {
            sorted.put(entry.getKey(), entry.getValue());
        }
        return sorted;
    }
}
