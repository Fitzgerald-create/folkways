package io.github.izakyl.folkways.core.output.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Loads and reads the data-pack output profiles in {@code data/<namespace>/folkways/output/<name>.json}. */
public final class OutputProfiles {

    public static final String FOLDER = "folkways/output";
    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "rolls", "high_tier_chance", "entries");
    private static final Set<String> ENTRY_KEYS = Set.of("item", "weight", "count", "high_tier");
    private static final Set<String> COUNT_KEYS = Set.of("min", "max");

    /** A file the last reload skipped or an id it could not read. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    private static volatile Map<ResourceLocation, OutputProfile> profiles = Map.of();
    private static volatile List<Diagnostic> diagnostics = List.of();

    private OutputProfiles() {
    }

    /** Reads every output profile under the folder and replaces the loaded set; invalid files are reported. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, OutputProfile> found = new LinkedHashMap<>();
        List<Diagnostic> issues = new ArrayList<>();
        resources.listResources(FOLDER, path -> path.getPath().endsWith(".json")).forEach((file, resource) -> {
            ResourceLocation id;
            try {
                id = idOf(file);
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(file.toString(), "invalid_id", message));
                LogUtils.getLogger().warn("Invalid output profile id {}: {}", file, message);
                return;
            }
            try (var reader = resource.openAsReader()) {
                JsonElement root = JsonParser.parseReader(reader);
                if (!root.isJsonObject()) {
                    throw new IllegalArgumentException("output profile must be a JSON object");
                }
                found.put(id, parse(id, root.getAsJsonObject()));
            } catch (Exception failure) {
                String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                issues.add(new Diagnostic(file.toString(), "invalid_profile", message));
                LogUtils.getLogger().warn("Invalid output profile {}: {}", file, message);
            }
        });
        profiles = Map.copyOf(found);
        diagnostics = List.copyOf(issues);
    }

    public static Optional<OutputProfile> of(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(profiles.get(id));
    }

    public static OutputProfile required(ResourceLocation id) {
        return of(id).orElseThrow(() -> new IllegalArgumentException("unknown output profile " + id));
    }

    public static Map<ResourceLocation, OutputProfile> all() {
        return profiles;
    }

    /** Problems found by the last reload: skipped files and unreadable ids. */
    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    static ResourceLocation idOf(ResourceLocation file) {
        String path = file.getPath();
        String prefix = FOLDER + "/";
        if (!path.startsWith(prefix) || !path.endsWith(".json")) {
            throw new IllegalArgumentException("not an output profile resource: " + file);
        }
        String name = path.substring(prefix.length(), path.length() - ".json".length());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("empty output profile name: " + file);
        }
        return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
    }

    static OutputProfile parse(ResourceLocation id, JsonObject json) {
        requireOnly(json, ROOT_KEYS, "output profile " + id);
        int schema = json.has("schema_version")
            ? whole(json.get("schema_version"), "schema_version of " + id) : SCHEMA_VERSION;
        if (schema != SCHEMA_VERSION) {
            throw new IllegalArgumentException("output profile " + id + " has unsupported schema_version " + schema);
        }
        int rolls = json.has("rolls") ? whole(json.get("rolls"), "rolls") : 1;
        double chance = json.has("high_tier_chance")
            ? number(json.get("high_tier_chance"), "high_tier_chance") : 0.0D;
        if (!json.has("entries") || !json.get("entries").isJsonArray()) {
            throw new IllegalArgumentException("output profile " + id + " needs an entries array");
        }
        JsonArray array = json.getAsJsonArray("entries");
        List<OutputProfile.Entry> entries = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("output entry of " + id + " must be an object");
            }
            entries.add(entry(element.getAsJsonObject(), id));
        }
        return new OutputProfile(id, rolls, chance, entries);
    }

    private static OutputProfile.Entry entry(JsonObject json, ResourceLocation id) {
        requireOnly(json, ENTRY_KEYS, "output entry of " + id);
        if (!json.has("item")) {
            throw new IllegalArgumentException("output entry of " + id + " needs an item");
        }
        String itemName = string(json.get("item"), "item");
        ResourceLocation itemId = ResourceLocation.tryParse(itemName);
        if (itemId == null) {
            throw new IllegalArgumentException("invalid output item " + itemName + " in " + id);
        }
        Item item = BuiltInRegistries.ITEM.getOptional(itemId)
            .filter(found -> found != Items.AIR)
            .orElseThrow(() -> new IllegalArgumentException("unknown output item " + itemId + " in " + id));
        int weight = json.has("weight") ? whole(json.get("weight"), "weight") : 1;
        int minCount = 1;
        int maxCount = 1;
        if (json.has("count")) {
            JsonElement count = json.get("count");
            if (count.isJsonObject()) {
                JsonObject range = count.getAsJsonObject();
                requireOnly(range, COUNT_KEYS, "count of output entry in " + id);
                if (!range.has("min") || !range.has("max")) {
                    throw new IllegalArgumentException("count range in " + id + " needs min and max");
                }
                minCount = whole(range.get("min"), "count.min");
                maxCount = whole(range.get("max"), "count.max");
            } else if (count.isJsonPrimitive()) {
                minCount = whole(count, "count");
                maxCount = minCount;
            } else {
                throw new IllegalArgumentException("count in " + id + " must be a number or a min/max object");
            }
        }
        boolean highTier = json.has("high_tier") && bool(json.get("high_tier"), "high_tier");
        return new OutputProfile.Entry(item, weight, minCount, maxCount, highTier);
    }

    private static void requireOnly(JsonObject json, Set<String> allowed, String what) {
        for (String key : json.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException(what + " has unknown field '" + key + "'");
            }
        }
    }

    private static String string(JsonElement element, String field) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        return element.getAsString();
    }

    private static boolean bool(JsonElement element, String field) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(field + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static double number(JsonElement element, String field) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(field + " must be a number");
        }
        return element.getAsDouble();
    }

    private static int whole(JsonElement element, String field) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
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
