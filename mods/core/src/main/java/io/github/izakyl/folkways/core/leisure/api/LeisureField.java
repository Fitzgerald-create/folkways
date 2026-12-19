package io.github.izakyl.folkways.core.leisure.api;

import java.util.ArrayList;
import java.util.Comparator;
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
 * The leisure read layer: an in-memory registry of explicitly registered {@link LeisureSource}s and cached
 * on-demand local and regional readings. It is completely separate from the M30 scenery layer: registering here
 * never contributes to scenery, and scenery sources never contribute here. It never scans blocks, schedules ticks or
 * writes to a save; caches are dropped whenever a source changes or the leisure config reloads.
 */
public final class LeisureField {

    /** A source with its spatial weight and effective score for one reading. */
    record Candidate(LeisureSource source, double weight, double effective) {
    }

    private record LocalKey(ResourceKey<Level> dimension, BlockPos at) {
    }

    private static final Map<ResourceLocation, LeisureSource> SOURCES = new LinkedHashMap<>();
    private static final Map<LocalKey, LeisureValue> LOCAL_CACHE = new HashMap<>();
    private static final Map<ResourceKey<Level>, LeisureValue> REGION_CACHE = new HashMap<>();

    private LeisureField() {
    }

    /** Registers or replaces one explicit source; replacing the same id never adds a second contribution. */
    public static synchronized void register(LeisureSource source) {
        Objects.requireNonNull(source, "source");
        LeisureSource previous = SOURCES.put(source.id(), source);
        if (!source.equals(previous)) {
            invalidate();
        }
    }

    /** Removes one source by its stable id; returns whether it was present. */
    public static synchronized boolean remove(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        boolean removed = SOURCES.remove(id) != null;
        if (removed) {
            invalidate();
        }
        return removed;
    }

    /** Removes every registered source of one family. */
    public static synchronized boolean removeFamily(ResourceLocation family) {
        Objects.requireNonNull(family, "family");
        boolean removed = SOURCES.values().removeIf(source -> source.family().equals(family));
        if (removed) {
            invalidate();
        }
        return removed;
    }

    /** Forgets every source and cached reading; meant for tests and server shutdown. */
    public static synchronized void clear() {
        SOURCES.clear();
        invalidate();
    }

    public static synchronized List<LeisureSource> sources() {
        return List.copyOf(SOURCES.values());
    }

    public static synchronized Optional<LeisureSource> source(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(SOURCES.get(id));
    }

    public static synchronized List<LeisureSource> sourcesIn(ResourceKey<Level> dimension) {
        Objects.requireNonNull(dimension, "dimension");
        List<LeisureSource> found = new ArrayList<>();
        for (LeisureSource source : SOURCES.values()) {
            if (source.dimension().equals(dimension)) {
                found.add(source);
            }
        }
        return List.copyOf(found);
    }

    /** The normalized local leisure value 0-1 at a position, computed on demand and cached. */
    public static synchronized LeisureValue local(ResourceKey<Level> dimension, BlockPos at) {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(at, "at");
        BlockPos anchor = at.immutable();
        LocalKey key = new LocalKey(dimension, anchor);
        LeisureValue cached = LOCAL_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        LeisureSettings settings = LeisureSettings.current();
        List<Candidate> candidates = new ArrayList<>();
        for (LeisureSource source : SOURCES.values()) {
            if (!source.dimension().equals(dimension) || source.score() <= 0.0D) {
                continue;
            }
            double weight = localWeight(source.anchor(), anchor, settings);
            if (weight <= 0.0D) {
                continue;
            }
            candidates.add(new Candidate(source, weight, source.score() * weight));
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
            double score = candidate.source().score() * weight;
            if (score > 0.0D) {
                effective.add(new Candidate(candidate.source(), weight, score));
            }
        }
        LeisureValue reading = reading(effective, settings, settings.ceiling());
        LOCAL_CACHE.put(key, reading);
        return reading;
    }

    public static synchronized double localValue(ResourceKey<Level> dimension, BlockPos at) {
        return local(dimension, at).value();
    }

    public static synchronized double localDisplay(ResourceKey<Level> dimension, BlockPos at) {
        return local(dimension, at).display();
    }

    /** The regional/colony leisure index 0-1 for one dimension, computed on demand and cached. */
    public static synchronized LeisureValue region(ResourceKey<Level> dimension) {
        Objects.requireNonNull(dimension, "dimension");
        LeisureValue cached = REGION_CACHE.get(dimension);
        if (cached != null) {
            return cached;
        }
        LeisureValue reading = LeisureIndex.region(sourcesIn(dimension));
        REGION_CACHE.put(dimension, reading);
        return reading;
    }

    public static synchronized double regionValue(ResourceKey<Level> dimension) {
        return region(dimension).value();
    }

    public static synchronized double regionDisplay(ResourceKey<Level> dimension) {
        return region(dimension).display();
    }

    /** Drops every cached local and regional reading. */
    public static synchronized void invalidate() {
        LOCAL_CACHE.clear();
        REGION_CACHE.clear();
    }

    static LeisureValue reading(List<Candidate> candidates, LeisureSettings settings, double ceiling) {
        double raw = 0.0D;
        List<LeisureValue.Contribution> contributions = new ArrayList<>();
        for (Candidate candidate : candidates) {
            raw += candidate.effective();
            contributions.add(new LeisureValue.Contribution(candidate.source(), candidate.weight(),
                candidate.effective()));
        }
        double value = LeisureIndex.normalize(raw, ceiling);
        double display = value * settings.displayScale();
        return new LeisureValue(raw, value, display, contributions);
    }

    private static double localWeight(BlockPos source, BlockPos query, LeisureSettings settings) {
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
