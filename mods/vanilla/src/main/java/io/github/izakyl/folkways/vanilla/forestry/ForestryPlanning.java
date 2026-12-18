package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandInventory;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeRef;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * The plans behind M11 work: choosing which standing trees a harvest may take under the StandPlan and current
 * StandInventory, and laying out the planting slots of a stand from the plan's density, species and pattern.
 * Nothing here reads or stores tree age; every decision is derived from the world's current trees, the plan and
 * deterministic cell order, never a random draw.
 */
final class ForestryPlanning {

    static final Comparator<BlockPos> CELL_ORDER =
        Comparator.comparingInt((BlockPos cell) -> cell.getY())
            .thenComparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getZ);

    private static final Comparator<TreeRef> TREE_ORDER =
        Comparator.comparingInt((TreeRef tree) -> tree.root().getY())
            .thenComparingInt(tree -> tree.root().getX())
            .thenComparingInt(tree -> tree.root().getZ());

    record PlantSlot(BlockPos cell, ResourceLocation species) {
    }

    record HarvestSelection(List<TreeRef> candidates, List<TreeRef> chosen, int standingTrees, int intensityQuota,
            int minimumStanding, int cutLimit) {

        HarvestSelection {
            candidates = List.copyOf(candidates);
            chosen = List.copyOf(chosen);
        }

        boolean limited() {
            return chosen.size() < candidates.size();
        }
    }

    private ForestryPlanning() {
    }

    /**
     * Chooses the harvest for one stand: only trees the plan targets and no marker or retained species keeps, at
     * most the intensity quota and never past the retention floor / minimum standing trees. A stand with more than
     * one tree always keeps at least the configured minimum (and one tree even at zero retention), so it is not
     * cut clear.
     */
    static HarvestSelection chooseHarvest(StandInventory inventory, StandPlan plan) {
        int total = inventory.treeCount();
        if (total <= 0) {
            return new HarvestSelection(List.of(), List.of(), 0, 0, 0, 0);
        }
        int intensity = Math.clamp(plan.harvestIntensity(), 0, 100);
        int intensityQuota = (int) Math.floor(total * intensity / 100.0D + 1.0E-9D);
        int minimumStanding;
        if (total <= 1) {
            minimumStanding = 0;
        } else {
            int retentionFloor = (int) Math.ceil(total * plan.retentionRate() - 1.0E-9D);
            minimumStanding = Math.max(FolkwaysVanillaConfig.forestryMinStanding(), retentionFloor);
        }
        int cutLimit = Math.max(0, Math.min(intensityQuota, total - minimumStanding));
        List<TreeRef> candidates = new ArrayList<>(inventory.harvestable(plan));
        candidates.sort(TREE_ORDER);
        List<TreeRef> chosen = candidates.size() <= cutLimit ? List.copyOf(candidates)
            : List.copyOf(candidates.subList(0, cutLimit));
        return new HarvestSelection(candidates, chosen, total, intensityQuota, minimumStanding, cutLimit);
    }

    /**
     * Lays out the cells to plant for one stand. Density is the intended share of stand cells receiving a sapling;
     * the pattern decides which species each slot gets. Returns no slots for natural regeneration or a natural
     * pattern or zero density.
     */
    static List<PlantSlot> planPlanting(Set<BlockPos> parcelCells, Set<BlockPos> excluded, List<BlockPos> eligible,
            StandPlan plan, ResourceLocation fallbackSpecies) {
        if (eligible == null || eligible.isEmpty() || !plan.plantsByHand()) {
            return List.of();
        }
        double density = plan.plantingDensity();
        if (!(density > 0.0D)) {
            return List.of();
        }
        int excludedCount = 0;
        for (BlockPos cell : parcelCells) {
            if (excluded != null && excluded.contains(cell)) {
                excludedCount++;
            }
        }
        int standCells = Math.max(0, parcelCells.size() - excludedCount);
        if (standCells <= 0) {
            return List.of();
        }
        Set<BlockPos> unique = new LinkedHashSet<>();
        for (BlockPos cell : eligible) {
            if (cell != null && (excluded == null || !excluded.contains(cell))) {
                unique.add(cell.immutable());
            }
        }
        List<BlockPos> ordered = new ArrayList<>(unique);
        ordered.sort(CELL_ORDER);
        if (ordered.isEmpty()) {
            return List.of();
        }
        int wanted = Math.max(1, (int) Math.round(standCells * density));
        int slots = Math.min(ordered.size(), wanted);
        List<BlockPos> picked = new ArrayList<>(slots);
        for (int index = 0; index < slots; index++) {
            int at = slots >= ordered.size() ? index : (int) Math.floor(index * (double) ordered.size() / slots);
            at = Math.min(ordered.size() - 1, Math.max(0, at));
            BlockPos cell = ordered.get(at);
            if (!picked.contains(cell)) {
                picked.add(cell);
            }
        }
        List<ResourceLocation> palette = palette(plan, fallbackSpecies);
        StandPlan.PlantingPattern pattern = plan.plantingPattern();
        if (pattern == StandPlan.PlantingPattern.NATURAL) {
            return List.of();
        }
        Map<Integer, Integer> rowRanks = new LinkedHashMap<>();
        if (pattern == StandPlan.PlantingPattern.STRIP_MIXED) {
            List<Integer> rows = new ArrayList<>();
            for (BlockPos cell : ordered) {
                if (!rows.contains(cell.getZ())) {
                    rows.add(cell.getZ());
                }
            }
            rows.sort(Integer::compareTo);
            for (int rank = 0; rank < rows.size(); rank++) {
                rowRanks.put(rows.get(rank), rank);
            }
        }
        int minX = ordered.stream().mapToInt(BlockPos::getX).min().orElse(0);
        int minZ = ordered.stream().mapToInt(BlockPos::getZ).min().orElse(0);
        List<PlantSlot> slotsOut = new ArrayList<>(picked.size());
        for (BlockPos cell : picked) {
            int speciesIndex = switch (pattern) {
                case MONOCULTURE_ROWS -> 0;
                case STRIP_MIXED -> {
                    if (palette.size() <= 1) {
                        yield 0;
                    }
                    int rank = rowRanks.getOrDefault(cell.getZ(), 0);
                    yield Math.floorMod(rank, palette.size());
                }
                case GROUP_MIXED -> {
                    if (palette.size() <= 1) {
                        yield 0;
                    }
                    int groupX = Math.floorDiv(cell.getX() - minX, 2);
                    int groupZ = Math.floorDiv(cell.getZ() - minZ, 2);
                    yield Math.floorMod(groupX + groupZ, palette.size());
                }
                case NATURAL -> 0;
            };
            slotsOut.add(new PlantSlot(cell, palette.get(Math.min(palette.size() - 1, Math.max(0, speciesIndex)))));
        }
        return List.copyOf(slotsOut);
    }

    static List<ResourceLocation> palette(StandPlan plan, ResourceLocation fallbackSpecies) {
        Set<ResourceLocation> source = plan.plantingSpecies().isEmpty() ? plan.targetSpecies() : plan.plantingSpecies();
        Set<ResourceLocation> normalized = new LinkedHashSet<>();
        for (ResourceLocation id : source) {
            normalized.add(ForestryTrees.saplingId(id));
        }
        if (normalized.isEmpty() && fallbackSpecies != null) {
            normalized.add(ForestryTrees.saplingId(fallbackSpecies));
        }
        if (normalized.isEmpty()) {
            normalized.add(ForestryTrees.saplingId(null));
        }
        List<ResourceLocation> sorted = new ArrayList<>(normalized);
        sorted.sort(Comparator.comparing(ResourceLocation::toString));
        return List.copyOf(sorted);
    }
}
