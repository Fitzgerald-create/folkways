package io.github.izakyl.folkways.core.leisure.api;

import java.util.List;
import java.util.Objects;

/** One derived leisure reading: raw points, normalized 0-1 value, 0-100 display value and its source breakdown. */
public record LeisureValue(double raw, double value, double display, List<Contribution> contributions) {

    /** One source's share in a reading. */
    public record Contribution(LeisureSource source, double weight, double effective) {
        public Contribution {
            Objects.requireNonNull(source, "source");
            if (!Double.isFinite(weight) || !Double.isFinite(effective) || weight < 0.0D || effective < 0.0D) {
                throw new IllegalArgumentException("leisure contribution must be finite and non-negative");
            }
        }
    }

    public LeisureValue {
        if (!Double.isFinite(raw) || !Double.isFinite(value) || !Double.isFinite(display)
                || raw < 0.0D || value < 0.0D || value > 1.0D || display < 0.0D) {
            throw new IllegalArgumentException("leisure reading must be finite and normalized");
        }
        contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
    }

    /** An empty reading for a place or scope with no sources. */
    public static LeisureValue none(double displayScale) {
        return new LeisureValue(0.0D, 0.0D, 0.0D, List.of());
    }
}
