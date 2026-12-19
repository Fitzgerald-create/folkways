package io.github.izakyl.folkways.talk;

import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import io.github.izakyl.folkways.core.front.api.read.Residents;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialFact;
import io.github.izakyl.folkways.core.social.api.SocialReplies;
import io.github.izakyl.folkways.core.social.api.SocialSpeech;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextKey;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialTopic;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import io.github.izakyl.folkways.core.social.api.TalkBridge;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = TalkMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_talk")
@PrefixGameTestTemplate(false)
public final class TalkSocialGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(TalkSocialGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void talkTemplatesBackLifePoolsAndReplies(GameTestHelper helper) {
        TalkSocial.install();
        TalkSocial.install();
        for (String reason : SocialBuiltins.LIFE_REASONS) {
            var topicId = SocialBuiltins.lifeTopic(reason);
            var tones = SocialTextPools.tones(topicId, SocialVoice.COMMENTARY, SocialTextPools.ANY_LANGUAGE);
            helper.assertTrue(tones.contains(SocialBuiltins.TONE_POSITIVE)
                && tones.contains(SocialBuiltins.TONE_NEGATIVE), "life tones registered for " + reason);
            for (var tone : List.of(SocialBuiltins.TONE_POSITIVE, SocialBuiltins.TONE_NEGATIVE)) {
                String sign = tone.equals(SocialBuiltins.TONE_POSITIVE) ? "positive" : "negative";
                var first = SocialTextPools.select(topicId, SocialVoice.COMMENTARY, tone,
                    SocialTextPools.ANY_LANGUAGE, RandomSource.create(1), null);
                helper.assertTrue(first.isPresent(), "pool line exists for " + reason);
                String key = first.orElseThrow().key();
                helper.assertTrue(key.startsWith("folkways.talk.topic." + reason + "." + sign + "."),
                    "existing talk key format");
                var next = SocialTextPools.select(topicId, SocialVoice.COMMENTARY, tone,
                    SocialTextPools.ANY_LANGUAGE, RandomSource.create(2), first.orElseThrow().id());
                helper.assertTrue(next.isPresent() && !next.orElseThrow().key().equals(key),
                    "excluded line is avoided");
            }
        }
        helper.assertTrue(SocialTextPools.tones(SocialBuiltins.WORK_FORM, SocialVoice.PARTICIPANT,
            SocialTextPools.ANY_LANGUAGE).isEmpty(), "no work-form text pool is added in W42");
        helper.assertTrue(SocialTextPools.tones(SocialBuiltins.COLONY_EVENT, SocialVoice.PARTICIPANT,
            SocialTextPools.ANY_LANGUAGE).isEmpty(), "no facility-status text pool is added in W42");

        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        try {
            UUID speaker = UUID.randomUUID();
            UUID listener = UUID.randomUUID();
            var topic = new SocialTopic(SocialBuiltins.WORK_FORM, SocialTopic.Category.WORK_FORM, Set.of(),
                Set.of(SocialVoice.COMMENTARY), SocialBuiltins.WORK_SOURCE, SocialTopic.Visibility.COLONY);
            var fact = new SocialFact(SocialBuiltins.WORK_FORM,
                ResourceLocation.fromNamespaceAndPath("folkways_test", "harvesting"), Set.of(), Set.of(speaker),
                SocialBuiltins.SCOPE_COLONY, 100);
            var context = new SocialContext(level, colony, speaker, listener, 0L);
            var speech = new SocialSpeech(fact, topic, speaker, SocialVoice.COMMENTARY,
                SocialBuiltins.TONE_POSITIVE, new SocialTextEntry("folkways.talk.topic.food.positive.1", 1.0D));
            var reply = SocialReplies.choose(speech, listener, context, RandomSource.create(1));
            helper.assertTrue(reply.isPresent()
                && reply.orElseThrow().key().startsWith("folkways.talk.reply.positive."), "positive reply pool");
            var negative = new SocialSpeech(fact, topic, speaker, SocialVoice.COMMENTARY,
                SocialBuiltins.TONE_NEGATIVE, new SocialTextEntry("folkways.talk.topic.food.negative.1", 1.0D));
            var negativeReply = SocialReplies.choose(negative, listener, context, RandomSource.create(1));
            helper.assertTrue(negativeReply.isPresent()
                && negativeReply.orElseThrow().key().startsWith("folkways.talk.reply.negative."),
                "negative reply pool");
            var unknownTone = new SocialSpeech(fact, topic, speaker, SocialVoice.COMMENTARY,
                ResourceLocation.fromNamespaceAndPath("folkways_test", "calm"),
                new SocialTextEntry("folkways.talk.topic.food.positive.1", 1.0D));
            helper.assertTrue(SocialReplies.choose(unknownTone, listener, context, RandomSource.create(1)).isEmpty(),
                "no reply for an unregistered tone");
        } finally {
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void speechEntriesRenderAndSurviveCodec(GameTestHelper helper) {
        UUID session = UUID.randomUUID();
        UUID speaker = UUID.randomUUID();
        UUID listener = UUID.randomUUID();
        var first = new TalkPacket.Speaker(speaker, 11, new Topics.Topic("food", true), Optional.empty());
        var second = new TalkPacket.Speaker(listener, 12, new Topics.Topic("food", true), Optional.empty());
        var speech = new ColonyTopics.Selected(TalkBridge.SPEECH_KIND,
            new ColonyTopics.Content(ColonyTopics.ContentType.OTHER,
                SocialTextKey.locator("folkways.talk.topic.food.positive.1"), 1),
            Optional.empty(), "just now", true);
        var reply = new ColonyTopics.Selected(TalkBridge.REPLY_KIND,
            new ColonyTopics.Content(ColonyTopics.ContentType.OTHER,
                SocialTextKey.locator("folkways.talk.reply.positive.3"), 1),
            Optional.empty(), "just now", false);
        var withReply = new TalkPacket(session, 400, first, second, "chitchat", Optional.empty(),
            List.of(speech, reply));
        helper.assertValueEqual(TalkLines.lineCount(withReply), 2, "speech and reply lines");
        helper.assertValueEqual(TalkLines.line(withReply, 0).speaker(), first, "speech by first resident");
        helper.assertValueEqual(TalkLines.line(withReply, 0).key(), "folkways.talk.topic.food.positive.1",
            "speech uses the existing talk template");
        helper.assertValueEqual(TalkLines.line(withReply, 1).speaker(), second, "reply by listener");
        helper.assertValueEqual(TalkLines.line(withReply, 1).key(), "folkways.talk.reply.positive.3",
            "reply uses the existing talk template");
        var withoutReply = new TalkPacket(session, 400, first, second, "chitchat", Optional.empty(),
            List.of(speech));
        helper.assertValueEqual(TalkLines.lineCount(withoutReply), 1, "speech only");
        helper.assertValueEqual(TalkLines.line(withoutReply, 0).key(), "folkways.talk.topic.food.positive.1",
            "speech still rendered without a reply");
        var legacyDialogue = new TalkPacket(session, 400, first, second, "chitchat");
        var legacyMonologue = new TalkPacket(session, 100, first, first, "chitchat");
        helper.assertValueEqual(TalkLines.lineCount(legacyDialogue), 4, "legacy dialogue keeps four lines");
        helper.assertValueEqual(TalkLines.lineCount(legacyMonologue), 1, "legacy monologue keeps one line");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        try {
            TalkPacket.CODEC.encode(buffer, withReply);
            var decoded = TalkPacket.CODEC.decode(buffer);
            helper.assertValueEqual(decoded.colonyTopics().size(), 2, "both entries survive the existing codec");
            helper.assertValueEqual(TalkLines.line(decoded, 0).key(), "folkways.talk.topic.food.positive.1",
                "speech key preserved by the existing codec");
            helper.assertValueEqual(TalkLines.line(decoded, 1).key(), "folkways.talk.reply.positive.3",
                "reply key preserved by the existing codec");
        } finally {
            buffer.release();
        }
        helper.succeed();
    }
}
