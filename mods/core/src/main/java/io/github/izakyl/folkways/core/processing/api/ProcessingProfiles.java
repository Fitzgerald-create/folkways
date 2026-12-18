package io.github.izakyl.folkways.core.processing.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.logging.LogUtils;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

/**
 * Loads the data-pack processing nodes in {@code data/<namespace>/folkways/processing/<name>.json}. Each file is one
 * work node for a facility type; invalid files are logged and skipped. A reload replaces the loaded set atomically.
 */
public final class ProcessingProfiles {

    public static final String FOLDER = "folkways/processing";
    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> WORK_KEYS = Set.of("schema_version", "facility", "work", "name", "station_tag",
        "fuel_block_tag", "stations_min", "fuel_blocks_min", "stores_min", "premium_chance_add", "classify_outputs",
        "recipes");
    private static final Set<String> RECIPE_KEYS = Set.of("id", "inputs", "fuel", "time_ticks", "output",
        "premium_chance_add", "skip_premium_inputs");
    private static final Set<String> SPEC_KEYS = Set.of("item", "tag", "count");
    private static final Set<String> OUTPUT_KEYS = Set.of("item", "count");

    /** A file the last reload skipped or an id it could not read. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<ResourceLocation, ProcessingWork> works = Map.of();
    private static volatile List<Diagnostic> diagnostics = List.of();

    private ProcessingProfiles() {
    }

    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, ProcessingWork> found = new LinkedHashMap<>();
        List<Diagnostic> issues = new ArrayList<>();
        var files = resources.listResources(FOLDER, path -> path.getPath().endsWith(".json"));
        List<ResourceLocation> ordered = new ArrayList<>(files.keySet());
        ordered.sort(Comparator.comparing(ResourceLocation::toString));
        for (ResourceLocation file : ordered) {
            ResourceLocation id;
            try {
                id = idOf(file);
            } catch (Exception failure) {
                String message = message(failure);
                issues.add(new Diagnostic(file.toString(), "invalid_id", message));
                LogUtils.getLogger().warn("Invalid processing work id {}: {}", file, message);
                continue;
            }
            try (var reader = files.get(file).openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("processing work must be a JSON object");
                }
                found.put(id, parse(id, root.getAsJsonObject()));
            } catch (Exception failure) {
                String message = message(failure);
                issues.add(new Diagnostic(file.toString(), "invalid_processing", message));
                LogUtils.getLogger().warn("Invalid processing work {}: {}", file, message);
            }
        }
        works = Map.copyOf(found);
        diagnostics = List.copyOf(issues);
    }

    private static String message(Exception failure) {
        return failure.getMessage() == null ? failure.toString() : failure.getMessage();
    }

    public static Optional<ProcessingWork> of(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(works.get(id));
    }

    public static Map<ResourceLocation, ProcessingWork> all() {
        return works;
    }

    /** Problems found by the last reload: skipped files and unreadable ids. */
    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Every node serving the facility type, ordered by node id for stable processing and card order. */
    public static List<ProcessingWork> forFacility(ResourceLocation facility) {
        Objects.requireNonNull(facility, "facility");
        List<ProcessingWork> matching = new ArrayList<>();
        for (ProcessingWork work : works.values()) {
            if (work.facility().equals(facility)) {
                matching.add(work);
            }
        }
        matching.sort(Comparator.comparing(work -> work.id().toString()));
        return List.copyOf(matching);
    }

