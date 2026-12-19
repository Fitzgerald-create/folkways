package io.github.izakyl.folkways.core.leisure.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.trait.api.TraitCodec;
import io.github.izakyl.folkways.core.trait.api.TraitLine;
import io.github.izakyl.folkways.core.venue.api.VenueEvidenceRule;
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
 * Loads the reloadable leisure venue families from {@code data/<namespace>/folkways/leisure/<name>.json}. Every
 * threshold, evidence list, tag and weight lives in the data file; the code only supplies neutral parsing defaults
 * (no scan margin, no tags, no evidence, not a scenery source). Invalid files are skipped and reported as
 * diagnostics. Reloading drops both leisure and scenery caches so explicit scenery bridges are re-read on demand.
 */
public final class LeisureFamilies {

    public static final String FOLDER = "folkways/leisure";
    public static final String MOOD_ID = "mood";
    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "family", "implemented", "name", "tags",
        "scenery_source", "scan_margin", "evidence", "traits");

    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<ResourceLocation, LeisureVenueFamily> families = Map.of();
    private static volatile List<Diagnostic> diagnostics = List.of();
    private static volatile long version;

    private LeisureFamilies() {
    }

    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, LeisureVenueFamily> found = new LinkedHashMap<>();
        List<Diagnostic> issues = new ArrayList<>();
        String suffix = ".json";
        String configPath = FOLDER + "/" + LeisureSettings.CONFIG_ID + ".json";
        String moodPath = FOLDER + "/" + MOOD_ID + ".json";
        resources.listResources(FOLDER, path -> path.getPath().startsWith(FOLDER + "/")
            && path.getPath().endsWith(suffix) && !path.getPath().equals(configPath)
            && !path.getPath().equals(moodPath))
            .forEach((file, resource) -> {
                try {
                    ResourceLocation id = idOf(file);
                    try (var reader = resource.openAsReader()) {
                        JsonElement root = JsonParser.parseReader(reader);
                        if (!root.isJsonObject()) {
                            throw new IllegalArgumentException("leisure family must be a JSON object");
                        }
                        LeisureVenueFamily family = parse(id, root.getAsJsonObject());
                        if (found.putIfAbsent(id, family) != null) {
                            throw new IllegalArgumentException("duplicate leisure family " + id);
                        }
                    }
                } catch (Exception failure) {
                    String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                    issues.add(new Diagnostic(file.toString(), "invalid_leisure_family", message));
                    LogUtils.getLogger().warn("Invalid leisure family {}: {}", file, message);
                }
            });
        families = Map.copyOf(found);
        diagnostics = List.copyOf(issues);
        version++;
        LeisureField.invalidate();
        SceneryField.invalidate();
    }

    public static Optional<LeisureVenueFamily> of(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(families.get(id));
    }

    public static LeisureVenueFamily required(ResourceLocation id) {
        return of(id).orElseThrow(() -> new IllegalArgumentException("unknown leisure family " + id));
    }

    public static Map<ResourceLocation, LeisureVenueFamily> all() {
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
            throw new IllegalArgumentException("not a leisure family resource: " + file);
        }
        String name = path.substring(prefix.length(), path.length() - ".json".length());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("empty leisure family name: " + file);
        }
        return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
    }

    public static LeisureVenueFamily parse(ResourceLocation id, JsonObject json) {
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
        boolean scenerySource = json.has("scenery_source")
            && bool(json.get("scenery_source"), source + " scenery_source");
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
                evidence.add(VenueEvidenceRule.parse(source, rule.getAsJsonObject()));
            }
        }
        if (implemented) {
            if (evidence.isEmpty()) {
                throw new IllegalArgumentException(source + " implemented leisure venue needs evidence rules");
            }
            if (evidence.stream().noneMatch(VenueEvidenceRule::required)) {
                throw new IllegalArgumentException(source
                    + " implemented leisure venue needs a required evidence rule");
            }
        } else if (!evidence.isEmpty()) {
            throw new IllegalArgumentException(source + " unimplemented leisure venue must not declare evidence rules");
        }
        List<TraitLine> traits = List.of();
        if (json.has("traits")) {
            traits = TraitCodec.parseLines(json.get("traits"), source + " traits");
        }
        return new LeisureVenueFamily(id, name, implemented, tags, scenerySource, scanMargin, evidence, traits);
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
