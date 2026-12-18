package io.github.izakyl.folkways.vanilla.forestry.stand;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * A snapshot of one {@code forest_stand} parcel: species composition, tree count and density, approximate height and
 * canopy layers, saplings, understory vegetation and harvest candidates, plus the markers that shaped the reading.
 * It is derived world data and is never persisted; no age, maturity, growth time or diameter is stored.
 */
public record StandInventory(ResourceLocation dimension, UUID facility, String parcelId, int standCells,
        int scannedCells, boolean complete, List<TreeRef> trees, Map<ResourceLocation, Integer> speciesComposition,
        int saplingCount, Map<ResourceLocation, Integer> saplingComposition, double density, double averageHeight,
        int maxHeight, int canopyLayers, Map<ResourceLocation, Integer> understory, int understoryCount,
        boolean hasLogs, boolean hasCanopy, boolean hasSaplings, List<TreeRef> harvestable,
        Set<BlockPos> excludedCells, Set<BlockPos> retainedCells) {

    public StandInventory {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(parcelId, "parcelId");
        trees = copyTrees(trees);
        harvestable = copyTrees(harvestable);
        speciesComposition = copyCounts(speciesComposition);
        saplingComposition = copyCounts(saplingComposition);
        understory = copyCounts(understory);
        excludedCells = Collections.unmodifiableSet(new LinkedHashSet<>(excludedCells));
        retainedCells = Collections.unmodifiableSet(new LinkedHashSet<>(retainedCells));
    }

    private static List<TreeRef> copyTrees(List<TreeRef> source) {
        List<TreeRef> copied = new ArrayList<>(source.size());
        for (TreeRef tree : source) {
            copied.add(Objects.requireNonNull(tree, "tree"));
        }
        return List.copyOf(copied);
    }

    private static Map<ResourceLocation, Integer> copyCounts(Map<ResourceLocation, Integer> source) {
        Map<ResourceLocation, Integer> copied = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, Integer> entry : source.entrySet()) {
            copied.put(Objects.requireNonNull(entry.getKey(), "id"), entry.getValue());
        }
        return Collections.unmodifiableMap(copied);
    }

    public int treeCount() {
        return trees.size();
    }

    public int speciesKinds() {
        return speciesComposition.size();
    }

    public Map<ResourceLocation, Integer> speciesCounts() {
        return speciesComposition;
    }

    public int understoryKinds() {
        return understory.size();
    }

    public int harvestableCount() {
        return harvestable.size();
    }

    public List<TreeRef> harvestCandidates() {
        return harvestable;
    }

    public int candidateCount() {
        return harvestable.size();
    }

    public double densityPerCell() {
        return density;
    }

    public double spacing() {
        return density <= 0.0D ? 0.0D : 1.0D / Math.sqrt(density);
    }

    public int retainedTreeCount() {
        int count = 0;
        for (TreeRef tree : trees) {
            if (tree.retained()) {
                count++;
            }
        }
        return count;
    }

    /** Re-evaluates harvest candidates against another plan without rescanning the world. */
    public List<TreeRef> harvestable(StandPlan plan) {
        Objects.requireNonNull(plan, "plan");
        List<TreeRef> found = new ArrayList<>();
        for (TreeRef tree : trees) {
            if (!tree.retained() && plan.targets(tree.species()) && !plan.keeps(tree.species())) {
                found.add(tree);
            }
        }
        return List.copyOf(found);
    }
}
