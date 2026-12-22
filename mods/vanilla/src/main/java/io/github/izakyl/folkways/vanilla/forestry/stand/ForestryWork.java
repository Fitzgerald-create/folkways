package io.github.izakyl.folkways.vanilla.forestry.stand;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * An extension point for forestry work: harvest methods (selection, thinning, patch cutting), regeneration
 * methods (natural, planting, mixed) and work kinds used by forestry nodes. Mods register additional entries with
 * {@link #register(ResourceLocation, Category, String)}; plans store ids and resolve them through this registry.
 */
public final class ForestryWork {

    public enum Category {
        HARVEST,
        REGENERATION,
        TASK
    }

    private static final Map<ResourceLocation, ForestryWork> REGISTRY = new LinkedHashMap<>();

    public static final ForestryWork SELECTION = define("selection", Category.HARVEST,
        "folkways.forestry.work.selection");
    public static final ForestryWork THINNING = define("thinning", Category.HARVEST,
        "folkways.forestry.work.thinning");
    public static final ForestryWork PATCH_CLEAR = define("patch_clear", Category.HARVEST,
        "folkways.forestry.work.patch_clear");

    public static final ForestryWork NATURAL = define("natural", Category.REGENERATION,
        "folkways.forestry.work.natural");
    public static final ForestryWork PLANTING = define("planting", Category.REGENERATION,
        "folkways.forestry.work.planting");
    public static final ForestryWork MIXED = define("mixed", Category.REGENERATION,
        "folkways.forestry.work.mixed");

    public static final ForestryWork NURSERY = define("nursery", Category.TASK,
        "folkways.forestry.work.nursery");
    public static final ForestryWork REPLANT = define("replant", Category.TASK,
        "folkways.forestry.work.replant");
    public static final ForestryWork LOGGING = define("logging", Category.TASK,
        "folkways.forestry.work.logging");
    public static final ForestryWork SKIDDING = define("skidding", Category.TASK,
        "folkways.forestry.work.skidding");
    public static final ForestryWork RENEWAL = define("renewal", Category.TASK,
        "folkways.forestry.work.renewal");
    public static final ForestryWork THIN_STAND = define("thin_stand", Category.TASK,
        "folkways.forestry.work.thin_stand");
    public static final ForestryWork TIDY_UNDERSTORY = define("tidy_understory", Category.TASK,
        "folkways.forestry.work.tidy_understory");
    public static final ForestryWork REPLENISH_STAND = define("replenish_stand", Category.TASK,
        "folkways.forestry.work.replenish_stand");
    public static final ForestryWork SELECT_TREE = define("select_tree", Category.TASK,
        "folkways.forestry.work.select_tree");
    public static final ForestryWork FELL_TREE = define("fell_tree", Category.TASK,
        "folkways.forestry.work.fell_tree");
    public static final ForestryWork BUCK_LOGS = define("buck_logs", Category.TASK,
        "folkways.forestry.work.buck_logs");
    public static final ForestryWork HAUL_LOG = define("haul_log", Category.TASK,
        "folkways.forestry.work.haul_log");
    public static final ForestryWork PLANT_SAPLING = define("plant_sapling", Category.TASK,
        "folkways.forestry.work.plant_sapling");

    private final ResourceLocation id;
    private final Category category;
    private final String translationKey;

    private ForestryWork(ResourceLocation id, Category category, String translationKey) {
        this.id = Objects.requireNonNull(id, "id");
        this.category = Objects.requireNonNull(category, "category");
        this.translationKey = Objects.requireNonNull(translationKey, "translationKey");
    }

    private static ForestryWork define(String path, Category category, String translationKey) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path);
        ForestryWork work = new ForestryWork(id, category, translationKey);
        synchronized (REGISTRY) {
            REGISTRY.putIfAbsent(id, work);
        }
        return work;
    }

    /** Registers a mod-provided work entry; registering an existing id returns the existing entry. */
    public static ForestryWork register(ResourceLocation id, Category category, String translationKey) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(translationKey, "translationKey");
        synchronized (REGISTRY) {
            return REGISTRY.computeIfAbsent(id, key -> new ForestryWork(key, category, translationKey));
        }
    }

    public static Optional<ForestryWork> byId(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        synchronized (REGISTRY) {
            return Optional.ofNullable(REGISTRY.get(id));
        }
    }

    public static Optional<ForestryWork> parse(String raw) {
        ResourceLocation id = raw == null ? null : ResourceLocation.tryParse(raw);
        return id == null ? Optional.empty() : byId(id);
    }

    public static List<ForestryWork> harvestMethods() {
        return withCategory(Category.HARVEST);
    }

    public static List<ForestryWork> regenerationMethods() {
        return withCategory(Category.REGENERATION);
    }

    public static List<ForestryWork> tasks() {
        return withCategory(Category.TASK);
    }

    public static List<ForestryWork> all() {
        synchronized (REGISTRY) {
            return List.copyOf(REGISTRY.values());
        }
    }

    private static List<ForestryWork> withCategory(Category category) {
        synchronized (REGISTRY) {
            List<ForestryWork> found = new ArrayList<>();
            for (ForestryWork work : REGISTRY.values()) {
                if (work.category == category) {
                    found.add(work);
                }
            }
            return List.copyOf(found);
        }
    }

    public static ForestryWork defaultHarvestMethod() {
        return SELECTION;
    }

    public static ForestryWork defaultRegenerationMethod() {
        return MIXED;
    }

    public ResourceLocation id() {
        return id;
    }

    public Category category() {
        return category;
    }

    /**
     * The catalog key this entry is named by. No screen or tooltip reads it yet: the keys, and their entries in the
     * four catalogs, are kept for the forestry card to come, so a mod that registers its own entry names it the
     * same way.
     */
    public String translationKey() {
        return translationKey;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ForestryWork work && id.equals(work.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return id.toString();
    }
}
