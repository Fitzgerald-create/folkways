package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable tuning for the generic regional mood read, loaded once from
 * {@code data/<namespace>/folkways/metric/mood.json}. Each metric keeps its own independent block with its own master
 * switch, scope, strength and index range. The shipped scenery tier is on at a low strength over the low part of the
 * regional index range, so the scenery a colony builds really moves resident mood; every other metric ships quiet
 * (off, zero strength). Any config file can put a metric back to the quiet tier with {@code enabled: false} or
 * {@code strength: 0}. The only supported scope is the regional / colony metric index, never a local value.
 */
public record FacilityMetricMoodSettings(boolean enabled, String scope, double strength, double indexMin,
        double indexMax) {

    static final String FOLDER = FacilityMetricSettings.FOLDER;
    static final String CONFIG_ID = "mood";
    static final int SCHEMA_VERSION = 1;

    static final String REGION_SCOPE = "region";
    static final String DEFAULT_SCOPE = REGION_SCOPE;

    /** The quiet tier: switched off at zero strength over the whole 0-1 index range. */
    static final boolean QUIET_ENABLED = false;
    static final double QUIET_STRENGTH = 0.0D;
    static final double QUIET_INDEX_MIN = 0.0D;
    static final double QUIET_INDEX_MAX = 1.0D;

    /**
     * The shipped scenery tier: the regional scenery index feeds resident mood at a low strength, read over the low
     * part of the index range. A regional index of 0.01 (one scenery point in the whole dimension) already adds one
     * mood point, and the contribution is full at {@link #DEFAULT_SCENERY_INDEX_MAX} and above.
     */
    static final boolean DEFAULT_SCENERY_ENABLED = true;
    static final double DEFAULT_SCENERY_STRENGTH = 5.0D;
    static final double DEFAULT_SCENERY_INDEX_MIN = 0.0D;
    static final double DEFAULT_SCENERY_INDEX_MAX = 0.1D;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "leisure", "scenery");
    private static final Set<String> METRIC_KEYS = Set.of("schema_version", "enabled", "scope", "strength",
        "index_min", "index_max");

    /** A file the last reload skipped. */
    record Diagnostic(String source, String code, String message) {
        Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<FacilityMetric, FacilityMetricMoodSettings> current = defaultsAll();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public FacilityMetricMoodSettings {
        Objects.requireNonNull(scope, "scope");
        if (!REGION_SCOPE.equals(scope)) {
            throw new IllegalArgumentException("metric mood scope must be '" + REGION_SCOPE + "': " + scope);
        }
        if (!Double.isFinite(strength) || strength < 0.0D) {
            throw new IllegalArgumentException("metric mood strength must be a non-negative finite number: "
                + strength);
        }
        if (!Double.isFinite(indexMin) || !Double.isFinite(indexMax) || indexMin < 0.0D || indexMax > 1.0D
                || indexMin >= indexMax) {
            throw new IllegalArgumentException("metric mood index range must satisfy 0 <= index_min < index_max <= 1: "
                + indexMin + ".." + indexMax);
        }
    }

    /** The shipped tuning of one metric: scenery is on at its low tier, every other metric stays quiet. */
    static FacilityMetricMoodSettings defaults(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        return metric == FacilityMetric.SCENERY
            ? new FacilityMetricMoodSettings(DEFAULT_SCENERY_ENABLED, DEFAULT_SCOPE, DEFAULT_SCENERY_STRENGTH,
                DEFAULT_SCENERY_INDEX_MIN, DEFAULT_SCENERY_INDEX_MAX)
            : quiet();
    }

    /** The quiet tier of one metric, which a config file can always fall back to. */
    static FacilityMetricMoodSettings quiet() {
        return new FacilityMetricMoodSettings(QUIET_ENABLED, DEFAULT_SCOPE, QUIET_STRENGTH, QUIET_INDEX_MIN,
            QUIET_INDEX_MAX);
    }

    private static Map<FacilityMetric, FacilityMetricMoodSettings> defaultsAll() {
        Map<FacilityMetric, FacilityMetricMoodSettings> found = new EnumMap<>(FacilityMetric.class);
        for (FacilityMetric metric : FacilityMetric.values()) {
            found.put(metric, defaults(metric));
        }
        return Map.copyOf(found);
    }

    static FacilityMetricMoodSettings current(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        return current.get(metric);
    }

    static void set(FacilityMetric metric, FacilityMetricMoodSettings settings) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(settings, "settings");
        Map<FacilityMetric, FacilityMetricMoodSettings> next = new EnumMap<>(FacilityMetric.class);
        next.putAll(current);
        next.put(metric, settings);
        current = Map.copyOf(next);
    }

    static void reset() {
        current = defaultsAll();
        diagnostics = List.of();
    }

    static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Replaces the active tuning from the data packs; invalid files are skipped and reported in diagnostics. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<FacilityMetric, FacilityMetricMoodSettings> loaded = defaultsAll();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, net.minecraft.server.packs.resources.Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        for (Map.Entry<ResourceLocation, net.minecraft.server.packs.resources.Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("metric mood config must be a JSON object");
                }
                loaded = parseRoot(entry.getKey().toString(), root.getAsJsonObject());
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_metric_mood_config", message));
                LogUtils.getLogger().warn("Invalid metric mood config {}: {}", entry.getKey(), message);
            }
        }
        current = Map.copyOf(loaded);
        diagnostics = List.copyOf(issues);
    }

    private static Map<FacilityMetric, FacilityMetricMoodSettings> parseRoot(String source, JsonObject root) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(root, "root");
        for (String key : root.keySet()) {
            if (!ROOT_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key '" + key + "'");
            }
        }
        if (root.has("schema_version") && integer(root.get("schema_version"), source + " schema_version")
                != SCHEMA_VERSION) {
            throw new IllegalArgumentException(source + " supports schema_version " + SCHEMA_VERSION + " only");
        }
        Map<FacilityMetric, FacilityMetricMoodSettings> parsed = new EnumMap<>(FacilityMetric.class);
        parsed.putAll(defaultsAll());
        for (FacilityMetric metric : FacilityMetric.values()) {
            if (!root.has(metric.id())) {
                continue;
            }
            JsonElement section = root.get(metric.id());
            if (!section.isJsonObject()) {
                throw new IllegalArgumentException(source + " " + metric.id() + " must be a JSON object");
            }
            parsed.put(metric, parse(source + "." + metric.id(), section.getAsJsonObject(), metric));
        }
        return Map.copyOf(parsed);
    }

    /** Parses one metric tuning object; omitted fields keep that metric's shipped tier. */
    static FacilityMetricMoodSettings parse(String source, JsonObject json, FacilityMetric metric) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(metric, "metric");
        FacilityMetricMoodSettings shipped = defaults(metric);
        for (String key : json.keySet()) {
            if (!METRIC_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key '" + key + "'");
            }
        }
        if (json.has("schema_version") && integer(json.get("schema_version"), source + " schema_version")
                != SCHEMA_VERSION) {
            throw new IllegalArgumentException(source + " supports schema_version " + SCHEMA_VERSION + " only");
        }
        boolean enabled = json.has("enabled") ? bool(json.get("enabled"), source + " enabled") : shipped.enabled();
        String scope = json.has("scope") ? string(json.get("scope"), source + " scope") : shipped.scope();
        double strength = number(json, "strength", shipped.strength(), source);
        double indexMin = number(json, "index_min", shipped.indexMin(), source);
        double indexMax = number(json, "index_max", shipped.indexMax(), source);
        return new FacilityMetricMoodSettings(enabled, scope, strength, indexMin, indexMax);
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
