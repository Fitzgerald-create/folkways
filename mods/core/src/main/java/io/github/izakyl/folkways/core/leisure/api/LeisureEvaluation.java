package io.github.izakyl.folkways.core.leisure.api;

import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitEvaluation;
import io.github.izakyl.folkways.core.venue.api.VenueEvaluation;
import io.github.izakyl.folkways.core.venue.api.VenueEvidenceRule;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * The pure result of checking one leisure family's evidence rules and additive trait lines against counted world
 * evidence. A venue is recognized only when the family is implemented and every required rule is satisfied; only a
 * recognized venue carries a leisure score. The score uses only this family's leisure rules and active leisure trait
 * effects, and never adds any M30 scenery value or scenery trait effect.
 */
public record LeisureEvaluation(ResourceLocation family, boolean recognized, double score,
        List<VenueEvaluation.Evidence> evidence, TraitEvaluation traits) {

    public LeisureEvaluation(ResourceLocation family, boolean recognized, double score,
            List<VenueEvaluation.Evidence> evidence) {
        this(family, recognized, score, evidence, TraitEvaluation.EMPTY);
    }

    public LeisureEvaluation {
        Objects.requireNonNull(family, "family");
        evidence = List.copyOf(Objects.requireNonNull(evidence, "evidence"));
        Objects.requireNonNull(traits, "traits");
    }

    public List<VenueEvaluation.Evidence> missingRequired() {
        return evidence.stream().filter(evidence -> evidence.required() && !evidence.satisfied()).toList();
    }

    public static LeisureEvaluation evaluate(LeisureVenueFamily family, Map<String, Integer> counts) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(counts, "counts");
        List<VenueEvaluation.Evidence> states = new ArrayList<>(family.evidence().size());
        boolean hasRequired = false;
        boolean allRequired = true;
        double total = 0.0D;
        for (VenueEvidenceRule rule : family.evidence()) {
            int count = Math.max(0, counts.getOrDefault(rule.id(), 0));
            boolean satisfied = count >= rule.atLeast();
            states.add(new VenueEvaluation.Evidence(rule, count, satisfied));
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
            if (key != null && value != null && value > 0) {
                metrics.put(key, value.doubleValue());
            }
        });
        TraitEvaluation traits = family.implemented() ? TraitEvaluation.evaluate(family.traits(), metrics)
            : TraitEvaluation.EMPTY;
        boolean recognized = family.implemented() && hasRequired && allRequired;
        double score = recognized ? total + traits.effect(TraitEffects.LEISURE) : 0.0D;
        return new LeisureEvaluation(family.id(), recognized, score, states, traits);
    }
}
