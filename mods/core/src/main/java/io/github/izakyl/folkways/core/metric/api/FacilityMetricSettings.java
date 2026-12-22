package io.github.izakyl.folkways.core.metric.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.base.ConfigLayers;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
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
 * Loads the reloadable metric tuning files {@code data/<namespace>/folkways/metric/config.json}, layered key by key
 * when several namespaces ship one. The shared
 * thresholds, radius, weights and display scale live here once, with optional per-metric ceilings under
 * {@code ceilings}. The shipped tier keeps one local source, no diversity bonus and only the strongest source per
 * family, and the existing 0-100 display and leisure ceiling conventions. {@code local_radius} is the one field
 * the game's experience tier ({@link LifePreset}) decides when no config file names it: at the shipped life tier it
 * is one road segment, so a facility's scenery reaches the sample points of a road beside it instead of only its own
 * anchor block, and at the quiet tier it is 0, where a local reading counts a source only at its own anchor. Naming
 * {@code local_radius} in a config file always wins over the tier. When no scenery ceiling is configured the scenery
 * metric keeps following the configured W11 facility effect scenery cap, so production scenery values are unchanged.
 */
public record FacilityMetricSettings(double localRadius, int localTopN, double distanceExponent, double repeatDecay,
        double diversityWeight, double displayScale, Map<FacilityMetric, Double> ceilings) {

    public static final String FOLDER = "folkways/metric";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;

    public static final int DEFAULT_LOCAL_TOP_N = 1;
    public static final double DEFAULT_DISTANCE_EXPONENT = 1.0D;
    public static final double DEFAULT_REPEAT_DECAY = 0.0D;
    public static final double DEFAULT_DIVERSITY_WEIGHT = 0.0D;
    public static final double DEFAULT_DISPLAY_SCALE = 100.0D;
    public static final double DEFAULT_LEISURE_CEILING = 100.0D;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "local_radius", "local_top_n",
        "distance_exponent", "repeat_decay", "diversity_weight", "display_scale", "ceilings");

    /** A file the last reload skipped. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    /** One config file the last reload read, kept so a change of experience tier can be read again. */
    private record Source(String id, JsonObject json) {
    }

    private static volatile FacilityMetricSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile List<Source> sources = List.of();
    private static volatile List<Diagnostic> unreadable = List.of();

    static {
        LifePreset.onChange(FacilityMetricSettings::reapply);
    }

    public FacilityMetricSettings {
        if (!Double.isFinite(localRadius) || localRadius < 0.0D) {
            throw new IllegalArgumentException("local_radius must be a non-negative finite number: " + localRadius);
        }
        if (localTopN < 1) {
            throw new IllegalArgumentException("local_top_n must be at least 1: " + localTopN);
        }
        if (!Double.isFinite(distanceExponent) || distanceExponent < 0.0D) {
            throw new IllegalArgumentException("distance_exponent must be a non-negative finite number: "
                + distanceExponent);
        }
        if (!Double.isFinite(repeatDecay) || repeatDecay < 0.0D || repeatDecay > 1.0D) {
            throw new IllegalArgumentException("repeat_decay must be between 0 and 1: " + repeatDecay);
        }
        if (!Double.isFinite(diversityWeight) || diversityWeight < 0.0D) {
            throw new IllegalArgumentException("diversity_weight must be a non-negative finite number: "
                + diversityWeight);
        }
        if (!Double.isFinite(displayScale) || displayScale < 0.0D) {
            throw new IllegalArgumentException("display_scale must be a non-negative finite number: " + displayScale);
        }
        Objects.requireNonNull(ceilings, "ceilings");
        Map<FacilityMetric, Double> checked = new LinkedHashMap<>();
        for (Map.Entry<FacilityMetric, Double> entry : ceilings.entrySet()) {
            FacilityMetric metric = Objects.requireNonNull(entry.getKey(), "metric");
            Double ceiling = entry.getValue();
            if (ceiling == null || !Double.isFinite(ceiling) || ceiling <= 0.0D) {
                throw new IllegalArgumentException(metric.id() + " ceiling must be a positive finite number: "
                    + ceiling);
            }
            checked.put(metric, ceiling);
        }
        ceilings = Map.copyOf(checked);
    }

    /** The conservative defaults used when no valid config file has loaded; the radius follows the chosen tier. */
    public static FacilityMetricSettings defaults() {
        return defaults(LifePreset.current());
    }

    /** The conservative defaults of this tier, whatever tier is in force. */
    public static FacilityMetricSettings defaults(LifePreset preset) {
        Objects.requireNonNull(preset, "preset");
        return new FacilityMetricSettings(preset.metricLocalRadius(), DEFAULT_LOCAL_TOP_N,
            DEFAULT_DISTANCE_EXPONENT,
            DEFAULT_REPEAT_DECAY, DEFAULT_DIVERSITY_WEIGHT, DEFAULT_DISPLAY_SCALE, Map.of());
    }

    public static FacilityMetricSettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /**
     * The configured ceiling of one metric. An explicit {@code ceilings} entry wins; otherwise leisure uses the
     * existing 100 convention and scenery keeps following {@link FacilityEffects#settings()}'s configured scenery cap.
     */
    public double ceiling(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        Double configured = ceilings.get(metric);
        if (configured != null) {
            return configured;
        }
        return metric == FacilityMetric.SCENERY
            ? FacilityEffects.settings().sceneryCap()
            : DEFAULT_LEISURE_CEILING;
    }

    /** Replaces the active settings from the data-pack config and drops every cached metric reading. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        List<Source> read = new ArrayList<>();
        List<Diagnostic> failed = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, net.minecraft.server.packs.resources.Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        for (Map.Entry<ResourceLocation, net.minecraft.server.packs.resources.Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("metric config must be a JSON object");
                }
                read.add(new Source(entry.getKey().toString(), root.getAsJsonObject()));
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                failed.add(new Diagnostic(entry.getKey().toString(), "invalid_metric_config", message));
                LogUtils.getLogger().warn("Invalid metric config {}: {}", entry.getKey(), message);
            }
        }
        sources = List.copyOf(read);
        unreadable = List.copyOf(failed);
        apply(sources);
    }

    /** Reads the files the last reload kept again, so a change of experience tier takes effect at once. */
    public static void reapply() {
        apply(sources);
    }

    private static void apply(List<Source> read) {
        FacilityMetricSettings loaded = defaults();
        List<Diagnostic> issues = new ArrayList<>(unreadable);
        JsonObject layered = new JsonObject();
        for (Source source : read) {
            // A later file wins only where it names a key; what earlier files wrote stays otherwise.
            JsonObject candidate = ConfigLayers.over(layered, source.json());
            try {
                loaded = parse(source.id(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(source.id(), "invalid_metric_config", message));
                LogUtils.getLogger().warn("Invalid metric config {}: {}", source.id(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        FacilityMetricField.invalidate();
    }

    /** Parses one config object; omitted fields keep their conservative default, the radius the chosen tier. */
    public static FacilityMetricSettings parse(String source, JsonObject json) {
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
        return new FacilityMetricSettings(
            number(json, "local_radius", LifePreset.current().metricLocalRadius(), source),
            integer(json, "local_top_n", DEFAULT_LOCAL_TOP_N, source),
            number(json, "distance_exponent", DEFAULT_DISTANCE_EXPONENT, source),
            number(json, "repeat_decay", DEFAULT_REPEAT_DECAY, source),
            number(json, "diversity_weight", DEFAULT_DIVERSITY_WEIGHT, source),
            number(json, "display_scale", DEFAULT_DISPLAY_SCALE, source),
            ceilings(json, source));
    }

    private static Map<FacilityMetric, Double> ceilings(JsonObject json, String source) {
        if (!json.has("ceilings")) {
            return Map.of();
        }
        JsonElement element = json.get("ceilings");
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(source + " ceilings must be a JSON object");
        }
        Map<FacilityMetric, Double> found = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            FacilityMetric metric = metric(entry.getKey(), source);
            JsonElement value = entry.getValue();
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException(source + " ceilings." + entry.getKey() + " must be a number");
            }
            found.put(metric, value.getAsDouble());
        }
        return found;
    }

    private static FacilityMetric metric(String id, String source) {
        for (FacilityMetric metric : FacilityMetric.values()) {
            if (metric.id().equals(id)) {
                return metric;
            }
        }
        throw new IllegalArgumentException(source + " has unknown ceiling metric '" + id + "'");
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

    private static int integer(JsonObject json, String key, int fallback, String source) {
        if (!json.has(key)) {
            return fallback;
        }
        return integer(json.get(key), source + " " + key);
    }

    private static int integer(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        double value = element.getAsDouble();
        if (Math.abs(value - Math.rint(value)) > 1.0E-9D) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        return (int) value;
    }
}
