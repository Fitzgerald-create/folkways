package io.github.izakyl.folkways.core.facility.api.memory;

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
 * Reloadable M28/W44 tuning for mentioning recent facility status in existing resident conversations, loaded from
 * {@code data/<namespace>/folkways/facility_memory/talk.json}. Every probability, cooldown and weight lives here and
 * omitted fields keep the most conservative tier: mention disabled, no chance, no cooldown interval and a neutral
 * weight. When disabled no facility status fact is projected, so nothing is spoken.
 */
public record FacilityMemoryTalkSettings(boolean enabled, double chance, long cooldownTicks, double weight) {

    public static final String FOLDER = FacilityMemorySettings.FOLDER;
    public static final String CONFIG_ID = "talk";
    public static final int SCHEMA_VERSION = 1;
    public static final String DIAGNOSTIC_CODE = "invalid_facility_memory_talk_config";
    public static final boolean DEFAULT_ENABLED = false;
    public static final double DEFAULT_CHANCE = 0.0D;
    public static final long DEFAULT_COOLDOWN_TICKS = 0L;
    public static final double DEFAULT_WEIGHT = 1.0D;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "enabled", "chance", "cooldown_ticks",
        "weight");

    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile FacilityMemoryTalkSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile long revision = 0L;

    public FacilityMemoryTalkSettings {
        if (!Double.isFinite(chance) || chance < 0.0D || chance > 1.0D) {
            throw new IllegalArgumentException("facility talk chance must be between 0 and 1: " + chance);
        }
        if (cooldownTicks < 0L) {
            throw new IllegalArgumentException("cooldown_ticks must not be negative: " + cooldownTicks);
        }
        if (!Double.isFinite(weight) || weight < 0.0D) {
            throw new IllegalArgumentException("weight must be a non-negative finite number: " + weight);
        }
        if (enabled && chance <= 0.0D) {
            throw new IllegalArgumentException("chance must be positive when facility talk is enabled");
        }
        if (enabled && cooldownTicks <= 0L) {
            throw new IllegalArgumentException("cooldown_ticks must be positive when facility talk is enabled");
        }
    }

    public static FacilityMemoryTalkSettings defaults() {
        return new FacilityMemoryTalkSettings(DEFAULT_ENABLED, DEFAULT_CHANCE, DEFAULT_COOLDOWN_TICKS,
            DEFAULT_WEIGHT);
    }

    public static FacilityMemoryTalkSettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Bumped on every reload so dependent reads know the tuning changed. */
    public static long revision() {
        return revision;
    }

    /** Installs one settings value directly, for tests and reload-free tooling. */
    public static void set(FacilityMemoryTalkSettings settings) {
        current = Objects.requireNonNull(settings, "settings");
        diagnostics = List.of();
        revision++;
    }

    /** Restores the factory defaults with no diagnostics, for reload tests and clean shutdowns. */
    public static void reset() {
        current = defaults();
        diagnostics = List.of();
        revision++;
    }

    /** Replaces the active tuning from the data packs; invalid files are skipped and reported in diagnostics. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        FacilityMemoryTalkSettings loaded = defaults();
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
                    throw new IllegalArgumentException("facility talk config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), DIAGNOSTIC_CODE, message));
                LogUtils.getLogger().warn("Invalid facility talk config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        revision++;
    }

    /** Parses one config object; omitted fields keep the conservative disabled default tier. */
    public static FacilityMemoryTalkSettings parse(String source, JsonObject json) {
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
        return new FacilityMemoryTalkSettings(
            json.has("enabled") ? bool(json.get("enabled"), source + " enabled") : DEFAULT_ENABLED,
            json.has("chance") ? number(json.get("chance"), source + " chance") : DEFAULT_CHANCE,
            json.has("cooldown_ticks")
                ? longInteger(json.get("cooldown_ticks"), source + " cooldown_ticks") : DEFAULT_COOLDOWN_TICKS,
            json.has("weight") ? number(json.get("weight"), source + " weight") : DEFAULT_WEIGHT);
    }

    private static double number(JsonElement element, String what) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(what + " must be a number");
        }
        return element.getAsDouble();
    }

    private static long longInteger(JsonElement element, String what) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(what + " must be an integer");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value - Math.rint(value)) > 1.0E-9D) {
            throw new IllegalArgumentException(what + " must be an integer");
        }
        return (long) value;
    }

    private static int integer(JsonElement element, String what) {
        long value = longInteger(element, what);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(what + " must be an integer");
        }
        return (int) value;
    }

    private static boolean bool(JsonElement element, String what) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(what + " must be a boolean");
        }
        return element.getAsBoolean();
    }
}
