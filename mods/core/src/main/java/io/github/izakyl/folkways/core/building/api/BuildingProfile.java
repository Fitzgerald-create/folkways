package io.github.izakyl.folkways.core.building.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/** A parsed and validated building profile. Results of evaluation are never stored in a save. */
public final class BuildingProfile {

    public static final int SCHEMA_VERSION = 1;
    public static final int DEFAULT_CRAFT_SLOTS = 2;
    public static final int DEFAULT_BEAUTY_SLOTS = 1;

    public record Root(String id, Optional<String> name, BuildingCondition when) {
        public Root {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(when, "when");
        }
    }

    public record Node(String id, Optional<String> name, Layer layer, String axisId, Optional<String> parent,
            int minGrade, Optional<BuildingCondition> when, List<String> requiresMechanism,
            List<BuildingEffect> effects) {
        public enum Layer {
            STYLE,
            MODE
        }

        public Node {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(axisId, "axisId");
            Objects.requireNonNull(parent, "parent");
            Objects.requireNonNull(when, "when");
            Objects.requireNonNull(requiresMechanism, "requiresMechanism");
            Objects.requireNonNull(effects, "effects");
            if (minGrade < BuildingInput.MIN_GRADE || minGrade > BuildingInput.MAX_GRADE) {
                throw new IllegalArgumentException("node min_grade must be between 0 and 2: " + minGrade);
            }
            requiresMechanism = List.copyOf(requiresMechanism);
            effects = List.copyOf(effects);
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

    private final ResourceLocation id;
    private final ResourceLocation facility;
    private final Optional<String> variant;
    private final int schemaVersion;
    private final int craftSlots;
    private final int beautySlots;
    private final List<Root> styles;
    private final List<Root> modes;
    private final List<Node> nodes;
    private final List<Craft> craft;
    private final List<Beauty> beauty;

    BuildingProfile(ResourceLocation id, ResourceLocation facility, Optional<String> variant, int schemaVersion,
            int craftSlots, int beautySlots, List<Root> styles, List<Root> modes, List<Node> nodes, List<Craft> craft,
            List<Beauty> beauty) {
        this.id = Objects.requireNonNull(id, "id");
        this.facility = Objects.requireNonNull(facility, "facility");
        this.variant = Objects.requireNonNull(variant, "variant");
        this.schemaVersion = schemaVersion;
        this.craftSlots = craftSlots;
        this.beautySlots = beautySlots;
        this.styles = List.copyOf(styles);
        this.modes = List.copyOf(modes);
        this.nodes = List.copyOf(nodes);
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

    public List<Root> styles() {
        return styles;
    }

    public List<Root> modes() {
        return modes;
    }

    public List<Node> nodes() {
        return nodes;
    }

    public List<Craft> craft() {
        return craft;
    }

    public List<Beauty> beauty() {
        return beauty;
    }
}
