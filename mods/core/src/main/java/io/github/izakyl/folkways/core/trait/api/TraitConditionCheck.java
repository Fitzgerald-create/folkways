package io.github.izakyl.folkways.core.trait.api;

import java.util.List;
import java.util.Objects;

/**
 * The pure result of checking one trait condition against counted metrics. All leaf requirements keep their
 * current and target value for hover data; missing lists the unmet leaves only when the condition as a whole fails.
 */
public record TraitConditionCheck(boolean satisfied, List<TraitRequirement> requirements) {

    public TraitConditionCheck {
        Objects.requireNonNull(requirements, "requirements");
        requirements = List.copyOf(requirements);
    }

    public List<TraitRequirement> missing() {
        if (satisfied) {
            return List.of();
        }
        return requirements.stream().filter(requirement -> !requirement.satisfied()).toList();
    }
}
