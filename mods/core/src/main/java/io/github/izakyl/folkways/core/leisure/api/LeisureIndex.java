package io.github.izakyl.folkways.core.leisure.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** Pure derivation of the regional/colony leisure index from an explicit set of sources. */
public final class LeisureIndex {

    private LeisureIndex() {
    }

    /** The regional index for the supplied sources with the current settings and configured leisure ceiling. */
    public static LeisureValue region(Collection<LeisureSource> sources) {
        LeisureSettings settings = LeisureSettings.current();
        return region(sources, settings, settings.ceiling());
    }

    /** The regional index for the supplied sources with explicit settings and leisure ceiling. */
    public static LeisureValue region(Collection<LeisureSource> sources, LeisureSettings settings, double ceiling) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(settings, "settings");
        Map<ResourceLocation, List<LeisureSource>> byFamily = new LinkedHashMap<>();
        for (LeisureSource source : sources) {
            Objects.requireNonNull(source, "source");
            if (source.score() <= 0.0D) {
                continue;
            }
            byFamily.computeIfAbsent(source.family(), ignored -> new ArrayList<>()).add(source);
        }
        Comparator<LeisureSource> order = Comparator
            .comparingDouble(LeisureSource::score).reversed()
            .thenComparing(source -> source.id().toString());
        List<LeisureField.Candidate> candidates = new ArrayList<>();
        int families = byFamily.size();
        double diversity = 1.0D + settings.diversityWeight() * Math.max(0, families - 1);
        for (List<LeisureSource> family : byFamily.values()) {
            family.sort(order);
            for (int rank = 0; rank < family.size(); rank++) {
                LeisureSource source = family.get(rank);
                double weight = rank == 0 ? 1.0D : Math.pow(settings.repeatDecay(), rank);
                weight *= diversity;
                double effective = source.score() * weight;
                if (effective > 0.0D) {
                    candidates.add(new LeisureField.Candidate(source, weight, effective));
                }
            }
        }
        return LeisureField.reading(candidates, settings, ceiling);
    }

    /** Clamps raw leisure points to the normalized 0-1 value against the leisure ceiling. */
    static double normalize(double raw, double cap) {
        if (!Double.isFinite(raw) || raw <= 0.0D || !Double.isFinite(cap) || cap <= 0.0D) {
            return 0.0D;
        }
        return Math.min(1.0D, Math.max(0.0D, raw / cap));
    }
}