    static ResourceLocation idOf(ResourceLocation file) {
        String path = file.getPath();
        String prefix = FOLDER + "/";
        if (!path.startsWith(prefix) || !path.endsWith(".json")) {
            throw new IllegalArgumentException("not a processing work resource: " + file);
        }
        String name = path.substring(prefix.length(), path.length() - ".json".length());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("empty processing work name: " + file);
        }
        return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
    }

    static ProcessingWork parse(ResourceLocation id, JsonObject json) {
        requireOnly(json, WORK_KEYS, "processing work " + id);
        int schema = json.has("schema_version") ? whole(json.get("schema_version"), "schema_version of " + id)
            : SCHEMA_VERSION;
        if (schema != SCHEMA_VERSION) {
            throw new IllegalArgumentException("processing work " + id + " has unsupported schema_version " + schema);
        }
        ResourceLocation facility = resource(json.get("facility"), "facility of " + id);
        ResourceLocation activity = resource(json.get("work"), "work of " + id);
        String name = string(json.get("name"), "name of " + id);
        TagKey<Block> stationTag = TagKey.create(Registries.BLOCK,
            resource(json.get("station_tag"), "station_tag of " + id));
        Optional<TagKey<Block>> fuelBlockTag = json.has("fuel_block_tag")
            ? Optional.of(TagKey.create(Registries.BLOCK,
                resource(json.get("fuel_block_tag"), "fuel_block_tag of " + id)))
            : Optional.empty();
        int stationsMin = json.has("stations_min") ? whole(json.get("stations_min"), "stations_min of " + id) : 1;
        int fuelBlocksMin = json.has("fuel_blocks_min")
            ? whole(json.get("fuel_blocks_min"), "fuel_blocks_min of " + id)
            : (fuelBlockTag.isPresent() ? 1 : 0);
        int storesMin = json.has("stores_min") ? whole(json.get("stores_min"), "stores_min of " + id) : 1;
        double premiumAdd = json.has("premium_chance_add")
            ? number(json.get("premium_chance_add"), "premium_chance_add of " + id) : 0.0D;
        boolean classify = json.has("classify_outputs") && bool(json.get("classify_outputs"),
            "classify_outputs of " + id);
        if (!json.has("recipes") || !json.get("recipes").isJsonArray()) {
            throw new IllegalArgumentException("processing work " + id + " needs a recipes array");
        }
        JsonArray array = json.getAsJsonArray("recipes");
        List<ProcessingRecipe> recipes = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("recipe of processing work " + id + " must be an object");
            }
            recipes.add(recipe(id, element.getAsJsonObject()));
        }
        return new ProcessingWork(id, facility, activity, name, stationTag, fuelBlockTag, stationsMin,
            fuelBlocksMin, storesMin, premiumAdd, classify, recipes);
    }

    private static ProcessingRecipe recipe(ResourceLocation workId, JsonObject json) {
        requireOnly(json, RECIPE_KEYS, "processing recipe of " + workId);
        ResourceLocation recipeId = recipeId(workId, string(json.get("id"), "recipe id of " + workId));
        if (!json.has("inputs") || !json.get("inputs").isJsonArray()) {
            throw new IllegalArgumentException("recipe " + recipeId + " needs an inputs array");
        }
        JsonArray inputArray = json.getAsJsonArray("inputs");
        List<ProcessingRecipe.Input> inputs = new ArrayList<>(inputArray.size());
        for (JsonElement element : inputArray) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("input of " + recipeId + " must be an object");
            }
            JsonObject input = element.getAsJsonObject();
            requireOnly(input, SPEC_KEYS, "input of " + recipeId);
            inputs.add(new ProcessingRecipe.Input(spec(input, "input of " + recipeId), count(input, recipeId)));
        }
        Optional<ProcessingRecipe.Fuel> fuel = Optional.empty();
        if (json.has("fuel")) {
            if (!json.get("fuel").isJsonObject()) {
                throw new IllegalArgumentException("fuel of " + recipeId + " must be an object");
            }
            JsonObject fuelJson = json.getAsJsonObject("fuel");
            requireOnly(fuelJson, SPEC_KEYS, "fuel of " + recipeId);
            fuel = Optional.of(new ProcessingRecipe.Fuel(spec(fuelJson, "fuel of " + recipeId),
                count(fuelJson, recipeId)));
        }
        if (!json.has("time_ticks")) {
            throw new IllegalArgumentException("recipe " + recipeId + " needs time_ticks");
        }
        int timeTicks = whole(json.get("time_ticks"), "time_ticks of " + recipeId);
        Optional<Item> outputItem = Optional.empty();
        int outputCount = 1;
        if (json.has("output")) {
            if (!json.get("output").isJsonObject()) {
                throw new IllegalArgumentException("output of " + recipeId + " must be an object");
            }
            JsonObject output = json.getAsJsonObject("output");
            requireOnly(output, OUTPUT_KEYS, "output of " + recipeId);
            if (!output.has("item")) {
                throw new IllegalArgumentException("output of " + recipeId + " needs an item");
            }
            ResourceLocation itemId = resource(output.get("item"), "output item of " + recipeId);
            Item item = BuiltInRegistries.ITEM.getOptional(itemId).filter(found -> found != Items.AIR)
                .orElseThrow(() -> new IllegalArgumentException("unknown output item " + itemId + " in " + recipeId));
            outputItem = Optional.of(item);
            outputCount = output.has("count") ? whole(output.get("count"), "output count of " + recipeId) : 1;
        }
        double premiumAdd = json.has("premium_chance_add")
            ? number(json.get("premium_chance_add"), "premium_chance_add of " + recipeId) : 0.0D;
        boolean skipPremium = json.has("skip_premium_inputs")
            && bool(json.get("skip_premium_inputs"), "skip_premium_inputs of " + recipeId);
        return new ProcessingRecipe(recipeId, inputs, fuel, timeTicks, outputItem, outputCount, premiumAdd,
            skipPremium);
    }

    private static ItemSpec spec(JsonObject json, String what) {
        boolean hasItem = json.has("item");
        boolean hasTag = json.has("tag");
        if (hasItem == hasTag) {
            throw new IllegalArgumentException(what + " needs exactly one of item or tag");
        }
        if (hasItem) {
            ResourceLocation itemId = resource(json.get("item"), what + " item");
            Item item = BuiltInRegistries.ITEM.getOptional(itemId).filter(found -> found != Items.AIR)
                .orElseThrow(() -> new IllegalArgumentException("unknown item " + itemId + " in " + what));
            return ItemSpec.of(item);
        }
        ResourceLocation tagId = resource(json.get("tag"), what + " tag");
        return ItemSpec.of(TagKey.create(Registries.ITEM, tagId));
    }

    private static int count(JsonObject json, ResourceLocation recipeId) {
        return json.has("count") ? whole(json.get("count"), "count of " + recipeId) : 1;
    }

    private static ResourceLocation recipeId(ResourceLocation workId, String text) {
        if (text.isBlank()) {
            throw new IllegalArgumentException("recipe id must not be blank");
        }
        String qualified = text.indexOf(':') >= 0 ? text : workId.getNamespace() + ":" + text;
        ResourceLocation id = ResourceLocation.tryParse(qualified);
        if (id == null) {
            throw new IllegalArgumentException("invalid recipe id " + text);
        }
        return id;
    }

    private static ResourceLocation resource(JsonElement element, String field) {
        String text = string(element, field);
        ResourceLocation id = ResourceLocation.tryParse(text);
        if (id == null) {
            throw new IllegalArgumentException("invalid resource location " + text + " for " + field);
        }
        return id;
    }

    private static void requireOnly(JsonObject json, Set<String> allowed, String what) {
        for (String key : json.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException(what + " has unknown field '" + key + "'");
            }
        }
    }

    private static String string(JsonElement element, String field) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        return element.getAsString();
    }

    private static boolean bool(JsonElement element, String field) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(field + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static double number(JsonElement element, String field) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(field + " must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(field + " must be finite");
        }
        return value;
    }

    private static int whole(JsonElement element, String field) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(field + " must be a whole number");
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        double value = primitive.getAsDouble();
        if (!Double.isFinite(value) || value != Math.rint(value)
                || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(field + " must be a whole number");
        }
        return (int) value;
    }
}
