package io.github.izakyl.folkways.core.handling.api;

import java.util.Objects;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/** The result of checking a pen reference against a requirement and the pen's live facts. */
public sealed interface PenCheck {

    record Accepted(PenRef pen) implements PenCheck {
    }

    record Refused(HandlingRefusal why) implements PenCheck {
    }

    static PenCheck check(PenRef pen, PenRequirement requirement, PenFacts facts) {
        Objects.requireNonNull(pen, "pen");
        Objects.requireNonNull(requirement, "requirement");
        Objects.requireNonNull(facts, "facts");
        if (!pen.isPen()) {
            return new Refused(HandlingRefusal.NOT_A_PEN);
        }
        if (facts.function(pen) != requirement.function()) {
            return new Refused(HandlingRefusal.WRONG_PEN_FUNCTION);
        }
        Set<ResourceLocation> species = facts.species(pen);
        if (species == null || !species.contains(requirement.species())) {
            return new Refused(HandlingRefusal.SPECIES_NOT_ALLOWED);
        }
        int capacity = facts.capacity(pen);
        int occupancy = Math.max(0, facts.occupancy(pen));
        if (capacity <= 0 || occupancy + requirement.count() > capacity) {
            return new Refused(HandlingRefusal.PEN_FULL);
        }
        if (!facts.reachable(pen)) {
            return new Refused(HandlingRefusal.UNREACHABLE);
        }
        return new Accepted(pen);
    }
}
