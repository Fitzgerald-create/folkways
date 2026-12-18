package io.github.izakyl.folkways.vanilla.pasture;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Data-driven nursery-pen tuning, loaded from {@code data/<namespace>/folkways/pasture/config.json} and reloaded
 * with the server's data packs. The two values are {@code pasture.calf.growth_multiplier} (greater than one) and
 * {@code pasture.calf.auto_move_adults}.
 */
final class PastureNurseryConfig {

    static final String FOLDER = "folkways/pasture";
    static final int SCHEMA_VERSION = 1;

    private static final ResourceLocation RESOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", FOLDER + "/config.json");

    private static final Set<String> ROOT_KEYS = Set.of("schema_version", "calf");
    private static final Set<String> CALF_KEYS = Set.of("growth_multiplier", "auto_move_adults");

    record Config(double growthMultiplier, boolean autoMoveAdults) {

        static final Config DEFAULT = new Config(1.5D, true);

        Config {
            if (!Double.isFinite(growthMultiplier) || growthMultiplier <= 1.0D) {
                throw new IllegalArgumentException("growth_multiplier must be finite and greater than 1");
            }
        }
    }

    private static volatile Config current = Config.DEFAULT;

    private PastureNurseryConfig() {
    }

    static Config current() {
        return current;
    }

    static void set(Config config) {
        current = java.util.Objects.requireNonNull(config, "config");
    }

    static void reset() {
        current = Config.DEFAULT;
    }

    static double growthMultiplier() {
        return current.growthMultiplier();
    }

    static boolean autoMoveAdults() {
        return current.autoMoveAdults();
    }

    static void reload(ResourceManager resources) {
        var found = resources.getResource(RESOURCE);
        if (found.isEmpty()) {
            current = Config.DEFAULT;
            return;
        }
        try (var reader = found.get().openAsReader()) {
            JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonObject()) {
                throw new IllegalArgumentException("pasture config must be a JSON object");
            }
            set(parse(root.getAsJsonObject()));
        } catch (Exception failure) {
            String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
            LogUtils.getLogger().warn("Invalid pasture config {}: {}; using defaults", RESOURCE, message);
            current = Config.DEFAULT;
        }
    }

    static Config parse(JsonObject json) {
        allowOnly(json, ROOT_KEYS, "pasture config");
        int schema = json.has("schema_version")
            ? (int) number(json.get("schema_version"), "schema_version") : SCHEMA_VERSION;
        if (schema != SCHEMA_VERSION) {
            throw new IllegalArgumentException("pasture config has unsupported schema_version " + schema);
        }
        JsonElement calfElement = json.get("calf");
        if (calfElement == null || !calfElement.isJsonObject()) {
            throw new IllegalArgumentException("pasture config needs a calf object");
        }
        JsonObject calf = calfElement.getAsJsonObject();
        allowOnly(calf, CALF_KEYS, "pasture config calf");
        double multiplier = number(calf.get("growth_multiplier"), "calf.growth_multiplier");
        boolean autoMove = bool(calf.get("auto_move_adults"), "calf.auto_move_adults");
        return new Config(multiplier, autoMove);
    }

    private static void allowOnly(JsonObject json, Set<String> keys, String source) {
        for (String key : json.keySet()) {
            if (!keys.contains(key)) {
                throw new IllegalArgumentException(source + " has unknown key " + key);
            }
        }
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

    private static boolean bool(JsonElement element, String what) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(what + " must be a boolean");
        }
        return element.getAsBoolean();
    }
}
