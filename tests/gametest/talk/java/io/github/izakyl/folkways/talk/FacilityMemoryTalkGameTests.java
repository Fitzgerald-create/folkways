package io.github.izakyl.folkways.talk;

import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryBridge;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTalkSettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTone;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialExchange;
import io.github.izakyl.folkways.core.social.api.SocialFact;
import io.github.izakyl.folkways.core.social.api.SocialFactSources;
import io.github.izakyl.folkways.core.social.api.SocialSpeech;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import io.github.izakyl.folkways.core.social.api.TalkBridge;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import io.github.izakyl.folkways.vanilla.person.PersonContent;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import io.github.izakyl.folkways.vanilla.person.living.SocialContent;
import io.github.izakyl.folkways.vanilla.person.living.SocialTopicSettings;
import io.github.izakyl.folkways.vanilla.person.living.SocialTopics;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W44/M28 facility status in talk: projection through the W42 fact/voice/pool/bridge path, participant first-person
 * versus hearsay voices, one mention per conversation, per-facility cooldown, ColonyTopics dedupe, no fabrication
 * without a real recent event, and the structured fact carried for the optional AI prompt.
 */
@EventBusSubscriber(modid = TalkMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_talk")
@PrefixGameTestTemplate(false)
public final class FacilityMemoryTalkGameTests {

    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");
    private static final ResourceLocation PASTURE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture");
    private static final ResourceLocation APIARY = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "apiary");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityMemoryTalkGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityStatusSpeechUsesW42VoicesPoolsCooldownAndStructuredBridge(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        ResidentEntity speaker = null;
        ResidentEntity listener = null;
        try {
            FacilityMemorySettings.reset();
            FacilityMemoryTalkSettings.reset();
            SocialContent.install();
            helper.assertTrue(FacilityMemory.talkAvailable(), "the talk runtime has the talk module");
            long now = Math.max(1L, level.getGameTime());
            BlockPos near = helper.absolutePos(new BlockPos(2, 2, 2));
            UUID farm = claim(colony, level, FARM, helper, 80);
            speaker = resident(level, colony, near);
            listener = resident(level, colony, near);
            ResourceLocation trade = ResourceLocation.fromNamespaceAndPath("folkways_test", "farming");
            ResourceLocation doing = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvesting");
            speaker.activeWork(Optional.of(new Body.WorkIdentity(trade, doing, Optional.of(farm))));

            helper.assertTrue(FacilityMemory.sink(colony).report(farm, busy(now)), "real busy event stored");
            CompoundTag memoryBefore = colony.kept(FacilityMemory.OWNER).copy();

            FacilityMemoryTalkSettings.set(new FacilityMemoryTalkSettings(true, 1.0D, 1000L, 1.0D));
            SocialTopicSettings.set(new SocialTopicSettings(true, 1.0D, 1000L, 8, 0L, false, 0.0D, "*",
                java.util.Map.of(), java.util.Map.of(), 0.0D, 0.0D));
            ResourceLocation farmTopic = SocialBuiltins.facilityTopic(FARM);
            ResourceLocation busy = SocialBuiltins.facilityTone("busy");
            ensurePool(farmTopic, SocialVoice.PARTICIPANT, busy, "folkways_test.facility.farm.part.1");
            ensurePool(farmTopic, SocialVoice.NON_PARTICIPANT, busy, "folkways_test.facility.farm.heard.1");

            var context = new SocialContext(level, colony, speaker.id(), listener.id(), now);
            List<SocialFact> facts = SocialFactSources.facts(context, 8);
            SocialFact fact = facts.stream().filter(candidate -> SocialBuiltins.isFacilityTopic(candidate.topic()))
                .findFirst().orElseThrow();
            helper.assertValueEqual(fact.topic(), farmTopic, "facility topic derived from memory");
            helper.assertValueEqual(fact.subject(), FacilityMemoryBridge.subject(farm), "facility subject");
            helper.assertTrue(fact.participants().contains(speaker.id()), "current facility worker is a participant");
            helper.assertTrue(!fact.participants().contains(listener.id()), "uninvolved listener is not a participant");
            helper.assertTrue(fact.tags().contains(FARM) && fact.tags().contains(busy)
                && fact.tags().contains(FacilityMemory.WORK_ACTIVITY_SOURCE), "facility kind, tone and source tags");
            helper.assertTrue(fact.at() == now, "fact keeps the event time");
            helper.assertTrue(fact.expiresAt() > now, "fact keeps the memory expiry");

            var recent = new SocialTopics.Recent();
            Optional<SocialExchange> exchange = SocialContent.select(colony, level, speaker, listener, now,
                RandomSource.create(1), recent);
            helper.assertTrue(exchange.isPresent(), "participant speaks from a real facility status");
            SocialSpeech speech = exchange.orElseThrow().speech();
            helper.assertValueEqual(speech.voice(), SocialVoice.PARTICIPANT, "participant first-person voice");
            String participantKey = speech.line().key();
            helper.assertTrue("folkways_test.facility.farm.part.1".equals(participantKey)
                || participantKey.startsWith("folkways.facility_text.farm.busy.participant."),
                "participant pool line only, never mixed with hearsay: " + participantKey);
            helper.assertTrue(!participantKey.contains(".heard.") && !participantKey.contains(".card."),
                "participant voice never draws hearsay or card lines");
            helper.assertValueEqual(speech.topic().id(), farmTopic, "speech carries the facility topic");

            List<ColonyTopics.Selected> selected = TalkBridge.selected(exchange.orElseThrow(), now);
            helper.assertTrue(selected.stream().anyMatch(entry -> entry.kind().equals(TalkBridge.SPEECH_KIND)),
                "speech uses the existing bridge kind");
            List<ColonyTopics.Selected> facilityEntries = selected.stream()
                .filter(entry -> FacilityMemoryBridge.isFactKind(entry.kind())).toList();
            helper.assertValueEqual(facilityEntries.size(), 1, "one structured facility fact entry per exchange");
            ColonyTopics.Selected structured = facilityEntries.getFirst();
            helper.assertValueEqual(FacilityMemoryBridge.statusId(structured.kind()), "busy", "status kind encoded");
            helper.assertValueEqual(((TranslatableContents) structured.place().orElseThrow().getContents()).getKey(),
                "folkways.delegation.folkways_vanilla.farm", "facility name encoded");
            helper.assertValueEqual(structured.when(), "just now", "time encoded");
            helper.assertValueEqual(structured.content().id(), FacilityMemory.WORK_ACTIVITY_SOURCE,
                "source category encoded");
            helper.assertTrue(structured.participated(), "speaker participation flag encoded");
            helper.assertTrue(memoryBefore.equals(colony.kept(FacilityMemory.OWNER)),
                "projection and speech never write facility memory");
            helper.assertTrue(fact.participants().contains(speaker.id())
                && !fact.participants().contains(listener.id()),
                "listener gains no participation or heard knowledge");

            helper.assertTrue(SocialContent.select(colony, level, speaker, listener, now + 10L,
                RandomSource.create(2), recent).isEmpty(), "same facility respects its cooldown");
            helper.assertTrue(SocialContent.select(colony, level, speaker, listener, now + 1000L,
                RandomSource.create(3), recent).isPresent(), "facility is available after the cooldown");

            var fresh = new SocialTopics.Recent();
            Optional<SocialExchange> heard = SocialContent.select(colony, level, listener, speaker, now,
                RandomSource.create(4), fresh);
            helper.assertTrue(heard.isPresent(), "non-participant speaks from a real facility status");
            helper.assertValueEqual(heard.orElseThrow().speech().voice(), SocialVoice.NON_PARTICIPANT,
                "non-participant hearsay voice");
            String heardKey = heard.orElseThrow().speech().line().key();
            helper.assertTrue("folkways_test.facility.farm.heard.1".equals(heardKey)
                || heardKey.startsWith("folkways.facility_text.farm.busy.heard."),
                "hearsay pool line only, never mixed with first-person: " + heardKey);
            helper.assertTrue(!heardKey.contains(".participant.") && !heardKey.contains(".card."),
                "hearsay voice never draws participant or card lines");
            helper.assertTrue(memoryBefore.equals(colony.kept(FacilityMemory.OWNER)),
                "hearsay speech creates no heard state or memory");
        } finally {
            SocialTopicSettings.reset();
            FacilityMemoryTalkSettings.reset();
            FacilityMemorySettings.reset();
            if (speaker != null) {
                speaker.discard();
            }
            if (listener != null) {
                listener.discard();
            }
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityStatusDedupesColonyTopicsAndStaysSilentWithoutRealStatus(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        ResidentEntity speaker = null;
        ResidentEntity listener = null;
        try {
            FacilityMemorySettings.reset();
            FacilityMemoryTalkSettings.reset();
            SocialContent.install();
            long now = Math.max(1L, level.getGameTime());
            BlockPos near = helper.absolutePos(new BlockPos(2, 2, 2));
            UUID farm = claim(colony, level, FARM, helper, 4);
            UUID apiary = claim(colony, level, APIARY, helper, 5);
            speaker = resident(level, colony, near);
            listener = resident(level, colony, near);
            ResourceLocation farmTopic = SocialBuiltins.facilityTopic(FARM);
            ResourceLocation busy = SocialBuiltins.facilityTone("busy");
            SocialTopicSettings.set(new SocialTopicSettings(true, 1.0D, 1000L, 8, 0L, false, 0.0D, "*",
                java.util.Map.of(), java.util.Map.of(), 0.0D, 0.0D));

            // Disabled shipped setting: no fact even with a real event.
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, busy(now)), "real event stored");
            helper.assertTrue(FacilityMemory.sink(colony).report(apiary, busy(now)), "untracked facility event stored");
            var context = new SocialContext(level, colony, speaker.id(), listener.id(), now);
            helper.assertTrue(factsFor(context).isEmpty(), "disabled facility talk projects no fact");
            helper.assertTrue(SocialContent.select(colony, level, speaker, listener, now, RandomSource.create(1),
                new SocialTopics.Recent()).isEmpty(), "disabled facility talk stays silent");

            FacilityMemoryTalkSettings.set(new FacilityMemoryTalkSettings(true, 1.0D, 1000L, 1.0D));
            List<SocialFact> facts = factsFor(context);
            helper.assertValueEqual(facts.size(), 1, "only the tracked production facility yields a fact");
            helper.assertValueEqual(facts.getFirst().topic(), farmTopic, "untracked apiary stays blank");

            // A recent ColonyTopics event for the same facility dedupes the facility status mention.
            ColonyTopics.record(colony, new ColonyTopics.Topic(FARM,
                new ColonyTopics.Content(ColonyTopics.ContentType.OTHER,
                    ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest"), 1),
                WorldPos.of(level, near), Optional.of(farm), Optional.empty(), now, Set.of(speaker.id()), 1.0D));
            helper.assertTrue(factsFor(context).isEmpty(), "ColonyTopics event for the same facility dedupes");

            Colony fresh = Colonies.mint(level.getServer());
            try {
                UUID freshFarm = claim(fresh, level, FARM, helper, 6);
                helper.assertTrue(FacilityMemory.sink(fresh).report(freshFarm, busy(now)), "event stored");
                var freshContext = new SocialContext(level, fresh, speaker.id(), listener.id(), now);
                helper.assertValueEqual(factsFor(freshContext).size(), 1, "fresh colony projects one facility fact");
                helper.assertTrue(factsFor(new SocialContext(level, fresh, speaker.id(), listener.id(),
                    now + 2L * 24_000L + 2L)).isEmpty(), "expired facility memory yields no fact");
            } finally {
                fresh.raze();
            }

            Colony empty = Colonies.mint(level.getServer());
            try {
                claim(empty, level, FARM, helper, 7);
                var emptyContext = new SocialContext(level, empty, speaker.id(), listener.id(), now);
                helper.assertTrue(factsFor(emptyContext).isEmpty(), "no real recent status yields no fact");
            } finally {
                empty.raze();
            }
        } finally {
            SocialTopicSettings.reset();
            FacilityMemoryTalkSettings.reset();
            FacilityMemorySettings.reset();
            if (speaker != null) {
                speaker.discard();
            }
            if (listener != null) {
                listener.discard();
            }
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void atMostOneFacilityStatusAndEmptyPoolStaysSilent(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        ResidentEntity speaker = null;
        ResidentEntity listener = null;
        try {
            FacilityMemorySettings.reset();
            FacilityMemoryTalkSettings.reset();
            SocialContent.install();
            long now = Math.max(1L, level.getGameTime());
            BlockPos near = helper.absolutePos(new BlockPos(2, 2, 2));
            UUID farm = claim(colony, level, FARM, helper, 4);
            UUID pasture = claim(colony, level, PASTURE, helper, 5);
            speaker = resident(level, colony, near);
            listener = resident(level, colony, near);
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, busy(now)), "farm event stored");
            helper.assertTrue(FacilityMemory.sink(colony).report(pasture, busy(now)), "pasture event stored");
            FacilityMemoryTalkSettings.set(new FacilityMemoryTalkSettings(true, 1.0D, 1000L, 1.0D));
            SocialTopicSettings.set(new SocialTopicSettings(true, 1.0D, 1000L, 8, 0L, false, 0.0D, "*",
                java.util.Map.of(), java.util.Map.of(), 0.0D, 0.0D));
            ResourceLocation busy = SocialBuiltins.facilityTone("busy");
            ResourceLocation farmTopic = SocialBuiltins.facilityTopic(FARM);
            ensurePool(farmTopic, SocialVoice.PARTICIPANT, busy, "folkways_test.facility.farm.part.1");
            ensurePool(farmTopic, SocialVoice.NON_PARTICIPANT, busy, "folkways_test.facility.farm.heard.1");
            ResourceLocation pastureTopic = SocialBuiltins.facilityTopic(PASTURE);
            ensurePool(pastureTopic, SocialVoice.PARTICIPANT, busy, "folkways_test.facility.pasture.part.1");
            ensurePool(pastureTopic, SocialVoice.NON_PARTICIPANT, busy, "folkways_test.facility.pasture.heard.1");
            Optional<SocialExchange> exchange = SocialContent.select(colony, level, speaker, listener, now,
                RandomSource.create(1), new SocialTopics.Recent());
            helper.assertTrue(exchange.isPresent(), "one facility status is selected");
            List<ColonyTopics.Selected> selected = TalkBridge.selected(exchange.orElseThrow(), now);
            helper.assertValueEqual(selected.stream().filter(entry -> FacilityMemoryBridge.isFactKind(entry.kind()))
                .count(), 1L, "at most one facility status fact per conversation");
            var packet = new TalkPacket(UUID.randomUUID(), 400,
                new TalkPacket.Speaker(speaker.id(), 1, new Topics.Topic("smalltalk", true), Optional.empty()),
                new TalkPacket.Speaker(listener.id(), 2, new Topics.Topic("smalltalk", true), Optional.empty()),
                "", Optional.empty(), selected);
            helper.assertValueEqual(TalkLines.lineCount(packet), 1, "pooled facility speech renders one line");
            helper.assertTrue(TalkLines.hasFacilityFact(packet), "default template knows the facility branch");
            var factOnly = new ColonyTopics.Selected(FacilityMemoryBridge.factKind("busy"),
                new ColonyTopics.Content(ColonyTopics.ContentType.OTHER, FacilityMemory.WORK_ACTIVITY_SOURCE, 1),
                Optional.empty(), "just now", false);
            var emptyPoolPacket = new TalkPacket(UUID.randomUUID(), 400,
                new TalkPacket.Speaker(speaker.id(), 1, new Topics.Topic("smalltalk", true), Optional.empty()),
                new TalkPacket.Speaker(listener.id(), 2, new Topics.Topic("smalltalk", true), Optional.empty()),
                "", Optional.empty(), List.of(factOnly));
            helper.assertValueEqual(TalkLines.lineCount(emptyPoolPacket), 0,
                "facility branch is silent when no pool line exists");
        } finally {
            SocialTopicSettings.reset();
            FacilityMemoryTalkSettings.reset();
            FacilityMemorySettings.reset();
            if (speaker != null) {
                speaker.discard();
            }
            if (listener != null) {
                listener.discard();
            }
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityFactWeightUsesW42SoftRulesReadOnly(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        ResidentEntity speaker = null;
        ResidentEntity listener = null;
        try {
            FacilityMemorySettings.reset();
            FacilityMemoryTalkSettings.reset();
            SocialContent.install();
            long now = Math.max(1L, level.getGameTime());
            BlockPos near = helper.absolutePos(new BlockPos(2, 2, 2));
            speaker = resident(level, colony, near);
            listener = resident(level, colony, near);
            ResourceLocation farmTopic = SocialBuiltins.facilityTopic(FARM);
            ResourceLocation busy = SocialBuiltins.facilityTone("busy");
            SocialFact fact = new SocialFact(farmTopic, FacilityMemoryBridge.subject(UUID.randomUUID()),
                Set.of(FARM, busy, FacilityMemory.WORK_ACTIVITY_SOURCE), Set.of(speaker.id()),
                SocialBuiltins.SCOPE_COLONY, now + 1000L, now);
            var topic = new io.github.izakyl.folkways.core.social.api.SocialTopic(farmTopic,
                io.github.izakyl.folkways.core.social.api.SocialTopic.Category.FACILITY_STATUS, Set.of(FARM),
                Set.of(SocialVoice.PARTICIPANT, SocialVoice.NON_PARTICIPANT), SocialBuiltins.FACILITY_SOURCE,
                io.github.izakyl.folkways.core.social.api.SocialTopic.Visibility.COLONY);
            FacilityMemoryTalkSettings.set(new FacilityMemoryTalkSettings(true, 1.0D, 1000L, 0.5D));
            SocialTopicSettings plain = new SocialTopicSettings(true, 1.0D, 1000L, 8, 0L, false, 0.0D, "*",
                java.util.Map.of(), java.util.Map.of(), 0.0D, 0.0D);
            double neutral = SocialContent.weight(colony, speaker, listener, now, fact, topic, plain);
            helper.assertTrue(Math.abs(neutral - 0.5D) < 1.0E-9D,
                "facility talk weight is data-driven and neutral hints leave it unscaled");
            SocialTopicSettings topicWeighted = new SocialTopicSettings(true, 1.0D, 1000L, 8, 0L, false, 0.0D,
                "*", java.util.Map.of(farmTopic, 0.25D), java.util.Map.of(), 0.0D, 0.0D);
            double scaled = SocialContent.weight(colony, speaker, listener, now, fact, topic, topicWeighted);
            helper.assertTrue(Math.abs(scaled - 0.125D) < 1.0E-9D,
                "W42 topic weight composes with the facility weight");
        } finally {
            SocialTopicSettings.reset();
            FacilityMemoryTalkSettings.reset();
            FacilityMemorySettings.reset();
            if (speaker != null) {
                speaker.discard();
            }
            if (listener != null) {
                listener.discard();
            }
            colony.raze();
        }
        helper.succeed();
    }

    private static List<SocialFact> factsFor(SocialContext context) {
        return SocialFactSources.facts(context, 8).stream()
            .filter(fact -> SocialBuiltins.isFacilityTopic(fact.topic())).toList();
    }

    private static UUID claim(Colony colony, ServerLevel level, ResourceLocation kind, GameTestHelper helper,
            int offsetX) {
        UUID id = UUID.randomUUID();
        BlockPos at = helper.absolutePos(new BlockPos(offsetX, 2, 80));
        colony.putArea(id, kind, new Claimed.Area(Set.of(WorldPos.of(level, at))));
        return id;
    }

    private static ResidentEntity resident(ServerLevel level, Colony colony, BlockPos at) {
        ResidentEntity person = PersonBody.RESIDENT.get().create(level);
        person.setNoAi(true);
        person.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        level.addFreshEntity(person);
        colony.hold(PersonContent.ID, Claimed.Entity.of(person)).orElseThrow();
        person.joinColony(colony.id());
        return person;
    }

    private static FacilityMemoryEvent busy(long at) {
        return new FacilityMemoryEvent(FacilityMemoryKind.BUSY, FacilityMemoryTone.NEUTRAL,
            FacilityMemory.WORK_ACTIVITY_SOURCE, at, 0, 1, List.of(), Optional.empty());
    }

    private static final Set<String> REGISTERED_POOL_ENTRIES = new java.util.HashSet<>();

    /**
     * The preset pool store is global and append-only, so every test shares exactly one canonical entry per pool.
     * Registering a second line into the same (topic, voice, tone) pool would make the selected key depend on test
     * scheduling.
     */
    private static synchronized void ensurePool(ResourceLocation topic, SocialVoice voice, ResourceLocation tone,
            String key) {
        String entryId = topic + "|" + voice + "|" + tone + "|" + key;
        if (REGISTERED_POOL_ENTRIES.add(entryId)) {
            SocialTextPools.register(topic, voice, tone, SocialTextPools.ANY_LANGUAGE, new SocialTextEntry(key, 1.0D));
        }
    }
}
