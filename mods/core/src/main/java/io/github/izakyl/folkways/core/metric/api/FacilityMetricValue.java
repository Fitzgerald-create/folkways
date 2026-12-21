package io.github.izakyl.folkways.core.metric.api;

import java.util.List;
import java.util.Objects;

/**
 * One derived reading for one metric: raw points, normalized 0-1 value, configured display value and the source
 * breakdown. Values of different metrics are never added together.
 */
public record FacilityMetricValue(FacilityMetric metric, double raw, double value, double display,
        List<Contribution> contributions) {

    /** One source's share in a reading of one metric. */
    public record Contribution(FacilityMetricSource source, double weight, double effective) {
        public Contribution {
            Objects.requireNonNull(source, "source");
            if (!Double.isFinite(weight) || !Double.isFinite(effective) || weight < 0.0D || effective < 0.0D) {
                throw new IllegalArgumentException("metric contribution must be finite and non-negative");
            }
        }
    }

    public FacilityMetricValue {
        Objects.requireNonNull(metric, "metric");
        if (!Double.isFinite(raw) || !Double.isFinite(value) || !Double.isFinite(display)
                || raw < 0.0D || value < 0.0D || value > 1.0D || display < 0.0D) {
            throw new IllegalArgumentException("metric reading must be finite and normalized");
        }
        contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
    }

    /** An empty reading for a place or scope with no sources in this metric. */
    public static FacilityMetricValue none(FacilityMetric metric) {
        return new FacilityMetricValue(metric, 0.0D, 0.0D, 0.0D, List.of());
    }
}
