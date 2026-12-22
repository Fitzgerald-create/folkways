package io.github.izakyl.folkways.core.street.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.base.ConfigLayers;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable tuning of the street crowd layer: {@code data/<namespace>/folkways/street_crowd/config.json}. Every
 * weight, bound and budget the plan uses lives here. {@code base_density} and {@code scenery_weight} are the two
 * fields the game's experience tier ({@link LifePreset}) decides when no config file names them: at the shipped
 * life tier that is a small base density that rounds to no walker on its own and a scenery weight that turns the
 * local scenery reading of a road segment into the walkers it carries, so a street beside a decorated facility
 * shows people while a bare street stays quiet. Footfall, width and tier bonuses stay at zero and the environment
 * stays off (ratio 1). Naming {@code base_density} and {@code scenery_weight} in a config file always wins over the
 * tier, and a config file that names neither follows whichever tier is chosen.
 */
public record StreetCrowdSettings(double baseDensity, double minDensity, double maxDensity, double sceneryWeight,
        double footfallWeight, int segmentLength, double reducedRatio, int scenerySamples, boolean footfallEnabled,
        double footfallRadius, double footfallCap, double widthBonus, Map<String, Double> tierBonus,
        boolean environmentEnabled, double dayRatio, double nightRatio, double rainRatio, double snowRatio,
        int maxSegments, int maxWalkers, double renderDistance) {

    public static final String FOLDER = "folkways/street_crowd";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;

    public static final double DEFAULT_MIN_DENSITY = 0.0D;
    public static final double DEFAULT_MAX_DENSITY = 1.0D;
    public static final double DEFAULT_FOOTFALL_WEIGHT = 0.0D;
    public static final int DEFAULT_SEGMENT_LENGTH = 16;
    public static final double DEFAULT_REDUCED_RATIO = 0.5D;
    public static final int DEFAULT_SCENERY_SAMPLES = 1;
    public static final boolean DEFAULT_FOOTFALL_ENABLED = true;
    public static final double DEFAULT_FOOTFALL_RADIUS = 0.0D;
    public static final double DEFAULT_FOOTFALL_CAP = 1.0D;
    public static final double DEFAULT_WIDTH_BONUS = 0.0D;
    public static final boolean DEFAULT_ENVIRONMENT_ENABLED = false;
    public static final double DEFAULT_DAY_RATIO = 1.0D;
    public static final double DEFAULT_NIGHT_RATIO = 1.0D;
    public static final double DEFAULT_RAIN_RATIO = 1.0D;
    public static final double DEFAULT_SNOW_RATIO = 1.0D;
    public static final int DEFAULT_MAX_SEGMENTS = 256;
    public static final int DEFAULT_MAX_WALKERS = 128;
    public static final double DEFAULT_RENDER_DISTANCE = 64.0D;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "base_density", "min_density",
        "max_density", "scenery_weight", "footfall_weight", "segment_length", "reduced_ratio", "scenery_samples",
        "footfall_enabled", "footfall_radius", "footfall_cap", "width_bonus", "tier_bonus", "environment_enabled",
        "day_ratio", "night_ratio", "rain_ratio", "snow_ratio", "max_segments", "max_walkers", "render_distance");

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

    private static volatile StreetCrowdSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile List<Source> sources = List.of();
    private static volatile List<Diagnostic> unreadable = List.of();
    private static volatile long revision = 0L;

    static {
        LifePreset.onChange(StreetCrowdSettings::reapply);
    }

    public StreetCrowdSettings {
        finiteNonNegative("base_density", baseDensity);
        finiteNonNegative("min_density", minDensity);
        finiteNonNegative("max_density", maxDensity);
        if (maxDensity < minDensity) {
            throw new IllegalArgumentException("max_density must not be below min_density");
        }
        finiteNonNegative("scenery_weight", sceneryWeight);
        finiteNonNegative("footfall_weight", footfallWeight);
        if (segmentLength < 8 || segmentLength > 16) {
            throw new IllegalArgumentException("segment_length must be between 8 and 16: " + segmentLength);
        }
        if (!Double.isFinite(reducedRatio) || reducedRatio < 0.0D || reducedRatio > 1.0D) {
            throw new IllegalArgumentException("reduced_ratio must be between 0 and 1: " + reducedRatio);
        }
        if (scenerySamples < 1 || scenerySamples > 64) {
            throw new IllegalArgumentException("scenery_samples must be between 1 and 64: " + scenerySamples);
        }
        finiteNonNegative("footfall_radius", footfallRadius);
        if (!Double.isFinite(footfallCap) || footfallCap <= 0.0D) {
            throw new IllegalArgumentException("footfall_cap must be a positive finite number: " + footfallCap);
        }
        finiteNonNegative("width_bonus", widthBonus);
        Map<String, Double> copied = new TreeMap<>();
        if (tierBonus != null) {
            tierBonus.forEach((key, value) -> {
                if (key == null || key.isBlank()) {
                    throw new IllegalArgumentException("tier_bonus keys must be non-empty");
                }
                if (value == null || !Double.isFinite(value) || value < 0.0D) {
                    throw new IllegalArgumentException("tier_bonus values must be non-negative finite numbers: " + key);
                }
                copied.put(key, value);
            });
        }
        tierBonus = Map.copyOf(copied);
        finiteNonNegative("day_ratio", dayRatio);
        finiteNonNegative("night_ratio", nightRatio);
        finiteNonNegative("rain_ratio", rainRatio);
        finiteNonNegative("snow_ratio", snowRatio);
        if (maxSegments < 1 || maxSegments > 4096) {
            throw new IllegalArgumentException("max_segments must be between 1 and 4096: " + maxSegments);
        }
        if (maxWalkers < 0 || maxWalkers > 4096) {
            throw new IllegalArgumentException("max_walkers must be between 0 and 4096: " + maxWalkers);
        }
        finiteNonNegative("render_distance", renderDistance);
    }

    /** The settings of a game whose config file names nothing: the two tier fields follow the chosen tier. */
    public static StreetCrowdSettings defaults() {
        return defaults(LifePreset.current());
    }

    /** The settings of a game at this tier whose config file names nothing, whatever tier is in force. */
    public static StreetCrowdSettings defaults(LifePreset preset) {
        Objects.requireNonNull(preset, "preset");
        return new StreetCrowdSettings(preset.streetBaseDensity(), DEFAULT_MIN_DENSITY, DEFAULT_MAX_DENSITY,
            preset.streetSceneryWeight(), DEFAULT_FOOTFALL_WEIGHT, DEFAULT_SEGMENT_LENGTH, DEFAULT_REDUCED_RATIO,
            DEFAULT_SCENERY_SAMPLES, DEFAULT_FOOTFALL_ENABLED, DEFAULT_FOOTFALL_RADIUS, DEFAULT_FOOTFALL_CAP,
            DEFAULT_WIDTH_BONUS, Map.of(), DEFAULT_ENVIRONMENT_ENABLED, DEFAULT_DAY_RATIO, DEFAULT_NIGHT_RATIO,
            DEFAULT_RAIN_RATIO, DEFAULT_SNOW_RATIO, DEFAULT_MAX_SEGMENTS, DEFAULT_MAX_WALKERS,
            DEFAULT_RENDER_DISTANCE);
    }

    public static StreetCrowdSettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Bumped on every reload so derived plans know to recompute. */
    public static long revision() {
        return revision;
    }

    /** Replaces the active settings from the data-pack config; invalid files keep the last valid settings. */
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
                    throw new IllegalArgumentException("street crowd config must be a JSON object");
                }
                read.add(new Source(entry.getKey().toString(), root.getAsJsonObject()));
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                failed.add(new Diagnostic(entry.getKey().toString(), "invalid_street_crowd_config", message));
                LogUtils.getLogger().warn("Invalid street crowd config {}: {}", entry.getKey(), message);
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
        StreetCrowdSettings loaded = defaults();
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
                issues.add(new Diagnostic(source.id(), "invalid_street_crowd_config", message));
                LogUtils.getLogger().warn("Invalid street crowd config {}: {}", source.id(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        revision++;
    }

    /** Parses one config object; omitted fields keep their conservative defaults, the two tier fields the tier. */
    public static StreetCrowdSettings parse(String source, JsonObject json) {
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
        LifePreset preset = LifePreset.current();
        return new StreetCrowdSettings(
            number(json, "base_density", preset.streetBaseDensity(), source),
            number(json, "min_density", DEFAULT_MIN_DENSITY, source),
            number(json, "max_density", DEFAULT_MAX_DENSITY, source),
            number(json, "scenery_weight", preset.streetSceneryWeight(), source),
            number(json, "footfall_weight", DEFAULT_FOOTFALL_WEIGHT, source),
            integer(json, "segment_length", DEFAULT_SEGMENT_LENGTH, source),
            number(json, "reduced_ratio", DEFAULT_REDUCED_RATIO, source),
            integer(json, "scenery_samples", DEFAULT_SCENERY_SAMPLES, source),
            bool(json, "footfall_enabled", DEFAULT_FOOTFALL_ENABLED, source),
            number(json, "footfall_radius", DEFAULT_FOOTFALL_RADIUS, source),
            number(json, "footfall_cap", DEFAULT_FOOTFALL_CAP, source),
            number(json, "width_bonus", DEFAULT_WIDTH_BONUS, source),
            tiers(json, source),
            bool(json, "environment_enabled", DEFAULT_ENVIRONMENT_ENABLED, source),
            number(json, "day_ratio", DEFAULT_DAY_RATIO, source),
            number(json, "night_ratio", DEFAULT_NIGHT_RATIO, source),
            number(json, "rain_ratio", DEFAULT_RAIN_RATIO, source),
            number(json, "snow_ratio", DEFAULT_SNOW_RATIO, source),
            integer(json, "max_segments", DEFAULT_MAX_SEGMENTS, source),
            integer(json, "max_walkers", DEFAULT_MAX_WALKERS, source),
            number(json, "render_distance", DEFAULT_RENDER_DISTANCE, source));
    }

    /** The density multiplier from road width and tier; zero bonuses leave it at one. */
    public double densityFactor(double width, String tier) {
        double extraWidth = Math.max(0.0D, width - 1.0D);
        return 1.0D + widthBonus * extraWidth + (tier == null ? 0.0D : tierBonus.getOrDefault(tier, 0.0D));
    }

    private static void finiteNonNegative(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0D) {
            throw new IllegalArgumentException(name + " must be a non-negative finite number: " + value);
        }
    }

    private static Map<String, Double> tiers(JsonObject json, String source) {
        if (!json.has("tier_bonus")) {
            return Map.of();
        }
        JsonElement element = json.get("tier_bonus");
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(source + " tier_bonus must be an object");
        }
        Map<String, Double> bonuses = new TreeMap<>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException(source + " tier_bonus." + entry.getKey() + " must be a number");
            }
            bonuses.put(entry.getKey(), entry.getValue().getAsDouble());
        }
        return bonuses;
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

    private static boolean bool(JsonObject json, String key, boolean fallback, String source) {
        if (!json.has(key)) {
            return fallback;
        }
        JsonElement element = json.get(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(source + " " + key + " must be a boolean");
        }
        return element.getAsBoolean();
    }
}
