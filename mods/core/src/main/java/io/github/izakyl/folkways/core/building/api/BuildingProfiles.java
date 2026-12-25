package io.github.izakyl.folkways.core.building.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Loads the data-pack building profiles in {@code data/<namespace>/folkways/building/<name>.json}.
 * Reloading validates every file, replaces the loaded set and reports static root conflicts.
 */
public final class BuildingProfiles {

    public static final String FOLDER = "folkways/building";
    public static final int MAX_STYLES = 8;
    public static final int MAX_MODES = 8;
    public static final int MAX_NODES = 128;
    public static final int MAX_CRAFT = 16;
    public static final int MAX_BEAUTY = 16;
    public static final int MAX_CONDITION_DEPTH = 8;
    public static final int MAX_CONDITIONS = 64;
    public static final int MAX_NODE_DEPTH = 16;
    public static final int MAX_EFFECTS = 8;
    public static final int MAX_REQUIREMENTS = 16;
    public static final int MAX_SLOTS = 16;
    private static final int MAX_STATIC_CLAUSES = 64;

    private static final Set<String> ROOT_KEYS = Set.of("facility", "variant", "schema_version", "craft_slots",
        "beauty_slots", "sampling", "parameters", "styles", "modes", "nodes", "chains", "craft", "beauty");
    private static final Set<String> ROOT_KEYS_V1 = Set.of("facility", "variant", "schema_version", "craft_slots",
        "beauty_slots", "sampling", "parameters", "styles", "modes", "nodes", "craft", "beauty");
    private static final Set<String> CHAIN_KEYS = Set.of("id", "panel", "steps");
    public static final int MAX_CHAINS = 32;
    private static final int MAX_PARAMETERS = 64;
    private static final Set<String> SAMPLING_KEYS = Set.of("stable_samples", "probe_reach", "cover_height");
    private static final Set<String> AXIS_KEYS = Set.of("id", "name", "when", "effects", "attributes");
    private static final int MAX_ATTRIBUTES = 16;
    private static final Set<String> NODE_KEYS = Set.of("id", "name", "style", "mode", "layer", "parent",
        "parents", "min_grade", "when", "requires_mechanism", "effects");
    private static final Set<String> CRAFT_KEYS = Set.of("id", "name", "when", "min_grade", "requires_mechanism",
        "effects");
    private static final Set<String> BEAUTY_KEYS = Set.of("id", "name", "when", "min_grade", "requires_mechanism",
        "effects", "scenery");
    private static final Set<String> GROUP_KEYS = Set.of("all", "any", "none", "scope");
    private static final Set<String> LEAF_KEYS = Set.of("metric", "at_least", "at_most", "above", "below", "equals",
        "min_sample", "scope");
    private static final Set<String> EFFECT_KEYS = Set.of("stat", "add", "multiply", "scope");
    private static final Set<String> SCOPE_KEYS = Set.of("type", "role", "id", "predicate", "covered", "understory",
        "subarea_style");

