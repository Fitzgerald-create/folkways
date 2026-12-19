package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTalkSettings;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialExchange;
import io.github.izakyl.folkways.core.social.api.SocialFact;
import io.github.izakyl.folkways.core.social.api.SocialFactSources;
import io.github.izakyl.folkways.core.social.api.SocialReplies;
import io.github.izakyl.folkways.core.social.api.SocialSpeech;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialToneProvider;
import io.github.izakyl.folkways.core.social.api.SocialTones;
import io.github.izakyl.folkways.core.social.api.SocialTopic;
import io.github.izakyl.folkways.core.social.api.SocialTopicRegistry;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import io.github.izakyl.folkways.core.social.api.SocialVoiceResolver;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

/**
 * M29/W42 selection engine invoked only when an existing conversation event starts. It resolves one fact, voice,
 * tone and preset line on demand; there is no per-tick scan, no loaded-state recomputation, no heard/propagation
 * table and no LLM requirement. When disabled or when no pool exists it returns empty and nothing is spoken.
 */
public final class SocialTopics {

    private record Candidate(SocialFact fact, SocialTopic topic, SocialVoice voice, ResourceLocation tone,
            SocialTextEntry line, double weight) {
    }

    /**
     * In-memory repeat avoidance per speaker and pool; bounded to the residents known to one colony's living
     * presence and never saved.
     */
    public static final class Recent {
        public Recent() {
        }

        record Key(UUID speaker, ResourceLocation topic, SocialVoice voice, ResourceLocation tone) {
        }

        private record Memory(ResourceLocation entry, long until) {
        }

        private final Map<Key, Memory> entries = new HashMap<>();
        private final Map<ResourceLocation, Long> facilityCooldowns = new HashMap<>();

        ResourceLocation excluded(Key key, long now) {
            Memory memory = entries.get(key);
            if (memory == null) {
                return null;
            }
            if (memory.until() <= now) {
                entries.remove(key);
                return null;
            }
            return memory.entry();
        }

        void remember(Key key, ResourceLocation entry, long until, long now, long cooldown) {
            if (cooldown <= 0L) {
                entries.remove(key);
                return;
            }
            if (entries.size() > 512) {
                entries.values().removeIf(memory -> memory.until() <= now);
            }
            entries.put(key, new Memory(entry, until));
        }

        boolean facilityReady(ResourceLocation facility, long now) {
            Long until = facilityCooldowns.get(facility);
            if (until == null) {
                return true;
            }
            if (until <= now) {
                facilityCooldowns.remove(facility);
                return true;
            }
            return false;
        }

        void facilitySpoke(ResourceLocation facility, long now, long cooldown) {
            if (cooldown <= 0L) {
                facilityCooldowns.remove(facility);
                return;
            }
            if (facilityCooldowns.size() > 512) {
                facilityCooldowns.values().removeIf(until -> until <= now);
            }
            facilityCooldowns.put(facility, now + cooldown);
        }

        void retain(Set<UUID> residents) {
            entries.keySet().removeIf(key -> !residents.contains(key.speaker()));
        }

        void clear() {
            entries.clear();
            facilityCooldowns.clear();
        }
    }

    private SocialTopics() {
    }

