package io.github.izakyl.folkways.core.scenery.api;

import java.util.List;
import java.util.Objects;

/** One derived scenery reading: raw points, normalized 0-1 value, 0-100 display value and its source breakdown. */
public record SceneryValue(double raw, double value, double display, List<Contribution> contributions) {

    /** One source's share in a reading. */
    public record Contribution(ScenerySource source, double weight, double effective) {
        public Contribution {
            Objects.requireNonNull(source, "source");
            if (!Double.isFinite(weight) || !Double.isFinite(effective) || weight < 0.0D || effective < 0.0D) {
                throw new IllegalArgumentException("scenery contribution must be finite and non-negative");
            }
        }
    }

    public SceneryValue {
        if (!Double.isFinite(raw) || !Double.isFinite(value) || !Double.isFinite(display)
                || raw < 0.0D || value < 0.0D || value > 1.0D || display < 0.0D) {
            throw new IllegalArgumentException("scenery reading must be finite and normalized");
        }
        contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
    }

    /** An empty reading for a place or scope with no sources. */
    public static SceneryValue none(double displayScale) {
        return new SceneryValue(0.0D, 0.0D, 0.0D, List.of());
    }
}
