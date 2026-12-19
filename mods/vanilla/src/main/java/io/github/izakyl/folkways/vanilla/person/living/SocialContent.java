package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryBridge;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTalkSettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTopic;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialExchange;
import io.github.izakyl.folkways.core.social.api.SocialFact;
import io.github.izakyl.folkways.core.social.api.SocialFactSources;
import io.github.izakyl.folkways.core.social.api.SocialTopic;
import io.github.izakyl.folkways.core.social.api.SocialTopicRegistry;
import io.github.izakyl.folkways.core.social.api.SocialToneProvider;
import io.github.izakyl.folkways.core.social.api.SocialTones;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import io.github.izakyl.folkways.vanilla.facility.FacilityTextContent;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

/**
 * Built-in M29/W42 topics and fact sources. Facts are derived on demand from existing state only when an existing
 * conversation event asks for them: the in-memory ColonyTopics log, the two speakers' active work and the speaking
 * resident's current mood reasons. Nothing is saved, scanned per tick or invented when the source has no fact.
 */
public final class SocialContent {

    private static boolean installed;

    private SocialContent() {
    }

    public static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        SocialBuiltins.topics().forEach(SocialTopicRegistry::register);
        SocialFactSources.install(SocialBuiltins.COLONY_EVENT_SOURCE, SocialContent::colonyFacts);
        SocialFactSources.install(SocialBuiltins.WORK_SOURCE, SocialContent::workFacts);
        SocialFactSources.install(SocialBuiltins.LIFE_SOURCE, SocialContent::lifeFacts);
        SocialFactSources.install(SocialBuiltins.FACILITY_SOURCE, SocialContent::facilityFacts);
        for (ResourceLocation kind : FacilityMemorySettings.defaults().trackedFacilityKinds()) {
            registerFacilityTopic(kind);
        }
        SocialTones.register(SocialContent::taggedTone);
        FacilityTextContent.install();
    }

    private static synchronized void registerFacilityTopic(ResourceLocation facilityKind) {
        ResourceLocation id = SocialBuiltins.facilityTopic(facilityKind);
        if (SocialTopicRegistry.find(id).isPresent()) {
            return;
        }
        try {
            SocialTopicRegistry.register(new SocialTopic(id, SocialTopic.Category.FACILITY_STATUS,
                Set.of(facilityKind), Set.of(SocialVoice.PARTICIPANT, SocialVoice.NON_PARTICIPANT),
                SocialBuiltins.FACILITY_SOURCE, SocialTopic.Visibility.COLONY));
        } catch (IllegalArgumentException alreadyRegistered) {
            // Another caller registered the identical facility topic first; the registry is stable.
        }
    }

    // A fact may name its tone as an open tag (for example a positive or negative living condition); no new state.
    private static Optional<ResourceLocation> taggedTone(SocialFact fact, io.github.izakyl.folkways.core.social.api.SocialTopic topic,
            UUID speaker, io.github.izakyl.folkways.core.social.api.SocialVoice voice,
            Set<ResourceLocation> available, RandomSource random) {
        for (ResourceLocation tag : fact.tags()) {
            if (available.contains(tag)) {
                return Optional.of(tag);
            }
        }
        return Optional.empty();
    }

    private static List<SocialFact> colonyFacts(SocialContext context) {
        SocialTopicSettings settings = SocialTopicSettings.current();
        long ttl = settings.factTtlTicks();
        int cap = settings.maxFactsPerSource();
        if (ttl <= 0L || cap <= 0) {
            return List.of();
        }
        List<SocialFact> facts = new ArrayList<>();
        List<ColonyTopics.Topic> recent = ColonyTopics.recent(context.colony(), context.now());
        for (int i = recent.size() - 1; i >= 0 && facts.size() < cap; i--) {
            ColonyTopics.Topic topic = recent.get(i);
            long expires = topic.time() + ttl;
            if (expires <= context.now()) {
                continue;
            }
            facts.add(new SocialFact(SocialBuiltins.COLONY_EVENT, topic.content().id(),
                Set.of(topic.kind()), topic.participants(), SocialBuiltins.SCOPE_COLONY, expires));
        }
        return facts;
    }

    private static List<SocialFact> workFacts(SocialContext context) {
        SocialTopicSettings settings = SocialTopicSettings.current();
        long ttl = settings.factTtlTicks();
        if (ttl <= 0L) {
            return List.of();
        }
        ResidentEntity speaker = entity(context, context.speaker());
        ResidentEntity listener = entity(context, context.listener());
        Optional<Body.WorkIdentity> speakerWork = speaker == null ? Optional.empty() : speaker.activeWork();
        Optional<Body.WorkIdentity> listenerWork = listener == null || listener == speaker
            ? Optional.empty() : listener.activeWork();
        List<SocialFact> facts = new ArrayList<>();
        if (speakerWork.isPresent()) {
            Set<UUID> participants = new HashSet<>();
            participants.add(speaker.id());
            if (listenerWork.isPresent() && sameWork(speakerWork.get(), listenerWork.get())) {
                participants.add(listener.id());
            }
            facts.add(workFact(context, speaker, speakerWork.get(), participants, ttl));
        }
        if (listenerWork.isPresent() && (speakerWork.isEmpty() || !sameWork(speakerWork.get(), listenerWork.get()))) {
            facts.add(workFact(context, listener, listenerWork.get(), Set.of(listener.id()), ttl));
        }
        return facts;
    }

    private static SocialFact workFact(SocialContext context, ResidentEntity person, Body.WorkIdentity work,
            Set<UUID> participants, long ttl) {
        Set<ResourceLocation> tags = new LinkedHashSet<>();
        tags.add(work.trade());
        ResourceLocation preferenceType = ResidentPreferences.facilityType(context.colony(), person);
        if (preferenceType != null) {
            tags.add(preferenceType);
        }
        return new SocialFact(SocialBuiltins.WORK_FORM, work.doing(), tags, participants,
            SocialBuiltins.SCOPE_COLONY, context.now() + ttl);
    }

    private static boolean sameWork(Body.WorkIdentity first, Body.WorkIdentity second) {
        return first.doing().equals(second.doing()) && first.facility().equals(second.facility());
    }

    private static List<SocialFact> lifeFacts(SocialContext context) {
        SocialTopicSettings settings = SocialTopicSettings.current();
        long ttl = settings.factTtlTicks();
        if (ttl <= 0L) {
            return List.of();
        }
        LivingPresence living = context.colony().service(LivingContent.ID, LivingPresence.class).orElse(null);
        if (living == null) {
            return List.of();
        }
        Mood mood = living.mood(context.speaker());
        List<SocialFact> facts = new ArrayList<>();
        for (String reason : SocialBuiltins.LIFE_REASONS) {
            int amount = mood.reasons.getOrDefault(reason, 0);
            if (amount == 0) {
                continue;
            }
            ResourceLocation topic = SocialBuiltins.lifeTopic(reason);
            ResourceLocation tag = amount > 0 ? SocialBuiltins.TONE_POSITIVE : SocialBuiltins.TONE_NEGATIVE;
            facts.add(new SocialFact(topic, topic, Set.of(tag), Set.of(), SocialBuiltins.SCOPE_COLONY,
                context.now() + ttl));
        }
        return facts;
    }

    /**
     * M28/W44 projection of M27 facility memory into M29 facts: read-only, on demand at an existing conversation
     * event, at most one fresh status per facility, deduplicated against recent ColonyTopics events for the same
     * facility. Participants are the event's participants plus residents whose current work belongs to the facility;
     * non-participants use the hearsay voice. No distance to the facility is checked and nothing is written.
     */
    private static List<SocialFact> facilityFacts(SocialContext context) {
        FacilityMemoryTalkSettings talk = FacilityMemoryTalkSettings.current();
        if (!talk.enabled()) {
            return List.of();
        }
        int cap = SocialTopicSettings.current().maxFactsPerSource();
        if (cap <= 0) {
            return List.of();
        }
        Map<UUID, Set<ResourceLocation>> doings = new HashMap<>();
        List<FacilityMemoryTopic> recent = FacilityMemory.recentTopics(context.colony(), context.now(), cap,
            facilityActivities(context, doings));
        if (recent.isEmpty()) {
            return List.of();
        }
        Set<UUID> mentionedByColonyTopics = new HashSet<>();
        for (ColonyTopics.Topic topic : ColonyTopics.recent(context.colony(), context.now())) {
            topic.area().ifPresent(mentionedByColonyTopics::add);
        }
        Map<UUID, Set<UUID>> workers = facilityWorkers(context, recent);
        List<SocialFact> facts = new ArrayList<>();
        for (FacilityMemoryTopic topic : recent) {
            if (topic.expired(context.now()) || mentionedByColonyTopics.contains(topic.facility())) {
                continue;
            }
            registerFacilityTopic(topic.facilityKind());
            Set<UUID> participants = new LinkedHashSet<>(topic.participants());
            participants.addAll(workers.getOrDefault(topic.facility(), Set.of()));
            ResourceLocation tone = SocialBuiltins.facilityTone(topic.activeTag());
            Set<ResourceLocation> tags = new LinkedHashSet<>();
            tags.add(topic.facilityKind());
            tags.add(tone);
            tags.add(topic.source());
            facts.add(new SocialFact(SocialBuiltins.facilityTopic(topic.facilityKind()),
                FacilityMemoryBridge.subject(topic.facility()), tags, participants, SocialBuiltins.SCOPE_COLONY,
                topic.expiresAt(), topic.at()));
        }
        return facts;
    }

    private static Map<UUID, Set<ResourceLocation>> facilityActivities(SocialContext context,
            Map<UUID, Set<ResourceLocation>> doings) {
        for (var resident : context.colony().residents()) {
            if (!(context.level().getEntity(resident.id()) instanceof ResidentEntity person)) {
                continue;
            }
            person.activeWork().filter(work -> work.facility().isPresent()).ifPresent(work -> doings
                .computeIfAbsent(work.facility().get(), ignored -> new LinkedHashSet<>()).add(work.doing()));
        }
        return doings;
    }

    private static Map<UUID, Set<UUID>> facilityWorkers(SocialContext context, List<FacilityMemoryTopic> topics) {
        Set<UUID> wanted = new HashSet<>();
        for (FacilityMemoryTopic topic : topics) {
            wanted.add(topic.facility());
        }
        Map<UUID, Set<UUID>> workers = new HashMap<>();
        for (var resident : context.colony().residents()) {
            if (!(context.level().getEntity(resident.id()) instanceof ResidentEntity person)) {
                continue;
            }
            person.activeWork().flatMap(Body.WorkIdentity::facility).filter(wanted::contains)
                .ifPresent(facility -> workers.computeIfAbsent(facility, ignored -> new HashSet<>())
                    .add(resident.id()));
        }
        return workers;
    }

    /** Test-facing entry to the M29 selection engine for one existing conversation event; same code as Conversations. */
    public static Optional<SocialExchange> select(Colony colony, ServerLevel level, ResidentEntity speaker,
            ResidentEntity listener, long now, RandomSource random, SocialTopics.Recent recent) {
        LivingPresence living = colony.service(LivingContent.ID, LivingPresence.class).orElse(null);
        if (living == null) {
            return Optional.empty();
        }
        return SocialTopics.select(living, level, colony, speaker, listener, now, random, recent);
    }

    /** Test-facing entry to the willingness weight used by the selection engine (reuses W42/W39/W40 read-only rules). */
    public static double weight(Colony colony, ResidentEntity speaker, ResidentEntity listener, long now,
            SocialFact fact, SocialTopic topic, SocialTopicSettings settings) {
        LivingPresence living = colony.service(LivingContent.ID, LivingPresence.class).orElse(null);
        return living == null ? 0.0D : SocialTopics.weight(living, speaker, listener, now, fact, topic, settings);
    }

    private static ResidentEntity entity(SocialContext context, UUID id) {
        ServerLevel level = context.level();
        return level.getEntity(id) instanceof ResidentEntity resident ? resident : null;
    }
}
