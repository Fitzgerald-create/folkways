package io.github.izakyl.folkways.core.venue.api;

import io.github.izakyl.folkways.core.trait.api.TraitEvaluation;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * The pure result of checking one venue family's evidence rules and additive trait lines against counted world
 * evidence. A venue is recognized only when the family is implemented and every required rule is satisfied; only a
 * recognized venue carries a score, so missing exhibits can never publish scenery on their own. Trait lines unlock
 * together and only their active levels add to the M30 scenery score; unimplemented families are never evaluated.
 */
public record VenueEvaluation(ResourceLocation family, boolean recognized, double score, List<Evidence> evidence,
        TraitEvaluation traits) {

    public VenueEvaluation(ResourceLocation family, boolean recognized, double score, List<Evidence> evidence) {
        this(family, recognized, score, evidence, TraitEvaluation.EMPTY);
    }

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
        Objects.requireNonNull(traits, "traits");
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
        Map<String, Double> metrics = new HashMap<>();
        counts.forEach((key, value) -> {
            if (value != null && value > 0) {
                metrics.put(key, value.doubleValue());
            }
        });
        TraitEvaluation traits = family.implemented() ? TraitEvaluation.evaluate(family.traits(), metrics)
            : TraitEvaluation.EMPTY;
        boolean recognized = family.implemented() && hasRequired && allRequired;
        double score = recognized ? total + traits.effect(TraitEffects.SCENERY) : 0.0D;
        return new VenueEvaluation(family.id(), recognized, score, states, traits);
    }
}
