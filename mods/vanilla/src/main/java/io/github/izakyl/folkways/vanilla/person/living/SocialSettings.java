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
 * Reloadable tuning for the three relationship axes (M24/W39), loaded from
 * {@code data/<namespace>/folkways/social/relationships.json}. Every threshold, weight, strength and switch lives
 * here and omitted fields keep the pre-W39 behavior. The shipped data file selects the conservative tier described
 * by the design document: separated familiarity, familiarity bonus enabled with its suggested threshold, and the new
 * friction penalty off by default.
 */
public record SocialSettings(
        boolean workedTogetherCountsAsAffinity,
        boolean familiarityEnabled, int familiarityThreshold, double familiarityWorkSpeed,
        boolean frictionEnabled, int frictionThreshold, long frictionWindowTicks, double frictionWorkSpeed,
        boolean friendEnabled, int friendThreshold, double friendWorkSpeed,
        boolean rivalEnabled, int rivalThreshold, double rivalWorkSpeed,
        boolean mentorEnabled, double mentorProficiency,
        int companionThreshold) {

    static final String FOLDER = "folkways/social";
    static final String CONFIG_ID = "relationships";
    static final int SCHEMA_VERSION = 1;

    // Missing fields keep the behavior before W39 existed.
    static final boolean DEFAULT_WORKED_TOGETHER_COUNTS = true;
    static final boolean DEFAULT_FAMILIARITY_ENABLED = false;
    static final int DEFAULT_FAMILIARITY_THRESHOLD = 12;
    static final double DEFAULT_FAMILIARITY_WORK_SPEED = 1.02D;
    static final boolean DEFAULT_FRICTION_ENABLED = false;
    static final int DEFAULT_FRICTION_THRESHOLD = 8;
    static final long DEFAULT_FRICTION_WINDOW_TICKS = Mood.DAY;
    static final double DEFAULT_FRICTION_WORK_SPEED = 0.98D;
    static final boolean DEFAULT_FRIEND_ENABLED = true;
    static final int DEFAULT_FRIEND_THRESHOLD = 20;
    static final double DEFAULT_FRIEND_WORK_SPEED = 1.03D;
    static final boolean DEFAULT_RIVAL_ENABLED = true;
    static final int DEFAULT_RIVAL_THRESHOLD = 20;
    static final double DEFAULT_RIVAL_WORK_SPEED = 0.97D;
    static final boolean DEFAULT_MENTOR_ENABLED = true;
    static final double DEFAULT_MENTOR_PROFICIENCY = 1.15D;
    static final int DEFAULT_COMPANION_THRESHOLD = 60;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "worked_together_counts_as_affinity",
        "familiarity_enabled", "familiarity_threshold", "familiarity_work_speed",
        "friction_enabled", "friction_threshold", "friction_window_ticks", "friction_work_speed",
        "friend_enabled", "friend_threshold", "friend_work_speed",
        "rival_enabled", "rival_threshold", "rival_work_speed",
        "mentor_enabled", "mentor_proficiency", "companion_threshold");

    /** A file the last reload skipped. */
    record Diagnostic(String source, String code, String message) {
        Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile SocialSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public SocialSettings {
        if (familiarityThreshold <= 0 || frictionThreshold <= 0 || friendThreshold <= 0 || rivalThreshold <= 0) {
            throw new IllegalArgumentException("social relationship thresholds must be positive");
        }
        if (companionThreshold <= 0 || companionThreshold <= friendThreshold) {
            throw new IllegalArgumentException("companion threshold must be above the friend threshold");
        }
        if (frictionWindowTicks <= 0) {
            throw new IllegalArgumentException("friction window must be positive ticks: " + frictionWindowTicks);
        }
        requireFactor("familiarity_work_speed", familiarityWorkSpeed);
        requireFactor("friction_work_speed", frictionWorkSpeed);
        requireFactor("friend_work_speed", friendWorkSpeed);
        requireFactor("rival_work_speed", rivalWorkSpeed);
        requireFactor("mentor_proficiency", mentorProficiency);
    }

    private static void requireFactor(String name, double value) {
        if (!Double.isFinite(value) || value <= 0.0D) {
            throw new IllegalArgumentException("social " + name + " must be a positive finite number: " + value);
        }
    }

    static SocialSettings defaults() {
        return new SocialSettings(DEFAULT_WORKED_TOGETHER_COUNTS,
            DEFAULT_FAMILIARITY_ENABLED, DEFAULT_FAMILIARITY_THRESHOLD, DEFAULT_FAMILIARITY_WORK_SPEED,
            DEFAULT_FRICTION_ENABLED, DEFAULT_FRICTION_THRESHOLD, DEFAULT_FRICTION_WINDOW_TICKS,
            DEFAULT_FRICTION_WORK_SPEED,
            DEFAULT_FRIEND_ENABLED, DEFAULT_FRIEND_THRESHOLD, DEFAULT_FRIEND_WORK_SPEED,
            DEFAULT_RIVAL_ENABLED, DEFAULT_RIVAL_THRESHOLD, DEFAULT_RIVAL_WORK_SPEED,
            DEFAULT_MENTOR_ENABLED, DEFAULT_MENTOR_PROFICIENCY, DEFAULT_COMPANION_THRESHOLD);
    }

    static SocialSettings current() {
        return current;
    }

    static void set(SocialSettings settings) {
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
        SocialSettings loaded = defaults();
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
                    throw new IllegalArgumentException("social relationship config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_social_settings_config", message));
                LogUtils.getLogger().warn("Invalid social relationship config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
    }

    /** Parses one config object; omitted fields keep the pre-W39 behavior. */
    static SocialSettings parse(String source, JsonObject json) {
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
        return new SocialSettings(
            json.has("worked_together_counts_as_affinity")
                ? bool(json.get("worked_together_counts_as_affinity"), source + " worked_together_counts_as_affinity")
                : DEFAULT_WORKED_TOGETHER_COUNTS,
            json.has("familiarity_enabled") ? bool(json.get("familiarity_enabled"), source + " familiarity_enabled")
                : DEFAULT_FAMILIARITY_ENABLED,
            json.has("familiarity_threshold")
                ? integer(json.get("familiarity_threshold"), source + " familiarity_threshold")
                : DEFAULT_FAMILIARITY_THRESHOLD,
            number(json, "familiarity_work_speed", DEFAULT_FAMILIARITY_WORK_SPEED, source),
            json.has("friction_enabled") ? bool(json.get("friction_enabled"), source + " friction_enabled")
                : DEFAULT_FRICTION_ENABLED,
            json.has("friction_threshold") ? integer(json.get("friction_threshold"), source + " friction_threshold")
                : DEFAULT_FRICTION_THRESHOLD,
            json.has("friction_window_ticks")
                ? longInteger(json.get("friction_window_ticks"), source + " friction_window_ticks")
                : DEFAULT_FRICTION_WINDOW_TICKS,
            number(json, "friction_work_speed", DEFAULT_FRICTION_WORK_SPEED, source),
            json.has("friend_enabled") ? bool(json.get("friend_enabled"), source + " friend_enabled")
                : DEFAULT_FRIEND_ENABLED,
            json.has("friend_threshold") ? integer(json.get("friend_threshold"), source + " friend_threshold")
                : DEFAULT_FRIEND_THRESHOLD,
            number(json, "friend_work_speed", DEFAULT_FRIEND_WORK_SPEED, source),
            json.has("rival_enabled") ? bool(json.get("rival_enabled"), source + " rival_enabled")
                : DEFAULT_RIVAL_ENABLED,
            json.has("rival_threshold") ? integer(json.get("rival_threshold"), source + " rival_threshold")
                : DEFAULT_RIVAL_THRESHOLD,
            number(json, "rival_work_speed", DEFAULT_RIVAL_WORK_SPEED, source),
            json.has("mentor_enabled") ? bool(json.get("mentor_enabled"), source + " mentor_enabled")
                : DEFAULT_MENTOR_ENABLED,
            number(json, "mentor_proficiency", DEFAULT_MENTOR_PROFICIENCY, source),
            json.has("companion_threshold")
                ? integer(json.get("companion_threshold"), source + " companion_threshold")
                : DEFAULT_COMPANION_THRESHOLD);
    }

    /** Panel summary of the active social effect configuration: standard, reduced, or off. */
    String summary() {
        boolean any = (friendEnabled && friendWorkSpeed != 1.0D) || (rivalEnabled && rivalWorkSpeed != 1.0D)
            || (mentorEnabled && mentorProficiency != 1.0D) || (familiarityEnabled && familiarityWorkSpeed != 1.0D)
            || (frictionEnabled && frictionWorkSpeed != 1.0D);
        if (!any) {
            return "off";
        }
        boolean all = friendEnabled && friendWorkSpeed != 1.0D && rivalEnabled && rivalWorkSpeed != 1.0D
            && mentorEnabled && mentorProficiency != 1.0D && familiarityEnabled && familiarityWorkSpeed != 1.0D
            && frictionEnabled && frictionWorkSpeed != 1.0D;
        return all ? "standard" : "reduced";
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
