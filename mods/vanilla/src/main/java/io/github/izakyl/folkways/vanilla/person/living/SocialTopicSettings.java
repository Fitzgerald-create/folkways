package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.base.ConfigLayers;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable tuning for the M29/W42 resident topics and speech workflow, loaded from
 * {@code data/<namespace>/folkways/social/topics.json}. Every threshold, probability, weight and switch lives here and
 * omitted fields keep the most conservative tier: disabled, no chance, no facts, no replies and neutral weights.
 * No resident speaks through M29 unless a data pack enables it explicitly.
 */
public record SocialTopicSettings(
        boolean enabled, double chance, long factTtlTicks, int maxFactsPerSource, long repeatCooldownTicks,
        boolean repliesEnabled, double replyChance, String language,
        Map<ResourceLocation, Double> topicWeights, Map<ResourceLocation, Double> toneWeights,
        double preferenceWeight, double familiarityWeight) {

    static final String FOLDER = "folkways/social";
    static final String CONFIG_ID = "topics";
    static final int SCHEMA_VERSION = 1;

    static final boolean DEFAULT_ENABLED = false;
    static final double DEFAULT_CHANCE = 0.0D;
    static final long DEFAULT_FACT_TTL_TICKS = 0L;
    static final int DEFAULT_MAX_FACTS_PER_SOURCE = 0;
    static final long DEFAULT_REPEAT_COOLDOWN_TICKS = 0L;
    static final boolean DEFAULT_REPLIES_ENABLED = false;
    static final double DEFAULT_REPLY_CHANCE = 0.0D;
    static final String DEFAULT_LANGUAGE = "*";
    static final double DEFAULT_PREFERENCE_WEIGHT = 0.0D;
    static final double DEFAULT_FAMILIARITY_WEIGHT = 0.0D;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "enabled", "chance", "fact_ttl_ticks",
        "max_facts_per_source", "repeat_cooldown_ticks", "replies_enabled", "reply_chance", "language",
        "topic_weights", "tone_weights", "preference_weight", "familiarity_weight");

    /** A file the last reload skipped. */
    record Diagnostic(String source, String code, String message) {
        Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile SocialTopicSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public SocialTopicSettings {
        if (!Double.isFinite(chance) || chance < 0.0D || chance > 1.0D) {
            throw new IllegalArgumentException("social topic chance must be between 0 and 1: " + chance);
        }
        if (factTtlTicks < 0L) {
            throw new IllegalArgumentException("fact_ttl_ticks must not be negative: " + factTtlTicks);
        }
        if (maxFactsPerSource < 0) {
            throw new IllegalArgumentException("max_facts_per_source must not be negative: " + maxFactsPerSource);
        }
        if (repeatCooldownTicks < 0L) {
            throw new IllegalArgumentException("repeat_cooldown_ticks must not be negative: " + repeatCooldownTicks);
        }
        if (!Double.isFinite(replyChance) || replyChance < 0.0D || replyChance > 1.0D) {
            throw new IllegalArgumentException("reply_chance must be between 0 and 1: " + replyChance);
        }
        Objects.requireNonNull(language, "language");
        if (language.isBlank()) {
            throw new IllegalArgumentException("social topic language must not be blank");
        }
        topicWeights = Map.copyOf(Objects.requireNonNull(topicWeights, "topicWeights"));
        toneWeights = Map.copyOf(Objects.requireNonNull(toneWeights, "toneWeights"));
        requireWeights("topic_weights", topicWeights);
        requireWeights("tone_weights", toneWeights);
        requireNonNegative("preference_weight", preferenceWeight);
        requireNonNegative("familiarity_weight", familiarityWeight);
        if (enabled && chance <= 0.0D) {
            throw new IllegalArgumentException("chance must be positive when social topics are enabled");
        }
        if (enabled && factTtlTicks <= 0L) {
            throw new IllegalArgumentException("fact_ttl_ticks must be positive when social topics are enabled");
        }
        if (enabled && maxFactsPerSource <= 0) {
            throw new IllegalArgumentException("max_facts_per_source must be positive when social topics are enabled");
        }
        if (repliesEnabled && replyChance <= 0.0D) {
            throw new IllegalArgumentException("reply_chance must be positive when replies are enabled");
        }
    }

    private static void requireWeights(String name, Map<ResourceLocation, Double> weights) {
        for (Map.Entry<ResourceLocation, Double> entry : weights.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException("social " + name + " has a null id");
            }
            if (entry.getValue() == null || !Double.isFinite(entry.getValue()) || entry.getValue() <= 0.0D) {
                throw new IllegalArgumentException("social " + name + " weights must be positive finite numbers");
            }
        }
    }

    private static void requireNonNegative(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0D) {
            throw new IllegalArgumentException("social " + name + " must be a non-negative finite number: " + value);
        }
    }

    public static SocialTopicSettings defaults() {
        return new SocialTopicSettings(DEFAULT_ENABLED, DEFAULT_CHANCE, DEFAULT_FACT_TTL_TICKS,
            DEFAULT_MAX_FACTS_PER_SOURCE, DEFAULT_REPEAT_COOLDOWN_TICKS, DEFAULT_REPLIES_ENABLED,
            DEFAULT_REPLY_CHANCE, DEFAULT_LANGUAGE, Map.of(), Map.of(), DEFAULT_PREFERENCE_WEIGHT,
            DEFAULT_FAMILIARITY_WEIGHT);
    }

    public static SocialTopicSettings current() {
        return current;
    }

    public static void set(SocialTopicSettings settings) {
        current = Objects.requireNonNull(settings, "settings");
    }

    public static void reset() {
        current = defaults();
        diagnostics = List.of();
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    double topicWeight(ResourceLocation topic) {
        return topicWeights.getOrDefault(topic, 1.0D);
    }

    /** Replaces the active tuning from the data packs; invalid files are skipped and reported in diagnostics. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        SocialTopicSettings loaded = defaults();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, net.minecraft.server.packs.resources.Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        JsonObject layered = new JsonObject();
        for (Map.Entry<ResourceLocation, net.minecraft.server.packs.resources.Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("social topic config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_social_topic_settings_config", message));
                LogUtils.getLogger().warn("Invalid social topic config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
    }

    /** Parses one config object; omitted fields keep the conservative disabled default tier. */
    static SocialTopicSettings parse(String source, JsonObject json) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(json, "json");
        for (String key : json.keySet()) {
            if (!ROOT_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key '" + key + "'");
            }
        }
        if (json.has("schema_version") && integer(json.get("schema_version"), source + " schema_version")
                != SCHEMA_VERSION) {
            throw new IllegalArgumentException(source + " supports schema_version " + SCHEMA_VERSION + " only");
        }
        return new SocialTopicSettings(
            json.has("enabled") ? bool(json.get("enabled"), source + " enabled") : DEFAULT_ENABLED,
            number(json, "chance", DEFAULT_CHANCE, source),
            json.has("fact_ttl_ticks") ? longInteger(json.get("fact_ttl_ticks"), source + " fact_ttl_ticks")
                : DEFAULT_FACT_TTL_TICKS,
            json.has("max_facts_per_source")
                ? integer(json.get("max_facts_per_source"), source + " max_facts_per_source")
                : DEFAULT_MAX_FACTS_PER_SOURCE,
            json.has("repeat_cooldown_ticks")
                ? longInteger(json.get("repeat_cooldown_ticks"), source + " repeat_cooldown_ticks")
                : DEFAULT_REPEAT_COOLDOWN_TICKS,
            json.has("replies_enabled") ? bool(json.get("replies_enabled"), source + " replies_enabled")
                : DEFAULT_REPLIES_ENABLED,
            number(json, "reply_chance", DEFAULT_REPLY_CHANCE, source),
            json.has("language") ? string(json.get("language"), source + " language") : DEFAULT_LANGUAGE,
            weights(json, "topic_weights", source),
            weights(json, "tone_weights", source),
            number(json, "preference_weight", DEFAULT_PREFERENCE_WEIGHT, source),
            number(json, "familiarity_weight", DEFAULT_FAMILIARITY_WEIGHT, source));
    }

    private static Map<ResourceLocation, Double> weights(JsonObject json, String key, String source) {
        if (!json.has(key)) {
            return Map.of();
        }
        JsonElement element = json.get(key);
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(source + " " + key + " must be an object");
        }
        Map<ResourceLocation, Double> weights = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException(source + " " + key + " values must be numbers");
            }
            ResourceLocation id = ResourceLocation.tryParse(entry.getKey());
            if (id == null) {
                throw new IllegalArgumentException(source + " " + key + " has invalid id '" + entry.getKey() + "'");
            }
            weights.put(id, entry.getValue().getAsDouble());
        }
        return weights;
    }

    private static double number(JsonObject json, String key, double fallback, String source) {
        if (!json.has(key)) {
            return fallback;
        }
        JsonElement element = json.get(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(source + " " + key + " must be a number");
        }
        return element.getAsDouble();
    }

    private static String string(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(label + " must be a string");
        }
        return element.getAsString();
    }

    private static int integer(JsonElement element, String label) {
        long value = longInteger(element, label);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        return (int) value;
    }

    private static long longInteger(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value - Math.rint(value)) > 1.0E-9D) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        return (long) value;
    }

    private static boolean bool(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(label + " must be a boolean");
        }
        return element.getAsBoolean();
    }
}
