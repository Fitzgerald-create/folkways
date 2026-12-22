package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.facility.api.control.Value;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * One subarea state a facility offers, as data: the parent it belongs to, what it is called, the parcel role and
 * settings it takes, the rule it asks of the ground, the structure it builds when it is set (if any) and the world
 * metrics its current form is read from. No facility and no state is named in code: a state exists only where a data
 * pack declares one, so the right-click menu of a subarea is made of what its parent facility's configuration says.
 */
public record SubareaKindConfig(ResourceLocation id, Optional<ResourceLocation> parentFacility,
        Optional<ResourceLocation> parentCategory, String label, Optional<ResourceLocation> icon,
        Optional<ResourceLocation> role, Map<String, Value> settings, AreaRule areaRule, boolean rectangleOnly,
        Optional<Build> build, CurrentStyle currentStyle) {

    public SubareaKindConfig {
        Objects.requireNonNull(id, "id");
        parentFacility = parentFacility == null ? Optional.empty() : parentFacility;
        parentCategory = parentCategory == null ? Optional.empty() : parentCategory;
        Objects.requireNonNull(label, "label");
        if (label.isBlank()) {
            throw new IllegalArgumentException("subarea state " + id + " has a blank label");
        }
        if (parentFacility.isEmpty() && parentCategory.isEmpty()) {
            throw new IllegalArgumentException("subarea state " + id + " names neither a parent facility nor a category");
        }
        icon = icon == null ? Optional.empty() : icon;
        role = role == null ? Optional.empty() : role;
        role.ifPresent(ParcelRoles::require);
        settings = settings == null ? Map.of() : Map.copyOf(settings);
        Objects.requireNonNull(areaRule, "areaRule");
        build = build == null ? Optional.empty() : build;
        Objects.requireNonNull(currentStyle, "currentStyle");
    }

    /** Whether this state belongs to that parent facility. */
    public boolean ofFacility(ResourceLocation facility) {
        return facility != null && parentFacility.filter(facility::equals).isPresent();
    }

    /** Whether this state belongs to that parent category, for a facility that names none of its own. */
    public boolean ofCategory(ResourceLocation category) {
        return category != null && parentCategory.filter(category::equals).isPresent();
    }

    /**
     * What a state asks of the ground it is set on, counted in ground columns. A {@code maxCells} of zero is no
     * upper bound at all; {@code autoSplit} says that ground over the bound is to be split into several subareas of
     * the same state rather than refused.
     */
    public record AreaRule(int minCells, int maxCells, boolean autoSplit) {

        public static final AreaRule ANY = new AreaRule(0, 0, false);

        public AreaRule {
            if (minCells < 0 || maxCells < 0) {
                throw new IllegalArgumentException("an area rule takes counts of zero or more");
            }
        }

        public boolean bounded() {
            return maxCells > 0;
        }

        /** Whether ground of that many columns may take this state as it stands. */
        public boolean allows(int area) {
            return area >= minCells && (!bounded() || area <= maxCells);
        }

        /** Whether ground of that many columns has to be split before it can take this state. */
        public boolean needsSplit(int area) {
            return bounded() && area > maxCells && autoSplit;
        }
    }

    /** The structure a state builds when it is set, and the parameters it is built with. */
    public record Build(ResourceLocation structure, Map<String, String> parameters) {

        public Build {
            Objects.requireNonNull(structure, "structure");
            parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
        }
    }

    /**
     * Where a subarea's current form is read from: a building profile, the metrics it is judged by, and, for a state
     * that builds a structure, the style that means the structure stands (for example {@code greenhouse} for a shed).
     */
    public record CurrentStyle(Optional<ResourceLocation> profile, List<String> metrics, Optional<String> style) {

        public static final CurrentStyle NONE = new CurrentStyle(Optional.empty(), List.of(), Optional.empty());

        public CurrentStyle {
            profile = profile == null ? Optional.empty() : profile;
            metrics = metrics == null ? List.of() : List.copyOf(metrics);
            style = style == null ? Optional.empty() : style;
        }

        /** A reading with no expected style of its own. */
        public CurrentStyle(Optional<ResourceLocation> profile, List<String> metrics) {
            this(profile, metrics, Optional.empty());
        }
    }
}
