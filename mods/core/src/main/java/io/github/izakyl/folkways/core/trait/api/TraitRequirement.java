package io.github.izakyl.folkways.core.trait.api;

import java.util.Objects;

/** One flattened leaf requirement of a trait condition with its current value and data-pack target. */
public record TraitRequirement(String metric, String name, double current, double target, boolean satisfied) {

    public TraitRequirement {
        if (metric == null || metric.isBlank()) {
            throw new IllegalArgumentException("trait requirement metric must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("trait requirement " + metric + " needs a name");
        }
        if (!Double.isFinite(current)) {
            current = 0.0D;
        }
        if (!Double.isFinite(target) || target < 0.0D) {
            throw new IllegalArgumentException("trait requirement " + metric + " target must be non-negative finite: "
                + target);
        }
    }

    public static TraitRequirement of(String metric, String name, double current, double target) {
        Objects.requireNonNull(metric, "metric");
        return new TraitRequirement(metric, name, current, target, current >= target);
    }
}
