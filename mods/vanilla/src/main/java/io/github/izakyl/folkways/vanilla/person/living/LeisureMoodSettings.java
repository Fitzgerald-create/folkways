package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable tuning for the leisure venue mood source (M34/W51), loaded from
 * {@code data/<namespace>/folkways/leisure/mood.json}. It mirrors the scenery mood source: every number, the scope and
 * the master switch live in the data file and the shipped defaults are the most conservative tier (off, zero
 * strength). The only supported scope is the regional/colony leisure index, never a local value.
 */
public record LeisureMoodSettings(boolean enabled, String scope, double strength, double indexMin, double indexMax) {

    static final String FOLDER = LeisureFamilies.FOLDER;
    static final String CONFIG_ID = LeisureFamilies.MOOD_ID;
    static final int SCHEMA_VERSION = 1;

    static final String REGION_SCOPE = "region";
    static final boolean DEFAULT_ENABLED = false;
    static final String DEFAULT_SCOPE = REGION_SCOPE;
    static final double DEFAULT_STRENGTH = 0.0D;
    static final double DEFAULT_INDEX_MIN = 0.0D;
    static final double DEFAULT_INDEX_MAX = 1.0D;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "enabled", "scope", "strength",
        "index_min", "index_max");

    /** A file the last reload skipped. */
    record Diagnostic(String source, String code, String message) {
        Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile LeisureMoodSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public LeisureMoodSettings {
        Objects.requireNonNull(scope, "scope");
        if (!REGION_SCOPE.equals(scope)) {
            throw new IllegalArgumentException("leisure mood scope must be '" + REGION_SCOPE + "': " + scope);
        }
        if (!Double.isFinite(strength) || strength < 0.0D) {
            throw new IllegalArgumentException("leisure mood strength must be a non-negative finite number: "
                + strength);
        }
        if (!Double.isFinite(indexMin) || !Double.isFinite(indexMax) || indexMin < 0.0D || indexMax > 1.0D
                || indexMin >= indexMax) {
            throw new IllegalArgumentException("leisure mood index range must satisfy 0 <= index_min < index_max <= 1: "
                + indexMin + ".." + indexMax);
        }
    }

    static LeisureMoodSettings defaults() {
        return new LeisureMoodSettings(DEFAULT_ENABLED, DEFAULT_SCOPE, DEFAULT_STRENGTH, DEFAULT_INDEX_MIN,
            DEFAULT_INDEX_MAX);
    }

    static LeisureMoodSettings current() {
        return current;
    }

    static void set(LeisureMoodSettings settings) {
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
        LeisureMoodSettings loaded = defaults();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, net.minecraft.server.packs.resources.Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        for (Map.Entry<ResourceLocation, net.minecraft.server.packs.resources.Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("leisure mood config must be a JSON object");
                }
                loaded = parse(entry.getKey().toString(), root.getAsJsonObject());
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_leisure_mood_config", message));
                LogUtils.getLogger().warn("Invalid leisure mood config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
    }

    /** Parses one config object; omitted fields keep the conservative defaults (off, zero strength). */
    static LeisureMoodSettings parse(String source, JsonObject json) {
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
        boolean enabled = json.has("enabled") ? bool(json.get("enabled"), source + " enabled") : DEFAULT_ENABLED;
        String scope = json.has("scope") ? string(json.get("scope"), source + " scope") : DEFAULT_SCOPE;
        double strength = number(json, "strength", DEFAULT_STRENGTH, source);
        double indexMin = number(json, "index_min", DEFAULT_INDEX_MIN, source);
        double indexMax = number(json, "index_max", DEFAULT_INDEX_MAX, source);
        return new LeisureMoodSettings(enabled, scope, strength, indexMin, indexMax);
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
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value - Math.rint(value)) > 1.0E-9D) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        return (int) value;
    }

    private static boolean bool(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(label + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static String string(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(label + " must be a string");
        }
        return element.getAsString();
    }
}
