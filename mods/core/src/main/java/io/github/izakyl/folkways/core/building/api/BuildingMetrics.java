package io.github.izakyl.folkways.core.building.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** The metric readings visible to a building evaluation. */
public final class BuildingMetrics {

    public record Sample(double value, int samples) {
        public Sample {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("metric value must be finite: " + value);
            }
            if (samples < 0) {
                throw new IllegalArgumentException("sample count must not be negative: " + samples);
            }
        }
    }

    private static final BuildingMetrics EMPTY = new BuildingMetrics(Map.of());

    private final Map<String, Sample> values;

    private BuildingMetrics(Map<String, Sample> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    public static BuildingMetrics empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Optional<Sample> of(String metric) {
        Objects.requireNonNull(metric, "metric");
        return Optional.ofNullable(values.get(metric));
    }

    public Map<String, Sample> all() {
        return values;
    }

    public static final class Builder {
        private final Map<String, Sample> values = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder metric(String metric, double value) {
            return metric(metric, value, 1);
        }

        public Builder metric(String metric, double value, int samples) {
            Objects.requireNonNull(metric, "metric");
            if (metric.isBlank()) {
                throw new IllegalArgumentException("metric name must not be blank");
            }
            if (values.containsKey(metric)) {
                throw new IllegalArgumentException("metric '" + metric + "' is already set");
            }
            values.put(metric, new Sample(value, samples));
            return this;
        }

        public BuildingMetrics build() {
            return new BuildingMetrics(values);
        }
    }
}
