package io.github.izakyl.folkways.core.machine.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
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
 * Loads {@code data/<namespace>/folkways/machine/*.json}: one rule per machine provider with its enable and automation
 * switches, work-area reach and indicator weights. Files reload with data packs; invalid files are logged and skipped.
 */
public final class MachineRules {

    public static final String FOLDER = "folkways/machine";
    public static final int SCHEMA_VERSION = 1;
    private static final Set<String> KEYS = Set.of("schema_version", "provider", "enabled", "automation",
        "work_area_reach", "weights");
    private static final Set<String> WEIGHT_KEYS = Set.of("power", "transmission", "actuators", "work_area");

    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<ResourceLocation, MachineRule> rules = Map.of();
    private static volatile List<Diagnostic> diagnostics = List.of();

    private MachineRules() {
    }

    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, MachineRule> found = new LinkedHashMap<>();
        List<Diagnostic> issues = new ArrayList<>();
        var files = resources.listResources(FOLDER, path -> path.getPath().endsWith(".json"));
        List<ResourceLocation> ordered = new ArrayList<>(files.keySet());
        ordered.sort(Comparator.comparing(ResourceLocation::toString));
        for (ResourceLocation file : ordered) {
            try {
                MachineRule rule;
                try (var reader = files.get(file).openAsReader()) {
                    JsonElement root = JsonParser.parseReader(reader);
                    if (!root.isJsonObject()) {
                        throw new IllegalArgumentException("machine rule must be a JSON object");
                    }
                    rule = parse(file.toString(), root.getAsJsonObject());
                }
                if (found.putIfAbsent(rule.provider(), rule) != null) {
                    throw new IllegalArgumentException("duplicate machine rule for " + rule.provider());
                }
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(file.toString(), "invalid_machine_rule", message));
                LogUtils.getLogger().warn("Invalid machine rule {}: {}", file, message);
            }
        }
        rules = Map.copyOf(found);
        diagnostics = List.copyOf(issues);
    }

    public static Optional<MachineRule> of(ResourceLocation provider) {
        return Optional.ofNullable(rules.get(Objects.requireNonNull(provider, "provider")));
    }

    /** Every loaded rule by its provider id. */
    public static Map<ResourceLocation, MachineRule> all() {
        return rules;
    }

    public static MachineRule rule(ResourceLocation provider) {
        Objects.requireNonNull(provider, "provider");
        return of(provider).orElseGet(() -> MachineRule.defaults(provider));
    }

    public static boolean enabled(ResourceLocation provider) {
        return of(provider).map(MachineRule::enabled).orElse(true);
    }

    public static boolean automation(ResourceLocation provider) {
        return of(provider).map(MachineRule::automation).orElse(false);
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    static MachineRule parse(String source, JsonObject json) {
        for (String key : json.keySet()) {
            if (!KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key " + key);
            }
        }
        int schema = json.has("schema_version")
            ? integer(json.get("schema_version"), "schema_version of " + source)
            : SCHEMA_VERSION;
        if (schema != SCHEMA_VERSION) {
            throw new IllegalArgumentException(source + " has unsupported schema_version " + schema);
        }
        ResourceLocation provider = ResourceLocation.parse(text(json.get("provider"), "provider of " + source));
        boolean enabled = !json.has("enabled") || bool(json.get("enabled"), "enabled of " + source);
        boolean automation = json.has("automation") && bool(json.get("automation"), "automation of " + source);
        int reach = json.has("work_area_reach")
            ? integer(json.get("work_area_reach"), "work_area_reach of " + source)
            : 1;
        double power = 1.0D;
        double transmission = 1.0D;
        double actuators = 1.0D;
        double workArea = 1.0D;
        if (json.has("weights")) {
            JsonElement element = json.get("weights");
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("weights of " + source + " must be an object");
            }
            JsonObject weights = element.getAsJsonObject();
            for (String key : weights.keySet()) {
                if (!WEIGHT_KEYS.contains(key)) {
                    throw new IllegalArgumentException(source + " weights has unknown key " + key);
                }
            }
            power = weight(weights, "power", source, power);
            transmission = weight(weights, "transmission", source, transmission);
            actuators = weight(weights, "actuators", source, actuators);
            workArea = weight(weights, "work_area", source, workArea);
        }
        return new MachineRule(provider, enabled, automation, reach, power, transmission, actuators, workArea);
    }

    private static double weight(JsonObject weights, String key, String source, double fallback) {
        return weights.has(key) ? number(weights.get(key), key + " weight of " + source) : fallback;
    }

    private static String text(JsonElement element, String what) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(what + " must be a string");
        }
        String value = element.getAsString();
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be blank");
        }
        return value;
    }

    private static boolean bool(JsonElement element, String what) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(what + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static int integer(JsonElement element, String what) {
        double value = number(element, what);
        if (value != Math.rint(value)) {
            throw new IllegalArgumentException(what + " must be a whole number");
        }
        return (int) value;
    }

    private static double number(JsonElement element, String what) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(what + " must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be finite");
        }
        return value;
    }
}
