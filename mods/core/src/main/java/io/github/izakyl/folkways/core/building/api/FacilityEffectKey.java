package io.github.izakyl.folkways.core.building.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** A registered facility effect key: which facility number a building effect changes. */
public record FacilityEffectKey(ResourceLocation id, Kind kind) {

    /** What the key measures, which fixes how its effects aggregate. */
    public enum Kind {
        /** A fractional bonus such as +0.05 output or +5 percentage points of a chance. */
        BONUS,
        /** An absolute point value such as scenery. */
        POINTS
    }

    public FacilityEffectKey {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
    }
}
