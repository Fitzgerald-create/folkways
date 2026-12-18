package io.github.izakyl.folkways.vanilla.forestry.stand;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * A single rooted, leafy tree found in a stand: its species, root ground cell, connected log trunk, connected
 * canopy leaves and approximate height/canopy readings. It carries no age, maturity or growth timestamp.
 */
public record TreeRef(TreeSpecies species, BlockPos root, BlockPos base, List<BlockPos> trunk, List<BlockPos> canopy,
        int trunkHeight, int height, int canopyLayers, boolean retained) {

    private static final Comparator<BlockPos> ORDER =
        Comparator.comparingInt((BlockPos pos) -> pos.getY())
            .thenComparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getZ);

    public TreeRef {
        Objects.requireNonNull(species, "species");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(trunk, "trunk");
        Objects.requireNonNull(canopy, "canopy");
        if (trunk.isEmpty()) {
            throw new IllegalArgumentException("a tree needs a log trunk");
        }
        if (canopy.isEmpty()) {
            throw new IllegalArgumentException("a tree needs a leaf canopy");
        }
        root = root.immutable();
        base = base.immutable();
        trunk = sortedOrEmpty(trunk);
        canopy = sortedOrEmpty(canopy);
        if (trunkHeight < 1) {
            throw new IllegalArgumentException("a tree trunk is at least one block tall");
        }
        if (height < trunkHeight) {
            throw new IllegalArgumentException("tree height can not be less than trunk height");
        }
        if (canopyLayers < 1) {
            throw new IllegalArgumentException("a tree canopy has at least one layer");
        }
    }

    private static List<BlockPos> sortedOrEmpty(List<BlockPos> cells) {
        List<BlockPos> copied = new ArrayList<>(cells.size());
        for (BlockPos cell : cells) {
            copied.add(Objects.requireNonNull(cell, "cell").immutable());
        }
        copied.sort(ORDER);
        return List.copyOf(new LinkedHashSet<>(copied));
    }

    public ResourceLocation speciesId() {
        return species.id();
    }

    public List<BlockPos> logs() {
        return trunk;
    }

    public List<BlockPos> leaves() {
        return canopy;
    }

    public boolean hasRoot() {
        return true;
    }

    public boolean hasCanopy() {
        return !canopy.isEmpty();
    }

    public boolean contains(BlockPos cell) {
        return root.equals(cell) || base.equals(cell) || trunk.contains(cell) || canopy.contains(cell);
    }

    public TreeRef withRetained(boolean keep) {
        return new TreeRef(species, root, base, trunk, canopy, trunkHeight, height, canopyLayers, keep);
    }
}