    /** A load-time problem: invalid file, skipped profile or a static conflict between roots. */
    public record Diagnostic(String source, String code, String message) {
        public Diagnostic {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    /** Two roots on the same axis whose conditions can both hold. */
    public record RootConflict(String axis, String first, String second, String message) {
        public RootConflict {
            Objects.requireNonNull(axis, "axis");
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
            Objects.requireNonNull(message, "message");
        }
    }

    private record Bounds(double low, boolean lowInclusive, double high, boolean highInclusive, int minSample) {
        static final Bounds UNBOUNDED = new Bounds(Double.NEGATIVE_INFINITY, true, Double.POSITIVE_INFINITY, true,
            0);

        boolean satisfiable() {
            return low < high || low == high && lowInclusive && highInclusive;
        }
    }

    private static volatile Map<ResourceLocation, BuildingProfile> profiles = Map.of();
    private static volatile List<Diagnostic> diagnostics = List.of();

    private BuildingProfiles() {
    }

    /** Reads every building profile under the folder and replaces the loaded set; invalid files are reported. */
    public static void reload(ResourceManager resources) {
        Objects.requireNonNull(resources, "resources");
        Map<ResourceLocation, BuildingProfile> found = new LinkedHashMap<>();
        List<Diagnostic> issues = new ArrayList<>();
        resources.listResources(FOLDER, path -> path.getPath().endsWith(".json")).forEach((file, resource) -> {
            ResourceLocation id;
            try {
                id = idOf(file);
            } catch (Exception failure) {
                String message = message(failure);
                issues.add(new Diagnostic(file.toString(), "invalid_id", message));
                LogUtils.getLogger().warn("Invalid building profile id {}: {}", file, message);
                return;
            }
            try (var reader = resource.openAsReader()) {
                BuildingProfile profile = parse(id, JsonParser.parseReader(reader).getAsJsonObject());
                found.put(id, profile);
                for (RootConflict conflict : staticConflicts(profile)) {
                    issues.add(new Diagnostic(id.toString(), "static_" + conflict.axis() + "_conflict",
                        conflict.message()));
                    LogUtils.getLogger().warn("Building profile {}: {}", id, conflict.message());
                }
            } catch (Exception failure) {
                String message = message(failure);
                issues.add(new Diagnostic(file.toString(), "invalid_profile", message));
                LogUtils.getLogger().warn("Invalid building profile {}: {}", file, message);
            }
        });
        profiles = Map.copyOf(found);
        diagnostics = List.copyOf(issues);
    }

    public static Optional<BuildingProfile> of(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(profiles.get(id));
    }

    public static BuildingProfile required(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        BuildingProfile profile = profiles.get(id);
        if (profile == null) {
            throw new IllegalArgumentException("unknown building profile " + id);
        }
        return profile;
    }

    public static Map<ResourceLocation, BuildingProfile> all() {
        return profiles;
    }

    /** Problems found by the last reload, including skipped files and static root conflicts. */
    public static List<Diagnostic> diagnostics() {
        return diagnostics;
    }

    /** Checks whether two roots on either axis have conditions that can both hold. */
    public static List<RootConflict> staticConflicts(BuildingProfile profile) {
        Objects.requireNonNull(profile, "profile");
        List<RootConflict> conflicts = new ArrayList<>();
        collectConflicts("style", profile.styles(), conflicts);
        collectConflicts("mode", profile.modes(), conflicts);
        return List.copyOf(conflicts);
    }

    private static void collectConflicts(String axis, List<BuildingProfile.Root> roots,
            List<RootConflict> conflicts) {
        for (int i = 0; i < roots.size(); i++) {
            for (int j = i + 1; j < roots.size(); j++) {
                BuildingProfile.Root first = roots.get(i);
                BuildingProfile.Root second = roots.get(j);
                if (canBothHold(first.when(), second.when())) {
                    conflicts.add(new RootConflict(axis, first.id(), second.id(),
                        axis + " roots '" + first.id() + "' and '" + second.id() + "' can both hold"));
                }
            }
        }
    }

    private static boolean canBothHold(BuildingCondition first, BuildingCondition second) {
        if (first.equals(second)) {
            return true;
        }
        Optional<List<Map<String, Bounds>>> firstClauses = dnf(first);
        Optional<List<Map<String, Bounds>>> secondClauses = dnf(second);
        if (firstClauses.isEmpty() || secondClauses.isEmpty()) {
            return false;
        }
        for (Map<String, Bounds> left : firstClauses.get()) {
            for (Map<String, Bounds> right : secondClauses.get()) {
                if (merge(left, right) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Optional<List<Map<String, Bounds>>> dnf(BuildingCondition condition) {
        if (condition instanceof BuildingCondition.All all) {
            List<Map<String, Bounds>> clauses = List.of(Map.of());
            for (BuildingCondition child : all.conditions()) {
                Optional<List<Map<String, Bounds>>> sub = dnf(child);
                if (sub.isEmpty()) {
                    return Optional.empty();
                }
                List<Map<String, Bounds>> next = new ArrayList<>();
                for (Map<String, Bounds> left : clauses) {
                    for (Map<String, Bounds> right : sub.get()) {
                        Map<String, Bounds> merged = merge(left, right);
                        if (merged != null) {
                            next.add(merged);
                            if (next.size() > MAX_STATIC_CLAUSES) {
                                return Optional.empty();
                            }
                        }
                    }
                }
                clauses = next;
            }
            return Optional.of(clauses);
        }
        if (condition instanceof BuildingCondition.Any any) {
            List<Map<String, Bounds>> clauses = new ArrayList<>();
            for (BuildingCondition child : any.conditions()) {
                Optional<List<Map<String, Bounds>>> sub = dnf(child);
                if (sub.isEmpty()) {
                    return Optional.empty();
                }
                clauses.addAll(sub.get());
                if (clauses.size() > MAX_STATIC_CLAUSES) {
                    return Optional.empty();
                }
            }
            return Optional.of(clauses);
        }
        if (condition instanceof BuildingCondition.None) {
            return Optional.empty();
        }
        BuildingCondition.Compare compare = (BuildingCondition.Compare) condition;
        Bounds bounds = switch (compare.operator()) {
            case AT_LEAST -> new Bounds(compare.value(), true, Double.POSITIVE_INFINITY, true, 0);
            case AT_MOST -> new Bounds(Double.NEGATIVE_INFINITY, true, compare.value(), true, 0);
            case ABOVE -> new Bounds(compare.value(), false, Double.POSITIVE_INFINITY, true, 0);
            case BELOW -> new Bounds(Double.NEGATIVE_INFINITY, true, compare.value(), false, 0);
            case EQUALS -> new Bounds(compare.value(), true, compare.value(), true, 0);
        };
        bounds = new Bounds(bounds.low(), bounds.lowInclusive(), bounds.high(), bounds.highInclusive(),
            compare.minSample());
        String key = compare.scope().name().toLowerCase(Locale.ROOT) + ":" + compare.metric();
        return Optional.of(List.of(Map.of(key, bounds)));
    }

    private static Map<String, Bounds> merge(Map<String, Bounds> left, Map<String, Bounds> right) {
        Map<String, Bounds> merged = new HashMap<>(left);
        for (Map.Entry<String, Bounds> entry : right.entrySet()) {
            Bounds existing = merged.get(entry.getKey());
            Bounds combined = existing == null ? entry.getValue() : merge(existing, entry.getValue());
            if (combined == null) {
                return null;
            }
            merged.put(entry.getKey(), combined);
        }
        return merged;
    }

    private static Bounds merge(Bounds first, Bounds second) {
        double low;
        boolean lowInclusive;
        if (first.low() > second.low()) {
            low = first.low();
            lowInclusive = first.lowInclusive();
        } else if (second.low() > first.low()) {
            low = second.low();
            lowInclusive = second.lowInclusive();
        } else {
            low = first.low();
            lowInclusive = first.lowInclusive() && second.lowInclusive();
        }
        double high;
        boolean highInclusive;
        if (first.high() < second.high()) {
            high = first.high();
            highInclusive = first.highInclusive();
        } else if (second.high() < first.high()) {
            high = second.high();
            highInclusive = second.highInclusive();
        } else {
            high = first.high();
            highInclusive = first.highInclusive() && second.highInclusive();
        }
        Bounds combined = new Bounds(low, lowInclusive, high, highInclusive,
            Math.max(first.minSample(), second.minSample()));
        return combined.satisfiable() ? combined : null;
    }

    static ResourceLocation idOf(ResourceLocation file) {
        String path = file.getPath();
        String prefix = FOLDER + "/";
        if (!path.startsWith(prefix) || !path.endsWith(".json")) {
            throw new IllegalArgumentException("not a building profile resource: " + file);
        }
        String name = path.substring(prefix.length(), path.length() - ".json".length());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("empty building profile name: " + file);
        }
        return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), name);
    }

    static BuildingProfile parse(ResourceLocation id, JsonObject json) {
        int schemaVersion = json.has("schema_version") ? whole(json.get("schema_version"), "schema_version") : 1;
        if (schemaVersion < BuildingProfile.MIN_SCHEMA_VERSION || schemaVersion > BuildingProfile.SCHEMA_VERSION) {
            throw new IllegalArgumentException("building profile " + id + " has unsupported schema_version "
                + schemaVersion);
        }
        requireOnly(json, schemaVersion >= 2 ? ROOT_KEYS : ROOT_KEYS_V1, "building profile " + id);
        if (!json.has("facility")) {
            throw new IllegalArgumentException("building profile " + id + " needs a facility");
        }
        ResourceLocation facility = resource(json.get("facility"), "facility of " + id);
        Optional<String> variant = json.has("variant")
            ? Optional.of(nonBlank(string(json.get("variant"), "variant of " + id), "variant of " + id))
            : Optional.empty();
        int craftSlots = json.has("craft_slots")
            ? slots(json.get("craft_slots"), "craft_slots", id)
            : BuildingProfile.DEFAULT_CRAFT_SLOTS;
        int beautySlots = json.has("beauty_slots")
            ? slots(json.get("beauty_slots"), "beauty_slots", id)
            : BuildingProfile.DEFAULT_BEAUTY_SLOTS;
        BuildingProfile.Sampling sampling = sampling(json, id);
        Map<String, Double> parameters = parameters(json, id);

        List<BuildingProfile.Root> styles = roots(json, "styles", id, 1, MAX_STYLES, true);
        List<BuildingProfile.Root> modes = roots(json, "modes", id, 0, MAX_MODES, false);
        Set<String> styleIds = new HashSet<>();
        styles.forEach(root -> styleIds.add(root.id()));
        Set<String> modeIds = new HashSet<>();
        modes.forEach(root -> modeIds.add(root.id()));

        List<BuildingProfile.Node> nodes = nodes(json, id, styleIds, modeIds, schemaVersion);
        List<BuildingProfile.Chain> chains = chains(json, id, styleIds, nodes);
        List<BuildingProfile.Craft> craft = craft(json, id);
        List<BuildingProfile.Beauty> beauty = beauty(json, id);

        Map<String, String> owners = new LinkedHashMap<>();
        for (BuildingProfile.Root root : styles) {
            claim(owners, root.id(), "style");
        }
        for (BuildingProfile.Root root : modes) {
            claim(owners, root.id(), "mode");
        }
        for (BuildingProfile.Node node : nodes) {
            claim(owners, node.id(), "node");
        }
        for (BuildingProfile.Craft entry : craft) {
            claim(owners, entry.id(), "craft");
        }
        for (BuildingProfile.Beauty entry : beauty) {
            claim(owners, entry.id(), "beauty");
        }
        validateParents(nodes, id);
        return new BuildingProfile(id, facility, variant, schemaVersion, craftSlots, beautySlots, sampling, parameters,
            styles, modes, nodes, chains, craft, beauty);
    }

    private static Map<String, Double> parameters(JsonObject json, ResourceLocation id) {
        if (!json.has("parameters")) {
            return Map.of();
        }
        JsonElement element = json.get("parameters");
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("parameters of " + id + " must be an object");
        }
        JsonObject parameters = element.getAsJsonObject();
        if (parameters.size() > MAX_PARAMETERS) {
            throw new IllegalArgumentException("parameters of " + id + " must have at most " + MAX_PARAMETERS
                + " entries");
        }
        Map<String, Double> parsed = new LinkedHashMap<>();
        for (String key : parameters.keySet()) {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("parameters of " + id + " must have named entries");
            }
            parsed.put(key, number(parameters.get(key), "parameters." + key + " of " + id));
        }
        return Map.copyOf(parsed);
    }

