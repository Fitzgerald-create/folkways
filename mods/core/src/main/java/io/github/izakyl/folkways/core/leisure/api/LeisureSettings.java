package io.github.izakyl.folkways.core.leisure.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Loads the reloadable leisure tuning file {@code data/<namespace>/folkways/leisure/config.json}. Every threshold,
 * radius, weight and ceiling the leisure read layer uses lives here; the shipped defaults are the most conservative
 * neutral values (no assumed influence radius, one local source, no diversity bonus, only the strongest source per
 * family, and the existing 0-100 display/ceiling convention).
 */
public record LeisureSettings(double localRadius, int localTopN, double distanceExponent, double repeatDecay,
        double diversityWeight, double displayScale, double ceiling) {

    public static final String FOLDER = "folkways/leisure";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;

    public static final double DEFAULT_LOCAL_RADIUS = 0.0D;
    public static final int DEFAULT_LOCAL_TOP_N = 1;
    public static final double DEFAULT_DISTANCE_EXPONENT = 1.0D;
    public static final double DEFAULT_REPEAT_DECAY = 0.0D;
    public static final double DEFAULT_DIVERSITY_WEIGHT = 0.0D;
    public static final double DEFAULT_DISPLAY_SCALE = 100.0D;
    public static final double DEFAULT_CEILING = 100.0D;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "local_radius", "local_top_n",
        "distance_exponent", "repeat_decay", "diversity_weight", "display_scale", "ceiling");

    /** A file the last reload skipped. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile LeisureSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public LeisureSettings {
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
        if (!Double.isFinite(ceiling) || ceiling <= 0.0D) {
            throw new IllegalArgumentException("ceiling must be a positive finite number: " + ceiling);
        }
    }

    /** The conservative defaults used when no valid config file has loaded. */
    public static LeisureSettings defaults() {
        return new LeisureSettings(DEFAULT_LOCAL_RADIUS, DEFAULT_LOCAL_TOP_N, DEFAULT_DISTANCE_EXPONENT,
            DEFAULT_REPEAT_DECAY, DEFAULT_DIVERSITY_WEIGHT, DEFAULT_DISPLAY_SCALE, DEFAULT_CEILING);
    }

    public static LeisureSettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Replaces the active settings from the data-pack config and drops cached leisure values. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        LeisureSettings loaded = defaults();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, net.minecraft.server.packs.resources.Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        for (Map.Entry<ResourceLocation, net.minecraft.server.packs.resources.Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("leisure config must be a JSON object");
                }
                loaded = parse(entry.getKey().toString(), root.getAsJsonObject());
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_leisure_config", message));
                LogUtils.getLogger().warn("Invalid leisure config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        LeisureField.invalidate();
    }

    /** Parses one config object; omitted fields keep their conservative default. */
    public static LeisureSettings parse(String source, JsonObject json) {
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
        return new LeisureSettings(
            number(json, "local_radius", DEFAULT_LOCAL_RADIUS, source),
            integer(json, "local_top_n", DEFAULT_LOCAL_TOP_N, source),
            number(json, "distance_exponent", DEFAULT_DISTANCE_EXPONENT, source),
            number(json, "repeat_decay", DEFAULT_REPEAT_DECAY, source),
            number(json, "diversity_weight", DEFAULT_DIVERSITY_WEIGHT, source),
            number(json, "display_scale", DEFAULT_DISPLAY_SCALE, source),
            number(json, "ceiling", DEFAULT_CEILING, source));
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
