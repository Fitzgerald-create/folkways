package io.github.izakyl.folkways.core.building.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/** A parsed and validated building profile. Results of evaluation are never stored in a save. */
public final class BuildingProfile {

    public static final int SCHEMA_VERSION = 2;
    public static final int MIN_SCHEMA_VERSION = 1;
    public static final int MAX_CHAIN_STEPS = 5;
    public static final int DEFAULT_CRAFT_SLOTS = 2;
    public static final int DEFAULT_BEAUTY_SLOTS = 1;
    public static final int DEFAULT_STABLE_SAMPLES = 2;
    public static final int DEFAULT_PROBE_REACH = 4;
    public static final int DEFAULT_COVER_HEIGHT = 12;
    public static final int MAX_STABLE_SAMPLES = 64;
    public static final int MAX_PROBE_REACH = 64;
    public static final int MAX_COVER_HEIGHT = 256;

    /** Probe and hysteresis settings used by facility scanners; every threshold stays in data. */
    public record Sampling(int stableSamples, int probeReach, int coverHeight) {
        public Sampling {
            if (stableSamples < 1 || stableSamples > MAX_STABLE_SAMPLES) {
                throw new IllegalArgumentException("sampling.stable_samples must be between 1 and "
                    + MAX_STABLE_SAMPLES + ": " + stableSamples);
            }
            if (probeReach < 0 || probeReach > MAX_PROBE_REACH) {
                throw new IllegalArgumentException("sampling.probe_reach must be between 0 and "
                    + MAX_PROBE_REACH + ": " + probeReach);
            }
            if (coverHeight < 0 || coverHeight > MAX_COVER_HEIGHT) {
                throw new IllegalArgumentException("sampling.cover_height must be between 0 and "
                    + MAX_COVER_HEIGHT + ": " + coverHeight);
            }
        }

        public static Sampling defaults() {
            return new Sampling(DEFAULT_STABLE_SAMPLES, DEFAULT_PROBE_REACH, DEFAULT_COVER_HEIGHT);
        }
    }

    public record Root(String id, Optional<String> name, BuildingCondition when, List<BuildingEffect> effects,
                       Map<String, Double> attributes) {
        public Root {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(when, "when");
            Objects.requireNonNull(effects, "effects");
            Objects.requireNonNull(attributes, "attributes");
            effects = List.copyOf(effects);
            java.util.LinkedHashMap<String, Double> copied = new java.util.LinkedHashMap<>();
            attributes.forEach((key, value) -> {
                if (key == null || key.isBlank() || value == null || !Double.isFinite(value)) {
                    throw new IllegalArgumentException("root attributes must be named finite numbers");
                }
                copied.put(key, value);
            });
            attributes = java.util.Collections.unmodifiableMap(copied);
        }

        public Root(String id, Optional<String> name, BuildingCondition when) {
            this(id, name, when, List.of(), Map.of());
        }

        /** One structured numeric attribute declared on the root, or the fallback when it is absent. */
        public double attribute(String key, double fallback) {
            Double held = attributes.get(key);
            return held == null ? fallback : held;
        }
    }

    public record Node(String id, Optional<String> name, Layer layer, String axisId, Optional<String> parent,
            List<String> extraParents, int minGrade, Optional<BuildingCondition> when,
            List<String> requiresMechanism, List<BuildingEffect> effects) {
        public enum Layer {
            STYLE,
            MODE,
            AREA
        }

        public Node {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(axisId, "axisId");
            Objects.requireNonNull(parent, "parent");
            extraParents = extraParents == null ? List.of() : List.copyOf(extraParents);
            Objects.requireNonNull(when, "when");
            Objects.requireNonNull(requiresMechanism, "requiresMechanism");
            Objects.requireNonNull(effects, "effects");
            if (minGrade < BuildingInput.MIN_GRADE || minGrade > BuildingInput.MAX_GRADE) {
                throw new IllegalArgumentException("node min_grade must be between 0 and 2: " + minGrade);
            }
            requiresMechanism = List.copyOf(requiresMechanism);
            effects = List.copyOf(effects);
        }

        public Node(String id, Optional<String> name, Layer layer, String axisId, Optional<String> parent,
                int minGrade, Optional<BuildingCondition> when, List<String> requiresMechanism,
                List<BuildingEffect> effects) {
            this(id, name, layer, axisId, parent, List.of(), minGrade, when, requiresMechanism, effects);
        }

        /** Every prerequisite node id declared by this node, primary parent first. */
        public List<String> parents() {
            List<String> all = new java.util.ArrayList<>();
            parent.ifPresent(all::add);
            all.addAll(extraParents);
            return List.copyOf(all);
        }

        public BuildingCondition condition() {
            return when.orElseGet(BuildingCondition::always);
        }
    }

    public record Craft(String id, Optional<String> name, BuildingCondition when, int minGrade,
            List<String> requiresMechanism, List<BuildingEffect> effects) {
        public Craft {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(when, "when");
            Objects.requireNonNull(requiresMechanism, "requiresMechanism");
            Objects.requireNonNull(effects, "effects");
            if (minGrade < BuildingInput.MIN_GRADE || minGrade > BuildingInput.MAX_GRADE) {
                throw new IllegalArgumentException("craft min_grade must be between 0 and 2: " + minGrade);
            }
            requiresMechanism = List.copyOf(requiresMechanism);
            effects = List.copyOf(effects);
        }
    }

