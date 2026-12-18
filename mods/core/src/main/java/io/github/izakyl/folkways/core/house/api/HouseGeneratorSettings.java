package io.github.izakyl.folkways.core.house.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Loads the reloadable house generator unit catalog and weights from
 * {@code data/<namespace>/folkways/house_generator/config.json}. The shipped defaults are the most conservative
 * tier: every slot lists the minimal supported units, only the baseline unit carries weight and no tuning ratio
 * is assumed. A data pack may reload other whole-number weights to enable the remaining units.
 */
public record HouseGeneratorSettings(String style, Map<String, Map<String, Integer>> units) {

    public static final String FOLDER = "folkways/house_generator";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;

    public static final String STYLE_TIMBER = "timber";

    public static final List<String> SLOTS = List.of("roof", "wing", "porch", "facade", "detail");

    /** The minimal usable unit catalog per slot. A data pack may weight these; new ids need pattern support. */
    public static final Map<String, List<String>> SUPPORTED_UNITS = supportedUnits();

    public static final Map<String, String> BASELINE_UNITS = baselineUnits();

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "style", "units");
    private static final Set<String> UNIT_KEYS = Set.of("id", "weight");

    /** A file the last reload skipped. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile HouseGeneratorSettings current = defaults();
    private static volatile List<Diagnostic> diagnostics = List.of();

    public HouseGeneratorSettings {
        Objects.requireNonNull(style, "style");
        Objects.requireNonNull(units, "units");
        if (!STYLE_TIMBER.equals(style)) {
            throw new IllegalArgumentException("house generator prototype supports style '" + STYLE_TIMBER
                + "' only, got '" + style + "'");
        }
        for (String slot : units.keySet()) {
            if (!SLOTS.contains(slot)) {
                throw new IllegalArgumentException("unknown house generator slot '" + slot + "'");
            }
        }
        Map<String, Map<String, Integer>> canonical = new LinkedHashMap<>();
        for (String slot : SLOTS) {
            Map<String, Integer> given = units.get(slot);
            if (given == null) {
                throw new IllegalArgumentException("house generator slot '" + slot + "' is missing");
            }
            List<String> allowed = SUPPORTED_UNITS.get(slot);
            for (String unit : given.keySet()) {
                if (!allowed.contains(unit)) {
                    throw new IllegalArgumentException("unknown house generator unit '" + slot + "." + unit + "'");
                }
            }
            Map<String, Integer> weights = new LinkedHashMap<>();
            boolean weighted = false;
            for (String unit : allowed) {
                Integer weight = given.get(unit);
                int value = weight == null ? 0 : weight;
                if (value < 0) {
                    throw new IllegalArgumentException("house generator weight " + slot + "." + unit
                        + " must be zero or more: " + value);
                }
                weights.put(unit, value);
                weighted |= value > 0;
            }
            if (!weighted) {
                throw new IllegalArgumentException("house generator slot '" + slot
                    + "' needs at least one unit weighing more than 0");
            }
            canonical.put(slot, Collections.unmodifiableMap(weights));
        }
        units = Collections.unmodifiableMap(canonical);
    }

    /**
     * This configuration with the named slots forced to a single unit. Unknown slots and unsupported units are
     * ignored, so a caller can pass a picked selection without checking a pack's catalog first.
     */
    public HouseGeneratorSettings overridden(Map<String, String> overrides) {
        Objects.requireNonNull(overrides, "overrides");
        Map<String, Map<String, Integer>> next = new LinkedHashMap<>();
        for (String slot : SLOTS) {
            List<String> allowed = SUPPORTED_UNITS.get(slot);
            String override = overrides.get(slot);
            boolean forced = override != null && allowed.contains(override);
            Map<String, Integer> weights = new LinkedHashMap<>();
            for (String unit : allowed) {
                weights.put(unit, forced ? (unit.equals(override) ? 1 : 0)
                    : units.get(slot).getOrDefault(unit, 0));
            }
            next.put(slot, Collections.unmodifiableMap(weights));
        }
        return new HouseGeneratorSettings(style, next);
    }

    /** Stable fingerprint of the style and every slot's whole-number weights. */
    public String fingerprint() {
        StringBuilder text = new StringBuilder("style=").append(style).append('\n');
        for (String slot : SLOTS) {
            text.append(slot).append(':');
            for (String unit : SUPPORTED_UNITS.get(slot)) {
                text.append(unit).append('=').append(weight(slot, unit)).append(',');
            }
            text.append('\n');
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * The configuration that draws exactly the chosen unit in every slot. A frozen house keeps its selection
     * whatever weights a pack later loads; a style or selection with an unsupported entry has no such config.
     */
    public static java.util.Optional<HouseGeneratorSettings> forced(String style, Map<String, String> selection) {
        if (!STYLE_TIMBER.equals(style) || selection == null) {
            return java.util.Optional.empty();
        }
        Map<String, Map<String, Integer>> units = new LinkedHashMap<>();
        for (String slot : SLOTS) {
            String picked = selection.get(slot);
            if (picked == null || !SUPPORTED_UNITS.get(slot).contains(picked)) {
                return java.util.Optional.empty();
            }
            Map<String, Integer> weights = new LinkedHashMap<>();
            for (String unit : SUPPORTED_UNITS.get(slot)) {
                weights.put(unit, unit.equals(picked) ? 1 : 0);
            }
            units.put(slot, Collections.unmodifiableMap(weights));
        }
        return java.util.Optional.of(new HouseGeneratorSettings(style, units));
    }

    /** The conservative defaults used when no valid config file has loaded. */
    public static HouseGeneratorSettings defaults() {
        Map<String, Map<String, Integer>> defaults = new LinkedHashMap<>();
        for (String slot : SLOTS) {
            Map<String, Integer> weights = new LinkedHashMap<>();
            String baseline = BASELINE_UNITS.get(slot);
            for (String unit : SUPPORTED_UNITS.get(slot)) {
                weights.put(unit, unit.equals(baseline) ? 1 : 0);
            }
            defaults.put(slot, Collections.unmodifiableMap(weights));
        }
        return new HouseGeneratorSettings(STYLE_TIMBER, defaults);
    }

    public static HouseGeneratorSettings current() {
        return current;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Whole-number weight of one unit in one slot; an omitted unit weighs 0. */
    public int weight(String slot, String unit) {
        Map<String, Integer> weights = units.get(slot);
        if (weights == null) {
            return 0;
        }
        return weights.getOrDefault(unit, 0);
    }

    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        HouseGeneratorSettings loaded = defaults();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = "/" + CONFIG_ID + ".json";
        Map<ResourceLocation, Resource> files = new TreeMap<>();
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach(files::put);
        for (Map.Entry<ResourceLocation, Resource> entry : files.entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("house generator config must be a JSON object");
                }
                loaded = parse(entry.getKey().toString(), root.getAsJsonObject());
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(entry.getKey().toString(), "invalid_house_generator_config", message));
                LogUtils.getLogger().warn("Invalid house generator config {}: {}", entry.getKey(), message);
            }
        }
        current = loaded;
        diagnostics = List.copyOf(issues);
    }

    /** Parses one config object; omitted fields keep their conservative default. */
    public static HouseGeneratorSettings parse(String source, JsonObject json) {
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
        String style = json.has("style") ? text(json.get("style"), source + " style") : STYLE_TIMBER;
        HouseGeneratorSettings fallback = defaults();
        Map<String, Map<String, Integer>> units = new LinkedHashMap<>();
        for (String slot : SLOTS) {
            units.put(slot, new LinkedHashMap<>(fallback.units().get(slot)));
        }
        if (json.has("units")) {
            JsonElement element = json.get("units");
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException(source + " units must be a JSON object");
            }
            JsonObject slots = element.getAsJsonObject();
            for (String slot : slots.keySet()) {
                if (!SLOTS.contains(slot)) {
                    throw new IllegalArgumentException(source + " has unknown slot '" + slot + "'");
                }
            }
            for (String slot : SLOTS) {
                if (!slots.has(slot)) {
                    continue;
                }
                JsonElement slotElement = slots.get(slot);
                if (!slotElement.isJsonArray()) {
                    throw new IllegalArgumentException(source + " units." + slot + " must be a JSON array");
                }
                units.put(slot, parseSlot(source, slot, slotElement.getAsJsonArray()));
            }
        }
        return new HouseGeneratorSettings(style, units);
    }

    private static Map<String, Integer> parseSlot(String source, String slot, JsonArray entries) {
        Map<String, Integer> weights = new LinkedHashMap<>();
        for (String unit : SUPPORTED_UNITS.get(slot)) {
            weights.put(unit, 0);
        }
        Set<String> seen = new java.util.HashSet<>();
        for (JsonElement element : entries) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException(source + " units." + slot + " entries must be objects");
            }
            JsonObject entry = element.getAsJsonObject();
            for (String key : entry.keySet()) {
                if (!UNIT_KEYS.contains(key)) {
                    throw new IllegalArgumentException(source + " units." + slot + " has unknown key '" + key + "'");
                }
            }
            if (!entry.has("id") || !entry.has("weight")) {
                throw new IllegalArgumentException(source + " units." + slot + " entries need id and weight");
            }
            String id = text(entry.get("id"), source + " units." + slot + ".id");
            if (!SUPPORTED_UNITS.get(slot).contains(id)) {
                throw new IllegalArgumentException(source + " has unknown unit '" + slot + "." + id + "'");
            }
            if (!seen.add(id)) {
                throw new IllegalArgumentException(source + " repeats unit '" + slot + "." + id + "'");
            }
            int weight = integer(entry.get("weight"), source + " units." + slot + "." + id + ".weight");
            if (weight < 0) {
                throw new IllegalArgumentException(source + " units." + slot + "." + id
                    + " weight must be zero or more");
            }
            weights.put(id, weight);
        }
        return weights;
    }

    private static String text(JsonElement element, String label) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(label + " must be a string");
        }
        return element.getAsString();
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

    private static Map<String, List<String>> supportedUnits() {
        Map<String, List<String>> units = new LinkedHashMap<>();
        units.put("roof", List.of("gable", "hip", "shed", "flat"));
        units.put("wing", List.of("none", "left", "right"));
        units.put("porch", List.of("none", "canopy"));
        units.put("facade", List.of("plain", "trimmed"));
        units.put("detail", List.of("none", "chimney"));
        return Collections.unmodifiableMap(units);
    }

    private static Map<String, String> baselineUnits() {
        Map<String, String> units = new LinkedHashMap<>();
        units.put("roof", "gable");
        units.put("wing", "none");
        units.put("porch", "none");
        units.put("facade", "plain");
        units.put("detail", "none");
        return Collections.unmodifiableMap(units);
    }
}
