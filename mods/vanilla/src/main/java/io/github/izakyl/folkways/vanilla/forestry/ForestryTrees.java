package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.world.api.Footing;
import io.github.izakyl.folkways.core.world.api.Reach;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.vanilla.farming.Felling;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeSpecies;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Tree inspection, sapling choice and placement shared by the forestry presence, styles and work nodes. */
final class ForestryTrees {

    private ForestryTrees() {
    }

    private static final int REACH = (int) Math.floor(Reach.PLAYER_BLOCK_REACH);

    record Trunk(BlockPos ground, BlockPos base, List<BlockPos> cells, ResourceLocation log) {
    }

    static boolean isSapling(BlockState state) {
        return state.is(BlockTags.SAPLINGS) || state.getBlock() instanceof SaplingBlock;
    }

    /** Whether a crop setting names a tree seedling, tolerating legacy harvest-variant suffixes. */
    static boolean isSapling(ResourceLocation species) {
        if (species == null) {
            return false;
        }
        ResourceLocation plain = canonical(species);
        Item item = BuiltInRegistries.ITEM.get(plain);
        if (item != Items.AIR) {
            Block block = Block.byItem(item);
            if (block != Blocks.AIR && isSapling(block.defaultBlockState())) {
                return true;
            }
        }
        String path = plain.getPath();
        return path.endsWith("_sapling") || path.equals("mangrove_propagule");
    }

    /** Drops a legacy harvest-variant suffix such as /fell, /fruit or /square from a species setting. */
    static ResourceLocation canonical(ResourceLocation species) {
        String path = species.getPath();
        int slash = path.indexOf('/');
        return slash < 0 ? species : species.withPath(path.substring(0, slash));
    }

    /** The sapling item/block id for a plan species setting, whether it names the species or its sapling. */
    static ResourceLocation saplingId(ResourceLocation species) {
        if (species == null) {
            return ResourceLocation.withDefaultNamespace("oak_sapling");
        }
        ResourceLocation canonical = TreeSpecies.canonicalSpeciesId(canonical(species));
        return TreeSpecies.byId(canonical).map(TreeSpecies::sapling).orElseGet(() -> {
            String path = canonical.getPath();
            if (path.equals("mangrove")) {
                return ResourceLocation.fromNamespaceAndPath(canonical.getNamespace(), "mangrove_propagule");
            }
            return ResourceLocation.fromNamespaceAndPath(canonical.getNamespace(), path + "_sapling");
        });
    }

    /** The log a species choice aims at, or null when the species is unknown and any log may be felled. */
    static ResourceLocation logFor(ResourceLocation species) {
        if (species == null) {
            return null;
        }
        ResourceLocation plain = canonical(species);
        String path = plain.getPath();
        if (path.equals("mangrove_propagule")) {
            return ResourceLocation.fromNamespaceAndPath(plain.getNamespace(), "mangrove_log");
        }
        if (path.endsWith("_sapling")) {
            return ResourceLocation.fromNamespaceAndPath(plain.getNamespace(),
                path.substring(0, path.length() - "_sapling".length()) + "_log");
        }
        return null;
    }

    static boolean matches(ResourceLocation species, ResourceLocation log) {
        ResourceLocation target = logFor(species);
        return target == null || target.equals(log);
    }

    /** The rooted tree standing on this zone cell, if any: a log at the cell above, joined to its trunk. */
    static Optional<Trunk> trunk(ServerLevel level, BlockPos ground) {
        BlockPos base = ground.above();
        if (!level.isLoaded(base) || !level.getBlockState(base).is(BlockTags.LOGS)) {
            return Optional.empty();
        }
        List<BlockPos> cells = Felling.tree(level, base);
        if (cells.isEmpty()) {
            return Optional.empty();
        }
        BlockState foot = level.getBlockState(cells.getFirst());
        ResourceLocation log = BuiltInRegistries.BLOCK.getKey(foot.getBlock());
        return Optional.of(new Trunk(ground.immutable(), base.immutable(), cells, log));
    }

    /** Whether any zone cell holds part of a tree, for the one-time legacy sapling-farm migration. */
    static boolean hasTree(ServerLevel level, Set<BlockPos> cells) {
        for (BlockPos cell : cells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            if (trunk(level, cell).isPresent()) {
                return true;
            }
            BlockPos base = cell.above();
            for (int dy = 0; dy < 32; dy++) {
                BlockPos at = base.above(dy);
                if (!level.isLoaded(at)) {
                    break;
                }
                BlockState state = level.getBlockState(at);
                if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Block saplingBlock(ResourceLocation species) {
        ResourceLocation plain = canonical(species);
        Item item = BuiltInRegistries.ITEM.get(plain);
        if (item == Items.AIR) {
            return null;
        }
        Block block = Block.byItem(item);
        return block == Blocks.AIR ? null : block;
    }

    static boolean canPlant(ServerLevel level, BlockPos ground, ResourceLocation species) {
        Block block = saplingBlock(species);
        if (block == null) {
            return false;
        }
        BlockPos base = ground.above();
        if (!level.isLoaded(ground) || !level.isLoaded(base)) {
            return false;
        }
        BlockState standing = level.getBlockState(base);
        if (!standing.isAir() && !standing.canBeReplaced()) {
            return false;
        }
        return block.defaultBlockState().canSurvive(level, base);
    }

    static boolean place(ServerLevel level, BlockPos ground, ResourceLocation species) {
        Block block = saplingBlock(species);
        return block != null && level.setBlock(ground.above(), block.defaultBlockState(), 3);
    }

    static Optional<Stances> footings(ServerLevel level, BlockPos target, Map<BlockPos, Boolean> footed) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -REACH; dz <= REACH; dz++) {
                    BlockPos feet = target.offset(dx, dy, dz);
                    if (Reach.withinReach(feet, target) && footed.computeIfAbsent(feet,
                            at -> level.isLoaded(at) && Footing.withFeetAt(level, at))) {
                        cells.add(feet);
                    }
                }
            }
        }
        return Stances.of(level, cells);
    }

    static List<ItemStack> take(ServerLevel level, LivingEntity body, BlockPos cell, BlockState state,
            ItemStack tool) {
        List<ItemStack> drops = Block.getDrops(state, level, cell, level.getBlockEntity(cell), body, tool);
        if (!level.removeBlock(cell, false)) {
            return List.of();
        }
        state.spawnAfterBreak(level, cell, tool, true);
        return drops;
    }
}
