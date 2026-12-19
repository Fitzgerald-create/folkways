package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * A registered source of real facility memory events. When unavailable it says why, so the status can explain
 * why no event of that kind is generated instead of fabricating one.
 */
public interface FacilityMemorySource {

    ResourceLocation id();

    Set<FacilityMemoryKind> kinds();

    boolean available();

    default String unavailableReason() {
        return "";
    }
}
