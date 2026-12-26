package io.github.izakyl.folkways.core.build.district.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What the server tells of the states an explicit subarea may be given, read from the reply of the
 * {@code subarea_states} question. The candidates and their labels all come from the server; nothing is named here.
 */
final class DistrictStates {

    private DistrictStates() {
    }

    /** One state a subarea may be given, as the server lists it. */
    record Candidate(String id, String label, Optional<String> icon, Optional<String> role, boolean build,
            boolean files, Optional<String> structure, int minCells, int maxCells, boolean autoSplit,
            boolean current, boolean disabled, String reason) {
    }

    /** An active shed's daily premium seed quota as the server reports it. */
    record Shed(boolean active, int used, int cap) {
    }

    /** One subarea's own scenery value and the points it adds to its farm's area scenery. */
    record Scenery(double own, double farmBonus) {

        Scenery {
            own = finiteNonNegative(own);
            farmBonus = finiteNonNegative(farmBonus);
        }

        private static double finiteNonNegative(double value) {
            return Double.isFinite(value) && value > 0.0D ? value : 0.0D;
        }
    }

    /**
     * The states of one explicit subarea: its area, whether it is under construction, its target state, its read-only
     * current form and the candidates.
     */
    record Menu(boolean applied, String reason, String subarea, int area, boolean underConstruction,
            Optional<String> state, List<Candidate> states, Optional<String> currentStyle,
            Optional<String> currentStyleLabel, boolean missingStructure, boolean stale,
            boolean replacesStructure, Optional<DistrictData.CropPlan> cropPlan,
            List<DistrictData.Trait> traits, int locked, Optional<String> next, Optional<Shed> shed,
            Optional<Scenery> scenery, List<DistrictData.Effect> effects) {

        public Menu {
            traits = traits == null ? List.of() : List.copyOf(traits);
            next = next == null ? Optional.empty() : next;
            shed = shed == null ? Optional.empty() : shed;
            scenery = scenery == null ? Optional.empty() : scenery;
            effects = effects == null ? List.of() : List.copyOf(effects);
        }

        static Menu refused(String reason) {
            return new Menu(false, reason, "", 0, false, Optional.empty(), List.of(),
                Optional.empty(), Optional.empty(), false, false, false, Optional.empty(), List.of(), 0,
                Optional.empty(), Optional.empty(), Optional.empty(), List.of());
        }
    }

    static Menu menu(JsonObject reply) {
        if (!reply.has("applied") || !reply.get("applied").getAsBoolean()) {
            return Menu.refused(string(reply, "reason", "refused"));
        }
        List<Candidate> states = new ArrayList<>();
        JsonElement array = reply.get("states");
        if (array != null && array.isJsonArray()) {
            array.getAsJsonArray().forEach(element -> {
                if (element.isJsonObject()) {
                    states.add(candidate(element.getAsJsonObject()));
                }
            });
        }
        boolean missingStructure = reply.has("missing_structure")
            && reply.get("missing_structure").isJsonPrimitive()
            && reply.get("missing_structure").getAsBoolean();
        return new Menu(true, "", string(reply, "subarea", ""), integer(reply, "area", 0),
            flag(reply, "under_construction"), text(reply, "state"), List.copyOf(states),
            text(reply, "current_style"), text(reply, "current_style_label"), missingStructure,
            flag(reply, "stale"), flag(reply, "replaces_structure"),
            DistrictData.cropPlan(reply.get("crop_plan")), DistrictData.traits(reply.get("traits")),
            DistrictData.integer(reply, "locked", 0), DistrictData.text(reply, "next"), shed(reply.get("shed")),
            scenery(reply.get("scenery")), DistrictData.traitEffects(reply.get("effects")));
    }

    private static Optional<Scenery> scenery(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return Optional.empty();
        }
        JsonObject object = element.getAsJsonObject();
        if (!object.has("own") || !object.get("own").isJsonPrimitive()
                || !object.has("farm_bonus") || !object.get("farm_bonus").isJsonPrimitive()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Scenery(object.get("own").getAsDouble(),
                object.get("farm_bonus").getAsDouble()));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static Optional<Shed> shed(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return Optional.empty();
        }
        JsonObject object = element.getAsJsonObject();
        if (!object.has("active") || !object.get("active").isJsonPrimitive()
                || !object.get("active").getAsBoolean()) {
            return Optional.empty();
        }
        return Optional.of(new Shed(true, integer(object, "used", 0), integer(object, "cap", 0)));
    }

    private static boolean flag(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() && object.get(key).getAsBoolean();
    }

    private static Candidate candidate(JsonObject entry) {
        return new Candidate(
            string(entry, "id", ""),
            string(entry, "label", ""),
            text(entry, "icon"),
            text(entry, "role"),
            entry.has("build") && entry.get("build").getAsBoolean(),
            entry.has("files") && entry.get("files").getAsBoolean(),
            text(entry, "structure"),
            integer(entry, "min_cells", 0),
            integer(entry, "max_cells", 0),
            entry.has("auto_split") && entry.get("auto_split").getAsBoolean(),
            entry.has("current") && entry.get("current").getAsBoolean(),
            entry.has("disabled") && entry.get("disabled").getAsBoolean(),
            string(entry, "reason", ""));
    }

    private static Optional<String> text(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive()
            ? Optional.of(object.get(key).getAsString()) : Optional.empty();
    }

    private static String string(JsonObject object, String key, String fallback) {
        return text(object, key).orElse(fallback);
    }

    private static int integer(JsonObject object, String key, int fallback) {
        try {
            return object.has(key) && object.get(key).isJsonPrimitive()
                ? object.get(key).getAsInt() : fallback;
        } catch (RuntimeException unreadable) {
            return fallback;
        }
    }
}
