package io.github.izakyl.folkways.core.quality.api;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * Extension point for adding premium chance during a facility's output settlement (building effects arrive
 * here later). Values are fractions: 0.05 adds 5 percentage points. All modifiers are summed before
 * {@link PremiumChance} caps the facility-side total and the overall chance.
 */
@FunctionalInterface
public interface PremiumChanceModifier {

    /** What a modifier may inspect: the facility being settled and its optional area and work activity. */
    record Context(UUID facility, ResourceLocation facilityType, Optional<ResourceLocation> area,
            Optional<ResourceLocation> work, Optional<String> parcelRole, Optional<String> parcelId) {

        public Context {
            Objects.requireNonNull(facility, "facility");
            Objects.requireNonNull(facilityType, "facilityType");
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(work, "work");
            parcelRole = parcelRole == null ? Optional.empty() : parcelRole;
            parcelId = parcelId == null ? Optional.empty() : parcelId;
            parcelRole.ifPresent(value -> require(value, "parcelRole"));
            parcelId.ifPresent(value -> require(value, "parcelId"));
        }

        public Context(UUID facility, ResourceLocation facilityType, Optional<ResourceLocation> area,
                Optional<ResourceLocation> work) {
            this(facility, facilityType, area, work, Optional.empty(), Optional.empty());
        }

        private static String require(String value, String what) {
            if (value.isBlank()) {
                throw new IllegalArgumentException(what + " must not be blank");
            }
            return value;
        }
    }

    /** Extra premium chance for this context, as a fraction. */
    double bonus(Context context);
}
