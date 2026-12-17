package io.github.izakyl.folkways.core.building.api;

import java.util.List;
import java.util.Objects;

/** A data-pack condition tree. It only combines numeric metric comparisons; there is no script expression. */
public sealed interface BuildingCondition permits BuildingCondition.All, BuildingCondition.Any,
        BuildingCondition.None, BuildingCondition.Compare {

    enum ConditionScope {
        SELF,
        LINKED
    }

    enum Operator {
        AT_LEAST,
        AT_MOST,
        ABOVE,
        BELOW,
        EQUALS
    }

    record All(List<BuildingCondition> conditions) implements BuildingCondition {
        public All {
            Objects.requireNonNull(conditions, "conditions");
            conditions = List.copyOf(conditions);
        }
    }

    record Any(List<BuildingCondition> conditions) implements BuildingCondition {
        public Any {
            Objects.requireNonNull(conditions, "conditions");
            conditions = List.copyOf(conditions);
        }
    }

    record None(List<BuildingCondition> conditions) implements BuildingCondition {
        public None {
            Objects.requireNonNull(conditions, "conditions");
            conditions = List.copyOf(conditions);
        }
    }

    record Compare(String metric, ConditionScope scope, Operator operator, double value, int minSample)
            implements BuildingCondition {
        public Compare {
            Objects.requireNonNull(metric, "metric");
            if (metric.isBlank()) {
                throw new IllegalArgumentException("condition metric must not be blank");
            }
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(operator, "operator");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("condition value must be finite: " + value);
            }
            if (minSample < 0) {
                throw new IllegalArgumentException("condition min sample must not be negative: " + minSample);
            }
        }
    }

    /** A condition that always holds; used when an entry omits {@code when}. */
    static BuildingCondition always() {
        return new All(List.of());
    }
}
