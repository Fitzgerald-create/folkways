package io.github.izakyl.folkways.core.feed.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/** Loads {@code data/<namespace>/folkways/feed/*.json}: diet profiles and the reserved config.json. */
public final class FeedProfiles {

    public static final String FOLDER = "folkways/feed";
    public static final String CONFIG_ID = "config";
    public static final int SCHEMA_VERSION = 1;
    private static final Set<String> DIET_KEYS = Set.of("schema_version", "animal", "fallback", "feeds",
        "daily_demand");
    private static final Set<String> CONFIG_KEYS = Set.of("schema_version", "delivery_coefficients",
        "shortage_output_floor", "forage");
    private static final Set<String> TIER_KEYS = Set.of("min_grazing_cells_per_head", "coefficient");
    private static final Set<String> FORAGE_KEYS = Set.of("capacity_per_cell", "regrowth_per_cell_per_day");

    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<ResourceLocation, DietProfile> byId = Map.of();
    private static volatile Map<ResourceLocation, DietProfile> byAnimal = Map.of();
    private static volatile Optional<DietProfile> fallback = Optional.empty();
    private static volatile FeedConfig config = FeedConfig.DEFAULT;
    private static volatile List<Diagnostic> diagnostics = List.of();

    private FeedProfiles() {
    }

    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, DietProfile> found = new LinkedHashMap<>();
        Map<ResourceLocation, DietProfile> animals = new LinkedHashMap<>();
        Optional<DietProfile> fallbackDiet = Optional.empty();
        FeedConfig loadedConfig = FeedConfig.DEFAULT;
        List<Diagnostic> issues = new ArrayList<>();
        var files = resources.listResources(FOLDER, path -> path.getPath().endsWith(".json"));
        for (var entry : files.entrySet()) {
            ResourceLocation file = entry.getKey();
            try {
                String name = nameOf(file);
                try (var reader = entry.getValue().openAsReader()) {
                    JsonElement root = JsonParser.parseReader(reader);
                    if (!root.isJsonObject()) {
                        throw new IllegalArgumentException("feed resource must be a JSON object");
                    }
                    if (name.equals(CONFIG_ID)) {
                        loadedConfig = parseConfig(file.toString(), root.getAsJsonObject());
                    } else {
                        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
                        DietProfile diet = parseDiet(id, root.getAsJsonObject());
                        if (found.putIfAbsent(id, diet) != null) {
                            throw new IllegalArgumentException("duplicate feed profile " + id);
                        }
                        if (diet.fallback()) {
                            if (fallbackDiet.isPresent()) {
                                throw new IllegalArgumentException("more than one fallback diet profile");
                            }
                            fallbackDiet = Optional.of(diet);
                        } else {
                            ResourceLocation animal = diet.animal().orElseThrow();
                            if (animals.putIfAbsent(animal, diet) != null) {
                                throw new IllegalArgumentException("duplicate diet for animal " + animal);
                            }
                        }
                    }
                }
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(file.toString(), "invalid_feed", message));
                LogUtils.getLogger().warn("Invalid feed resource {}: {}", file, message);
            }
        }
        byId = Map.copyOf(found);
        byAnimal = Map.copyOf(animals);
        fallback = fallbackDiet;
        config = loadedConfig;
        diagnostics = List.copyOf(issues);
    }

    public static Optional<DietProfile> profile(ResourceLocation id) {
        return Optional.ofNullable(byId.get(Objects.requireNonNull(id, "id")));
    }

    /** Every loaded diet profile by its file id. */
    public static Map<ResourceLocation, DietProfile> all() {
        return byId;
    }

    public static Optional<DietProfile> dietFor(ResourceLocation animal) {
        Objects.requireNonNull(animal, "animal");
        return Optional.ofNullable(byAnimal.get(animal)).or(() -> fallback);
    }

    public static Optional<DietProfile> fallback() {
        return fallback;
    }

    public static FeedConfig config() {
        return config;
    }

    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    static DietProfile parseDiet(ResourceLocation id, JsonObject json) {
        allowOnly(json, DIET_KEYS, "diet profile " + id);
        schema(json, "diet profile " + id);
        Optional<ResourceLocation> animal = json.has("animal")
            ? Optional.of(ResourceLocation.parse(text(json.get("animal"), "animal of " + id)))
            : Optional.empty();
        boolean fallback = json.has("fallback") && bool(json.get("fallback"), "fallback of " + id);
        if (animal.isEmpty() == !fallback) {
            throw new IllegalArgumentException("diet profile " + id + " needs exactly one of animal or fallback true");
        }
        JsonElement feedsElement = json.get("feeds");
        if (feedsElement == null || !feedsElement.isJsonArray()) {
            throw new IllegalArgumentException("diet profile " + id + " needs a feeds array");
        }
        JsonArray array = feedsElement.getAsJsonArray();
        if (array.isEmpty() || array.size() > 16) {
            throw new IllegalArgumentException("diet profile " + id + " needs 1 to 16 feed selectors");
        }
        List<FeedSelector> feeds = new ArrayList<>();
        for (JsonElement element : array) {
            feeds.add(FeedSelector.parse(text(element, "feed selector of " + id)));
        }
        double demand = number(json.get("daily_demand"), "daily_demand of " + id);
        return new DietProfile(id, animal, fallback, feeds, demand);
    }

    static FeedConfig parseConfig(String source, JsonObject json) {
        allowOnly(json, CONFIG_KEYS, source);
        schema(json, source);
        JsonElement tiersElement = json.get("delivery_coefficients");
        if (tiersElement == null || !tiersElement.isJsonArray()) {
            throw new IllegalArgumentException(source + " needs a delivery_coefficients array");
        }
        JsonArray array = tiersElement.getAsJsonArray();
        if (array.isEmpty() || array.size() > 32) {
            throw new IllegalArgumentException(source + " needs 1 to 32 grazing tiers");
        }
        List<FeedConfig.Tier> tiers = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException(source + " has a non-object grazing tier");
            }
            JsonObject tier = element.getAsJsonObject();
            allowOnly(tier, TIER_KEYS, source + " grazing tier");
            tiers.add(new FeedConfig.Tier(
                number(tier.get("min_grazing_cells_per_head"), "min_grazing_cells_per_head of " + source),
                number(tier.get("coefficient"), "coefficient of " + source)));
        }
        double floor = number(json.get("shortage_output_floor"), "shortage_output_floor of " + source);
        FeedConfig.Forage forage = FeedConfig.Forage.DEFAULT;
        JsonElement forageElement = json.get("forage");
        if (forageElement != null) {
            if (!forageElement.isJsonObject()) {
                throw new IllegalArgumentException(source + " forage must be an object");
            }
            JsonObject forageJson = forageElement.getAsJsonObject();
            allowOnly(forageJson, FORAGE_KEYS, source + " forage");
            forage = new FeedConfig.Forage(
                number(forageJson.get("capacity_per_cell"), "capacity_per_cell of " + source),
                number(forageJson.get("regrowth_per_cell_per_day"), "regrowth_per_cell_per_day of " + source));
        }
        return new FeedConfig(tiers, floor, forage);
    }

    private static String nameOf(ResourceLocation file) {
        String path = file.getPath();
        String prefix = FOLDER + "/";
        if (!path.startsWith(prefix) || !path.endsWith(".json")) {
            throw new IllegalArgumentException("not a feed resource: " + file);
        }
        String name = path.substring(prefix.length(), path.length() - ".json".length());
        if (name.isEmpty() || name.contains("/")) {
            throw new IllegalArgumentException("feed resources must sit directly under " + FOLDER + ": " + file);
        }
        return name;
    }

    private static void schema(JsonObject json, String source) {
        int schema = json.has("schema_version")
            ? (int) number(json.get("schema_version"), "schema_version of " + source)
            : SCHEMA_VERSION;
        if (schema != SCHEMA_VERSION) {
            throw new IllegalArgumentException(source + " has unsupported schema_version " + schema);
        }
    }

    private static void allowOnly(JsonObject json, Set<String> keys, String source) {
        for (String key : json.keySet()) {
            if (!keys.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key " + key);
            }
        }
    }

    private static String text(JsonElement element, String what) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(what + " must be a string");
        }
        String value = element.getAsString();
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be blank");
        }
        return value;
    }

    private static boolean bool(JsonElement element, String what) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(what + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static double number(JsonElement element, String what) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(what + " must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be finite");
        }
        return value;
    }
}
