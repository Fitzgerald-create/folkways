package io.github.izakyl.folkways.core.output.api;

import io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * What one settlement is for: the facility, its type, an optional subarea and work activity, and the cycle. The
 * same context is handed to modifiers so their scope decides whether they reach this settlement.
 */
public record WorkContext(
    UUID facility,
    ResourceLocation facilityType,
    Optional<ResourceLocation> area,
    Optional<ResourceLocation> work,
    OutputCycle cycle,
    Optional<String> parcelRole,
    Optional<String> parcelId) {

    public WorkContext {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        Objects.requireNonNull(area, "area");
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(cycle, "cycle");
        parcelRole = parcelRole == null ? Optional.empty() : parcelRole;
        parcelId = parcelId == null ? Optional.empty() : parcelId;
        parcelRole.ifPresent(value -> requireText(value, "parcelRole"));
        parcelId.ifPresent(value -> requireText(value, "parcelId"));
    }

    public WorkContext(UUID facility, ResourceLocation facilityType, OutputCycle cycle) {
        this(facility, facilityType, Optional.empty(), Optional.empty(), cycle, Optional.empty(), Optional.empty());
    }

    public WorkContext(UUID facility, ResourceLocation facilityType, Optional<ResourceLocation> area,
            OutputCycle cycle) {
        this(facility, facilityType, area, Optional.empty(), cycle, Optional.empty(), Optional.empty());
    }

    public WorkContext(UUID facility, ResourceLocation facilityType, Optional<ResourceLocation> area,
            Optional<ResourceLocation> work, OutputCycle cycle) {
        this(facility, facilityType, area, work, cycle, Optional.empty(), Optional.empty());
    }

    private static String requireText(String value, String what) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be blank");
        }
        return value;
    }

    /** The view premium-chance modifiers receive for this settlement. */
    public PremiumChanceModifier.Context premiumChanceContext() {
        return new PremiumChanceModifier.Context(facility, facilityType, area, work, parcelRole, parcelId);
    }
}
