package io.github.izakyl.folkways.vanilla.farming;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.base.ConfigLayers;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable tuning for the farm events, loaded from
 * {@code data/<namespace>/folkways/farm_events/config.json}. The file maps each facility grade to the events it
 * unlocks (cumulative: a grade keeps every event of the grades below it) and carries every trigger threshold,
 * reward amount, cooldown period and neighbour radius. Omitted fields and the shipped data file keep the documented
 * defaults; an invalid file is skipped and reported in diagnostics.
 */
public final class FarmEventConfig {

    static final String FOLDER = "folkways/farm_events";
    static final String CONFIG_ID = "config";
    static final int SCHEMA_VERSION = 1;

    /** The twelve event ids, in card order. */
    static final List<String> EVENT_IDS = List.of("C-01", "C-09", "C-13", "C-14", "C-15", "C-16", "C-17",
        "C-18", "C-19", "C-20", "C-21", "C-22");

    private static final Map<Integer, List<String>> DEFAULT_UNLOCKS = defaultUnlocks();
    private static final Map<String, Map<String, Double>> DEFAULT_EVENTS = defaultEvents();

    private FarmEventConfig() {
    }

    /** The numeric parameters of one event: every key is a finite non-negative number. */
    public static final class EventParams {

        private final Map<String, Double> values;

        private EventParams(Map<String, Double> values) {
            this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }

        public double number(String key, double fallback) {
            Double value = values.get(key);
            return value == null ? fallback : value;
        }

        public int integer(String key, int fallback) {
            Double value = values.get(key);
            return value == null ? fallback : (int) Math.round(value);
        }

        public Map<String, Double> values() {
            return values;
        }
    }

    /** One parsed event configuration: the grade unlocks and every event's parameters. */
    public static final class Settings {

        private final Map<Integer, Set<String>> unlocks;
        private final Map<String, EventParams> events;

        private Settings(Map<Integer, Set<String>> unlocks, Map<String, EventParams> events) {
            this.unlocks = Collections.unmodifiableMap(unlocks);
            this.events = Collections.unmodifiableMap(events);
        }

        /** Whether this facility grade has unlocked the event: any unlock row at or below the grade counts. */
        public boolean unlocked(int grade, String eventId) {
            for (Map.Entry<Integer, Set<String>> entry : unlocks.entrySet()) {
                if (entry.getKey() <= grade && entry.getValue().contains(eventId)) {
                    return true;
                }
            }
            return false;
        }

        public EventParams params(String eventId) {
            EventParams found = events.get(eventId);
            if (found == null) {
                throw new IllegalArgumentException("unknown farm event " + eventId);
            }
            return found;
        }

        public Map<Integer, Set<String>> unlocks() {
            return unlocks;
        }

        /** The smallest grade that unlocks an event, or -1 when no grade does. */
        public int minGrade(String eventId) {
            int best = Integer.MAX_VALUE;
            for (Map.Entry<Integer, Set<String>> entry : unlocks.entrySet()) {
                if (entry.getValue().contains(eventId)) {
                    best = Math.min(best, entry.getKey());
                }
            }
            return best == Integer.MAX_VALUE ? -1 : best;
        }
    }

    /** A file the last reload skipped. */
    record Diagnostic(String source, String code, String message) {
        Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Settings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile long revision = 1L;

