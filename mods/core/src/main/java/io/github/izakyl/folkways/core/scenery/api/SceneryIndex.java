package io.github.izakyl.folkways.core.scenery.api;

import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** Pure derivation of the regional/colony scenery index from an explicit set of sources. */
public final class SceneryIndex {

    private SceneryIndex() {
    }

    /** The regional index for the supplied sources with the current settings and configured W11 scenery ceiling. */
    public static SceneryValue region(Collection<ScenerySource> sources) {
        return region(sources, ScenerySettings.current(), FacilityEffects.settings().sceneryCap());
    }

    /** The regional index for the supplied sources with explicit settings and scenery ceiling. */
    public static SceneryValue region(Collection<ScenerySource> sources, ScenerySettings settings, double cap) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(settings, "settings");
        Map<ResourceLocation, List<ScenerySource>> byFamily = new LinkedHashMap<>();
        for (ScenerySource source : sources) {
            Objects.requireNonNull(source, "source");
            if (source.score() <= 0.0D) {
                continue;
            }
            byFamily.computeIfAbsent(source.family(), ignored -> new ArrayList<>()).add(source);
        }
        Comparator<ScenerySource> order = Comparator
            .comparingDouble(ScenerySource::score).reversed()
            .thenComparing(source -> source.id().toString());
        List<SceneryField.Candidate> candidates = new ArrayList<>();
        int families = byFamily.size();
        double diversity = 1.0D + settings.diversityWeight() * Math.max(0, families - 1);
        for (List<ScenerySource> family : byFamily.values()) {
            family.sort(order);
            for (int rank = 0; rank < family.size(); rank++) {
                ScenerySource source = family.get(rank);
                double weight = rank == 0 ? 1.0D : Math.pow(settings.repeatDecay(), rank);
                weight *= diversity;
                double effective = source.score() * weight;
                if (effective > 0.0D) {
                    candidates.add(new SceneryField.Candidate(source, weight, effective));
                }
            }
        }
        return SceneryField.reading(candidates, settings, cap);
    }

    /** Clamps raw scenery points to the normalized 0-1 value against the scenery ceiling. */
    static double normalize(double raw, double cap) {
        if (!Double.isFinite(raw) || raw <= 0.0D || !Double.isFinite(cap) || cap <= 0.0D) {
            return 0.0D;
        }
        return Math.min(1.0D, Math.max(0.0D, raw / cap));
    }
}
