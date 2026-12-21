package io.github.izakyl.folkways.core.metric.api;

/** One of the independent facility metrics read by the unified metric field. */
public enum FacilityMetric {
    LEISURE("leisure"),
    SCENERY("scenery");

    private final String id;

    FacilityMetric(String id) {
        this.id = id;
    }

    /** The stable config id of this metric. */
    public String id() {
        return id;
    }
}
