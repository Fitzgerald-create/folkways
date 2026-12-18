package io.github.izakyl.folkways.core.assignment.api;

import java.util.Optional;

/**
 * One resident's state toward one concrete facility instance. The four states are mutually exclusive; a facility
 * with no stored state reads as {@link #NORMAL}. These states layer on top of the vocation licences and never grant
 * a vocation, tool, pace or output the resident did not already have.
 */
public enum AssignmentState {

    PRIORITY("priority"),
    EXCLUSIVE("exclusive"),
    NORMAL("normal"),
    IGNORE("ignore");

    public static final AssignmentState DEFAULT = NORMAL;

    private final String key;

    AssignmentState(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public static Optional<AssignmentState> parse(String key) {
        if (key == null) {
            return Optional.empty();
        }
        for (AssignmentState state : values()) {
            if (state.key.equals(key)) {
                return Optional.of(state);
            }
        }
        return Optional.empty();
    }
}
