package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.base.ConfigLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable tuning for facility preferences and dislikes (M25/W40), loaded from
 * {@code data/<namespace>/folkways/social/preferences.json}. Every count, switch, mood strength, temporary
 * preference threshold, probability, duration and weight lives here. Omitted fields and the shipped data file keep
 * the most conservative tier: no preferences are drawn, no mood is changed and no panel section is sent.
 */
public record ResidentPreferenceSettings(
        boolean enabled,
        int initialLikes, int initialDislikes, boolean dislikeEnabled,
        int likeMood, int dislikeMood,
        boolean temporaryEnabled, int temporaryDays, double temporaryChance, int temporaryDurationDays,
        double temporaryLikeWeight, double temporaryDislikeWeight,
        boolean panelEnabled) {

    static final String FOLDER = "folkways/social";
    static final String CONFIG_ID = "preferences";
    static final int SCHEMA_VERSION = 1;

    static final boolean DEFAULT_ENABLED = false;
    static final int DEFAULT_INITIAL_LIKES = 0;
    static final int DEFAULT_INITIAL_DISLIKES = 0;
    static final boolean DEFAULT_DISLIKE_ENABLED = false;
    static final int DEFAULT_LIKE_MOOD = 0;
    static final int DEFAULT_DISLIKE_MOOD = 0;
    static final boolean DEFAULT_TEMPORARY_ENABLED = false;
    static final int DEFAULT_TEMPORARY_DAYS = 0;
    static final double DEFAULT_TEMPORARY_CHANCE = 0.0D;
    static final int DEFAULT_TEMPORARY_DURATION_DAYS = 0;
    static final double DEFAULT_TEMPORARY_LIKE_WEIGHT = 0.0D;
    static final double DEFAULT_TEMPORARY_DISLIKE_WEIGHT = 0.0D;
    static final boolean DEFAULT_PANEL_ENABLED = false;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "enabled",
        "initial_likes", "initial_dislikes", "dislike_enabled", "like_mood", "dislike_mood",
        "temporary_enabled", "temporary_days", "temporary_chance", "temporary_duration_days",
        "temporary_like_weight", "temporary_dislike_weight", "panel_enabled");

    /** A file the last reload skipped. */
    record Diagnostic(String source, String code, String message) {
        Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile ResidentPreferenceSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public ResidentPreferenceSettings {
        if (initialLikes < 0 || initialLikes > 1 || initialDislikes < 0 || initialDislikes > 1) {
            throw new IllegalArgumentException("initial preference counts must be 0 or 1");
        }
        if (likeMood < 0) {
            throw new IllegalArgumentException("like mood must not be negative: " + likeMood);
        }
        if (dislikeMood > 0) {
            throw new IllegalArgumentException("dislike mood must not be positive: " + dislikeMood);
        }
        if (temporaryDays < 0 || temporaryDurationDays < 0) {
            throw new IllegalArgumentException("temporary preference days must not be negative");
        }
        if (!Double.isFinite(temporaryChance) || temporaryChance < 0.0D || temporaryChance > 1.0D) {
            throw new IllegalArgumentException("temporary preference chance must be within 0..1: " + temporaryChance);
        }
        requireWeight("temporary_like_weight", temporaryLikeWeight);
        requireWeight("temporary_dislike_weight", temporaryDislikeWeight);
        if (temporaryEnabled) {
            if (temporaryDays <= 0) {
                throw new IllegalArgumentException("temporary preference days must be positive when enabled");
            }
            if (temporaryDurationDays <= 0) {
                throw new IllegalArgumentException("temporary preference duration must be positive when enabled");
            }
            if (temporaryChance <= 0.0D) {
                throw new IllegalArgumentException("temporary preference chance must be positive when enabled");
            }
            if (temporaryLikeWeight <= 0.0D && (!dislikeEnabled || temporaryDislikeWeight <= 0.0D)) {
                throw new IllegalArgumentException(
                    "temporary preference needs a positive like weight or an enabled dislike weight");
            }
        }
    }

    private static void requireWeight(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0D) {
            throw new IllegalArgumentException("preference " + name + " must be a non-negative finite number: "
                + value);
        }
    }

    static ResidentPreferenceSettings defaults() {
        return new ResidentPreferenceSettings(DEFAULT_ENABLED,
            DEFAULT_INITIAL_LIKES, DEFAULT_INITIAL_DISLIKES, DEFAULT_DISLIKE_ENABLED,
            DEFAULT_LIKE_MOOD, DEFAULT_DISLIKE_MOOD,
            DEFAULT_TEMPORARY_ENABLED, DEFAULT_TEMPORARY_DAYS, DEFAULT_TEMPORARY_CHANCE,
            DEFAULT_TEMPORARY_DURATION_DAYS, DEFAULT_TEMPORARY_LIKE_WEIGHT,
            DEFAULT_TEMPORARY_DISLIKE_WEIGHT, DEFAULT_PANEL_ENABLED);
    }

    static ResidentPreferenceSettings current() {
        return current;
    }

    static void set(ResidentPreferenceSettings settings) {
        current = Objects.requireNonNull(settings, "settings");
    }

    static void reset() {
        current = defaults();
        diagnostics = List.of();
    }

    static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Replaces the active tuning from the data packs; invalid files are skipped and reported in diagnostics. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        ResidentPreferenceSettings loaded = defaults();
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
                    throw new IllegalArgumentException("resident preference config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_preference_settings_config", message));
                LogUtils.getLogger().warn("Invalid resident preference config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
    }

    /** Parses one config object; omitted fields keep the conservative default tier. */
    static ResidentPreferenceSettings parse(String source, JsonObject json) {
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
        return new ResidentPreferenceSettings(
            json.has("enabled") ? bool(json.get("enabled"), source + " enabled") : DEFAULT_ENABLED,
            json.has("initial_likes") ? integer(json.get("initial_likes"), source + " initial_likes")
                : DEFAULT_INITIAL_LIKES,
            json.has("initial_dislikes") ? integer(json.get("initial_dislikes"), source + " initial_dislikes")
                : DEFAULT_INITIAL_DISLIKES,
            json.has("dislike_enabled") ? bool(json.get("dislike_enabled"), source + " dislike_enabled")
                : DEFAULT_DISLIKE_ENABLED,
            json.has("like_mood") ? integer(json.get("like_mood"), source + " like_mood") : DEFAULT_LIKE_MOOD,
            json.has("dislike_mood") ? integer(json.get("dislike_mood"), source + " dislike_mood")
                : DEFAULT_DISLIKE_MOOD,
            json.has("temporary_enabled") ? bool(json.get("temporary_enabled"), source + " temporary_enabled")
                : DEFAULT_TEMPORARY_ENABLED,
            json.has("temporary_days") ? integer(json.get("temporary_days"), source + " temporary_days")
                : DEFAULT_TEMPORARY_DAYS,
            number(json, "temporary_chance", DEFAULT_TEMPORARY_CHANCE, source),
            json.has("temporary_duration_days")
                ? integer(json.get("temporary_duration_days"), source + " temporary_duration_days")
                : DEFAULT_TEMPORARY_DURATION_DAYS,
            number(json, "temporary_like_weight", DEFAULT_TEMPORARY_LIKE_WEIGHT, source),
            number(json, "temporary_dislike_weight", DEFAULT_TEMPORARY_DISLIKE_WEIGHT, source),
            json.has("panel_enabled") ? bool(json.get("panel_enabled"), source + " panel_enabled")
                : DEFAULT_PANEL_ENABLED);
    }

    /** Panel summary of the active preference configuration: standard, reduced (dislikes off), or off. */
    String summary() {
        if (!enabled) {
            return "off";
        }
        return dislikeEnabled ? "standard" : "reduced";
    }

    long temporaryDurationTicks() {
        return temporaryDurationDays * (long) Mood.DAY;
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
