package io.github.izakyl.folkways.core.facility.api.memory;

import java.util.UUID;

/** Where a real facility or mechanism reports a typed event for one facility; it never invents an incident. */
@FunctionalInterface
public interface FacilityMemorySink {

    /** Records the event when the current mode and category allow it; false when the record was not accepted. */
    boolean report(UUID facility, FacilityMemoryEvent event);
}
