package io.github.izakyl.folkways.core.output.api;

/** Identifies one settlement cycle of a facility's main output. */
public record OutputCycle(long index) {

    public static final OutputCycle FIRST = new OutputCycle(0);

    public OutputCycle {
        if (index < 0) {
            throw new IllegalArgumentException("output cycle index must not be negative: " + index);
        }
    }

    public OutputCycle next() {
        return new OutputCycle(index + 1);
    }
}
