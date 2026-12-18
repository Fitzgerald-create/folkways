package io.github.izakyl.folkways.core.handling.api;

import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.Optional;
import net.minecraft.world.entity.Entity;

/**
 * A module's capability for moving an animal. The handling answers whether an animal is carried or led, how large
 * it is against the carrier's limit, which tool (if any) is needed, how long a startle stops the work, and whether
 * the animal can pass a doorway.
 */
public interface AnimalHandling {

    /** The mode this handling uses for the animal, or {@link HandlingMode#NONE} when it will not move it. */
    HandlingMode mode(Entity animal);

    default boolean canCarry(Entity animal) {
        return mode(animal) == HandlingMode.CARRY;
    }

    default boolean canLead(Entity animal) {
        return mode(animal) == HandlingMode.LEAD;
    }

    /** The animal's size or bulk, in the same unit as {@link #carryLimit()}. */
    double size(Entity animal);

    /** The largest size a resident may carry. */
    double carryLimit();

    /** Whether the animal falls within the carry limit as well as being carryable by mode. */
    default boolean carryable(Entity animal) {
        return canCarry(animal) && size(animal) <= carryLimit();
    }

    /** A tool the resident must hold to move this animal, if any. */
    default Optional<ItemSpec> tool(Entity animal) {
        return Optional.empty();
    }

    /** Ticks the work pauses when the animal is startled; zero when it is not easily startled. */
    default int startleTicks(Entity animal) {
        return 0;
    }

    /** Whether this animal can pass through a fence gate or door on its route. */
    default boolean passesDoor(Entity animal) {
        return true;
    }
}