    private static BuildingProfile.Sampling sampling(JsonObject json, ResourceLocation id) {
        BuildingProfile.Sampling defaults = BuildingProfile.Sampling.defaults();
        if (!json.has("sampling")) {
            return defaults;
        }
        JsonElement element = json.get("sampling");
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("sampling of " + id + " must be an object");
        }
        JsonObject sampling = element.getAsJsonObject();
        requireOnly(sampling, SAMPLING_KEYS, "sampling of " + id);
        int stable = sampling.has("stable_samples")
            ? whole(sampling.get("stable_samples"), "sampling.stable_samples of " + id)
            : defaults.stableSamples();
        int probe = sampling.has("probe_reach")
            ? whole(sampling.get("probe_reach"), "sampling.probe_reach of " + id)
            : defaults.probeReach();
        int cover = sampling.has("cover_height")
            ? whole(sampling.get("cover_height"), "sampling.cover_height of " + id)
            : defaults.coverHeight();
        return new BuildingProfile.Sampling(stable, probe, cover);
    }

    private static List<String> parseIds(JsonElement element, String what) {
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException(what + " must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_REQUIREMENTS) {
            throw new IllegalArgumentException(what + " must have at most " + MAX_REQUIREMENTS + " entries");
        }
        List<String> ids = new ArrayList<>(array.size());
        for (JsonElement item : array) {
            String id = parseIdValue(item, what);
            if (ids.contains(id)) {
                throw new IllegalArgumentException(what + " names '" + id + "' twice");
            }
            ids.add(id);
        }
        return List.copyOf(ids);
    }

