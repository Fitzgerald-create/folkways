package io.github.izakyl.folkways.vanilla.facility;

import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySources;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * Registers the facility memory sources vanilla can and cannot speak for yet. Busy and idle come from the core work
 * activity source; these two entries only explain why outcomes and staff have no generated events: outcome memory is
 * deferred until an output baseline source exists and is not wired to M21, and staff memory has no reliable source.
 */
public final class FacilityMemoryContent {

    public static final ResourceLocation OUTPUT_BASELINE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "output_baseline");
    public static final ResourceLocation STAFF_IDENTITY =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "staff_identity");
    public static final String OUTPUT_REASON = "requires_output_baseline";
    public static final String STAFF_REASON = "no_reliable_staff_source";

    private FacilityMemoryContent() {
    }

    public static synchronized void install() {
        register(OUTPUT_BASELINE, FacilityMemoryKind.OUTPUT, OUTPUT_REASON);
        register(STAFF_IDENTITY, FacilityMemoryKind.STAFF, STAFF_REASON);
    }

    public static synchronized void uninstall() {
        FacilityMemorySources.uninstall(OUTPUT_BASELINE);
        FacilityMemorySources.uninstall(STAFF_IDENTITY);
    }

    private static void register(ResourceLocation id, FacilityMemoryKind kind, String reason) {
        if (FacilityMemorySources.find(id).isEmpty()) {
            FacilityMemorySources.register(id, FacilityMemorySources.unavailable(id, Set.of(kind), reason));
        }
    }
}
