package io.github.izakyl.folkways.core.handling.api;

import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/** Live facts about a candidate pen, read by the colony's pasture layer on the server thread. */
public interface PenFacts {

    PenFunction function(PenRef pen);

    Set<ResourceLocation> species(PenRef pen);

    int capacity(PenRef pen);

    int occupancy(PenRef pen);

    boolean reachable(PenRef pen);
}