    static Settings defaults() {
        Map<Integer, Set<String>> unlocks = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<String>> entry : DEFAULT_UNLOCKS.entrySet()) {
            unlocks.put(entry.getKey(), Collections.unmodifiableSet(new LinkedHashSet<>(entry.getValue())));
        }
        Map<String, EventParams> events = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Double>> entry : DEFAULT_EVENTS.entrySet()) {
            events.put(entry.getKey(), new EventParams(entry.getValue()));
        }
        return new Settings(unlocks, events);
    }

    public static Settings current() {
        return current;
    }

    public static long revision() {
        return revision;
    }

    static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Replaces the active tuning for tests and resets diagnostics. */
    static void set(Settings settings) {
        current = Objects.requireNonNull(settings, "settings");
        diagnostics = List.of();
        revision++;
    }

    static void reset() {
        current = defaults();
        diagnostics = List.of();
        revision++;
    }

    /** Replaces the active tuning from the data packs; invalid files are skipped and reported in diagnostics. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        List<Diagnostic> issues = new ArrayList<>();
        JsonObject layered = defaultJson();
        boolean any = false;
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        for (Map.Entry<ResourceLocation, Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("farm event config must be a JSON object");
                }
                layered = ConfigLayers.over(layered, root.getAsJsonObject());
                any = true;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_farm_event_config", message));
                LogUtils.getLogger().warn("Invalid farm event config {}: {}", entry.getKey(), message);
            }
        }
        Settings loaded = defaults();
        if (any) {
            try {
                loaded = parse("farm_events", layered);
            } catch (RuntimeException failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic("farm_events", "invalid_farm_event_config", message));
                LogUtils.getLogger().warn("Invalid farm event config: {}", message);
                loaded = defaults();
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        revision++;
    }

    /** Parses one config object, keeping the documented default for every omitted field. */
    static Settings parse(String source, JsonObject json) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(json, "json");
        Set<String> rootKeys = Set.of("schema_version", "unlocks", "events");
        for (String key : json.keySet()) {
            if (!rootKeys.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key '" + key + "'");
            }
        }
        if (json.has("schema_version") && integer(json.get("schema_version"), source + " schema_version")
                != SCHEMA_VERSION) {
            throw new IllegalArgumentException(source + " supports schema_version " + SCHEMA_VERSION + " only");
        }
        Map<Integer, Set<String>> unlocks = new LinkedHashMap<>();
        if (json.has("unlocks")) {
            JsonElement rawUnlocks = json.get("unlocks");
            if (!rawUnlocks.isJsonObject()) {
                throw new IllegalArgumentException(source + " unlocks must be an object");
            }
            for (Map.Entry<String, JsonElement> row : rawUnlocks.getAsJsonObject().entrySet()) {
                int grade;
                try {
                    grade = Integer.parseInt(row.getKey());
                } catch (NumberFormatException bad) {
                    throw new IllegalArgumentException(source + " unlock grade '" + row.getKey()
                        + "' must be an integer");
                }
                if (grade < 0 || grade > 2) {
                    throw new IllegalArgumentException(source + " unlock grade must be 0, 1 or 2: " + grade);
                }
                if (!row.getValue().isJsonArray()) {
                    throw new IllegalArgumentException(source + " unlock grade " + grade + " must be a list");
                }
                Set<String> ids = new LinkedHashSet<>();
                JsonArray array = row.getValue().getAsJsonArray();
                for (JsonElement element : array) {
                    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                        throw new IllegalArgumentException(source + " unlock ids must be strings");
                    }
                    String id = element.getAsString();
                    if (!EVENT_IDS.contains(id)) {
                        throw new IllegalArgumentException(source + " unlocks unknown event '" + id + "'");
                    }
                    ids.add(id);
                }
                unlocks.put(grade, ids);
            }
        } else {
            for (Map.Entry<Integer, List<String>> entry : DEFAULT_UNLOCKS.entrySet()) {
                unlocks.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
            }
        }
        Map<String, EventParams> events = new LinkedHashMap<>();
        Map<String, Map<String, Double>> parsedEvents = new LinkedHashMap<>();
        for (String id : EVENT_IDS) {
            parsedEvents.put(id, new LinkedHashMap<>(DEFAULT_EVENTS.get(id)));
        }
        if (json.has("events")) {
            JsonElement rawEvents = json.get("events");
            if (!rawEvents.isJsonObject()) {
                throw new IllegalArgumentException(source + " events must be an object");
            }
            for (Map.Entry<String, JsonElement> row : rawEvents.getAsJsonObject().entrySet()) {
                String id = row.getKey();
                Map<String, Double> known = DEFAULT_EVENTS.get(id);
                if (known == null) {
                    throw new IllegalArgumentException(source + " has unknown event '" + id + "'");
                }
                if (!row.getValue().isJsonObject()) {
                    throw new IllegalArgumentException(source + " event " + id + " must be an object");
                }
                Map<String, Double> values = parsedEvents.get(id);
                for (Map.Entry<String, JsonElement> field : row.getValue().getAsJsonObject().entrySet()) {
                    String key = field.getKey();
                    if (!known.containsKey(key)) {
                        throw new IllegalArgumentException(source + " event " + id + " has unknown key '" + key
                            + "'");
                    }
                    double value = decimal(field.getValue(), source + " " + id + " " + key);
                    if (value < 0.0D) {
                        throw new IllegalArgumentException(source + " " + id + " " + key
                            + " must not be negative: " + value);
                    }
                    values.put(key, value);
                }
            }
        }
        for (String id : EVENT_IDS) {
            EventParams params = new EventParams(parsedEvents.get(id));
            if (params.number("harvest_share", 0.0D) > 1.0D) {
                throw new IllegalArgumentException(source + " C-01 harvest_share must be at most 1");
            }
            if (params.number("at", 0.0D) >= 24000.0D) {
                throw new IllegalArgumentException(source + " " + id + " at must be below 24000");
            }
            if (params.number("period_days", 1.0D) < 1.0D || params.number("days", 1.0D) < 1.0D) {
                throw new IllegalArgumentException(source + " " + id + " period_days and days must be at least 1");
            }
            events.put(id, params);
        }
        Map<Integer, Set<String>> frozen = new LinkedHashMap<>();
        for (Map.Entry<Integer, Set<String>> entry : unlocks.entrySet()) {
            frozen.put(entry.getKey(), Collections.unmodifiableSet(entry.getValue()));
        }
        return new Settings(frozen, events);
    }

    /** The shipped defaults as a JSON object, the base every data-pack file layers over. */
    static JsonObject defaultJson() {
        JsonObject root = new JsonObject();
        root.addProperty("schema_version", SCHEMA_VERSION);
        JsonObject unlocks = new JsonObject();
        for (Map.Entry<Integer, List<String>> entry : DEFAULT_UNLOCKS.entrySet()) {
            JsonArray array = new JsonArray();
            entry.getValue().forEach(array::add);
            unlocks.add(String.valueOf(entry.getKey()), array);
        }
        root.add("unlocks", unlocks);
        JsonObject events = new JsonObject();
        for (Map.Entry<String, Map<String, Double>> entry : DEFAULT_EVENTS.entrySet()) {
            JsonObject params = new JsonObject();
            for (Map.Entry<String, Double> field : entry.getValue().entrySet()) {
                params.addProperty(field.getKey(), field.getValue());
            }
            events.add(entry.getKey(), params);
        }
        root.add("events", events);
        return root;
    }

    private static Map<Integer, List<String>> defaultUnlocks() {
        Map<Integer, List<String>> unlocks = new TreeMap<>();
        unlocks.put(0, List.of("C-01", "C-09", "C-17"));
        unlocks.put(1, List.of("C-14", "C-15", "C-16", "C-18", "C-19", "C-20", "C-22"));
        unlocks.put(2, List.of("C-13", "C-21"));
        return Collections.unmodifiableMap(unlocks);
    }

    private static Map<String, Map<String, Double>> defaultEvents() {
        Map<String, Map<String, Double>> events = new LinkedHashMap<>();
        events.put("C-01", params("harvest_share", 0.8D, "mood", 4.0D, "scenery", 0.5D));
        events.put("C-09", params("days", 30.0D, "scenery", 1.0D, "output", 0.01D));
        events.put("C-13", params("produce", 12.0D, "mood", 3.0D));
        events.put("C-14", params("premium", 0.01D, "neighbor_radius", 16.0D));
        events.put("C-15", params("period_days", 3.0D, "at", 11000.0D, "work_reduction", 0.05D,
            "bonemeal", 4.0D, "neighbor_radius", 16.0D));
        events.put("C-16", params("period_days", 14.0D, "at", 6000.0D, "min_crops", 96.0D, "scenery", 2.0D,
            "mood", 4.0D));
        events.put("C-17", params("at", 11000.0D, "min_scenery", 3.0D, "scenery", 1.0D, "mood", 2.0D));
        events.put("C-18", params("min_contiguous", 192.0D, "produce", 16.0D, "mood", 2.0D));
        events.put("C-19", params("period_days", 5.0D, "at", 6000.0D, "min_busy_subareas", 2.0D,
            "work_reduction", 0.05D, "neighbor_radius", 16.0D));
        events.put("C-20", params("at", 13000.0D, "min_lamps", 4.0D, "min_fence", 1.0D, "min_lit_crops", 4.0D,
            "light_min", 8.0D, "output", 0.02D, "mood", 1.0D));
        events.put("C-21", params("at", 6000.0D, "min_entries", 3.0D, "neighbor_radius", 16.0D, "produce", 8.0D,
            "bonemeal", 4.0D, "scenery", 2.0D, "work_reduction", 0.05D));
        events.put("C-22", params("period_days", 7.0D, "at", 6000.0D, "min_sheds", 2.0D, "min_scenery", 2.0D,
            "scenery", 1.0D, "mood", 2.0D));
        return Collections.unmodifiableMap(events);
    }

    private static Map<String, Double> params(Object... pairs) {
        Map<String, Double> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put((String) pairs[i], ((Number) pairs[i + 1]).doubleValue());
        }
        return Collections.unmodifiableMap(map);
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

    private static double decimal(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(label + " must be finite");
        }
        return value;
    }
}
