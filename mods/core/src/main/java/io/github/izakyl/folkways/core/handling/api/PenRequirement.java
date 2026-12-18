package io.github.izakyl.folkways.core.handling.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** What a target pen must offer the incoming animal: its species, its function, and room for a number of them. */
public record PenRequirement(ResourceLocation species, PenFunction function, int count) {

    public PenRequirement {
        Objects.requireNonNull(species, "species");
        Objects.requireNonNull(function, "function");
        if (count <= 0) {
            throw new IllegalArgumentException("a pen request needs a positive count, not " + count);
        }
    }

    public static PenRequirement of(ResourceLocation species, PenFunction function) {
        return new PenRequirement(species, function, 1);
    }
}
