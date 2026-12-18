package io.github.izakyl.folkways.core.trait.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A data-defined trait condition. Conditions are pure data: a threshold compares one named metric with its
 * data-pack target and all/any combine child conditions. Evaluation never scans the world; the caller supplies the
 * metric values already counted from existing evidence.
 */
public sealed interface TraitCondition {

    TraitConditionCheck check(Map<String, Double> metrics);

    record AtLeast(String metric, String name, double atLeast) implements TraitCondition {

        public AtLeast {
            if (metric == null || metric.isBlank()) {
                throw new IllegalArgumentException("trait condition metric must not be blank");
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("trait condition " + metric + " needs a name");
            }
            if (!Double.isFinite(atLeast) || atLeast < 0.0D) {
                throw new IllegalArgumentException("trait condition " + metric
                    + " at_least must be non-negative finite: " + atLeast);
            }
        }

        @Override
        public TraitConditionCheck check(Map<String, Double> metrics) {
            Objects.requireNonNull(metrics, "metrics");
            Double found = metrics.get(metric);
            double current = found == null || !Double.isFinite(found) ? 0.0D : found;
            boolean satisfied = current >= atLeast;
            return new TraitConditionCheck(satisfied,
                List.of(new TraitRequirement(metric, name, current, atLeast, satisfied)));
        }
    }

    record All(List<TraitCondition> conditions) implements TraitCondition {

        public All {
            Objects.requireNonNull(conditions, "conditions");
            conditions = List.copyOf(conditions);
            if (conditions.isEmpty() || conditions.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("trait all condition needs at least one non-null condition");
            }
        }

        @Override
        public TraitConditionCheck check(Map<String, Double> metrics) {
            Objects.requireNonNull(metrics, "metrics");
            List<TraitRequirement> requirements = new ArrayList<>();
            boolean satisfied = true;
            for (TraitCondition condition : conditions) {
                TraitConditionCheck child = condition.check(metrics);
                requirements.addAll(child.requirements());
                satisfied &= child.satisfied();
            }
            return new TraitConditionCheck(satisfied, List.copyOf(requirements));
        }
    }

    record Any(List<TraitCondition> conditions) implements TraitCondition {

        public Any {
            Objects.requireNonNull(conditions, "conditions");
            conditions = List.copyOf(conditions);
            if (conditions.isEmpty() || conditions.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("trait any condition needs at least one non-null condition");
            }
        }

        @Override
        public TraitConditionCheck check(Map<String, Double> metrics) {
            Objects.requireNonNull(metrics, "metrics");
            List<TraitRequirement> requirements = new ArrayList<>();
            boolean satisfied = false;
            for (TraitCondition condition : conditions) {
                TraitConditionCheck child = condition.check(metrics);
                requirements.addAll(child.requirements());
                satisfied |= child.satisfied();
            }
            return new TraitConditionCheck(satisfied, List.copyOf(requirements));
        }
    }
}
