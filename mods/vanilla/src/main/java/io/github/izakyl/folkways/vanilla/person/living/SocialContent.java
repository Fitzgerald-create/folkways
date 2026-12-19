package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialFact;
import io.github.izakyl.folkways.core.social.api.SocialFactSources;
import io.github.izakyl.folkways.core.social.api.SocialTopicRegistry;
import io.github.izakyl.folkways.core.social.api.SocialToneProvider;
import io.github.izakyl.folkways.core.social.api.SocialTones;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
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
        SocialTones.register(SocialContent::taggedTone);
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

    private static ResidentEntity entity(SocialContext context, UUID id) {
        ServerLevel level = context.level();
        return level.getEntity(id) instanceof ResidentEntity resident ? resident : null;
    }
}
