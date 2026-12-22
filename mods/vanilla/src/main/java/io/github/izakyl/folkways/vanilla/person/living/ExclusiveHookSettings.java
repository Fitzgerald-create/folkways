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
 * Reloadable tuning for the optional M26/W41 Exclusive social hook, loaded from
 * {@code data/<namespace>/folkways/social/exclusive.json}. The hook only consumes the read-only
 * {@code ExclusiveBinding} provided by resident-side Exclusive assignments (M32/W57). Every switch, strength and
 * threshold lives here; omitted fields and the shipped data file keep the most conservative tier: no focus bonus,
 * no isolation mood source and no extra effect for any resident.
 */
public record ExclusiveHookSettings(
        boolean focusEnabled, double focusWorkSpeed,
        boolean isolationEnabled, long isolationThresholdTicks, int isolationMood) {

    static final String FOLDER = "folkways/social";
    static final String CONFIG_ID = "exclusive";
    static final int SCHEMA_VERSION = 1;

    static final boolean DEFAULT_FOCUS_ENABLED = false;
    static final double DEFAULT_FOCUS_WORK_SPEED = 1.0D;
    static final boolean DEFAULT_ISOLATION_ENABLED = false;
    static final long DEFAULT_ISOLATION_THRESHOLD_TICKS = 0L;
    static final int DEFAULT_ISOLATION_MOOD = 0;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version",
        "focus_enabled", "focus_work_speed",
        "isolation_enabled", "isolation_threshold_ticks", "isolation_mood");

    /** A file the last reload skipped. */
    record Diagnostic(String source, String code, String message) {
        Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile ExclusiveHookSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public ExclusiveHookSettings {
        if (!Double.isFinite(focusWorkSpeed) || focusWorkSpeed < 1.0D) {
            throw new IllegalArgumentException("focus_work_speed must be at least 1.0: " + focusWorkSpeed);
        }
        if (isolationThresholdTicks < 0L) {
            throw new IllegalArgumentException(
                "isolation_threshold_ticks must not be negative: " + isolationThresholdTicks);
        }
        if (isolationMood > 0) {
            throw new IllegalArgumentException("isolation_mood must not be positive: " + isolationMood);
        }
        if (focusEnabled && focusWorkSpeed <= 1.0D) {
            throw new IllegalArgumentException("focus_work_speed must be above 1.0 when focus is enabled");
        }
        if (isolationEnabled && (isolationThresholdTicks <= 0L || isolationMood >= 0)) {
            throw new IllegalArgumentException(
                "isolation needs a positive threshold and a negative mood when enabled");
        }
    }

    static ExclusiveHookSettings defaults() {
        return new ExclusiveHookSettings(DEFAULT_FOCUS_ENABLED, DEFAULT_FOCUS_WORK_SPEED,
            DEFAULT_ISOLATION_ENABLED, DEFAULT_ISOLATION_THRESHOLD_TICKS, DEFAULT_ISOLATION_MOOD);
    }

    static ExclusiveHookSettings current() {
        return current;
    }

    static void set(ExclusiveHookSettings settings) {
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
        ExclusiveHookSettings loaded = defaults();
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
                    throw new IllegalArgumentException("exclusive hook config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_exclusive_settings_config", message));
                LogUtils.getLogger().warn("Invalid exclusive hook config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
    }

    /** Parses one config object; omitted fields keep the conservative default tier. */
    static ExclusiveHookSettings parse(String source, JsonObject json) {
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
        return new ExclusiveHookSettings(
            json.has("focus_enabled") ? bool(json.get("focus_enabled"), source + " focus_enabled")
                : DEFAULT_FOCUS_ENABLED,
            number(json, "focus_work_speed", DEFAULT_FOCUS_WORK_SPEED, source),
            json.has("isolation_enabled") ? bool(json.get("isolation_enabled"), source + " isolation_enabled")
                : DEFAULT_ISOLATION_ENABLED,
            json.has("isolation_threshold_ticks")
                ? longInteger(json.get("isolation_threshold_ticks"), source + " isolation_threshold_ticks")
                : DEFAULT_ISOLATION_THRESHOLD_TICKS,
            json.has("isolation_mood") ? integer(json.get("isolation_mood"), source + " isolation_mood")
                : DEFAULT_ISOLATION_MOOD);
    }

    /** Panel summary of the active hook configuration: off, reduced (one effect) or standard (both effects). */
    String summary() {
        boolean focus = focusEnabled && focusWorkSpeed > 1.0D;
        boolean isolation = isolationEnabled && isolationMood < 0;
        if (!focus && !isolation) {
            return "off";
        }
        return focus && isolation ? "standard" : "reduced";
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