    static Optional<SocialExchange> select(LivingPresence living, ServerLevel level, Colony colony,
            ResidentEntity speaker, ResidentEntity listener, long now, RandomSource random, Recent recent) {
        SocialTopicSettings settings = SocialTopicSettings.current();
        if (!settings.enabled()) {
            return Optional.empty();
        }
        if (random.nextDouble() >= settings.chance()) {
            return Optional.empty();
        }
        if (settings.factTtlTicks() <= 0L || settings.maxFactsPerSource() <= 0) {
            return Optional.empty();
        }
        SocialContext context = new SocialContext(level, colony, speaker.id(), listener.id(), now);
        List<SocialFact> facts = SocialFactSources.facts(context, settings.maxFactsPerSource());
        FacilityMemoryTalkSettings facilityTalk = FacilityMemoryTalkSettings.current();
        boolean hasFacilityFact = facts.stream().anyMatch(fact -> SocialBuiltins.isFacilityTopic(fact.topic()));
        boolean facilityGate = !hasFacilityFact
            || (facilityTalk.enabled() && random.nextDouble() < facilityTalk.chance());
        List<Candidate> candidates = new ArrayList<>();
        for (SocialFact fact : facts) {
            if (fact.expired(now)) {
                continue;
            }
            boolean facilityFact = SocialBuiltins.isFacilityTopic(fact.topic());
            if (facilityFact && (!facilityGate || !recent.facilityReady(fact.subject(), now))) {
                continue;
            }
            SocialTopic topic = SocialTopicRegistry.find(fact.topic()).orElse(null);
            if (topic == null || !topic.visibleTo(fact, speaker.id())) {
                continue;
            }
            Optional<SocialVoice> voiceChoice = SocialVoiceResolver.STANDARD.resolve(fact, topic, speaker.id());
            if (voiceChoice.isEmpty()) {
                continue;
            }
            SocialVoice voice = voiceChoice.get();
            Set<ResourceLocation> tones = SocialTextPools.tones(topic.id(), voice, settings.language());
            if (tones.isEmpty()) {
                continue;
            }
            Optional<ResourceLocation> toneChoice = SocialTones.choose(fact, topic, speaker.id(), voice, tones,
                settings.toneWeights(), random);
            if (toneChoice.isEmpty() || !tones.contains(toneChoice.get())) {
                continue;
            }
            ResourceLocation tone = toneChoice.get();
            Recent.Key key = new Recent.Key(speaker.id(), topic.id(), voice, tone);
            ResourceLocation excluded = recent.excluded(key, now);
            Optional<SocialTextEntry> line = SocialTextPools.select(topic.id(), voice, tone, settings.language(),
                random, excluded);
            if (line.isEmpty()) {
                continue;
            }
            double weight = weight(living, speaker, listener, now, fact, topic, settings);
            if (weight <= 0.0D) {
                continue;
            }
            candidates.add(new Candidate(fact, topic, voice, tone, line.get(), weight));
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        Candidate chosen = pick(candidates, random);
        SocialSpeech speech = new SocialSpeech(chosen.fact(), chosen.topic(), speaker.id(), chosen.voice(),
            chosen.tone(), chosen.line());
        recent.remember(new Recent.Key(speaker.id(), chosen.topic().id(), chosen.voice(), chosen.tone()),
            chosen.line().id(), now + settings.repeatCooldownTicks(), now, settings.repeatCooldownTicks());
        if (SocialBuiltins.isFacilityTopic(chosen.topic().id())) {
            recent.facilitySpoke(chosen.fact().subject(), now, facilityTalk.cooldownTicks());
        }
        Optional<SocialTextEntry> reply = Optional.empty();
        if (settings.repliesEnabled() && settings.replyChance() > 0.0D && !listener.id().equals(speaker.id())
                && random.nextDouble() < settings.replyChance()) {
            reply = SocialReplies.choose(speech, listener.id(), context, random);
        }
        return Optional.of(new SocialExchange(speech, listener.id(), reply));
    }

    /**
     * Willingness weight from configured topic weights and optional read-only W39/W40 hints. The hints default to
     * zero: they never change relationship or preference state and remain soft weights, never speaker eligibility.
     */
    static double weight(LivingPresence living, ResidentEntity speaker, ResidentEntity listener, long now,
            SocialFact fact, SocialTopic topic, SocialTopicSettings settings) {
        double weight = settings.topicWeight(topic.id());
        if (SocialBuiltins.isFacilityTopic(topic.id())) {
            weight *= FacilityMemoryTalkSettings.current().weight();
        }
        if (settings.preferenceWeight() > 0.0D) {
            for (ResourceLocation tag : fact.tags()) {
                if (!ResidentPreferences.registeredTypes().contains(tag)) {
                    continue;
                }
                int amount = living.preferenceAmount(speaker.id(), tag, now);
                if (amount > 0) {
                    weight *= 1.0D + settings.preferenceWeight();
                } else if (amount < 0) {
                    weight *= Math.max(0.0D, 1.0D - settings.preferenceWeight());
                }
                break;
            }
        }
        if (settings.familiarityWeight() > 0.0D && !listener.id().equals(speaker.id())) {
            int familiarity = Relationships.familiarity(living.mood(speaker.id()), listener.id(), now);
            if (familiarity > 0) {
                weight *= 1.0D + settings.familiarityWeight();
            }
        }
        return weight;
    }

    private static Candidate pick(List<Candidate> candidates, RandomSource random) {
        double total = candidates.stream().mapToDouble(Candidate::weight).sum();
        double roll = random.nextDouble() * total;
        for (Candidate candidate : candidates) {
            roll -= candidate.weight();
            if (roll < 0.0D) {
                return candidate;
            }
        }
        return candidates.getLast();
    }
}
