package io.github.izakyl.folkways.core.venue.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * One read-only world evidence rule of a venue family, loaded from the data-pack venue or leisure config. The world
 * scanner counts matching blocks or entities and satisfies the rule once the configured threshold is reached.
 */
public record VenueEvidenceRule(String id, String name, Kind kind, List<ResourceLocation> matches, int atLeast,
        double weight, boolean required) {

    private static final Set<String> KEYS = Set.of("id", "name", "kind", "match", "at_least", "weight", "required");

    public enum Kind {
        BLOCK,
        ENTITY
    }

    public VenueEvidenceRule {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("venue evidence id must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("venue evidence " + id + " needs a name");
        }
        Objects.requireNonNull(kind, "kind");
        if (matches == null || matches.isEmpty()) {
            throw new IllegalArgumentException("venue evidence " + id + " must match at least one id");
        }
        matches = List.copyOf(matches);
        if (matches.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("venue evidence " + id + " has a null match");
        }
        if (atLeast < 1) {
            throw new IllegalArgumentException("venue evidence " + id + " at_least must be at least 1: " + atLeast);
        }
        if (!Double.isFinite(weight) || weight < 0.0D) {
            throw new IllegalArgumentException("venue evidence " + id + " weight must be a non-negative finite number: "
                + weight);
        }
    }

    /** Strictly parses one evidence rule object from a venue or leisure family config. */
    public static VenueEvidenceRule parse(String source, JsonObject json) {
        for (String key : json.keySet()) {
            if (!KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " evidence has unknown key '" + key + "'");
            }
        }
        String id = string(json.get("id"), source + " evidence id");
        String name = string(json.get("name"), source + " evidence " + id + " name");
        String kindName = string(json.get("kind"), source + " evidence " + id + " kind");
        Kind kind = switch (kindName) {
            case "block" -> Kind.BLOCK;
            case "entity" -> Kind.ENTITY;
            default -> throw new IllegalArgumentException(source + " evidence " + id + " has unknown kind '"
                + kindName + "'");
        };
        JsonElement matchesElement = json.get("match");
        if (matchesElement == null || !matchesElement.isJsonArray()) {
            throw new IllegalArgumentException(source + " evidence " + id + " needs a match array");
        }
        List<ResourceLocation> matches = new ArrayList<>();
        for (JsonElement match : matchesElement.getAsJsonArray()) {
            matches.add(ResourceLocation.parse(string(match, source + " evidence " + id + " match")));
        }
        if (!json.has("at_least") || !json.has("weight")) {
            throw new IllegalArgumentException(source + " evidence " + id + " needs at_least and weight");
        }
        int atLeast = integer(json.get("at_least"), source + " evidence " + id + " at_least");
        double weight = number(json.get("weight"), source + " evidence " + id + " weight");
        boolean required = json.has("required") && bool(json.get("required"), source + " evidence " + id
            + " required");
        return new VenueEvidenceRule(id, name, kind, matches, atLeast, weight, required);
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
        return element.getAsDouble();
    }

    private static int integer(JsonElement element, String label) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        double value = element.getAsDouble();
        if (Math.abs(value - Math.rint(value)) > 1.0E-9D) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        return (int) value;
    }
}
