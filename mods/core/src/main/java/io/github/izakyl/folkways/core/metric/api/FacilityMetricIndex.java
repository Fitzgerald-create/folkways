package io.github.izakyl.folkways.core.metric.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** Pure shared derivation of a regional/colony metric index from an explicit set of sources. */
public final class FacilityMetricIndex {

    private FacilityMetricIndex() {
    }

    /** The regional index for the supplied sources with the current settings and this metric's configured ceiling. */
    public static FacilityMetricValue region(FacilityMetric metric, Collection<FacilityMetricSource> sources) {
        Objects.requireNonNull(metric, "metric");
        FacilityMetricSettings settings = FacilityMetricSettings.current();
        return region(metric, sources, settings, settings.ceiling(metric));
    }

    /** The regional index for the supplied sources with explicit settings and ceiling. */
    public static FacilityMetricValue region(FacilityMetric metric, Collection<FacilityMetricSource> sources,
            FacilityMetricSettings settings, double ceiling) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(settings, "settings");
        Map<ResourceLocation, List<FacilityMetricSource>> byFamily = new LinkedHashMap<>();
        for (FacilityMetricSource source : sources) {
            Objects.requireNonNull(source, "source");
            if (source.score(metric) <= 0.0D) {
                continue;
            }
            byFamily.computeIfAbsent(source.family(), ignored -> new ArrayList<>()).add(source);
        }
        Comparator<FacilityMetricSource> order = Comparator
            .comparingDouble((FacilityMetricSource source) -> source.score(metric)).reversed()
            .thenComparing(source -> source.id().toString());
        List<FacilityMetricField.Candidate> candidates = new ArrayList<>();
        int families = byFamily.size();
        double diversity = 1.0D + settings.diversityWeight() * Math.max(0, families - 1);
        for (List<FacilityMetricSource> family : byFamily.values()) {
            family.sort(order);
            for (int rank = 0; rank < family.size(); rank++) {
                FacilityMetricSource source = family.get(rank);
                double weight = rank == 0 ? 1.0D : Math.pow(settings.repeatDecay(), rank);
                weight *= diversity;
                double effective = source.score(metric) * weight;
                if (effective > 0.0D) {
                    candidates.add(new FacilityMetricField.Candidate(source, weight, effective));
                }
            }
        }
        return FacilityMetricField.reading(metric, candidates, settings, ceiling);
    }

    /** Clamps raw metric points to the normalized 0-1 value against the metric ceiling. */
    static double normalize(double raw, double cap) {
        if (!Double.isFinite(raw) || raw <= 0.0D || !Double.isFinite(cap) || cap <= 0.0D) {
            return 0.0D;
        }
        return Math.min(1.0D, Math.max(0.0D, raw / cap));
    }
}
