package io.github.izakyl.folkways.core.trait.api;

import java.util.Map;
import java.util.Objects;

/** One tier of a trait line: its data-pack condition and the effects it contributes when active. */
public record TraitLevel(int tier, String name, TraitCondition condition, Map<String, Double> effects) {

    public TraitLevel {
        if (tier < 1) {
            throw new IllegalArgumentException("trait level tier must be at least 1: " + tier);
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("trait level " + tier + " needs a name");
        }
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(effects, "effects");
        effects = Map.copyOf(effects);
        for (Map.Entry<String, Double> effect : effects.entrySet()) {
            if (effect.getKey() == null || effect.getKey().isBlank()) {
                throw new IllegalArgumentException("trait level " + tier + " has a blank effect key");
            }
            if (effect.getValue() == null || !Double.isFinite(effect.getValue())) {
                throw new IllegalArgumentException("trait level " + tier + " effect " + effect.getKey()
                    + " must be finite");
            }
        }
    }

    public double effect(String key) {
        return effects.getOrDefault(key, 0.0D);
    }
}
