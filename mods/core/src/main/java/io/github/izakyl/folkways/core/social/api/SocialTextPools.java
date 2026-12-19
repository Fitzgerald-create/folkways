package io.github.izakyl.folkways.core.social.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/**
 * Preset text pools keyed by (topic, voice, tone, language). Entries are complete preset lines, never generated at
 * runtime. A pool that is missing or empty returns no line, so the caller skips speaking.
 */
public final class SocialTextPools {

    public static final String ANY_LANGUAGE = "*";

    private record PoolKey(ResourceLocation topic, SocialVoice voice, ResourceLocation tone, String language) {
    }

    private static final Map<PoolKey, List<SocialTextEntry>> POOLS = new LinkedHashMap<>();

    private SocialTextPools() {
    }

    public static synchronized void register(ResourceLocation topic, SocialVoice voice, ResourceLocation tone,
            String language, SocialTextEntry entry) {
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(voice, "voice");
        Objects.requireNonNull(tone, "tone");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(entry, "entry");
        if (language.isBlank()) {
            throw new IllegalArgumentException("social text pool needs a language");
        }
        POOLS.computeIfAbsent(new PoolKey(topic, voice, tone, language), ignored -> new ArrayList<>()).add(entry);
    }

    private static List<SocialTextEntry> pool(ResourceLocation topic, SocialVoice voice, ResourceLocation tone,
            String language) {
        List<SocialTextEntry> exact = POOLS.get(new PoolKey(topic, voice, tone, language));
        if (exact != null && !exact.isEmpty()) {
            return exact;
        }
        List<SocialTextEntry> fallback = POOLS.get(new PoolKey(topic, voice, tone, ANY_LANGUAGE));
        return fallback == null ? List.of() : fallback;
    }

    /** The preset entries of one pool in registration order, without mutating the registry. */
    public static synchronized List<SocialTextEntry> entries(ResourceLocation topic, SocialVoice voice,
            ResourceLocation tone, String language) {
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(voice, "voice");
        Objects.requireNonNull(tone, "tone");
        Objects.requireNonNull(language, "language");
        return List.copyOf(pool(topic, voice, tone, language));
    }

    /** Tones that have at least one preset line for this topic, voice and language. */
    public static synchronized Set<ResourceLocation> tones(ResourceLocation topic, SocialVoice voice,
            String language) {
        Set<ResourceLocation> tones = new LinkedHashSet<>();
        for (PoolKey key : POOLS.keySet()) {
            if (key.topic().equals(topic) && key.voice() == voice
                    && (key.language().equals(language) || key.language().equals(ANY_LANGUAGE))) {
                tones.add(key.tone());
            }
        }
        return Set.copyOf(tones);
    }

    /** Weighted random pick from the pool, avoiding the excluded line when the pool has another one. */
    public static synchronized Optional<SocialTextEntry> select(ResourceLocation topic, SocialVoice voice,
            ResourceLocation tone, String language, RandomSource random, ResourceLocation excludedId) {
        List<SocialTextEntry> entries = pool(topic, voice, tone, language);
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        List<SocialTextEntry> usable = entries;
        if (excludedId != null && entries.size() > 1) {
            List<SocialTextEntry> filtered = entries.stream()
                .filter(entry -> !entry.id().equals(excludedId)).toList();
            if (filtered.isEmpty()) {
                return Optional.empty();
            }
            usable = filtered;
        }
        double total = usable.stream().mapToDouble(SocialTextEntry::weight).sum();
        double roll = random.nextDouble() * total;
        SocialTextEntry last = usable.getLast();
        for (SocialTextEntry entry : usable) {
            roll -= entry.weight();
            if (roll < 0.0D) {
                return Optional.of(entry);
            }
        }
        return Optional.of(last);
    }
}
