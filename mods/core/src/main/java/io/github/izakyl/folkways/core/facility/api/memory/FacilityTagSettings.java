package io.github.izakyl.folkways.core.facility.api.memory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.base.ConfigLayers;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Reloadable W45 mapping from real facility memory events and real work activity ids to one activeTag state per
 * facility. The table is data only: it names no thresholds or weights, and the shipped defaults map only the five
 * production facilities' shipped text-library states. A tag with no real source simply never appears because no
 * event or activity maps to it at runtime; its preset text stays available for when a real source exists.
 */
public record FacilityTagSettings(Map<String, String> kindStates, Map<ResourceLocation, String> detailStates) {

    public static final String FOLDER = "folkways/facility_memory";
    public static final String CONFIG_ID = "tags";
    public static final int SCHEMA_VERSION = 1;
    public static final String DIAGNOSTIC_CODE = "invalid_facility_tag_config";

    private static final java.util.Set<String> ROOT_KEYS = java.util.Set.of("schema_version", "kind_states",
        "detail_states");

    /** A file the last reload skipped. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile FacilityTagSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile long revision = 0L;

    public FacilityTagSettings {
        Objects.requireNonNull(kindStates, "kindStates");
        Objects.requireNonNull(detailStates, "detailStates");
        for (Map.Entry<String, String> entry : kindStates.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IllegalArgumentException("kind_states has a null entry");
            }
            if (FacilityMemoryKind.parse(entry.getKey()).isEmpty()) {
                throw new IllegalArgumentException("kind_states names an unknown facility memory kind '"
                    + entry.getKey() + "'");
            }
            requireState(entry.getValue());
        }
        for (Map.Entry<ResourceLocation, String> entry : detailStates.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IllegalArgumentException("detail_states has a null entry");
            }
            requireState(entry.getValue());
        }
        kindStates = Map.copyOf(kindStates);
        detailStates = Map.copyOf(detailStates);
    }

    private static void requireState(String state) {
        if (!FacilityActiveTag.allStates().contains(state)) {
            throw new IllegalArgumentException("unknown facility active tag state '" + state + "'");
        }
    }

    public static FacilityTagSettings defaults() {
        Map<String, String> kinds = new LinkedHashMap<>();
        kinds.put("busy", "busy");
        kinds.put("idle", "idle");
        kinds.put("incident", "incident");
        kinds.put("staff", "staff_change");
        Map<ResourceLocation, String> details = new LinkedHashMap<>();
        details.put(id("planting"), "planting");
        details.put(id("harvesting"), "harvest");
        details.put(id("replanting"), "replanting");
        details.put(id("logging"), "logging");
        details.put(id("feed_low"), "feed_low");
        details.put(id("rich_vein"), "rich_vein");
        details.put(id("good_catch"), "good_catch");
        details.put(id("slow_catch"), "slow_catch");
        details.put(id("calf_boom"), "calf_boom");
        details.put(id("just_repaired"), "just_repaired");
        return new FacilityTagSettings(kinds, details);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path);
    }

    public static FacilityTagSettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    public static long revision() {
        return revision;
    }

    public static void reset() {
        current = defaults();
        diagnostics = List.of();
        revision++;
    }

    public static void set(FacilityTagSettings settings) {
        current = Objects.requireNonNull(settings, "settings");
        diagnostics = List.of();
        revision++;
    }

    /** The activeTag state a stored event maps to, from its detail id first and its kind second. */
    public java.util.Optional<String> stateForEvent(FacilityMemoryEvent event) {
        Objects.requireNonNull(event, "event");
        if (event.detail().isPresent()) {
            String detail = detailStates.get(event.detail().get());
            if (detail != null) {
                return java.util.Optional.of(detail);
            }
        }
        return java.util.Optional.ofNullable(kindStates.get(event.kind().id()));
    }

    /** The activeTag state a memory kind maps to without a detail id. */
    public java.util.Optional<String> stateForKind(FacilityMemoryKind kind) {
        Objects.requireNonNull(kind, "kind");
        return java.util.Optional.ofNullable(kindStates.get(kind.id()));
    }

    /** The activeTag state a real work activity (doing id) maps to; empty when the activity has no tag. */
    public java.util.Optional<String> stateForActivity(ResourceLocation doing) {
        if (doing == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.ofNullable(detailStates.get(doing));
    }

    /** Replaces the active mapping from the data packs; an invalid file keeps the previous mapping and reports it. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        FacilityTagSettings loaded = defaults();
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
                    throw new IllegalArgumentException("facility tag config must be a JSON object");
                }
                // A later file wins only where it names a key; what earlier files wrote stays otherwise.
                JsonObject candidate = ConfigLayers.over(layered, root.getAsJsonObject());
                loaded = parse(entry.getKey().toString(), candidate);
                layered = candidate;
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), DIAGNOSTIC_CODE, message));
                LogUtils.getLogger().warn("Invalid facility tag config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
        revision++;
    }

    /** Parses one mapping object; omitted fields keep the shipped mapping. */
    public static FacilityTagSettings parse(String source, JsonObject json) {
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
        FacilityTagSettings defaults = defaults();
        Map<String, String> kinds = json.has("kind_states")
            ? stringMap(json.get("kind_states"), source + " kind_states") : defaults.kindStates();
        Map<ResourceLocation, String> details = json.has("detail_states")
            ? idMap(json.get("detail_states"), source + " detail_states") : defaults.detailStates();
        return new FacilityTagSettings(kinds, details);
    }

    private static Map<String, String> stringMap(JsonElement element, String label) {
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException(label + " values must be strings");
            }
            map.put(entry.getKey(), entry.getValue().getAsString());
        }
        return map;
    }

    private static Map<ResourceLocation, String> idMap(JsonElement element, String label) {
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        Map<ResourceLocation, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException(label + " values must be strings");
            }
            ResourceLocation id = ResourceLocation.tryParse(entry.getKey());
            if (id == null) {
                throw new IllegalArgumentException(label + " has invalid id '" + entry.getKey() + "'");
            }
            if (map.put(id, entry.getValue().getAsString()) != null) {
                throw new IllegalArgumentException(label + " repeats id '" + entry.getKey() + "'");
            }
        }
        return map;
    }

    private static int integer(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value - Math.rint(value)) > 1.0E-9D) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        return (int) value;
    }
}