    public record Beauty(String id, Optional<String> name, BuildingCondition when, int minGrade,
            List<String> requiresMechanism, List<BuildingEffect> effects, double scenery) {
        public Beauty {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(when, "when");
            Objects.requireNonNull(requiresMechanism, "requiresMechanism");
            Objects.requireNonNull(effects, "effects");
            if (minGrade < BuildingInput.MIN_GRADE || minGrade > BuildingInput.MAX_GRADE) {
                throw new IllegalArgumentException("beauty min_grade must be between 0 and 2: " + minGrade);
            }
            if (!Double.isFinite(scenery) || scenery < 0.0D) {
                throw new IllegalArgumentException("beauty scenery must be a non-negative finite number: " + scenery);
            }
            requiresMechanism = List.copyOf(requiresMechanism);
            effects = List.copyOf(effects);
        }
    }

    /**
     * One declared trait chain on a panel: an ordered list of node ids. The panel is either {@code area} (the
     * facility panel, whose steps are AREA nodes) or a style id (that style's subarea panel, whose steps are STYLE
     * nodes on that style). The tier of a step is its index plus one.
     */
    public record Chain(String id, String panel, List<String> steps) {
        public Chain {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(panel, "panel");
            Objects.requireNonNull(steps, "steps");
            if (id.isBlank()) {
                throw new IllegalArgumentException("chain id must not be blank");
            }
            if (panel.isBlank()) {
                throw new IllegalArgumentException("chain panel must not be blank");
            }
            if (steps.isEmpty() || steps.size() > MAX_CHAIN_STEPS) {
                throw new IllegalArgumentException("chain '" + id + "' must have between 1 and "
                    + MAX_CHAIN_STEPS + " steps");
            }
            java.util.LinkedHashSet<String> unique = new java.util.LinkedHashSet<>();
            for (String step : steps) {
                if (step == null || step.isBlank()) {
                    throw new IllegalArgumentException("chain '" + id + "' has a blank step");
                }
                if (!unique.add(step)) {
                    throw new IllegalArgumentException("chain '" + id + "' names node '" + step + "' twice");
                }
            }
            steps = List.copyOf(unique);
        }

        /** The tier (1-based) of a node in this chain, or 0 when it is not a step. */
        public int tierOf(String nodeId) {
            return steps.indexOf(nodeId) + 1;
        }
    }

    private final ResourceLocation id;
    private final ResourceLocation facility;
    private final Optional<String> variant;
    private final int schemaVersion;
    private final int craftSlots;
    private final int beautySlots;
    private final Sampling sampling;
    private final Map<String, Double> parameters;
    private final List<Root> styles;
    private final List<Root> modes;
    private final List<Node> nodes;
    private final List<Chain> chains;
    private final List<Craft> craft;
    private final List<Beauty> beauty;

    BuildingProfile(ResourceLocation id, ResourceLocation facility, Optional<String> variant, int schemaVersion,
            int craftSlots, int beautySlots, Sampling sampling, Map<String, Double> parameters, List<Root> styles,
            List<Root> modes, List<Node> nodes, List<Chain> chains, List<Craft> craft, List<Beauty> beauty) {
        this.id = Objects.requireNonNull(id, "id");
        this.facility = Objects.requireNonNull(facility, "facility");
        this.variant = Objects.requireNonNull(variant, "variant");
        this.schemaVersion = schemaVersion;
        this.craftSlots = craftSlots;
        this.beautySlots = beautySlots;
        this.sampling = Objects.requireNonNull(sampling, "sampling");
        Map<String, Double> copied = new LinkedHashMap<>();
        parameters.forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("profile parameters must be named finite numbers");
            }
            copied.put(key, value);
        });
        this.parameters = java.util.Collections.unmodifiableMap(copied);
        this.styles = List.copyOf(styles);
        this.modes = List.copyOf(modes);
        this.nodes = List.copyOf(nodes);
        this.chains = List.copyOf(chains);
        this.craft = List.copyOf(craft);
        this.beauty = List.copyOf(beauty);
    }

    public ResourceLocation id() {
        return id;
    }

    public ResourceLocation facility() {
        return facility;
    }

    public Optional<String> variant() {
        return variant;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public int craftSlots() {
        return craftSlots;
    }

    public int beautySlots() {
        return beautySlots;
    }

    public Sampling sampling() {
        return sampling;
    }

    /** Scanner parameters declared by the profile data pack; empty when the profile declares none. */
    public Map<String, Double> parameters() {
        return parameters;
    }

    /** One declared numeric parameter, or the fallback when the data pack leaves it out. */
    public double parameter(String key, double fallback) {
        Double held = parameters.get(key);
        return held == null ? fallback : held;
    }

    public int intParameter(String key, int fallback) {
        Double held = parameters.get(key);
        return held == null ? fallback : (int) Math.round(held);
    }

    public List<Root> styles() {
        return styles;
    }

    public List<Root> modes() {
        return modes;
    }

    public List<Node> nodes() {
        return nodes;
    }

    /** Trait chains declared by schema 2 profiles; empty for schema 1 and for profiles without chains. */
    public List<Chain> chains() {
        return chains;
    }

    /** The chain a node belongs to, or empty when the node is in no chain. */
    public Optional<Chain> chainOf(String nodeId) {
        Objects.requireNonNull(nodeId, "nodeId");
        for (Chain chain : chains) {
            if (chain.steps().contains(nodeId)) {
                return Optional.of(chain);
            }
        }
        return Optional.empty();
    }

    /** One declared node by id, or empty when the profile has none. */
    public Optional<Node> node(String nodeId) {
        Objects.requireNonNull(nodeId, "nodeId");
        for (Node node : nodes) {
            if (node.id().equals(nodeId)) {
                return Optional.of(node);
            }
        }
        return Optional.empty();
    }

    public List<Craft> craft() {
        return craft;
    }

    public List<Beauty> beauty() {
        return beauty;
    }
}
