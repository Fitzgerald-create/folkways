package io.github.izakyl.folkways.core.venue.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * The pure result of checking one venue family's evidence rules against counted world evidence. A venue is
 * recognized only when the family is implemented and every required rule is satisfied; only a recognized venue
 * carries a score, so missing exhibits can never publish scenery on their own.
 */
public record VenueEvaluation(ResourceLocation family, boolean recognized, double score, List<Evidence> evidence) {

    public record Evidence(VenueEvidenceRule rule, int count, boolean satisfied) {
        public Evidence {
            Objects.requireNonNull(rule, "rule");
            count = Math.max(0, count);
        }

        public boolean required() {
            return rule.required();
        }
    }

    public VenueEvaluation {
        Objects.requireNonNull(family, "family");
        evidence = List.copyOf(evidence);
    }

    public List<Evidence> missingRequired() {
        return evidence.stream().filter(evidence -> evidence.required() && !evidence.satisfied()).toList();
    }

    public static VenueEvaluation evaluate(VenueFamily family, Map<String, Integer> counts) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(counts, "counts");
        List<Evidence> states = new ArrayList<>(family.evidence().size());
        boolean hasRequired = false;
        boolean allRequired = true;
        double total = 0.0D;
        for (VenueEvidenceRule rule : family.evidence()) {
            int count = Math.max(0, counts.getOrDefault(rule.id(), 0));
            boolean satisfied = count >= rule.atLeast();
            states.add(new Evidence(rule, count, satisfied));
            if (rule.required()) {
                hasRequired = true;
                allRequired &= satisfied;
            }
            if (satisfied) {
                total += rule.weight();
            }
        }
        boolean recognized = family.implemented() && hasRequired && allRequired;
        return new VenueEvaluation(family.id(), recognized, recognized ? total : 0.0D, states);
    }
}
