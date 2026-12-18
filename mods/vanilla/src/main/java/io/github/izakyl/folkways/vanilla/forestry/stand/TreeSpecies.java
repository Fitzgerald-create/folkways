package io.github.izakyl.folkways.vanilla.forestry.stand;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * A tree species known to forestry scanning. Species are recognized from the vanilla log/leaf/sapling tags and the
 * reloadable {@code #folkways_vanilla:tree_species} block tag, from naming conventions, or from a mod-provided
 * resolver/registration. Tag lookups go through the live block tags, and {@link #reload(ResourceManager)} clears the
 * resolved cache so a data-pack reload takes effect immediately.
 */
public record TreeSpecies(ResourceLocation id, ResourceLocation log, ResourceLocation sapling, ResourceLocation leaves) {

    public static final TagKey<Block> TREE_SPECIES = TagKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "tree_species"));
    public static final TagKey<Block> UNDERSTORY = TagKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "understory"));
    public static final TagKey<Block> FLOWERS = TagKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "flowers"));
    public static final TagKey<Block> FORAGE = TagKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forage"));

    /** A mod interface for trees that do not follow the vanilla naming convention or shipped tags. */
    @FunctionalInterface
    public interface Resolver {
        Optional<TreeSpecies> resolve(BlockState state);
    }

    private static final Map<ResourceLocation, TreeSpecies> REGISTERED = new ConcurrentHashMap<>();
    private static final Map<Block, TreeSpecies> BY_LOG_BLOCK = new ConcurrentHashMap<>();
    private static final Map<Block, TreeSpecies> BY_SAPLING_BLOCK = new ConcurrentHashMap<>();
    private static final Map<Block, Optional<TreeSpecies>> LOG_CACHE = new ConcurrentHashMap<>();
    private static final Map<Block, Optional<TreeSpecies>> LEAF_CACHE = new ConcurrentHashMap<>();
    private static final Map<Block, Optional<TreeSpecies>> SAPLING_CACHE = new ConcurrentHashMap<>();
    private static final List<Resolver> RESOLVERS = new CopyOnWriteArrayList<>();
    private static final AtomicLong REVISION = new AtomicLong();

    public TreeSpecies {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(sapling, "sapling");
        Objects.requireNonNull(leaves, "leaves");
    }

    public static long revision() {
        return REVISION.get();
    }

    /** Registers a species definition, overriding the naming-convention resolution for its log/sapling blocks. */
    public static TreeSpecies register(TreeSpecies species) {
        Objects.requireNonNull(species, "species");
        REGISTERED.put(species.id(), species);
        Block log = BuiltInRegistries.BLOCK.get(species.log());
        if (log != Blocks.AIR) {
            BY_LOG_BLOCK.put(log, species);
        }
        Block sapling = BuiltInRegistries.BLOCK.get(species.sapling());
        if (sapling != Blocks.AIR) {
            BY_SAPLING_BLOCK.put(sapling, species);
        }
        invalidate();
        return species;
    }

    public static TreeSpecies register(ResourceLocation id, ResourceLocation log, ResourceLocation sapling,
            ResourceLocation leaves) {
        return register(new TreeSpecies(id, log, sapling, leaves));
    }

    public static TreeSpecies register(ResourceLocation id, Block log, Block sapling, Block leaves) {
        return register(new TreeSpecies(id, BuiltInRegistries.BLOCK.getKey(log),
            BuiltInRegistries.BLOCK.getKey(sapling), BuiltInRegistries.BLOCK.getKey(leaves)));
    }

    public static void registerResolver(Resolver resolver) {
        RESOLVERS.add(Objects.requireNonNull(resolver, "resolver"));
        invalidate();
    }

    public static Optional<TreeSpecies> byId(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        TreeSpecies explicit = REGISTERED.get(id);
        if (explicit != null) {
            return Optional.of(explicit);
        }
        ResourceLocation canonical = canonicalSpeciesId(id);
        explicit = REGISTERED.get(canonical);
        if (explicit != null) {
            return Optional.of(explicit);
        }
        return Optional.of(derived(canonical));
    }

    public static Optional<TreeSpecies> ofLog(BlockState state) {
        Objects.requireNonNull(state, "state");
        Block block = state.getBlock();
        if (!isLog(state)) {
            return Optional.empty();
        }
        Optional<TreeSpecies> cached = LOG_CACHE.get(block);
        if (cached != null) {
            return cached;
        }
        Optional<TreeSpecies> resolved = resolveLog(state, block);
        LOG_CACHE.put(block, resolved);
        return resolved;
    }

    public static Optional<TreeSpecies> ofLog(Block block) {
        Objects.requireNonNull(block, "block");
        return ofLog(block.defaultBlockState());
    }

    public static Optional<TreeSpecies> ofLeaf(BlockState state) {
        Objects.requireNonNull(state, "state");
        if (!isLeaf(state)) {
            return Optional.empty();
        }
        Block block = state.getBlock();
        Optional<TreeSpecies> cached = LEAF_CACHE.get(block);
        if (cached != null) {
            return cached;
        }
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        String path = key.getPath();
        if (path.endsWith("_leaves")) {
            String species = path.substring(0, path.length() - "_leaves".length());
            Optional<TreeSpecies> found = byId(ResourceLocation.fromNamespaceAndPath(key.getNamespace(), species));
            LEAF_CACHE.put(block, found);
            return found;
        }
        for (Resolver resolver : RESOLVERS) {
            Optional<TreeSpecies> resolved = resolver.resolve(state);
            if (resolved.isPresent()) {
                LEAF_CACHE.put(block, resolved);
                return resolved;
            }
        }
        LEAF_CACHE.put(block, Optional.empty());
        return Optional.empty();
    }

    public static Optional<TreeSpecies> ofSapling(BlockState state) {
        Objects.requireNonNull(state, "state");
        if (!isSapling(state)) {
            return Optional.empty();
        }
        Block block = state.getBlock();
        TreeSpecies explicit = BY_SAPLING_BLOCK.get(block);
        if (explicit != null) {
            return Optional.of(explicit);
        }
        Optional<TreeSpecies> cached = SAPLING_CACHE.get(block);
        if (cached != null) {
            return cached;
        }
        Optional<TreeSpecies> found = Optional.empty();
        for (Resolver resolver : RESOLVERS) {
            found = resolver.resolve(state);
            if (found.isPresent()) {
                break;
            }
        }
        if (found.isEmpty()) {
            ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
            found = byId(canonicalSpeciesId(key));
        }
        SAPLING_CACHE.put(block, found);
        return found;
    }

    public static Optional<TreeSpecies> ofSapling(Block block) {
        Objects.requireNonNull(block, "block");
        return ofSapling(block.defaultBlockState());
    }

    private static Optional<TreeSpecies> resolveLog(BlockState state, Block block) {
        for (Resolver resolver : RESOLVERS) {
            Optional<TreeSpecies> resolved = resolver.resolve(state);
            if (resolved.isPresent()) {
                return resolved;
            }
        }
        TreeSpecies explicit = BY_LOG_BLOCK.get(block);
        if (explicit != null) {
            return Optional.of(explicit);
        }
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        return Optional.of(derived(canonicalSpeciesId(key)));
    }

    public static boolean isLog(BlockState state) {
        if (state.is(BlockTags.LOGS)) {
            return true;
        }
        if (!state.is(TREE_SPECIES)) {
            return false;
        }
        if (isLeaf(state) || isSapling(state)) {
            return false;
        }
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return state.hasProperty(BlockStateProperties.AXIS) || looksLikeLog(key.getPath());
    }

    public static boolean isLeaf(BlockState state) {
        if (state.is(BlockTags.LEAVES)) {
            return true;
        }
        if (!state.is(TREE_SPECIES)) {
            return false;
        }
        if (state.getBlock() instanceof LeavesBlock) {
            return true;
        }
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key.getPath().endsWith("_leaves");
    }

    public static boolean isSapling(BlockState state) {
        if (state.is(BlockTags.SAPLINGS) || state.getBlock() instanceof SaplingBlock) {
            return true;
        }
        if (!state.is(TREE_SPECIES)) {
            return false;
        }
        if (state.getBlock() instanceof BushBlock) {
            return true;
        }
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String path = key.getPath();
        return path.endsWith("_sapling") || path.endsWith("_propagule");
    }

    public static boolean isUnderstory(BlockState state) {
        return state.is(UNDERSTORY) || state.is(FLOWERS) || state.is(FORAGE);
    }

    public static ResourceLocation understoryId(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock());
    }

    public static ResourceLocation canonicalSpeciesId(ResourceLocation raw) {
        Objects.requireNonNull(raw, "raw");
        String path = raw.getPath();
        int slash = path.indexOf('/');
        if (slash >= 0) {
            path = path.substring(0, slash);
        }
        if (path.startsWith("stripped_")) {
            path = path.substring("stripped_".length());
        }
        if (path.equals("mangrove_propagule")) {
            path = "mangrove";
        }
        for (String suffix : List.of("_sapling", "_log", "_wood", "_stem", "_hyphae", "_leaves", "_propagule")) {
            if (path.endsWith(suffix)) {
                path = path.substring(0, path.length() - suffix.length());
                break;
            }
        }
        return ResourceLocation.fromNamespaceAndPath(raw.getNamespace(), path);
    }

    public static ResourceLocation canonicalLogId(ResourceLocation speciesId) {
        ResourceLocation canonical = canonicalSpeciesId(speciesId);
        String path = canonical.getPath();
        if (path.equals("mangrove")) {
            return ResourceLocation.fromNamespaceAndPath(canonical.getNamespace(), "mangrove_log");
        }
        return ResourceLocation.fromNamespaceAndPath(canonical.getNamespace(), path + "_log");
    }

    private static TreeSpecies derived(ResourceLocation speciesId) {
        ResourceLocation canonical = canonicalSpeciesId(speciesId);
        String namespace = canonical.getNamespace();
        String path = canonical.getPath();
        ResourceLocation log = canonicalLogId(canonical);
        ResourceLocation sapling = path.equals("mangrove")
            ? ResourceLocation.fromNamespaceAndPath(namespace, "mangrove_propagule")
            : ResourceLocation.fromNamespaceAndPath(namespace, path + "_sapling");
        ResourceLocation leaves = ResourceLocation.fromNamespaceAndPath(namespace, path + "_leaves");
        return new TreeSpecies(canonical, log, sapling, leaves);
    }

    private static boolean looksLikeLog(String path) {
        return path.endsWith("_log") || path.endsWith("_wood") || path.endsWith("_stem")
            || path.endsWith("_hyphae") || path.endsWith("_trunk");
    }

    /** Whether a plan species id names the given species, tolerating sapling names and legacy suffixes. */
    public static boolean matches(ResourceLocation setting, TreeSpecies species) {
        if (setting == null || species == null) {
            return false;
        }
        return canonicalSpeciesId(setting).equals(canonicalSpeciesId(species.id()));
    }

    /** Whether a plan species id names the species of this tree. */
    public boolean matches(ResourceLocation setting) {
        return matches(setting, this);
    }

    public ItemStack saplingStack() {
        Item item = BuiltInRegistries.ITEM.get(sapling);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    public BlockPos above(BlockPos ground) {
        return ground.above();
    }

    /** Clears caches after a data-pack reload; the live block tags are queried afresh on the next scan. */
    public static void reload(ResourceManager resources) {
        invalidate();
    }

    public static void reload() {
        invalidate();
    }

    private static void invalidate() {
        LOG_CACHE.clear();
        LEAF_CACHE.clear();
        SAPLING_CACHE.clear();
        REVISION.incrementAndGet();
    }
}
