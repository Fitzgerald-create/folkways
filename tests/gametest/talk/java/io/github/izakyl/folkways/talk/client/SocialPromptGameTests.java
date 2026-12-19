package io.github.izakyl.folkways.talk.client;

import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryBridge;
import io.github.izakyl.folkways.core.front.api.read.Residents;
import io.github.izakyl.folkways.core.social.api.SocialTextKey;
import io.github.izakyl.folkways.core.social.api.TalkBridge;
import io.github.izakyl.folkways.talk.TalkMod;
import io.github.izakyl.folkways.talk.TalkPacket;
import io.github.izakyl.folkways.talk.Topics;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = TalkMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_talk")
@PrefixGameTestTemplate(false)
public final class SocialPromptGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SocialPromptGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void speechEntriesAreExcludedFromPromptColonyEvents(GameTestHelper helper) {
        UUID session = UUID.randomUUID();
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        var firstSnapshot = new Residents.Snapshot(firstId, Component.literal("A"), List.of(), 60, List.of(),
            List.of(), Optional.empty());
        var secondSnapshot = new Residents.Snapshot(secondId, Component.literal("B"), List.of(), 60, List.of(),
            List.of(), Optional.empty());
        var first = new TalkPacket.Speaker(firstId, 1, new Topics.Topic("food", true), Optional.of(firstSnapshot));
        var second = new TalkPacket.Speaker(secondId, 2, new Topics.Topic("food", true),
            Optional.of(secondSnapshot));
        var speech = new ColonyTopics.Selected(TalkBridge.SPEECH_KIND,
            new ColonyTopics.Content(ColonyTopics.ContentType.OTHER,
                SocialTextKey.locator("folkways.talk.topic.food.positive.1"), 1),
            Optional.empty(), "just now", true);
        var event = new ColonyTopics.Selected(ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest"),
            new ColonyTopics.Content(ColonyTopics.ContentType.ITEM,
                ResourceLocation.withDefaultNamespace("wheat"), 3),
            Optional.empty(), "just now", true);
        var packet = new TalkPacket(session, 400, first, second, "", Optional.empty(), List.of(speech, event));
        var topic = TalkPrompt.input(packet, "en_us").getAsJsonObject("topic");
        helper.assertValueEqual(topic.getAsJsonObject("subject").get("kind").getAsString(),
            "folkways_test:harvest", "prompt keeps the real colony event");
        helper.assertTrue(topic.getAsJsonArray("alternates").isEmpty(), "preset line is not an alternate event");
        var presetOnly = new TalkPacket(session, 400, first, second, "", Optional.empty(), List.of(speech));
        var fallback = TalkPrompt.input(presetOnly, "en_us").getAsJsonObject("topic");
        helper.assertTrue(fallback.get("subject").isJsonPrimitive(),
            "preset line is not treated as a colony event fact");
        helper.assertValueEqual(fallback.get("subject").getAsString(),
            "what they are doing or what is around them", "falls back to resident activity");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityStatusFactReachesPromptOnlyAsStructuredFields(GameTestHelper helper) {
        UUID session = UUID.randomUUID();
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        var firstSnapshot = new Residents.Snapshot(firstId, Component.literal("A"), List.of(), 60, List.of(),
            List.of(), Optional.empty());
        var secondSnapshot = new Residents.Snapshot(secondId, Component.literal("B"), List.of(), 60, List.of(),
            List.of(), Optional.empty());
        var first = new TalkPacket.Speaker(firstId, 1, new Topics.Topic("smalltalk", true),
            Optional.of(firstSnapshot));
        var second = new TalkPacket.Speaker(secondId, 2, new Topics.Topic("smalltalk", true),
            Optional.of(secondSnapshot));
        UUID facility = UUID.randomUUID();
        ResourceLocation farm = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");
        long now = 24_000L;
        var facilityFact = FacilityMemoryBridge.selected(facility, farm, "busy", now - 10L,
            FacilityMemory.WORK_ACTIVITY_SOURCE, Set.of(firstId), firstId, now).orElseThrow();
        var speech = new ColonyTopics.Selected(TalkBridge.SPEECH_KIND,
            new ColonyTopics.Content(ColonyTopics.ContentType.OTHER,
                SocialTextKey.locator("folkways.talk.topic.smalltalk.positive.1"), 1),
            Optional.empty(), "just now", true);
        var packet = new TalkPacket(session, 400, first, second, "", Optional.empty(),
            List.of(speech, facilityFact));
        var topic = TalkPrompt.input(packet, "en_us").getAsJsonObject("topic");
        var subject = topic.getAsJsonObject("subject");
        helper.assertValueEqual(subject.get("kind").getAsString(), "facility_status", "facility subject kind");
        helper.assertTrue(!subject.get("facility").getAsString().isBlank(), "facility name is present");
        helper.assertValueEqual(subject.get("status").getAsString(), "busy", "status kind is structured");
        helper.assertValueEqual(subject.get("when").getAsString(), "just now", "event time is structured");
        helper.assertValueEqual(subject.get("source").getAsString(), FacilityMemory.WORK_ACTIVITY_SOURCE.toString(),
            "source category is structured");
        helper.assertTrue(subject.get("speaker_participated").getAsBoolean(), "participation flag is structured");
        helper.assertTrue(!subject.has("content") && !subject.has("count"),
            "no free-form event content is invented for a facility fact");
        helper.assertTrue(topic.getAsJsonArray("alternates").isEmpty(), "speech line is not an alternate fact");
        helper.assertTrue(!new TalkBudget().allows(false, true, 3), "AI off sends no request");
        helper.assertTrue(new TalkBudget().allows(true, true, 3), "AI on remains governed by the talk AI setting");
        helper.succeed();
    }
}
