package io.github.izakyl.folkways.core.building.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** An effect referenced by a building entry. W9 records it without applying it to any game system. */
public record BuildingEffect(ResourceLocation stat, Operation operation, double value, EffectScope scope) {

    public enum Operation {
        ADD,
        MULTIPLY
    }

    public BuildingEffect {
        Objects.requireNonNull(stat, "stat");
        Objects.requireNonNull(operation, "operation");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("effect value must be finite: " + value);
        }
        scope = scope == null ? EffectScope.facility() : scope;
    }
}