    private static void validateParents(List<BuildingProfile.Node> nodes, ResourceLocation id) {
        Map<String, BuildingProfile.Node> byId = new HashMap<>();
        for (BuildingProfile.Node node : nodes) {
            byId.put(node.id(), node);
        }
        for (BuildingProfile.Node node : nodes) {
            List<String> declared = node.parents();
            if (node.parent().isPresent() && node.extraParents().contains(node.parent().get())) {
                throw new IllegalArgumentException("node '" + node.id() + "' in " + id
                    + " names its parent twice");
            }
            for (String parent : declared) {
                if (parent.equals(node.axisId())) {
                    continue;
                }
                BuildingProfile.Node parentNode = byId.get(parent);
                if (parentNode == null) {
                    throw new IllegalArgumentException("node '" + node.id() + "' in " + id
                        + " has unknown parent '" + parent + "'");
                }
                if (parentNode.layer() != node.layer() || !parentNode.axisId().equals(node.axisId())) {
                    throw new IllegalArgumentException("node '" + node.id() + "' in " + id + " has parent '"
                        + parent + "' on another axis");
                }
            }
        }
        for (BuildingProfile.Node node : nodes) {
            Set<String> visiting = new HashSet<>();
            Set<String> done = new HashSet<>();
            walkParents(node, byId, visiting, done, id, 1);
        }
    }

    private static void walkParents(BuildingProfile.Node node, Map<String, BuildingProfile.Node> byId,
            Set<String> visiting, Set<String> done, ResourceLocation id, int depth) {
        if (done.contains(node.id())) {
            return;
        }
        if (depth > MAX_NODE_DEPTH) {
            throw new IllegalArgumentException("node '" + node.id() + "' in " + id
                + " exceeds parent depth " + MAX_NODE_DEPTH);
        }
        if (!visiting.add(node.id())) {
            throw new IllegalArgumentException("node '" + node.id() + "' in " + id
                + " has a parent cycle through '" + node.id() + "'");
        }
        for (String parent : node.parents()) {
            if (parent.equals(node.axisId())) {
                continue;
            }
            walkParents(byId.get(parent), byId, visiting, done, id, depth + 1);
        }
        visiting.remove(node.id());
        done.add(node.id());
    }

    private static void claim(Map<String, String> owners, String id, String owner) {
        String existing = owners.putIfAbsent(id, owner);
        if (existing != null) {
            throw new IllegalArgumentException("duplicate building id '" + id + "' used by " + existing
                + " and " + owner);
        }
    }

