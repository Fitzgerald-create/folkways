package io.github.izakyl.folkways.core.parcel.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Loads the data-pack subarea states in {@code data/<namespace>/folkways/subarea_kind/<name>.json}. Reloading
 * validates every file and replaces the loaded set; a file that cannot be read is reported and left out, so one bad
 * state never takes the others down with it.
 */
public final class SubareaKindConfigs {

    public static final String FOLDER = "folkways/subarea_kind";
    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "parent_facility", "parent_category",
        "label", "icon", "role", "settings", "area_rule", "rectangle_only", "build", "current_style");
    private static final Set<String> AREA_KEYS = Set.of("min_cells", "max_cells", "auto_split");
    private static final Set<String> BUILD_KEYS = Set.of("structure", "parameters");
    private static final Set<String> STYLE_KEYS = Set.of("profile", "metrics", "style");
    private static final int MAX_SETTINGS = 16;
    private static final int MAX_PARAMETERS = 16;
    private static final int MAX_METRICS = 8;

    /** A load-time problem: an invalid file, or a state left out of the loaded set. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<ResourceLocation, SubareaKindConfig> states = Map.of();
    private static volatile List<Diagnostic> diagnostics = List.of();

    private SubareaKindConfigs() {
    }

    /** Reads every subarea state under the folder and replaces the loaded set; invalid files are reported. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, SubareaKindConfig> found = new LinkedHashMap<>();
        List<Diagnostic> issues = new ArrayList<>();
        resources.listResources(FOLDER, path -> path.getPath().endsWith(".json")).forEach((file, resource) -> {
            ResourceLocation id;
            try {
                id = idOf(file);
            } catch (Exception failure) {
                String message = message(failure);
                issues.add(new Diagnostic(file.toString(), "invalid_id", message));
                LogUtils.getLogger().warn("Invalid subarea state id {}: {}", file, message);
                return;
            }
            try (var reader = resource.openAsReader()) {
                SubareaKindConfig state = parse(id, JsonParser.parseReader(reader).getAsJsonObject());
                if (found.putIfAbsent(id, state) != null) {
                    throw new IllegalArgumentException("subarea state " + id + " is declared twice");
                }
            } catch (Exception failure) {
                String message = message(failure);
                issues.add(new Diagnostic(file.toString(), "invalid_state", message));
                LogUtils.getLogger().warn("Invalid subarea state {}: {}", file, message);
            }
        });
        states = Map.copyOf(found);
        diagnostics = List.copyOf(issues);
    }

    public static Optional<SubareaKindConfig> of(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(states.get(id));
    }

    public static Map<ResourceLocation, SubareaKindConfig> all() {
        return states;
    }

    /** Problems found by the last reload, including the files that were left out. */
    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /**
     * The states a parent offers, in id order: those its own facility declares, or, when the facility declares none,
     * those its category declares. Nothing is added for a parent no data pack speaks of.
     */
    public static List<SubareaKindConfig> candidates(ResourceLocation facility, ResourceLocation category) {
        List<SubareaKindConfig> own = states.values().stream().filter(state -> state.ofFacility(facility))
            .sorted(Comparator.comparing(state -> state.id().toString())).toList();
        if (!own.isEmpty()) {
            return own;
        }
        return states.values().stream().filter(state -> state.ofCategory(category))
            .sorted(Comparator.comparing(state -> state.id().toString())).toList();
    }

    private static ResourceLocation idOf(ResourceLocation file) {
        String path = file.getPath();
        String name = path.substring(FOLDER.length() + 1, path.length() - ".json".length());
        return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
    }

    private static String message(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    // ----------------------------------------------------------------------------------------------- one file

    private static SubareaKindConfig parse(ResourceLocation id, JsonObject json) {
        for (String key : json.keySet()) {
            if (!ROOT_KEYS.contains(key)) {
                throw new IllegalArgumentException(id + " has unknown key '" + key + "'");
            }
        }
        if (json.has("schema_version") && json.get("schema_version").getAsInt() != SCHEMA_VERSION) {
            throw new IllegalArgumentException(id + " declares a schema version this build does not read");
        }
        boolean rectangleOnly = json.has("rectangle_only") && json.get("rectangle_only").isJsonPrimitive()
            && json.get("rectangle_only").getAsBoolean();
        return new SubareaKindConfig(id, optional(json, "parent_facility"), optional(json, "parent_category"),
            text(json, "label"), optional(json, "icon"), optional(json, "role"), settings(json),
            areaRule(id, json), rectangleOnly, build(id, json), currentStyle(id, json));
    }

    private static Optional<ResourceLocation> optional(JsonObject json, String key) {
        if (!json.has(key) || json.get(key).isJsonNull()) {
            return Optional.empty();
        }
        ResourceLocation parsed = ResourceLocation.tryParse(json.get(key).getAsString());
        if (parsed == null) {
            throw new IllegalArgumentException("'" + key + "' is not a resource location");
        }
        return Optional.of(parsed);
    }

    private static String text(JsonObject json, String key) {
        if (!json.has(key) || !json.get(key).isJsonPrimitive()) {
            throw new IllegalArgumentException("'" + key + "' is required");
        }
        return json.get(key).getAsString();
    }

    private static Map<String, Value> settings(JsonObject json) {
        if (!json.has("settings")) {
            return Map.of();
        }
        JsonObject written = json.getAsJsonObject("settings");
        if (written.size() > MAX_SETTINGS) {
            throw new IllegalArgumentException("a state takes at most " + MAX_SETTINGS + " settings");
        }
        Map<String, Value> values = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : written.entrySet()) {
            JsonElement value = entry.getValue();
            if (!value.isJsonPrimitive()) {
                throw new IllegalArgumentException("setting '" + entry.getKey() + "' is not a plain value");
            }
            if (value.getAsJsonPrimitive().isBoolean()) {
                values.put(entry.getKey(), Value.of(value.getAsBoolean()));
            } else if (value.getAsJsonPrimitive().isNumber()) {
                values.put(entry.getKey(), Value.of(value.getAsDouble()));
            } else {
                values.put(entry.getKey(), new Value.Text(value.getAsString()));
            }
        }
        return values;
    }

    private static SubareaKindConfig.AreaRule areaRule(ResourceLocation id, JsonObject json) {
        if (!json.has("area_rule")) {
            return SubareaKindConfig.AreaRule.ANY;
        }
        JsonObject written = json.getAsJsonObject("area_rule");
        for (String key : written.keySet()) {
            if (!AREA_KEYS.contains(key)) {
                throw new IllegalArgumentException(id + " area_rule has unknown key '" + key + "'");
            }
        }
        int min = written.has("min_cells") ? written.get("min_cells").getAsInt() : 0;
        int max = written.has("max_cells") ? written.get("max_cells").getAsInt() : 0;
        boolean split = written.has("auto_split") && written.get("auto_split").getAsBoolean();
        return new SubareaKindConfig.AreaRule(min, max, split);
    }

    private static Optional<SubareaKindConfig.Build> build(ResourceLocation id, JsonObject json) {
        if (!json.has("build") || json.get("build").isJsonNull()) {
            return Optional.empty();
        }
        JsonObject written = json.getAsJsonObject("build");
        for (String key : written.keySet()) {
            if (!BUILD_KEYS.contains(key)) {
                throw new IllegalArgumentException(id + " build has unknown key '" + key + "'");
            }
        }
        ResourceLocation structure = ResourceLocation.tryParse(text(written, "structure"));
        if (structure == null) {
            throw new IllegalArgumentException(id + " build names no structure");
        }
        Map<String, String> parameters = new LinkedHashMap<>();
        if (written.has("parameters")) {
            JsonObject given = written.getAsJsonObject("parameters");
            if (given.size() > MAX_PARAMETERS) {
                throw new IllegalArgumentException("a structure takes at most " + MAX_PARAMETERS + " parameters");
            }
            for (Map.Entry<String, JsonElement> entry : given.entrySet()) {
                parameters.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return Optional.of(new SubareaKindConfig.Build(structure, parameters));
    }

    private static SubareaKindConfig.CurrentStyle currentStyle(ResourceLocation id, JsonObject json) {
        if (!json.has("current_style") || json.get("current_style").isJsonNull()) {
            return SubareaKindConfig.CurrentStyle.NONE;
        }
        JsonObject written = json.getAsJsonObject("current_style");
        for (String key : written.keySet()) {
            if (!STYLE_KEYS.contains(key)) {
                throw new IllegalArgumentException(id + " current_style has unknown key '" + key + "'");
            }
        }
        Optional<ResourceLocation> profile = optional(written, "profile");
        List<String> metrics = new ArrayList<>();
        if (written.has("metrics")) {
            for (JsonElement metric : written.getAsJsonArray("metrics")) {
                metrics.add(metric.getAsString());
            }
            if (metrics.size() > MAX_METRICS) {
                throw new IllegalArgumentException("a state reads at most " + MAX_METRICS + " metrics");
            }
        }
        Optional<String> style = Optional.empty();
        if (written.has("style") && !written.get("style").isJsonNull()) {
            if (!written.get("style").isJsonPrimitive()
                    || !written.get("style").getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException(id + " current_style style is not a string");
            }
            String expected = written.get("style").getAsString();
            if (expected.isBlank()) {
                throw new IllegalArgumentException(id + " current_style style is blank");
            }
            style = Optional.of(expected);
        }
        return new SubareaKindConfig.CurrentStyle(profile, metrics, style);
    }
}
