package io.github.izakyl.folkways.core.building.api;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Everything a building profile evaluates against: grade, metrics and available mechanisms. */
public final class BuildingInput {

    public static final int MIN_GRADE = 0;
    public static final int MAX_GRADE = 2;

    private final int grade;
    private final BuildingMetrics self;
    private final BuildingMetrics linked;
    private final Set<String> mechanisms;

    private BuildingInput(Builder builder) {
        if (builder.grade < MIN_GRADE || builder.grade > MAX_GRADE) {
            throw new IllegalArgumentException(
                "grade must be between " + MIN_GRADE + " and " + MAX_GRADE + ": " + builder.grade);
        }
        grade = builder.grade;
        self = Objects.requireNonNull(builder.self, "self");
        linked = Objects.requireNonNull(builder.linked, "linked");
        mechanisms = Collections.unmodifiableSet(new LinkedHashSet<>(builder.mechanisms));
    }

    public static Builder builder(int grade) {
        return new Builder(grade);
    }

    public int grade() {
        return grade;
    }

    public BuildingMetrics self() {
        return self;
    }

    public BuildingMetrics linked() {
        return linked;
    }

    public Set<String> mechanisms() {
        return mechanisms;
    }

    public static final class Builder {
        private final int grade;
        private BuildingMetrics self = BuildingMetrics.empty();
        private BuildingMetrics linked = BuildingMetrics.empty();
        private final Set<String> mechanisms = new LinkedHashSet<>();

        private Builder(int grade) {
            this.grade = grade;
        }

        public Builder self(BuildingMetrics value) {
            self = Objects.requireNonNull(value, "self");
            return this;
        }

        public Builder linked(BuildingMetrics value) {
            linked = Objects.requireNonNull(value, "linked");
            return this;
        }

        public Builder mechanisms(Collection<String> values) {
            Objects.requireNonNull(values, "mechanisms");
            mechanisms.clear();
            values.forEach(this::mechanism);
            return this;
        }

        public Builder mechanism(String value) {
            Objects.requireNonNull(value, "mechanism");
            if (value.isBlank()) {
                throw new IllegalArgumentException("mechanism id must not be blank");
            }
            mechanisms.add(value);
            return this;
        }

        public BuildingInput build() {
            return new BuildingInput(this);
        }
    }
}