    private static List<BuildingProfile.Root> roots(JsonObject json, String field, ResourceLocation id, int minimum,
            int maximum, boolean required) {
        if (!json.has(field)) {
            if (required) {
                throw new IllegalArgumentException("building profile " + id + " needs a " + field + " array");
            }
            return List.of();
        }
        JsonElement element = json.get(field);
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException(field + " of " + id + " must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() < minimum || array.size() > maximum) {
            throw new IllegalArgumentException(field + " of " + id + " must have between " + minimum + " and "
                + maximum + " entries");
        }
        List<BuildingProfile.Root> roots = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            roots.add(root(entry, field + " of " + id));
        }
        return roots;
    }

    private static BuildingProfile.Root root(JsonElement element, String what) {
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(what + " entry must be an object");
        }
        JsonObject json = element.getAsJsonObject();
        requireOnly(json, AXIS_KEYS, what);
        String id = parseId(json, what);
        Optional<String> name = optionalName(json, what);
        if (!json.has("when")) {
            throw new IllegalArgumentException(what + " root '" + id + "' needs a when condition");
        }
        BuildingCondition when = condition(json.get("when"), what + " root '" + id + "'", 1);
        String rootWhat = what + " root '" + id + "'";
        List<BuildingEffect> effects = effects(json, rootWhat);
        Map<String, Double> attributes = attributes(json, rootWhat);
        return new BuildingProfile.Root(id, name, when, effects, attributes);
    }

    private static Map<String, Double> attributes(JsonObject json, String what) {
        if (!json.has("attributes")) {
            return Map.of();
        }
        JsonElement element = json.get("attributes");
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(what + ".attributes must be an object");
        }
        JsonObject attributes = element.getAsJsonObject();
        if (attributes.size() > MAX_ATTRIBUTES) {
            throw new IllegalArgumentException(what + ".attributes must have at most " + MAX_ATTRIBUTES
                + " entries");
        }
        Map<String, Double> parsed = new LinkedHashMap<>();
        for (String key : attributes.keySet()) {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException(what + ".attributes must have named entries");
            }
            parsed.put(key, number(attributes.get(key), what + ".attributes." + key));
        }
        return Map.copyOf(parsed);
    }

    private static List<BuildingProfile.Node> nodes(JsonObject json, ResourceLocation id, Set<String> styleIds,
            Set<String> modeIds, int schemaVersion) {
        if (!json.has("nodes")) {
            return List.of();
        }
        JsonElement element = json.get("nodes");
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException("nodes of " + id + " must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_NODES) {
            throw new IllegalArgumentException("nodes of " + id + " must have at most " + MAX_NODES + " entries");
        }
        List<BuildingProfile.Node> nodes = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) {
                throw new IllegalArgumentException("node of " + id + " must be an object");
            }
            JsonObject node = entry.getAsJsonObject();
            String what = "node of " + id;
            requireOnly(node, NODE_KEYS, what);
            String nodeId = parseId(node, what);
            what = "node '" + nodeId + "' of " + id;
            Optional<String> name = optionalName(node, what);
            boolean hasStyle = node.has("style");
            boolean hasMode = node.has("mode");
            BuildingProfile.Node.Layer layer;
            if (node.has("layer")) {
                String declared = string(node.get("layer"), what + ".layer");
                layer = switch (declared) {
                    case "style" -> BuildingProfile.Node.Layer.STYLE;
                    case "mode" -> BuildingProfile.Node.Layer.MODE;
                    case "area" -> {
                        if (schemaVersion < 2) {
                            throw new IllegalArgumentException(what + " uses layer 'area' before schema 2");
                        }
                        yield BuildingProfile.Node.Layer.AREA;
                    }
                    default -> throw new IllegalArgumentException(what + " has unknown layer '" + declared + "'");
                };
            } else if (hasStyle == hasMode) {
                throw new IllegalArgumentException(what + " must declare exactly one of style or mode");
            } else {
                layer = hasStyle ? BuildingProfile.Node.Layer.STYLE : BuildingProfile.Node.Layer.MODE;
            }
            String axisId;
            if (layer == BuildingProfile.Node.Layer.AREA) {
                if (hasStyle || hasMode) {
                    throw new IllegalArgumentException(what + " with layer 'area' must not declare style or mode");
                }
                axisId = "";
            } else if (layer == BuildingProfile.Node.Layer.STYLE) {
                if (!hasStyle || hasMode) {
                    throw new IllegalArgumentException(what + " on the style layer must declare exactly one style");
                }
                axisId = string(node.get("style"), what + ".style");
                if (!styleIds.contains(axisId)) {
                    throw new IllegalArgumentException(what + " references unknown style '" + axisId + "'");
                }
            } else {
                if (!hasMode || hasStyle) {
                    throw new IllegalArgumentException(what + " on the mode layer must declare exactly one mode");
                }
                axisId = string(node.get("mode"), what + ".mode");
                if (!modeIds.contains(axisId)) {
                    throw new IllegalArgumentException(what + " references unknown mode '" + axisId + "'");
                }
            }
            Optional<String> parent = node.has("parent")
                ? Optional.of(parseIdValue(node.get("parent"), what + ".parent"))
                : Optional.empty();
            List<String> extraParents = node.has("parents") ? parseIds(node.get("parents"), what + ".parents") : List.of();
            if (extraParents.contains(nodeId)) {
                throw new IllegalArgumentException(what + " can not name itself as a parent");
            }
            int minGrade = node.has("min_grade") ? grade(node.get("min_grade"), what) : 0;
            Optional<BuildingCondition> when = node.has("when")
                ? Optional.of(condition(node.get("when"), what, 1))
                : Optional.empty();
            List<String> requires = requiresMechanism(node, what);
            List<BuildingEffect> effects = effects(node, what);
            nodes.add(new BuildingProfile.Node(nodeId, name, layer, axisId, parent, extraParents, minGrade, when,
                requires, effects));
        }
        return nodes;
    }

    private static List<BuildingProfile.Chain> chains(JsonObject json, ResourceLocation id, Set<String> styleIds,
            List<BuildingProfile.Node> nodes) {
        if (!json.has("chains")) {
            return List.of();
        }
        JsonElement element = json.get("chains");
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException("chains of " + id + " must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_CHAINS) {
            throw new IllegalArgumentException("chains of " + id + " must have at most " + MAX_CHAINS + " entries");
        }
        Map<String, BuildingProfile.Node> byId = new HashMap<>();
        for (BuildingProfile.Node node : nodes) {
            byId.put(node.id(), node);
        }
        Set<String> chainIds = new HashSet<>();
        Set<String> usedNodes = new HashSet<>();
        List<BuildingProfile.Chain> chains = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) {
                throw new IllegalArgumentException("chain of " + id + " must be an object");
            }
            JsonObject chain = entry.getAsJsonObject();
            String what = "chain of " + id;
            requireOnly(chain, CHAIN_KEYS, what);
            String chainId = parseId(chain, what);
            what = "chain '" + chainId + "' of " + id;
            if (!chainIds.add(chainId)) {
                throw new IllegalArgumentException("duplicate chain id '" + chainId + "' in " + id);
            }
            if (!chain.has("panel")) {
                throw new IllegalArgumentException(what + " needs a panel");
            }
            String panel = nonBlank(string(chain.get("panel"), what + ".panel"), what + ".panel");
            if (!panel.equals("area") && !styleIds.contains(panel)) {
                throw new IllegalArgumentException(what + " has unknown panel '" + panel + "'");
            }
            if (!chain.has("steps")) {
                throw new IllegalArgumentException(what + " needs steps");
            }
            JsonElement stepsElement = chain.get("steps");
            if (!stepsElement.isJsonArray()) {
                throw new IllegalArgumentException(what + ".steps must be an array");
            }
            JsonArray stepsArray = stepsElement.getAsJsonArray();
            if (stepsArray.isEmpty() || stepsArray.size() > BuildingProfile.MAX_CHAIN_STEPS) {
                throw new IllegalArgumentException(what + ".steps must have between 1 and "
                    + BuildingProfile.MAX_CHAIN_STEPS + " entries");
            }
            List<String> steps = new ArrayList<>(stepsArray.size());
            for (JsonElement step : stepsArray) {
                steps.add(parseIdValue(step, what + ".steps"));
            }
            BuildingProfile.Chain parsed = new BuildingProfile.Chain(chainId, panel, steps);
            for (int at = 0; at < steps.size(); at++) {
                String nodeId = steps.get(at);
                BuildingProfile.Node node = byId.get(nodeId);
                if (node == null) {
                    throw new IllegalArgumentException(what + " names unknown node '" + nodeId + "'");
                }
                if (!usedNodes.add(nodeId)) {
                    throw new IllegalArgumentException(what + " reuses node '" + nodeId + "' already in another chain");
                }
                if (panel.equals("area")) {
                    if (node.layer() != BuildingProfile.Node.Layer.AREA) {
                        throw new IllegalArgumentException(what + " on the area panel must list AREA nodes, not '"
                            + nodeId + "'");
                    }
                } else if (node.layer() != BuildingProfile.Node.Layer.STYLE || !node.axisId().equals(panel)) {
                    throw new IllegalArgumentException(what + " on panel '" + panel
                        + "' must list STYLE nodes of that style, not '" + nodeId + "'");
                }
                if (at == 0) {
                    if (panel.equals("area")) {
                        if (node.parent().isPresent()) {
                            throw new IllegalArgumentException(what + " first step '" + nodeId
                                + "' must not declare a parent");
                        }
                    } else if (node.parent().isEmpty() || !node.parent().get().equals(panel)) {
                        throw new IllegalArgumentException(what + " first step '" + nodeId + "' must have parent '"
                            + panel + "'");
                    }
                } else {
                    String previous = steps.get(at - 1);
                    if (node.parent().isEmpty() || !node.parent().get().equals(previous)) {
                        throw new IllegalArgumentException(what + " step '" + nodeId + "' must have parent '"
                            + previous + "'");
                    }
                }
            }
            chains.add(parsed);
        }
        return chains;
    }

    private static List<BuildingProfile.Craft> craft(JsonObject json, ResourceLocation id) {
        if (!json.has("craft")) {
            return List.of();
        }
        JsonElement element = json.get("craft");
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException("craft of " + id + " must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_CRAFT) {
            throw new IllegalArgumentException("craft of " + id + " must have at most " + MAX_CRAFT + " entries");
        }
        List<BuildingProfile.Craft> craft = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) {
                throw new IllegalArgumentException("craft entry of " + id + " must be an object");
            }
            JsonObject item = entry.getAsJsonObject();
            String what = "craft of " + id;
            requireOnly(item, CRAFT_KEYS, what);
            String entryId = parseId(item, what);
            what = "craft '" + entryId + "' of " + id;
            Optional<String> name = optionalName(item, what);
            BuildingCondition when = item.has("when")
                ? condition(item.get("when"), what, 1)
                : BuildingCondition.always();
            int minGrade = item.has("min_grade") ? grade(item.get("min_grade"), what) : 0;
            craft.add(new BuildingProfile.Craft(entryId, name, when, minGrade, requiresMechanism(item, what),
                effects(item, what)));
        }
        return craft;
    }

    private static List<BuildingProfile.Beauty> beauty(JsonObject json, ResourceLocation id) {
        if (!json.has("beauty")) {
            return List.of();
        }
        JsonElement element = json.get("beauty");
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException("beauty of " + id + " must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_BEAUTY) {
            throw new IllegalArgumentException("beauty of " + id + " must have at most " + MAX_BEAUTY + " entries");
        }
        List<BuildingProfile.Beauty> beauty = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) {
                throw new IllegalArgumentException("beauty entry of " + id + " must be an object");
            }
            JsonObject item = entry.getAsJsonObject();
            String what = "beauty of " + id;
            requireOnly(item, BEAUTY_KEYS, what);
            String entryId = parseId(item, what);
            what = "beauty '" + entryId + "' of " + id;
            Optional<String> name = optionalName(item, what);
            BuildingCondition when = item.has("when")
                ? condition(item.get("when"), what, 1)
                : BuildingCondition.always();
            int minGrade = item.has("min_grade") ? grade(item.get("min_grade"), what) : 0;
            double scenery = item.has("scenery") ? number(item.get("scenery"), what + ".scenery") : 0.0D;
            if (scenery < 0.0D) {
                throw new IllegalArgumentException(what + " scenery must not be negative");
            }
            beauty.add(new BuildingProfile.Beauty(entryId, name, when, minGrade, requiresMechanism(item, what),
                effects(item, what), scenery));
        }
        return beauty;
    }

    private static BuildingCondition condition(JsonElement element, String what, int depth) {
        return condition(element, what, BuildingCondition.ConditionScope.SELF, depth, new int[1]);
    }

    private static BuildingCondition condition(JsonElement element, String what,
            BuildingCondition.ConditionScope inherited, int depth, int[] count) {
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(what + " condition must be an object");
        }
        if (depth > MAX_CONDITION_DEPTH) {
            throw new IllegalArgumentException(what + " condition depth exceeds " + MAX_CONDITION_DEPTH);
        }
        count[0]++;
        if (count[0] > MAX_CONDITIONS) {
            throw new IllegalArgumentException(what + " has more than " + MAX_CONDITIONS + " conditions");
        }
        JsonObject json = element.getAsJsonObject();
        boolean group = json.has("all") || json.has("any") || json.has("none");
        if (group) {
            requireOnly(json, GROUP_KEYS, what + " condition");
            int kinds = (json.has("all") ? 1 : 0) + (json.has("any") ? 1 : 0) + (json.has("none") ? 1 : 0);
            if (kinds != 1) {
                throw new IllegalArgumentException(what + " condition must declare exactly one of all, any or none");
            }
            BuildingCondition.ConditionScope scope = json.has("scope")
                ? conditionScope(json.get("scope"), what)
                : inherited;
            String kind = json.has("all") ? "all" : json.has("any") ? "any" : "none";
            JsonElement children = json.get(kind);
            if (!children.isJsonArray()) {
                throw new IllegalArgumentException(what + " condition '" + kind + "' must be an array");
            }
            JsonArray array = children.getAsJsonArray();
            if (array.isEmpty()) {
                throw new IllegalArgumentException(what + " condition '" + kind + "' must not be empty");
            }
            List<BuildingCondition> parsed = new ArrayList<>(array.size());
            for (JsonElement child : array) {
                parsed.add(condition(child, what, scope, depth + 1, count));
            }
            return switch (kind) {
                case "all" -> new BuildingCondition.All(parsed);
                case "any" -> new BuildingCondition.Any(parsed);
                default -> new BuildingCondition.None(parsed);
            };
        }
        requireOnly(json, LEAF_KEYS, what + " condition");
        if (!json.has("metric")) {
            throw new IllegalArgumentException(what + " condition needs a metric or all/any/none");
        }
        String metric = nonBlank(string(json.get("metric"), what + ".metric"), what + ".metric");
        BuildingCondition.ConditionScope scope = json.has("scope")
            ? conditionScope(json.get("scope"), what)
            : inherited;
        int comparators = (json.has("at_least") ? 1 : 0) + (json.has("at_most") ? 1 : 0)
            + (json.has("above") ? 1 : 0) + (json.has("below") ? 1 : 0) + (json.has("equals") ? 1 : 0);
        if (comparators != 1) {
            throw new IllegalArgumentException(what + " condition needs exactly one comparison");
        }
        BuildingCondition.Operator operator;
        JsonElement target;
        if (json.has("at_least")) {
            operator = BuildingCondition.Operator.AT_LEAST;
            target = json.get("at_least");
        } else if (json.has("at_most")) {
            operator = BuildingCondition.Operator.AT_MOST;
            target = json.get("at_most");
        } else if (json.has("above")) {
            operator = BuildingCondition.Operator.ABOVE;
            target = json.get("above");
        } else if (json.has("below")) {
            operator = BuildingCondition.Operator.BELOW;
            target = json.get("below");
        } else {
            operator = BuildingCondition.Operator.EQUALS;
            target = json.get("equals");
        }
        double value = number(target, what + " comparison");
        int minSample = 0;
        if (json.has("min_sample")) {
            minSample = whole(json.get("min_sample"), what + ".min_sample");
            if (minSample < 1) {
                throw new IllegalArgumentException(what + ".min_sample must be at least 1");
            }
        }
        return new BuildingCondition.Compare(metric, scope, operator, value, minSample);
    }

    private static BuildingCondition.ConditionScope conditionScope(JsonElement element, String what) {
        String scope = string(element, what + ".scope");
        return switch (scope) {
            case "self" -> BuildingCondition.ConditionScope.SELF;
            case "linked" -> BuildingCondition.ConditionScope.LINKED;
            default -> throw new IllegalArgumentException(what + " has unknown condition scope '" + scope + "'");
        };
    }

    private static List<String> requiresMechanism(JsonObject json, String what) {
        if (!json.has("requires_mechanism")) {
            return List.of();
        }
        JsonElement element = json.get("requires_mechanism");
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException(what + ".requires_mechanism must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_REQUIREMENTS) {
            throw new IllegalArgumentException(what + ".requires_mechanism must have at most " + MAX_REQUIREMENTS
                + " entries");
        }
        List<String> required = new ArrayList<>(array.size());
        Set<String> unique = new HashSet<>();
        for (JsonElement entry : array) {
            String mechanism = nonBlank(string(entry, what + ".requires_mechanism"), what + ".requires_mechanism");
            if (!unique.add(mechanism)) {
                throw new IllegalArgumentException(what + " repeats required mechanism '" + mechanism + "'");
            }
            required.add(mechanism);
        }
        return required;
    }

    private static List<BuildingEffect> effects(JsonObject json, String what) {
        if (!json.has("effects")) {
            return List.of();
        }
        JsonElement element = json.get("effects");
        if (!element.isJsonArray()) {
            throw new IllegalArgumentException(what + ".effects must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        if (array.size() > MAX_EFFECTS) {
            throw new IllegalArgumentException(what + ".effects must have at most " + MAX_EFFECTS + " entries");
        }
        List<BuildingEffect> effects = new ArrayList<>(array.size());
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) {
                throw new IllegalArgumentException(what + " effect must be an object");
            }
            JsonObject effect = entry.getAsJsonObject();
            requireOnly(effect, EFFECT_KEYS, what + " effect");
            if (!effect.has("stat")) {
                throw new IllegalArgumentException(what + " effect needs a stat");
            }
            ResourceLocation stat = resource(effect.get("stat"), what + " effect stat");
            boolean add = effect.has("add");
            boolean multiply = effect.has("multiply");
            if (add == multiply) {
                throw new IllegalArgumentException(what + " effect needs exactly one of add or multiply");
            }
            BuildingEffect.Operation operation = add ? BuildingEffect.Operation.ADD
                : BuildingEffect.Operation.MULTIPLY;
            double value = number(effect.get(add ? "add" : "multiply"), what + " effect value");
            FacilityEffectKeys.validate(stat, operation, value);
            EffectScope scope = effect.has("scope")
                ? scope(effect.get("scope"), what + " effect scope")
                : EffectScope.facility();
            effects.add(new BuildingEffect(stat, operation, value, scope));
        }
        return effects;
    }

    private static EffectScope scope(JsonElement element, String what) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String value = element.getAsString();
            if (!value.equals("facility")) {
                throw new IllegalArgumentException(what + " has unknown effect scope '" + value + "'");
            }
            return EffectScope.facility();
        }
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(what + " must be a string or a type object");
        }
        JsonObject json = element.getAsJsonObject();
        requireOnly(json, SCOPE_KEYS, what);
        if (!json.has("type") && json.has("subarea_style")) {
            if (json.size() != 1) {
                throw new IllegalArgumentException(what + " subarea_style scope takes no other fields");
            }
            return new EffectScope.SubareaStyle(nonBlank(
                string(json.get("subarea_style"), what + ".subarea_style"), what + ".subarea_style"));
        }
        if (!json.has("type")) {
            throw new IllegalArgumentException(what + " needs a type");
        }
        String type = string(json.get("type"), what + ".type");
        return switch (type) {
            case "facility" -> {
                if (json.size() != 1) {
                    throw new IllegalArgumentException(what + " facility scope takes no other fields");
                }
                yield EffectScope.facility();
            }
            case "parcel" -> new EffectScope.Parcel(optionalText(json, "role", what),
                optionalText(json, "id", what));
            case "cell" -> new EffectScope.Cell(optionalText(json, "predicate", what),
                optionalBoolean(json, "covered", what), optionalBoolean(json, "understory", what));
            case "entity" -> new EffectScope.Entity(optionalText(json, "role", what),
                optionalText(json, "id", what));
            case "work" -> {
                if (!json.has("id")) {
                    throw new IllegalArgumentException(what + " work scope needs an id");
                }
                yield new EffectScope.Work(nonBlank(string(json.get("id"), what + ".id"), what + ".id"));
            }
            default -> throw new IllegalArgumentException(what + " has unknown scope type '" + type + "'");
        };
    }

    private static Optional<String> optionalText(JsonObject json, String field, String what) {
        if (!json.has(field)) {
            return Optional.empty();
        }
        return Optional.of(nonBlank(string(json.get(field), what + "." + field), what + "." + field));
    }

    private static Optional<Boolean> optionalBoolean(JsonObject json, String field, String what) {
        if (!json.has(field)) {
            return Optional.empty();
        }
        JsonElement element = json.get(field);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(what + "." + field + " must be a boolean");
        }
        return Optional.of(element.getAsBoolean());
    }

    private static int slots(JsonElement element, String field, ResourceLocation id) {
        int value = whole(element, field);
        if (value < 0 || value > MAX_SLOTS) {
            throw new IllegalArgumentException(field + " of " + id + " must be between 0 and " + MAX_SLOTS);
        }
        return value;
    }

    private static int grade(JsonElement element, String what) {
        int value = whole(element, what + ".min_grade");
        if (value < BuildingInput.MIN_GRADE || value > BuildingInput.MAX_GRADE) {
            throw new IllegalArgumentException(what + ".min_grade must be between " + BuildingInput.MIN_GRADE
                + " and " + BuildingInput.MAX_GRADE);
        }
        return value;
    }

    private static String parseId(JsonObject json, String what) {
        if (!json.has("id")) {
            throw new IllegalArgumentException(what + " needs an id");
        }
        return parseIdValue(json.get("id"), what + ".id");
    }

    private static String parseIdValue(JsonElement element, String what) {
        String id = nonBlank(string(element, what), what);
        if (id.length() > 128) {
            throw new IllegalArgumentException(what + " is too long");
        }
        if (id.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException(what + " must not contain whitespace: '" + id + "'");
        }
        return id;
    }

    private static Optional<String> optionalName(JsonObject json, String what) {
        if (!json.has("name")) {
            return Optional.empty();
        }
        return Optional.of(nonBlank(string(json.get("name"), what + ".name"), what + ".name"));
    }

    private static ResourceLocation resource(JsonElement element, String what) {
        String name = nonBlank(string(element, what), what);
        ResourceLocation id = ResourceLocation.tryParse(name);
        if (id == null) {
            throw new IllegalArgumentException(what + " is not a valid id: '" + name + "'");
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

    private static String nonBlank(String value, String field) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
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
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || value != Math.rint(value) || value < Integer.MIN_VALUE
                || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(field + " must be a whole number");
        }
        return (int) value;
    }

    private static String message(Exception failure) {
        return failure.getMessage() == null ? failure.toString() : failure.getMessage();
    }
}
