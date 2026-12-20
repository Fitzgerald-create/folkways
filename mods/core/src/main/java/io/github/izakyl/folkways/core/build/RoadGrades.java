package io.github.izakyl.folkways.core.build;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The player-facing road hierarchy: every road of a colony is either a main road or a branch road. By default the
 * grade is derived from what the road already carries (its width and the length of its centreline), with the
 * thresholds read from {@code data/<namespace>/folkways/road_hierarchy/config.json}. A player may also pin one road
 * to either grade from its card; pinned grades live in the colony kept bag
 * {@code folkways_core:road_grades}, sparse (only roads whose grade differs from the automatic rule are written).
 * Nothing here creates blocks, items or entities; the values are derived on demand and cached against the kept bag
 * revision.
 */
public final class RoadGrades {

    /** The two grades a player sees on a road. */
    public enum Grade {
        MAIN("main"),
        BRANCH("branch");

        private final String token;

        Grade(String token) {
            this.token = token;
        }

        public String token() {
            return token;
        }

        /** The translation key naming this grade on cards and chips. */
        public String translationKey() {
            return "folkways.road.grade." + token;
        }

        public static Optional<Grade> parse(String raw) {
            if (raw == null) {
                return Optional.empty();
            }
            String token = raw.trim().toLowerCase(java.util.Locale.ROOT);
            for (Grade grade : values()) {
                if (grade.token.equals(token)) {
                    return Optional.of(grade);
                }
            }
            return Optional.empty();
        }
    }

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "road_grades");
    public static final String FOLDER = "folkways/road_hierarchy";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;
    private static final int FORMAT = 1;

    public static final double DEFAULT_MAIN_MIN_WIDTH = 4.0D;
    public static final double DEFAULT_MAIN_MIN_LENGTH = 64.0D;
    public static final double DEFAULT_MAIN_DENSITY_BONUS = 0.0D;

    private static final Set<String> ROOT_KEYS =
        Set.of("schema_version", "main_min_width", "main_min_length", "main_density_bonus");

    /** The reloadable thresholds that decide a road's automatic grade and the crowd bonus of a main road. */
    public record Settings(double mainMinWidth, double mainMinLength, double mainDensityBonus) {

        public Settings {
            if (!Double.isFinite(mainMinWidth) || mainMinWidth <= 0.0D) {
                throw new IllegalArgumentException("main_min_width must be a positive finite number: " + mainMinWidth);
            }
            if (!Double.isFinite(mainMinLength) || mainMinLength <= 0.0D) {
                throw new IllegalArgumentException("main_min_length must be a positive finite number: " + mainMinLength);
            }
            if (!Double.isFinite(mainDensityBonus) || mainDensityBonus < 0.0D) {
                throw new IllegalArgumentException(
                    "main_density_bonus must be a non-negative finite number: " + mainDensityBonus);
            }
        }
    }

    /** A file the last reload skipped. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private record Cached(long revision, Map<UUID, Grade> pins) {
    }

    private static volatile Settings current =
        new Settings(DEFAULT_MAIN_MIN_WIDTH, DEFAULT_MAIN_MIN_LENGTH, DEFAULT_MAIN_DENSITY_BONUS);
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile long revision = 0L;
    private static final Map<Colony, Cached> CACHE = new WeakHashMap<>();

    private RoadGrades() {
    }

    public static Settings defaults() {
        return new Settings(DEFAULT_MAIN_MIN_WIDTH, DEFAULT_MAIN_MIN_LENGTH, DEFAULT_MAIN_DENSITY_BONUS);
    }

    public static Settings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Bumped on every reload so derived roads and crowd plans know to recompute. */
    public static long revision() {
        return revision;
    }

    /** Replaces the active thresholds from the data-pack config; invalid files keep the last valid settings. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Settings loaded = defaults();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, net.minecraft.server.packs.resources.Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        for (Map.Entry<ResourceLocation, net.minecraft.server.packs.resources.Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("road hierarchy config must be a JSON object");
                }
                loaded = parse(entry.getKey().toString(), root.getAsJsonObject());
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_road_hierarchy_config", message));
                LogUtils.getLogger().warn("Invalid road hierarchy config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        revision++;
    }

    /** Parses one config object; omitted fields keep their shipped defaults. */
    public static Settings parse(String source, JsonObject json) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(json, "json");
        for (String key : json.keySet()) {
            if (!ROOT_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key '" + key + "'");
            }
        }
        if (json.has("schema_version")) {
            JsonElement schema = json.get("schema_version");
            if (!schema.isJsonPrimitive() || !schema.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException(source + " schema_version must be an integer");
            }
            double value = schema.getAsDouble();
            if (Math.abs(value - Math.rint(value)) > 1.0E-9D || (int) value != SCHEMA_VERSION) {
                throw new IllegalArgumentException(source + " supports schema_version " + SCHEMA_VERSION + " only");
            }
        }
        return new Settings(
            number(json, "main_min_width", DEFAULT_MAIN_MIN_WIDTH, source),
            number(json, "main_min_length", DEFAULT_MAIN_MIN_LENGTH, source),
            number(json, "main_density_bonus", DEFAULT_MAIN_DENSITY_BONUS, source));
    }

    /** The automatic grade of a road of the given width and centreline length. */
    public static Grade auto(double width, double length) {
        Settings settings = current;
        return width >= settings.mainMinWidth() || length >= settings.mainMinLength() ? Grade.MAIN : Grade.BRANCH;
    }

    /** The grade of one road: the player's pinned grade if any, otherwise the automatic rule. */
    public static Grade of(Colony colony, UUID road, double width, double length) {
        Optional<Grade> pinned = pin(colony, road);
        return pinned.orElseGet(() -> auto(width, length));
    }

    /** The player's pinned grade of one road, empty when the road follows the automatic rule. */
    public static Optional<Grade> pin(Colony colony, UUID road) {
        if (colony == null || road == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(read(colony).get(road));
    }

    /** Pins one road's grade; null clears the pin and hands the road back to the automatic rule. */
    public static synchronized boolean set(Colony colony, UUID road, Grade grade) {
        if (colony == null || road == null) {
            return false;
        }
        Map<UUID, Grade> currentPins = new LinkedHashMap<>(read(colony));
        Grade before = currentPins.get(road);
        if (before == grade) {
            return false;
        }
        if (grade == null) {
            currentPins.remove(road);
        } else {
            currentPins.put(road, grade);
        }
        write(colony, currentPins);
        return true;
    }

    public static Map<UUID, Grade> read(Colony colony) {
        if (colony == null) {
            return Map.of();
        }
        long rev = colony.keptRevision(ID);
        synchronized (CACHE) {
            Cached cached = CACHE.get(colony);
            if (cached != null && cached.revision() == rev) {
                return cached.pins();
            }
            Map<UUID, Grade> pins = load(colony.kept(ID));
            CACHE.put(colony, new Cached(rev, pins));
            return pins;
        }
    }

    public static synchronized void forget() {
        CACHE.clear();
    }

    private static void write(Colony colony, Map<UUID, Grade> pins) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", FORMAT);
        CompoundTag list = new CompoundTag();
        pins.forEach((road, grade) -> {
            if (road != null && grade != null) {
                list.putString(road.toString(), grade.token());
            }
        });
        if (!list.isEmpty()) {
            tag.put("owners", list);
        }
        colony.keep(ID, tag);
        synchronized (CACHE) {
            CACHE.put(colony, new Cached(colony.keptRevision(ID), Map.copyOf(pins)));
        }
    }

    private static Map<UUID, Grade> load(CompoundTag tag) {
        if (tag == null || !tag.contains("owners", Tag.TAG_COMPOUND)) {
            return Map.of();
        }
        CompoundTag list = tag.getCompound("owners");
        Map<UUID, Grade> pins = new LinkedHashMap<>();
        for (String key : list.getAllKeys()) {
            UUID road;
            try {
                road = UUID.fromString(key);
            } catch (IllegalArgumentException invalid) {
                continue;
            }
            Grade.parse(list.getString(key)).ifPresent(grade -> pins.put(road, grade));
        }
        return pins.isEmpty() ? Map.of() : Map.copyOf(pins);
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
}
