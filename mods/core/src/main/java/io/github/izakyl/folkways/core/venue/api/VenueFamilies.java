package io.github.izakyl.folkways.core.venue.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.trait.api.TraitCodec;
import io.github.izakyl.folkways.core.trait.api.TraitLine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Loads the reloadable scenic venue families from {@code data/<namespace>/folkways/venue/<name>.json}. Every
 * threshold, evidence list, tag and score weight lives in the data file; the code only supplies neutral parsing
 * defaults (no scan margin, no tags, no evidence). Invalid files are skipped and reported as diagnostics.
 */
public final class VenueFamilies {

    public static final String FOLDER = "folkways/venue";
    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "family", "implemented", "name", "tags",
        "scan_margin", "evidence", "traits");
    private static final Set<String> RULE_KEYS = Set.of("id", "name", "kind", "match", "at_least", "weight",
        "required");

    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<ResourceLocation, VenueFamily> families = Map.of();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile long version;

    private VenueFamilies() {
    }

    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, VenueFamily> found = new LinkedHashMap<>();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = ".json";
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix)).forEach((file, resource) -> {
                try {
                    ResourceLocation id = idOf(file);
                    try (var reader = resource.openAsReader()) {
                        JsonElement root = JsonParser.parseReader(reader);
                        if (!root.isJsonObject()) {
                            throw new IllegalArgumentException("venue family must be a JSON object");
                        }
                        VenueFamily family = parse(id, root.getAsJsonObject());
                        if (found.putIfAbsent(id, family) != null) {
                            throw new IllegalArgumentException("duplicate venue family " + id);
                        }
                    }
                } catch (Exception failure) {
                    String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                    issues.add(new Diagnostic(file.toString(), "invalid_venue_family", message));
                    LogUtils.getLogger().warn("Invalid venue family {}: {}", file, message);
                }
            });
        families = Map.copyOf(found);
        diagnostics = List.copyOf(issues);
        version++;
        SceneryField.invalidate();
    }

    public static Optional<VenueFamily> of(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(families.get(id));
    }

    public static VenueFamily required(ResourceLocation id) {
        return of(id).orElseThrow(() -> new IllegalArgumentException("unknown venue family " + id));
    }

    public static Map<ResourceLocation, VenueFamily> all() {
        return families;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    public static long version() {
        return version;
    }

    static ResourceLocation idOf(ResourceLocation file) {
        String path = file.getPath();
        String prefix = FOLDER + "/";
        if (!path.startsWith(prefix) || !path.endsWith(".json")) {
            throw new IllegalArgumentException("not a venue family resource: " + file);
        }
        String name = path.substring(prefix.length(), path.length() - ".json".length());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("empty venue family name: " + file);
        }
        return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
    }

    public static VenueFamily parse(ResourceLocation id, JsonObject json) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(json, "json");
        String source = id.toString();
        for (String key : json.keySet()) {
            if (!ROOT_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key '" + key + "'");
            }
        }
        if (json.has("schema_version") && integer(json.get("schema_version"), source + " schema_version")
                != SCHEMA_VERSION) {
            throw new IllegalArgumentException(source + " supports schema_version " + SCHEMA_VERSION + " only");
        }
        if (!json.has("family")) {
            throw new IllegalArgumentException(source + " needs a family id");
        }
        if (!id.equals(ResourceLocation.parse(string(json.get("family"), source + " family")))) {
            throw new IllegalArgumentException(source + " family must match " + id);
        }
        boolean implemented = json.has("implemented") && bool(json.get("implemented"), source + " implemented");
        String name = string(json.get("name"), source + " name");
        Set<ResourceLocation> tags = new LinkedHashSet<>();
        if (json.has("tags")) {
            JsonElement element = json.get("tags");
            if (!element.isJsonArray()) {
                throw new IllegalArgumentException(source + " tags must be an array");
            }
            for (JsonElement tag : element.getAsJsonArray()) {
                tags.add(ResourceLocation.parse(string(tag, source + " tags")));
            }
        }
        int scanMargin = json.has("scan_margin") ? integer(json.get("scan_margin"), source + " scan_margin") : 0;
        List<VenueEvidenceRule> evidence = new ArrayList<>();
        if (json.has("evidence")) {
            JsonElement element = json.get("evidence");
            if (!element.isJsonArray()) {
                throw new IllegalArgumentException(source + " evidence must be an array");
            }
            JsonArray rules = element.getAsJsonArray();
            for (JsonElement rule : rules) {
                if (!rule.isJsonObject()) {
                    throw new IllegalArgumentException(source + " evidence rules must be objects");
                }
                evidence.add(rule(source, rule.getAsJsonObject()));
            }
        }
        if (implemented) {
            if (evidence.isEmpty()) {
                throw new IllegalArgumentException(source + " implemented venue needs evidence rules");
            }
            if (evidence.stream().noneMatch(VenueEvidenceRule::required)) {
                throw new IllegalArgumentException(source + " implemented venue needs a required evidence rule");
            }
        } else if (!evidence.isEmpty()) {
            throw new IllegalArgumentException(source + " unimplemented venue must not declare evidence rules");
        }
        List<TraitLine> traits = List.of();
        if (json.has("traits")) {
            traits = TraitCodec.parseLines(json.get("traits"), source + " traits");
        }
        return new VenueFamily(id, name, implemented, tags, scanMargin, evidence, traits);
    }

    private static VenueEvidenceRule rule(String source, JsonObject json) {
        for (String key : json.keySet()) {
            if (!RULE_KEYS.contains(key)) {
                throw new IllegalArgumentException(source + " evidence has unknown key '" + key + "'");
            }
        }
        String id = string(json.get("id"), source + " evidence id");
        String name = string(json.get("name"), source + " evidence " + id + " name");
        String kindName = string(json.get("kind"), source + " evidence " + id + " kind");
        VenueEvidenceRule.Kind kind = switch (kindName) {
            case "block" -> VenueEvidenceRule.Kind.BLOCK;
            case "entity" -> VenueEvidenceRule.Kind.ENTITY;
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
