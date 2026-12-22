package io.github.izakyl.folkways.core.facility.api.memory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.base.ConfigLayers;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable M27 facility memory tuning loaded from {@code data/<namespace>/folkways/facility_memory/config.json}.
 * Every mode, bound, TTL, weight and merge window lives here; invalid files keep the last valid settings and are
 * reported in diagnostics with code {@code invalid_facility_memory_config}. The shipped file is the reference tier
 * documented for the workflow: panel and talk by default, bounded at 12 events, 2-5 day category TTLs, gentle hints
 * off and only the five production facility kinds tracked.
 */
public record FacilityMemorySettings(FacilityMemoryMode mode, int maxEvents, long idleAfterTicks,
        boolean gentleLinkHints, List<ResourceLocation> trackedFacilityKinds,
        Map<FacilityMemoryKind, Category> categories) {

    public static final String FOLDER = "folkways/facility_memory";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;
    public static final String DIAGNOSTIC_CODE = "invalid_facility_memory_config";
    public static final long TICKS_PER_DAY = 24000L;
    public static final int MIN_EVENTS = 8;
    public static final int MAX_EVENTS = 16;
    public static final double MIN_TTL_DAYS = 2.0D;
    public static final double MAX_TTL_DAYS = 5.0D;
    public static final FacilityMemoryMode DEFAULT_MODE = FacilityMemoryMode.PANEL_AND_TALK;
    public static final int DEFAULT_MAX_EVENTS = 12;
    public static final long DEFAULT_IDLE_AFTER_TICKS = 24000L;
    public static final boolean DEFAULT_GENTLE_LINK_HINTS = false;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "mode", "max_events",
        "idle_after_ticks", "gentle_link_hints", "tracked_facility_kinds", "categories");
    private static final Set<String> CATEGORY_KEYS = Set.of("enabled", "ttl_days", "weight",
        "merge_window_ticks");

    /** One event category: whether it is on, how long it survives, how strongly it speaks and how it merges. */
    public record Category(boolean enabled, double ttlDays, double weight, long mergeWindowTicks) {

        public Category {
            if (!Double.isFinite(ttlDays) || ttlDays < MIN_TTL_DAYS || ttlDays > MAX_TTL_DAYS) {
                throw new IllegalArgumentException("ttl_days must be between " + MIN_TTL_DAYS + " and "
                    + MAX_TTL_DAYS + ": " + ttlDays);
            }
            if (!Double.isFinite(weight) || weight < 0.0D) {
                throw new IllegalArgumentException("weight must be a non-negative finite number: " + weight);
            }
            if (mergeWindowTicks < 0L) {
                throw new IllegalArgumentException("merge_window_ticks must not be negative: " + mergeWindowTicks);
            }
        }

        public long ttlTicks() {
            return Math.round(ttlDays * TICKS_PER_DAY);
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

    private static volatile FacilityMemorySettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile long revision = 0L;

    public FacilityMemorySettings {
        Objects.requireNonNull(mode, "mode");
        if (maxEvents < MIN_EVENTS || maxEvents > MAX_EVENTS) {
            throw new IllegalArgumentException("max_events must be between " + MIN_EVENTS + " and "
                + MAX_EVENTS + ": " + maxEvents);
        }
        if (idleAfterTicks < 0L) {
            throw new IllegalArgumentException("idle_after_ticks must not be negative: " + idleAfterTicks);
        }
        Objects.requireNonNull(trackedFacilityKinds, "trackedFacilityKinds");
        LinkedHashSet<ResourceLocation> unique = new LinkedHashSet<>();
        for (ResourceLocation kind : trackedFacilityKinds) {
            if (kind == null) {
                throw new IllegalArgumentException("tracked_facility_kinds has a null id");
            }
            unique.add(kind);
        }
        trackedFacilityKinds = List.copyOf(unique);
        Objects.requireNonNull(categories, "categories");
        EnumMap<FacilityMemoryKind, Category> complete = new EnumMap<>(FacilityMemoryKind.class);
        for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
            Category category = categories.get(kind);
            complete.put(kind, category == null ? defaultCategory(kind) : category);
        }
        for (Map.Entry<FacilityMemoryKind, Category> entry : categories.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IllegalArgumentException("categories has a null entry");
            }
        }
        categories = Collections.unmodifiableMap(complete);
    }

    public static FacilityMemorySettings defaults() {
        List<ResourceLocation> tracked = List.of(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm"),
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture"),
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mine"),
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fish"),
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forestry"));
        EnumMap<FacilityMemoryKind, Category> categories = new EnumMap<>(FacilityMemoryKind.class);
        for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
            categories.put(kind, defaultCategory(kind));
        }
        return new FacilityMemorySettings(DEFAULT_MODE, DEFAULT_MAX_EVENTS, DEFAULT_IDLE_AFTER_TICKS,
            DEFAULT_GENTLE_LINK_HINTS, tracked, categories);
    }

    public static Category defaultCategory(FacilityMemoryKind kind) {
        return switch (kind) {
            case BUSY, IDLE, CUSTOM -> new Category(true, 2.0D, 1.0D, 200L);
            case INCIDENT -> new Category(true, 5.0D, 4.0D, 200L);
            case OUTPUT -> new Category(true, 3.0D, 3.0D, 200L);
            case STAFF -> new Category(true, 5.0D, 2.0D, 200L);
        };
    }

    public static FacilityMemorySettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Bumped on every reload so dependent reads know the tuning changed. */
    public static long revision() {
        return revision;
    }

    /** Restores the factory defaults with no diagnostics, for reload tests and clean shutdowns. */
    public static void reset() {
        current = defaults();
        diagnostics = List.of();
        revision++;
    }

    /** Installs one settings value directly, for tests and reload-free tooling. */
    public static void set(FacilityMemorySettings settings) {
        current = Objects.requireNonNull(settings, "settings");
        diagnostics = List.of();
        revision++;
    }

    public Category category(FacilityMemoryKind kind) {
        return categories.get(Objects.requireNonNull(kind, "kind"));
    }

    public long ttlTicks(FacilityMemoryKind kind) {
        return category(kind).ttlTicks();
    }

    public boolean tracks(ResourceLocation kind) {
        return kind != null && trackedFacilityKinds.contains(kind);
    }

    /** Replaces the active tuning from the data packs; invalid files keep the last valid settings. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        FacilityMemorySettings loaded = defaults();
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
                    throw new IllegalArgumentException("facility memory config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), DIAGNOSTIC_CODE, message));
                LogUtils.getLogger().warn("Invalid facility memory config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        revision++;
    }

    /** Parses one config object; omitted fields keep the factory defaults. */
    public static FacilityMemorySettings parse(String source, JsonObject json) {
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
        FacilityMemoryMode mode = json.has("mode")
            ? FacilityMemoryMode.parse(string(json.get("mode"), source + " mode"))
                .orElseThrow(() -> new IllegalArgumentException(source + " has unknown mode '"
                    + json.get("mode") + "'"))
            : DEFAULT_MODE;
        int maxEvents = json.has("max_events")
            ? integer(json.get("max_events"), source + " max_events") : DEFAULT_MAX_EVENTS;
        long idleAfterTicks = json.has("idle_after_ticks")
            ? longNumber(json.get("idle_after_ticks"), source + " idle_after_ticks") : DEFAULT_IDLE_AFTER_TICKS;
        boolean gentle = json.has("gentle_link_hints")
            ? bool(json.get("gentle_link_hints"), source + " gentle_link_hints") : DEFAULT_GENTLE_LINK_HINTS;
        List<ResourceLocation> tracked = json.has("tracked_facility_kinds")
            ? ids(json.get("tracked_facility_kinds"), source + " tracked_facility_kinds")
            : defaults().trackedFacilityKinds();
        EnumMap<FacilityMemoryKind, Category> categories = new EnumMap<>(FacilityMemoryKind.class);
        for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
            categories.put(kind, defaultCategory(kind));
        }
        if (json.has("categories")) {
            JsonElement element = json.get("categories");
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException(source + " categories must be a JSON object");
            }
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                FacilityMemoryKind kind = FacilityMemoryKind.parse(entry.getKey())
                    .orElseThrow(() -> new IllegalArgumentException(source + " has unknown category '"
                        + entry.getKey() + "'"));
                if (!entry.getValue().isJsonObject()) {
                    throw new IllegalArgumentException(source + " category " + entry.getKey()
                        + " must be a JSON object");
                }
                JsonObject object = entry.getValue().getAsJsonObject();
                for (String key : object.keySet()) {
                    if (!CATEGORY_KEYS.contains(key)) {
                        throw new IllegalArgumentException(source + " category " + entry.getKey()
                            + " has unknown key '" + key + "'");
                    }
                }
                Category base = defaultCategory(kind);
                boolean enabled = object.has("enabled")
                    ? bool(object.get("enabled"), source + " category " + entry.getKey() + " enabled") : base.enabled();
                double ttlDays = object.has("ttl_days")
                    ? decimal(object.get("ttl_days"), source + " category " + entry.getKey() + " ttl_days")
                    : base.ttlDays();
                double weight = object.has("weight")
                    ? decimal(object.get("weight"), source + " category " + entry.getKey() + " weight")
                    : base.weight();
                long merge = object.has("merge_window_ticks")
                    ? longNumber(object.get("merge_window_ticks"),
                        source + " category " + entry.getKey() + " merge_window_ticks")
                    : base.mergeWindowTicks();
                categories.put(kind, new Category(enabled, ttlDays, weight, merge));
            }
        }
        return new FacilityMemorySettings(mode, maxEvents, idleAfterTicks, gentle, tracked, categories);
    }

    private static String string(JsonElement element, String what) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(what + " must be a string");
        }
        return element.getAsString();
    }

    private static boolean bool(JsonElement element, String what) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(what + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static int integer(JsonElement element, String what) {
        if (!element.isJsonPrimitive()) {
            throw new IllegalArgumentException(what + " must be an integer");
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            throw new IllegalArgumentException(what + " must be an integer");
        }
        try {
            return primitive.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException(what + " must be an integer: " + element);
        }
    }

    private static long longNumber(JsonElement element, String what) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(what + " must be an integer");
        }
        try {
            return element.getAsJsonPrimitive().getAsBigDecimal().longValueExact();
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException(what + " must be an integer: " + element);
        }
    }

    private static double decimal(JsonElement element, String what) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(what + " must be a number");
        }
        return element.getAsDouble();
    }

    private static List<ResourceLocation> ids(JsonElement element, String what) {
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException(what + " must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        List<ResourceLocation> parsed = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            String raw = string(entry, what);
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id == null) {
                throw new IllegalArgumentException(what + " has an invalid id '" + raw + "'");
            }
            parsed.add(id);
        }
        return parsed;
    }
}
