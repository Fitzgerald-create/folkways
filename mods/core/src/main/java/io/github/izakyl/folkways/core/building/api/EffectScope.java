package io.github.izakyl.folkways.core.building.api;

import java.util.Objects;
import java.util.Optional;

/** The range in which a building effect applies. Facility-wide scopes never include a narrower scope by query. */
public sealed interface EffectScope permits EffectScope.Facility, EffectScope.Parcel, EffectScope.Cell,
        EffectScope.Entity, EffectScope.Work, EffectScope.SubareaStyle {

    /** Whether this scope applies to the supplied query context. */
    boolean matches(EffectContext context);

    static EffectScope facility() {
        return Facility.INSTANCE;
    }

    /** The whole facility; the default when a data pack omits a scope. */
    record Facility() implements EffectScope {
        public static final Facility INSTANCE = new Facility();

        @Override
        public boolean matches(EffectContext context) {
            Objects.requireNonNull(context, "context");
            return true;
        }
    }

    /** A single parcel, selected by its role, its id, or both. */
    record Parcel(Optional<String> role, Optional<String> id) implements EffectScope {
        public Parcel {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(id, "id");
            role.ifPresent(value -> requireText(value, "parcel role"));
            id.ifPresent(value -> requireText(value, "parcel id"));
            if (role.isEmpty() && id.isEmpty()) {
                throw new IllegalArgumentException("parcel scope needs a role or an id");
            }
        }

        @Override
        public boolean matches(EffectContext context) {
            Objects.requireNonNull(context, "context");
            return role.map(value -> value.equals(context.parcelRole().orElse(null))).orElse(true)
                && id.map(value -> value.equals(context.parcelId().orElse(null))).orElse(true);
        }
    }

    /** Cells inside the facility matching every declared property. */
    record Cell(Optional<String> predicate, Optional<Boolean> covered, Optional<Boolean> understory)
            implements EffectScope {
        public Cell {
            Objects.requireNonNull(predicate, "predicate");
            Objects.requireNonNull(covered, "covered");
            Objects.requireNonNull(understory, "understory");
            predicate.ifPresent(value -> requireText(value, "cell predicate"));
            if (predicate.isEmpty() && covered.isEmpty() && understory.isEmpty()) {
                throw new IllegalArgumentException("cell scope needs a predicate, covered or understory");
            }
        }

        @Override
        public boolean matches(EffectContext context) {
            Objects.requireNonNull(context, "context");
            return predicate.map(value -> value.equals(context.cellPredicate().orElse(null))).orElse(true)
                && covered.map(value -> value.equals(context.covered().orElse(null))).orElse(true)
                && understory.map(value -> value.equals(context.understory().orElse(null))).orElse(true);
        }
    }

    /** Entities kept in a parcel selected by role, id, or both. */
    record Entity(Optional<String> role, Optional<String> id) implements EffectScope {
        public Entity {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(id, "id");
            role.ifPresent(value -> requireText(value, "entity role"));
            id.ifPresent(value -> requireText(value, "entity id"));
            if (role.isEmpty() && id.isEmpty()) {
                throw new IllegalArgumentException("entity scope needs a role or an id");
            }
        }

        @Override
        public boolean matches(EffectContext context) {
            Objects.requireNonNull(context, "context");
            return role.map(value -> value.equals(context.entityParcelRole().orElse(null))).orElse(true)
                && id.map(value -> value.equals(context.entityParcelId().orElse(null))).orElse(true);
        }
    }

    /** A single work activity. */
    record Work(String work) implements EffectScope {
        public Work {
            requireText(work, "work id");
        }

        @Override
        public boolean matches(EffectContext context) {
            Objects.requireNonNull(context, "context");
            return work.equals(context.work().orElse(null));
        }
    }

    /** A subarea of a facility selected by its current style, such as {@code greenhouse}; needs a subarea context. */
    record SubareaStyle(String style) implements EffectScope {
        public SubareaStyle {
            Objects.requireNonNull(style, "style");
            requireText(style, "subarea style");
        }

        @Override
        public boolean matches(EffectContext context) {
            Objects.requireNonNull(context, "context");
            return style.equals(context.subareaStyle().orElse(null));
        }
    }

    private static void requireText(String value, String what) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be blank");
        }
    }
}
