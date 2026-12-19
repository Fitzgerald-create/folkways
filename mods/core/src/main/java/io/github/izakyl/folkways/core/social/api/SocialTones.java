package io.github.izakyl.folkways.core.social.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/** Registered tone providers first, then a data-weighted random choice among the available tones. */
public final class SocialTones {

    private static final List<SocialToneProvider> PROVIDERS = new CopyOnWriteArrayList<>();

    private SocialTones() {
    }

    public static void register(SocialToneProvider provider) {
        PROVIDERS.add(Objects.requireNonNull(provider, "provider"));
    }

    public static void unregister(SocialToneProvider provider) {
        PROVIDERS.remove(provider);
    }

    public static Optional<ResourceLocation> choose(SocialFact fact, SocialTopic topic, UUID speaker,
            SocialVoice voice, Set<ResourceLocation> available, Map<ResourceLocation, Double> weights,
            RandomSource random) {
        if (available.isEmpty()) {
            return Optional.empty();
        }
        for (SocialToneProvider provider : PROVIDERS) {
            Optional<ResourceLocation> tone = provider.choose(fact, topic, speaker, voice, available, random);
            if (tone.isPresent() && available.contains(tone.get())) {
                return tone;
            }
        }
        List<ResourceLocation> tones = new ArrayList<>(available);
        tones.sort(Comparator.comparing(ResourceLocation::toString));
        double total = 0.0D;
        for (ResourceLocation tone : tones) {
            total += weights.getOrDefault(tone, 1.0D);
        }
        if (total <= 0.0D) {
            return Optional.of(tones.getFirst());
        }
        double roll = random.nextDouble() * total;
        for (ResourceLocation tone : tones) {
            roll -= weights.getOrDefault(tone, 1.0D);
            if (roll < 0.0D) {
                return Optional.of(tone);
            }
        }
        return Optional.of(tones.getLast());
    }
}
