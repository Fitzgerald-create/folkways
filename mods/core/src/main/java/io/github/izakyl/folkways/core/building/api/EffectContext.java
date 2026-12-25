package io.github.izakyl.folkways.core.building.api;

import java.util.Objects;
import java.util.Optional;

/** The location, entity and activity a caller asks effects for. */
public final class EffectContext {

    private final Optional<String> parcelRole;
    private final Optional<String> parcelId;
    private final Optional<String> cellPredicate;
    private final Optional<Boolean> covered;
    private final Optional<Boolean> understory;
    private final Optional<String> entityParcelRole;
    private final Optional<String> entityParcelId;
    private final Optional<String> work;
    private final Optional<String> subareaStyle;

    private EffectContext(Builder builder) {
        parcelRole = Optional.ofNullable(builder.parcelRole);
        parcelId = Optional.ofNullable(builder.parcelId);
        cellPredicate = Optional.ofNullable(builder.cellPredicate);
        covered = Optional.ofNullable(builder.covered);
        understory = Optional.ofNullable(builder.understory);
        entityParcelRole = Optional.ofNullable(builder.entityParcelRole);
        entityParcelId = Optional.ofNullable(builder.entityParcelId);
        work = Optional.ofNullable(builder.work);
        subareaStyle = Optional.ofNullable(builder.subareaStyle);
    }

    /** A facility-wide query: only facility-scoped effects apply. */
    public static EffectContext facility() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Optional<String> parcelRole() {
        return parcelRole;
    }

    public Optional<String> parcelId() {
        return parcelId;
    }

    public Optional<String> cellPredicate() {
        return cellPredicate;
    }

    public Optional<Boolean> covered() {
        return covered;
    }

    public Optional<Boolean> understory() {
        return understory;
    }

    public Optional<String> entityParcelRole() {
        return entityParcelRole;
    }

    public Optional<String> entityParcelId() {
        return entityParcelId;
    }

    public Optional<String> work() {
        return work;
    }

    /** The current style of the subarea this query is for, when one is known. */
    public Optional<String> subareaStyle() {
        return subareaStyle;
    }

    public static final class Builder {
        private String parcelRole;
        private String parcelId;
        private String cellPredicate;
        private Boolean covered;
        private Boolean understory;
        private String entityParcelRole;
        private String entityParcelId;
        private String work;
        private String subareaStyle;

        private Builder() {
        }

        public Builder parcelRole(String value) {
            parcelRole = requireText(value, "parcel role");
            return this;
        }

        public Builder parcelId(String value) {
            parcelId = requireText(value, "parcel id");
            return this;
        }

        public Builder cellPredicate(String value) {
            cellPredicate = requireText(value, "cell predicate");
            return this;
        }

        public Builder covered(boolean value) {
            covered = value;
            return this;
        }

        public Builder understory(boolean value) {
            understory = value;
            return this;
        }

        public Builder entityParcelRole(String value) {
            entityParcelRole = requireText(value, "entity parcel role");
            return this;
        }

        public Builder entityParcelId(String value) {
            entityParcelId = requireText(value, "entity parcel id");
            return this;
        }

        public Builder work(String value) {
            work = requireText(value, "work id");
            return this;
        }

        public Builder subareaStyle(String value) {
            subareaStyle = requireText(value, "subarea style");
            return this;
        }

        public EffectContext build() {
            return new EffectContext(this);
        }

        private static String requireText(String value, String what) {
            Objects.requireNonNull(value, what);
            if (value.isBlank()) {
                throw new IllegalArgumentException(what + " must not be blank");
            }
            return value;
        }
    }
}
