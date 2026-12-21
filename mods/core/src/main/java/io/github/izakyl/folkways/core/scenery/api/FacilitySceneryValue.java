package io.github.izakyl.folkways.core.scenery.api;

import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One facility's own scenery value together with the sources it is made of. The total is the very value
 * {@link FacilityScenerySources#ownScenery(BuildingEvaluation)} publishes on the unified SCENERY metric, and the
 * listed parts always add up to it, so a panel, a detail and the published source never disagree.
 *
 * <p>The breakdown follows the same W11/W9 rule the total does: when the evaluation carries any
 * {@code folkways_core:scenery} effect key, every active contribution of that key counts once, whichever layer it
 * comes from (style root, mode root, node, craft or beauty) and whichever scope it declares; only when the
 * evaluation carries no scenery key at all does the older W9 beauty attribute stand in for it. A beauty-only
 * breakdown would under-count a facility whose nodes or crafts add scenery of their own.</p>
 */
public final class FacilitySceneryValue {

    /** One contributing source of a facility's own scenery value. */
    public record Source(String id, double points) {
        public Source {
            Objects.requireNonNull(id, "id");
            if (!Double.isFinite(points) || points < 0.0D) {
                throw new IllegalArgumentException(
                    "scenery source points must be finite and non-negative: " + points);
            }
        }
    }

    /** The clamped own value and its per-source parts; the parts always add up to {@link #total()}. */
    public record Reading(double total, List<Source> sources) {
        public Reading {
            if (!Double.isFinite(total) || total < 0.0D) {
                throw new IllegalArgumentException("own scenery must be finite and non-negative: " + total);
            }
            sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
        }

        /** The sum of the listed parts, which equals {@link #total()}. */
        public double sum() {
            double sum = 0.0D;
            for (Source source : sources) {
                sum += source.points();
            }
            return sum;
        }

        /** The points of one source id, or 0 when it contributes nothing. */
        public double points(String id) {
            Objects.requireNonNull(id, "id");
            for (Source source : sources) {
                if (source.id().equals(id)) {
                    return source.points();
                }
            }
            return 0.0D;
        }
    }

    private FacilitySceneryValue() {
    }

    /**
     * The own scenery value of one production facility evaluation with its per-source breakdown. The total is
     * {@link FacilityScenerySources#ownScenery(BuildingEvaluation)}, the same value the unified SCENERY publish
     * registers.
     */
    public static Reading of(BuildingEvaluation evaluation) {
        Objects.requireNonNull(evaluation, "evaluation");
        Map<String, Double> raw = new LinkedHashMap<>();
        boolean keyed = false;
        for (BuildingEvaluation.Contribution contribution : evaluation.contributions()) {
            BuildingEffect effect = contribution.effect();
            if (!FacilityEffectKeys.SCENERY.equals(effect.stat())) {
                continue;
            }
            FacilityEffectKeys.validate(effect);
            keyed = true;
            if (effect.operation() == BuildingEffect.Operation.ADD) {
                raw.merge(contribution.sourceId(), effect.value(), Double::sum);
            }
        }
        if (!keyed) {
            // W9 fallback: no scenery effect key at all, so the beauty attribute is the only source there is.
            for (String id : evaluation.activeBeauty()) {
                BuildingEvaluation.EntryResult entry = evaluation.entry(id).orElse(null);
                if (entry != null && entry.status() == BuildingEvaluation.EntryStatus.ACTIVE) {
                    raw.merge(id, entry.scenery(), Double::sum);
                }
            }
        }
        return of(FacilityScenerySources.ownScenery(evaluation), raw);
    }

    /**
     * Builds a reading whose parts add up exactly to an already clamped total. A total below the raw sum means a
     * ceiling is in force, so every part is scaled by the same factor; a non-positive total or no raw source
     * lists no part at all. Nothing here is saved or cached.
     */
    public static Reading of(double total, Map<String, Double> rawSources) {
        Objects.requireNonNull(rawSources, "rawSources");
        double clamped = Double.isFinite(total) && total > 0.0D ? total : 0.0D;
        double rawSum = 0.0D;
        for (Double held : rawSources.values()) {
            if (held != null && Double.isFinite(held) && held > 0.0D) {
                rawSum += held;
            }
        }
        if (clamped <= 0.0D || rawSum <= 0.0D) {
            return new Reading(clamped, List.of());
        }
        double scale = clamped / rawSum;
        List<Source> sources = new ArrayList<>();
        int largest = -1;
        for (Map.Entry<String, Double> entry : rawSources.entrySet()) {
            Double held = entry.getValue();
            if (held == null || !Double.isFinite(held) || held <= 0.0D) {
                continue;
            }
            double points = held * scale;
            sources.add(new Source(entry.getKey(), points));
            if (largest < 0 || points > sources.get(largest).points()) {
                largest = sources.size() - 1;
            }
        }
        if (largest >= 0) {
            // Absorb whatever rounding is left in the largest part, re-summing the way Reading.sum() does, until
            // the listed parts add up to the total exactly.
            for (int pass = 0; pass < 8; pass++) {
                double listed = 0.0D;
                for (Source source : sources) {
                    listed += source.points();
                }
                if (listed == clamped) {
                    break;
                }
                Source biggest = sources.get(largest);
                sources.set(largest, new Source(biggest.id(),
                    Math.max(0.0D, biggest.points() + (clamped - listed))));
            }
        }
        return new Reading(clamped, sources);
    }
}
