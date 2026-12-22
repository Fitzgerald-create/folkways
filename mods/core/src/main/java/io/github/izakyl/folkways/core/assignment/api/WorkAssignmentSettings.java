package io.github.izakyl.folkways.core.assignment.api;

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
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Loads the reloadable work assignment tuning file {@code data/<namespace>/folkways/work_assignment/config.json}.
 * The shipped default is the most conservative non-zero step: Priority counts as one keenness tier in candidate
 * ordering only, and a facility may dedicate itself to one resident.
 */
public record WorkAssignmentSettings(int priorityTierSteps, int dedicatedResidentLimit) {

    public static final String FOLDER = "folkways/work_assignment";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;

    public static final int DEFAULT_PRIORITY_TIER_STEPS = 1;
    public static final int DEFAULT_DEDICATED_RESIDENT_LIMIT = 1;

    private static final Set<String> ROOT_KEYS =
        Set.of("schema_version", "priority_tier_steps", "dedicated_resident_limit");

    /** A file the last reload skipped. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile WorkAssignmentSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public WorkAssignmentSettings {
        if (priorityTierSteps < 0) {
            throw new IllegalArgumentException("priority_tier_steps must be zero or more: " + priorityTierSteps);
        }
        if (dedicatedResidentLimit < 0) {
            throw new IllegalArgumentException(
                "dedicated_resident_limit must be zero or more: " + dedicatedResidentLimit);
        }
    }

    public WorkAssignmentSettings(int priorityTierSteps) {
        this(priorityTierSteps, DEFAULT_DEDICATED_RESIDENT_LIMIT);
    }

    public static WorkAssignmentSettings defaults() {
        return new WorkAssignmentSettings(DEFAULT_PRIORITY_TIER_STEPS, DEFAULT_DEDICATED_RESIDENT_LIMIT);
    }

    public static WorkAssignmentSettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        WorkAssignmentSettings loaded = defaults();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        JsonObject layered = new JsonObject();
        for (Map.Entry<ResourceLocation, Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("work assignment config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_work_assignment_config", message));
                LogUtils.getLogger().warn("Invalid work assignment config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
    }

    /** Parses one config object; omitted fields keep their conservative default. */
    public static WorkAssignmentSettings parse(String source, JsonObject json) {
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
        return new WorkAssignmentSettings(
            integer(json, "priority_tier_steps", DEFAULT_PRIORITY_TIER_STEPS, source),
            integer(json, "dedicated_resident_limit", DEFAULT_DEDICATED_RESIDENT_LIMIT, source));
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
