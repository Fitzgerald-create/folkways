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
            Optional<ResourceLocation> work) {

        public Context {
            Objects.requireNonNull(facility, "facility");
            Objects.requireNonNull(facilityType, "facilityType");
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(work, "work");
        }
    }

    /** Extra premium chance for this context, as a fraction. */
    double bonus(Context context);
}
