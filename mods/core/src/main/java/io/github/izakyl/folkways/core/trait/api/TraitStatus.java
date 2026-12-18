package io.github.izakyl.folkways.core.trait.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The evaluated state and hover data of one trait level. Every level (unlocked or locked) carries its condition
 * requirements with current/target values and the missing leaf requirements; active marks the levels whose effects
 * currently count after the line's highest-tier or stacking rule.
 */
public record TraitStatus(String lineId, String lineName, int tier, String name, boolean stack,
        TraitConditionCheck condition, Map<String, Double> effects, boolean active) {

    public TraitStatus {
        if (lineId == null || lineId.isBlank()) {
            throw new IllegalArgumentException("trait status line id must not be blank");
        }
        if (lineName == null || lineName.isBlank()) {
            throw new IllegalArgumentException("trait status line " + lineId + " needs a name");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("trait status level needs a name");
        }
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(effects, "effects");
        effects = Map.copyOf(effects);
    }

    public boolean unlocked() {
        return condition.satisfied();
    }

    public List<TraitRequirement> requirements() {
        return condition.requirements();
    }

    public List<TraitRequirement> missing() {
        return condition.missing();
    }

    public double effect(String key) {
        return effects.getOrDefault(key, 0.0D);
    }

    TraitStatus active(boolean active) {
        return new TraitStatus(lineId, lineName, tier, name, stack, condition, effects, active);
    }
}
