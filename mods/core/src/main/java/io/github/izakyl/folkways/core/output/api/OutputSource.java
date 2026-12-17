package io.github.izakyl.folkways.core.output.api;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * A facility type's provider of main output: names the facility type it serves and the output profile to draw from
 * for a settlement. An empty profile means the facility has no main output in that context.
 */
public interface OutputSource {

    ResourceLocation facilityType();

    Optional<ResourceLocation> profile(WorkContext context);
}
