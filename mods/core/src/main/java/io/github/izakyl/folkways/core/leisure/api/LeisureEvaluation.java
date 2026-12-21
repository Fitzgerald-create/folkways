package io.github.izakyl.folkways.core.leisure.api;

import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitEvaluation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * The pure result of checking one leisure family's evidence rules and additive trait lines against counted world
 * evidence. A facility is recognized only when the family is implemented and every required rule is satisfied; only
 * a recognized facility carries a score, so missing exhibits can never publish anything on their own. The base
 * evidence score goes to LEISURE together with active {@code leisure} trait effects; active {@code scenery} trait
 * effects go to SCENERY. The two metrics never add to each other. Unimplemented families are never recognized.
 */
public record LeisureEvaluation(ResourceLocation family, boolean recognized, double evidenceScore,
        List<Evidence> evidence, TraitEvaluation traits) {

    public record Evidence(VenueEvidenceRule rule, int count, boolean satisfied) {
        public Evidence {
            Objects.requireNonNull(rule, "rule");
            count = Math.max(0, count);
        }

        public boolean required() {
            return rule.required();
        }
    }

    public LeisureEvaluation(ResourceLocation family, boolean recognized, double evidenceScore,
            List<Evidence> evidence) {
        this(family, recognized, evidenceScore, evidence, TraitEvaluation.EMPTY);
    }

    public LeisureEvaluation {
        Objects.requireNonNull(family, "family");
        evidence = List.copyOf(Objects.requireNonNull(evidence, "evidence"));
        Objects.requireNonNull(traits, "traits");
    }

    public List<Evidence> missingRequired() {
        return evidence.stream().filter(evidence -> evidence.required() && !evidence.satisfied()).toList();
    }

    /** The contribution this recognized facility makes to one metric; an unrecognized facility contributes 0. */
    public double score(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        if (!recognized) {
            return 0.0D;
        }
        return switch (metric) {
            case LEISURE -> evidenceScore + traits.effect(TraitEffects.LEISURE);
            case SCENERY -> traits.effect(TraitEffects.SCENERY);
        };
    }

    /**
     * The facility's own scenery value: the active {@code scenery} trait effects clamped to the SCENERY ceiling,
     * zero when the facility is unrecognized or has no active scenery trait. Panels, details and the unified SCENERY
     * publish read this one value.
     */
    public double ownScenery() {
        return FacilityScenerySources.ownScenery(score(FacilityMetric.SCENERY));
    }

    public static LeisureEvaluation evaluate(LeisureFamily family, Map<String, Integer> counts) {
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
            if (key != null && value != null && value > 0) {
                metrics.put(key, value.doubleValue());
            }
        });
        TraitEvaluation traits = family.implemented() ? TraitEvaluation.evaluate(family.traits(), metrics)
            : TraitEvaluation.EMPTY;
        boolean recognized = family.implemented() && hasRequired && allRequired;
        return new LeisureEvaluation(family.id(), recognized, total, states, traits);
    }
}
