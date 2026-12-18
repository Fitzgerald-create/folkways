package io.github.izakyl.folkways.core.trait.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strict reloadable JSON codec for generic trait lines. Every threshold, metric name and effect weight comes from
 * the data file; the codec only validates shape and supplies neutral defaults (stack false, no effects).
 */
public final class TraitCodec {

    private static final Set<String> LINE_KEYS = Set.of("id", "name", "stack", "levels");
    private static final Set<String> LEVEL_KEYS = Set.of("tier", "name", "condition", "effects");
    private static final Set<String> THRESHOLD_KEYS = Set.of("metric", "name", "at_least");

    private TraitCodec() {
    }

    public static List<TraitLine> parseLines(JsonElement element, String source) {
        if (element == null || !element.isJsonArray()) {
            throw new IllegalArgumentException(source + " must be an array");
        }
        List<TraitLine> lines = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonElement child : element.getAsJsonArray()) {
            if (!child.isJsonObject()) {
                throw new IllegalArgumentException(source + " entries must be objects");
            }
            TraitLine line = parseLine(child.getAsJsonObject(), source);
            if (!ids.add(line.id())) {
                throw new IllegalArgumentException(source + " repeats trait line " + line.id());
            }
            lines.add(line);
        }
        return List.copyOf(lines);
    }

    public static TraitLine parseLine(JsonObject json, String source) {
        for (String key : json.keySet()) {
            if (!LINE_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " trait line has unknown key '" + key + "'");
            }
        }
        String id = string(json.get("id"), source + " trait line id");
        String name = string(json.get("name"), source + " trait line " + id + " name");
        boolean stack = json.has("stack") && bool(json.get("stack"), source + " trait line " + id + " stack");
        JsonElement levelsElement = json.get("levels");
        if (levelsElement == null || !levelsElement.isJsonArray()) {
            throw new IllegalArgumentException(source + " trait line " + id + " needs a levels array");
        }
        JsonArray levelsArray = levelsElement.getAsJsonArray();
        if (levelsArray.isEmpty()) {
            throw new IllegalArgumentException(source + " trait line " + id + " needs at least one level");
        }
        List<TraitLevel> levels = new ArrayList<>();
        for (JsonElement child : levelsArray) {
            if (!child.isJsonObject()) {
                throw new IllegalArgumentException(source + " trait line " + id + " levels must be objects");
            }
            levels.add(level(child.getAsJsonObject(), source + " trait line " + id));
        }
        return new TraitLine(id, name, stack, levels);
    }

    private static TraitLevel level(JsonObject json, String source) {
        for (String key : json.keySet()) {
            if (!LEVEL_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " level has unknown key '" + key + "'");
            }
        }
        int tier = integer(json.get("tier"), source + " level tier");
        String name = string(json.get("name"), source + " level " + tier + " name");
        if (!json.has("condition")) {
            throw new IllegalArgumentException(source + " level " + tier + " needs a condition");
        }
        TraitCondition condition = parseCondition(json.get("condition"), source + " level " + tier + " condition");
        Map<String, Double> effects = new LinkedHashMap<>();
        if (json.has("effects")) {
            JsonElement element = json.get("effects");
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException(source + " level " + tier + " effects must be an object");
            }
            for (Map.Entry<String, JsonElement> effect : element.getAsJsonObject().entrySet()) {
                if (effect.getKey().isBlank()) {
                    throw new IllegalArgumentException(source + " level " + tier + " has a blank effect key");
                }
                effects.put(effect.getKey(), number(effect.getValue(), source + " level " + tier + " effect "
                    + effect.getKey()));
            }
        }
        return new TraitLevel(tier, name, condition, effects);
    }

    public static TraitCondition parseCondition(JsonElement element, String source) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException(source + " must be an object");
        }
        JsonObject json = element.getAsJsonObject();
        if (json.has("all") || json.has("any")) {
            if (json.keySet().size() != 1) {
                throw new IllegalArgumentException(source + " must hold exactly one of all or any");
            }
            boolean all = json.has("all");
            JsonElement list = json.get(all ? "all" : "any");
            if (!list.isJsonArray() || list.getAsJsonArray().isEmpty()) {
                throw new IllegalArgumentException(source + " needs a non-empty condition array");
            }
            List<TraitCondition> children = new ArrayList<>();
            for (JsonElement child : list.getAsJsonArray()) {
                children.add(parseCondition(child, source));
            }
            return all ? new TraitCondition.All(children) : new TraitCondition.Any(children);
        }
        for (String key : json.keySet()) {
            if (!THRESHOLD_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key '" + key + "'");
            }
        }
        for (String key : THRESHOLD_KEYS) {
            if (!json.has(key)) {
                throw new IllegalArgumentException(source + " needs " + key);
            }
        }
        String metric = string(json.get("metric"), source + " metric");
        String name = string(json.get("name"), source + " name");
        double atLeast = number(json.get("at_least"), source + " at_least");
        return new TraitCondition.AtLeast(metric, name, atLeast);
    }

    private static String string(JsonElement element, String label) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(label + " must be a string");
        }
        String value = element.getAsString();
        if (value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }

    private static boolean bool(JsonElement element, String label) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(label + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static double number(JsonElement element, String label) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(label + " must be finite");
        }
        return value;
    }

    private static int integer(JsonElement element, String label) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value - Math.rint(value)) > 1.0E-9D) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        return (int) value;
    }
}
