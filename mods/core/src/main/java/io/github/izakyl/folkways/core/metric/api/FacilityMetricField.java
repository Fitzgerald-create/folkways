package io.github.izakyl.folkways.core.metric.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * The single facility metric read layer: an in-memory registry of explicitly registered
 * {@link FacilityMetricSource}s and cached on-demand local and regional readings, kept separately for the
 * {@link FacilityMetric#LEISURE} and {@link FacilityMetric#SCENERY} metrics. The same source id may exist in both
 * metric tables independently and never overwrites the other metric. It never scans blocks, schedules ticks or
 * writes to a save; a metric's caches are dropped whenever one of its sources changes or the metric config reloads.
 */
public final class FacilityMetricField {

    /** A source with its spatial weight and effective score for one reading. */
    record Candidate(FacilityMetricSource source, double weight, double effective) {
    }

    private record LocalKey(ResourceKey<Level> dimension, BlockPos at) {
    }

    private static final Map<FacilityMetric, Map<ResourceLocation, FacilityMetricSource>> SOURCES =
        new EnumMap<>(FacilityMetric.class);
    private static final Map<FacilityMetric, Map<LocalKey, FacilityMetricValue>> LOCAL_CACHE =
        new EnumMap<>(FacilityMetric.class);
    private static final Map<FacilityMetric, Map<ResourceKey<Level>, FacilityMetricValue>> REGION_CACHE =
        new EnumMap<>(FacilityMetric.class);
    private static final Map<FacilityMetric, Long> REVISION = new EnumMap<>(FacilityMetric.class);

    static {
        for (FacilityMetric metric : FacilityMetric.values()) {
            SOURCES.put(metric, new LinkedHashMap<>());
            LOCAL_CACHE.put(metric, new HashMap<>());
            REGION_CACHE.put(metric, new HashMap<>());
            REVISION.put(metric, 0L);
        }
    }

    private FacilityMetricField() {
    }

    /** Registers or replaces one source in one metric's table; another metric's table is untouched. */
    public static synchronized void register(FacilityMetric metric, FacilityMetricSource source) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(source, "source");
        FacilityMetricSource previous = SOURCES.get(metric).put(source.id(), source);
        if (!source.equals(previous)) {
            invalidate(metric);
        }
    }

    /** Registers one source in every metric it carries a score entry for. */
    public static synchronized void register(FacilityMetricSource source) {
        Objects.requireNonNull(source, "source");
        for (FacilityMetric metric : source.scores().keySet()) {
            register(metric, source);
        }
    }

    /** Removes one source by its stable id from one metric's table; returns whether it was present there. */
    public static synchronized boolean remove(FacilityMetric metric, ResourceLocation id) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(id, "id");
        boolean removed = SOURCES.get(metric).remove(id) != null;
        if (removed) {
            invalidate(metric);
        }
        return removed;
    }

    /** Removes one source id from every metric table; returns whether it was present in any of them. */
    public static synchronized boolean remove(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        boolean removed = false;
        for (FacilityMetric metric : FacilityMetric.values()) {
            removed |= remove(metric, id);
        }
        return removed;
    }

    /** Removes every registered source of one family from one metric's table. */
    public static synchronized boolean removeFamily(FacilityMetric metric, ResourceLocation family) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(family, "family");
        boolean removed = SOURCES.get(metric).values().removeIf(source -> source.family().equals(family));
        if (removed) {
            invalidate(metric);
        }
        return removed;
    }

    /** Forgets every source and cached reading of one metric. */
    public static synchronized void clear(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        SOURCES.get(metric).clear();
        invalidate(metric);
    }

    /** Forgets every source and cached reading of both metrics; meant for tests and server shutdown. */
    public static synchronized void clear() {
        for (FacilityMetric metric : FacilityMetric.values()) {
            clear(metric);
        }
    }

    public static synchronized List<FacilityMetricSource> sources(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        return List.copyOf(SOURCES.get(metric).values());
    }

    public static synchronized Optional<FacilityMetricSource> source(FacilityMetric metric, ResourceLocation id) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(SOURCES.get(metric).get(id));
    }

    public static synchronized List<FacilityMetricSource> sourcesIn(FacilityMetric metric,
            ResourceKey<Level> dimension) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(dimension, "dimension");
        List<FacilityMetricSource> found = new ArrayList<>();
        for (FacilityMetricSource source : SOURCES.get(metric).values()) {
            if (source.dimension().equals(dimension)) {
                found.add(source);
            }
        }
        return List.copyOf(found);
    }

    /** The normalized local metric value 0-1 at a position, computed on demand and cached. */
    public static synchronized FacilityMetricValue local(FacilityMetric metric, ResourceKey<Level> dimension,
            BlockPos at) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(at, "at");
        BlockPos anchor = at.immutable();
        LocalKey key = new LocalKey(dimension, anchor);
        FacilityMetricValue cached = LOCAL_CACHE.get(metric).get(key);
        if (cached != null) {
            return cached;
        }
        FacilityMetricSettings settings = FacilityMetricSettings.current();
        double cap = settings.ceiling(metric);
        List<Candidate> candidates = new ArrayList<>();
        for (FacilityMetricSource source : SOURCES.get(metric).values()) {
            if (!source.dimension().equals(dimension) || source.score(metric) <= 0.0D) {
                continue;
            }
            double weight = localWeight(source.anchor(), anchor, settings);
            if (weight <= 0.0D) {
                continue;
            }
            candidates.add(new Candidate(source, weight, source.score(metric) * weight));
        }
        candidates.sort(Comparator
            .comparingDouble((Candidate candidate) -> candidate.effective()).reversed()
            .thenComparing(candidate -> candidate.source().id().toString()));
        if (candidates.size() > settings.localTopN()) {
            candidates = new ArrayList<>(candidates.subList(0, settings.localTopN()));
        }
        long families = candidates.stream().map(candidate -> candidate.source().family()).distinct().count();
        double diversity = 1.0D + settings.diversityWeight() * Math.max(0L, families - 1L);
        Map<ResourceLocation, Integer> ranks = new HashMap<>();
        List<Candidate> effective = new ArrayList<>();
        for (Candidate candidate : candidates) {
            int rank = ranks.getOrDefault(candidate.source().family(), 0);
            ranks.put(candidate.source().family(), rank + 1);
            double decay = rank == 0 ? 1.0D : Math.pow(settings.repeatDecay(), rank);
            double weight = candidate.weight() * decay * diversity;
            double score = candidate.source().score(metric) * weight;
            if (score > 0.0D) {
                effective.add(new Candidate(candidate.source(), weight, score));
            }
        }
        FacilityMetricValue reading = reading(metric, effective, settings, cap);
        LOCAL_CACHE.get(metric).put(key, reading);
        return reading;
    }

    /**
     * The reading one registered source produces on its own, with the same ceiling and display scale a local reading
     * uses. A neighbour inside the configured local radius never leaks into it, so what a facility publishes stays
     * that facility's own value whatever the radius is. An unknown id or a non-positive score reads as zero.
     */
    public static synchronized FacilityMetricValue own(FacilityMetric metric, ResourceLocation id) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(id, "id");
        FacilityMetricSettings settings = FacilityMetricSettings.current();
        double cap = settings.ceiling(metric);
        FacilityMetricSource source = SOURCES.get(metric).get(id);
        if (source == null || source.score(metric) <= 0.0D) {
            return reading(metric, List.of(), settings, cap);
        }
        return reading(metric, List.of(new Candidate(source, 1.0D, source.score(metric))), settings, cap);
    }

    /** The 0-100 display value one registered source produces on its own. */
    public static synchronized double ownDisplay(FacilityMetric metric, ResourceLocation id) {
        return own(metric, id).display();
    }

    public static synchronized double localValue(FacilityMetric metric, ResourceKey<Level> dimension, BlockPos at) {
        return local(metric, dimension, at).value();
    }

    public static synchronized double localDisplay(FacilityMetric metric, ResourceKey<Level> dimension,
            BlockPos at) {
        return local(metric, dimension, at).display();
    }

    /** The regional/colony metric index 0-1 for one dimension, computed on demand and cached. */
    public static synchronized FacilityMetricValue region(FacilityMetric metric, ResourceKey<Level> dimension) {
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(dimension, "dimension");
        FacilityMetricValue cached = REGION_CACHE.get(metric).get(dimension);
        if (cached != null) {
            return cached;
        }
        FacilityMetricValue reading = FacilityMetricIndex.region(metric, sourcesIn(metric, dimension));
        REGION_CACHE.get(metric).put(dimension, reading);
        return reading;
    }

    public static synchronized double regionValue(FacilityMetric metric, ResourceKey<Level> dimension) {
        return region(metric, dimension).value();
    }

    public static synchronized double regionDisplay(FacilityMetric metric, ResourceKey<Level> dimension) {
        return region(metric, dimension).display();
    }

    /** Bumped whenever one metric's sources or cached readings change, so derived plans know to recompute. */
    public static synchronized long revision(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        return REVISION.get(metric);
    }

    /** Drops every cached local and regional reading of one metric. */
    public static synchronized void invalidate(FacilityMetric metric) {
        Objects.requireNonNull(metric, "metric");
        LOCAL_CACHE.get(metric).clear();
        REGION_CACHE.get(metric).clear();
        REVISION.put(metric, REVISION.get(metric) + 1L);
    }

    /** Drops every cached local and regional reading of both metrics. */
    public static synchronized void invalidate() {
        for (FacilityMetric metric : FacilityMetric.values()) {
            invalidate(metric);
        }
    }

    static FacilityMetricValue reading(FacilityMetric metric, List<Candidate> candidates,
            FacilityMetricSettings settings, double cap) {
        double raw = 0.0D;
        List<FacilityMetricValue.Contribution> contributions = new ArrayList<>();
        for (Candidate candidate : candidates) {
            raw += candidate.effective();
            contributions.add(new FacilityMetricValue.Contribution(candidate.source(), candidate.weight(),
                candidate.effective()));
        }
        double value = FacilityMetricIndex.normalize(raw, cap);
        double display = value * settings.displayScale();
        return new FacilityMetricValue(metric, raw, value, display, contributions);
    }

    private static double localWeight(BlockPos source, BlockPos query, FacilityMetricSettings settings) {
        double radius = settings.localRadius();
        if (radius <= 0.0D) {
            return source.equals(query) ? 1.0D : 0.0D;
        }
        double distance = Math.sqrt(source.distSqr(query));
        if (distance > radius) {
            return 0.0D;
        }
        double falloff = Math.max(0.0D, 1.0D - distance / radius);
        return Math.pow(falloff, settings.distanceExponent());
    }
}
