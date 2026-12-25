package io.github.izakyl.folkways.core.building.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * The registered facility effect keys a building effect may name. Data packs and other modules validate against
 * this registry; the resident stats in {@code core.effect} are a separate system and never share keys with it.
 */
public final class FacilityEffectKeys {

    public static final ResourceLocation PRIMARY_OUTPUT_COUNT =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "primary_output_count");
    public static final ResourceLocation HIGH_TIER_CHANCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "high_tier_chance");
    public static final ResourceLocation PREMIUM_CHANCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "premium_chance");
    public static final ResourceLocation SCENERY =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "scenery");
    public static final ResourceLocation WORK_TIME_REDUCTION =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "work_time_reduction");
    public static final ResourceLocation WORKER_MOOD =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "worker_mood");
    public static final ResourceLocation EXTRA_SEED =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "extra_seed");
    public static final ResourceLocation FIRST_HARVEST_DEPOSIT =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "first_harvest_deposit");
    public static final ResourceLocation MOISTURE_DECAY_REDUCTION =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "moisture_decay_reduction");
    public static final ResourceLocation IRRIGATION_REACH =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "irrigation_reach");
    public static final ResourceLocation ROAD_CROWD =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "road_crowd");
    public static final ResourceLocation ROAD_SCENERY =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "road_scenery");

    private static final Map<ResourceLocation, FacilityEffectKey> KEYS = new LinkedHashMap<>();

    static {
        register(new FacilityEffectKey(PRIMARY_OUTPUT_COUNT, FacilityEffectKey.Kind.BONUS));
        register(new FacilityEffectKey(HIGH_TIER_CHANCE, FacilityEffectKey.Kind.BONUS));
        register(new FacilityEffectKey(PREMIUM_CHANCE, FacilityEffectKey.Kind.BONUS));
        register(new FacilityEffectKey(SCENERY, FacilityEffectKey.Kind.POINTS));
        register(new FacilityEffectKey(WORK_TIME_REDUCTION, FacilityEffectKey.Kind.BONUS));
        register(new FacilityEffectKey(WORKER_MOOD, FacilityEffectKey.Kind.POINTS));
        register(new FacilityEffectKey(EXTRA_SEED, FacilityEffectKey.Kind.POINTS));
        register(new FacilityEffectKey(FIRST_HARVEST_DEPOSIT, FacilityEffectKey.Kind.POINTS));
        register(new FacilityEffectKey(MOISTURE_DECAY_REDUCTION, FacilityEffectKey.Kind.BONUS));
        register(new FacilityEffectKey(IRRIGATION_REACH, FacilityEffectKey.Kind.POINTS));
        register(new FacilityEffectKey(ROAD_CROWD, FacilityEffectKey.Kind.BONUS));
        register(new FacilityEffectKey(ROAD_SCENERY, FacilityEffectKey.Kind.POINTS));
    }

    private FacilityEffectKeys() {
    }

    /** Registers a key; the same id may only be registered once. */
    public static synchronized FacilityEffectKey register(FacilityEffectKey key) {
        Objects.requireNonNull(key, "key");
        FacilityEffectKey held = KEYS.putIfAbsent(key.id(), key);
        if (held != null) {
            throw new IllegalStateException("facility effect key " + key.id() + " is already registered");
        }
        return key;
    }

    public static synchronized Optional<FacilityEffectKey> find(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(KEYS.get(id));
    }

    public static synchronized FacilityEffectKey require(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        FacilityEffectKey key = KEYS.get(id);
        if (key == null) {
            throw new IllegalArgumentException("unknown facility effect key " + id);
        }
        return key;
    }

    public static synchronized List<FacilityEffectKey> all() {
        return List.copyOf(new ArrayList<>(KEYS.values()));
    }

    public static synchronized boolean isRegistered(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return KEYS.containsKey(id);
    }

    /** Checks one parsed effect against the registry and the key's allowed operations and values. */
    public static void validate(BuildingEffect effect) {
        Objects.requireNonNull(effect, "effect");
        validate(effect.stat(), effect.operation(), effect.value());
    }

    /** Checks a stat id, operation and value against the registry. */
    public static void validate(ResourceLocation stat, BuildingEffect.Operation operation, double value) {
        Objects.requireNonNull(stat, "stat");
        Objects.requireNonNull(operation, "operation");
        FacilityEffectKey key = require(stat);
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("facility effect " + stat + " value must be finite: " + value);
        }
        if (value < 0.0D) {
            throw new IllegalArgumentException("facility effect " + stat + " must not be negative: " + value);
        }
        if (key.kind() == FacilityEffectKey.Kind.POINTS && operation != BuildingEffect.Operation.ADD) {
            throw new IllegalArgumentException(
                "facility effect " + stat + " only accepts add, not " + operation.name().toLowerCase());
        }
    }
}
