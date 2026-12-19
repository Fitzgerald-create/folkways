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
import io.github.izakyl.folkways.core.social.api.SocialReplies;
import io.github.izakyl.folkways.core.social.api.SocialSpeech;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialTopic;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import io.github.izakyl.folkways.core.social.api.TalkBridge;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryContent;
import io.github.izakyl.folkways.vanilla.facility.FacilityTextContent;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import io.github.izakyl.folkways.vanilla.person.PersonContent;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import io.github.izakyl.folkways.vanilla.person.living.SocialContent;
import io.github.izakyl.folkways.vanilla.person.living.SocialTopicSettings;
import io.github.izakyl.folkways.vanilla.person.living.SocialTopics;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
 * W45 preset text library in talk: the single activeTag chooses the tone and preset pool, participants use the
 * first-person pool and non-participants the hearsay pool without mixing, real detail tags reach the same path, and
 * the six generic replies are transient listener lines that never write memory or heard knowledge.
 */
@EventBusSubscriber(modid = TalkMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_talk")
@PrefixGameTestTemplate(false)
public final class FacilityTextTalkGameTests {

    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");
    private static final ResourceLocation PASTURE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture");
    private static final ResourceLocation MINE = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mine");
    private static final ResourceLocation FISH = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fish");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityTextTalkGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void realDoingChoosesSpecificTagVoicePoolAndGenericReplyWithoutWriting(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        ResidentEntity speaker = null;
        ResidentEntity listener = null;
        try {
            reset();
            long now = Math.max(1L, level.getGameTime());
            BlockPos near = helper.absolutePos(new BlockPos(2, 2, 2));
            UUID farm = claim(colony, level, FARM, helper, 80);
            speaker = resident(level, colony, near);
            listener = resident(level, colony, near);
            speaker.activeWork(Optional.of(new Body.WorkIdentity(
                ResourceLocation.fromNamespaceAndPath("folkways_test", "farming"), FarmingContent.HARVESTING,
                Optional.of(farm))));
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, busy(now)), "real busy event stored");
            CompoundTag memoryBefore = colony.kept(FacilityMemory.OWNER).copy();
            enableTalk();
            ResourceLocation farmTopic = SocialBuiltins.facilityTopic(FARM);
            ResourceLocation harvestTone = SocialBuiltins.facilityTone("harvest");

            var context = new SocialContext(level, colony, speaker.id(), listener.id(), now);
            SocialFact fact = facilityFacts(context).stream().findFirst().orElseThrow();
            helper.assertValueEqual(fact.topic(), farmTopic, "facility topic derived from memory");
            helper.assertTrue(fact.tags().contains(FARM) && fact.tags().contains(harvestTone)
                && fact.tags().contains(FacilityMemory.WORK_ACTIVITY_SOURCE),
                "activeTag harvest drives the fact tone, not the busy memory kind");
            helper.assertTrue(fact.participants().contains(speaker.id())
                && !fact.participants().contains(listener.id()),
                "worker participates and uninvolved listener does not");

            var recent = new SocialTopics.Recent();
            Optional<SocialExchange> exchange = SocialContent.select(colony, level, speaker, listener, now,
                RandomSource.create(1), recent);
            helper.assertTrue(exchange.isPresent(), "participant speaks from the harvested status");
            SocialSpeech speech = exchange.orElseThrow().speech();
            helper.assertValueEqual(speech.voice(), SocialVoice.PARTICIPANT, "participant first-person voice");
            String participantKey = speech.line().key();
            helper.assertTrue(participantKey.startsWith("folkways.facility_text.farm.harvest.participant."),
                "participant draws only the harvest participant pool: " + participantKey);
            helper.assertTrue(!participantKey.contains(".heard.") && !participantKey.contains(".card."),
                "participant pool never mixes hearsay or card views");
            Optional<SocialTextEntry> reply = exchange.orElseThrow().reply();
            helper.assertTrue(reply.isPresent()
                && reply.orElseThrow().key().startsWith("folkways.facility_text.reply."),
                "listener replies from the generic facility reply pool");

            List<ColonyTopics.Selected> selected = TalkBridge.selected(exchange.orElseThrow(), now);
            List<ColonyTopics.Selected> facilityEntries = selected.stream()
                .filter(entry -> FacilityMemoryBridge.isFactKind(entry.kind())).toList();
            helper.assertValueEqual(facilityEntries.size(), 1, "one structured facility fact entry");
            ColonyTopics.Selected structured = facilityEntries.getFirst();
            helper.assertValueEqual(FacilityMemoryBridge.statusId(structured.kind()), "harvest",
                "structured status carries the active tag state");
            helper.assertValueEqual(((TranslatableContents) structured.place().orElseThrow().getContents()).getKey(),
                "folkways.delegation.folkways_vanilla.farm", "facility name encoded");
            helper.assertValueEqual(structured.content().id(), FacilityMemory.WORK_ACTIVITY_SOURCE,
                "source category encoded");
            helper.assertTrue(structured.participated(), "speaker participation flag encoded");
            helper.assertTrue(memoryBefore.equals(colony.kept(FacilityMemory.OWNER)),
                "projection, preset speech and reply never write facility memory");

            var fresh = new SocialTopics.Recent();
            Optional<SocialExchange> heard = SocialContent.select(colony, level, listener, speaker, now,
                RandomSource.create(4), fresh);
            helper.assertTrue(heard.isPresent(), "non-participant speaks from the same real status");
            helper.assertValueEqual(heard.orElseThrow().speech().voice(), SocialVoice.NON_PARTICIPANT,
                "non-participant hearsay voice");
            String heardKey = heard.orElseThrow().speech().line().key();
            helper.assertTrue(heardKey.startsWith("folkways.facility_text.farm.harvest.heard."),
                "non-participant draws only the harvest hearsay pool: " + heardKey);
            helper.assertTrue(!heardKey.contains(".participant.") && !heardKey.contains(".card."),
                "hearsay pool never mixes participant or card views");
            helper.assertTrue(heard.orElseThrow().reply().isPresent()
                && heard.orElseThrow().reply().orElseThrow().key().startsWith("folkways.facility_text.reply."),
                "hearsay listener still replies from the generic pool");
            helper.assertTrue(memoryBefore.equals(colony.kept(FacilityMemory.OWNER)),
                "hearsay speech and reply create no memory or heard state");
            helper.assertTrue(fact.participants().contains(speaker.id())
                && !fact.participants().contains(listener.id()),
                "listener gains no participation or heard knowledge");
        } finally {
            if (speaker != null) {
                speaker.activeWork(Optional.empty());
                speaker.discard();
            }
            if (listener != null) {
                listener.discard();
            }
            cleanup(colony);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void realDetailSourcesAndEventParticipantsSelectPresetPools(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony fishColony = Colonies.mint(level.getServer());
        Colony pastureColony = Colonies.mint(level.getServer());
        Colony mineColony = Colonies.mint(level.getServer());
        ResidentEntity fishSpeaker = null;
        ResidentEntity fishListener = null;
        ResidentEntity pastureSpeaker = null;
        ResidentEntity pastureListener = null;
        ResidentEntity mineSpeaker = null;
        ResidentEntity mineListener = null;
        try {
            reset();
            long now = Math.max(1L, level.getGameTime());
            BlockPos near = helper.absolutePos(new BlockPos(2, 2, 2));
            enableTalk();

            UUID fish = claim(fishColony, level, FISH, helper, 80);
            fishSpeaker = resident(level, fishColony, near);
            fishListener = resident(level, fishColony, near);
            helper.assertTrue(FacilityMemory.sink(fishColony).report(fish, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.POSITIVE, FacilityMemoryContent.FISH_CATCH, now, 1,
                1, List.of(fishSpeaker.id()), Optional.of(FacilityMemoryContent.GOOD_CATCH))),
                "good_catch event stored with the catcher participant");
            CompoundTag fishMemory = fishColony.kept(FacilityMemory.OWNER).copy();
            ResourceLocation fishTopic = SocialBuiltins.facilityTopic(FISH);
            ResourceLocation catchTone = SocialBuiltins.facilityTone("good_catch");
            SocialFact fishFact = facilityFacts(new SocialContext(level, fishColony, fishSpeaker.id(),
                fishListener.id(), now)).stream().findFirst().orElseThrow();
            helper.assertValueEqual(fishFact.topic(), fishTopic, "fish topic");
            helper.assertTrue(fishFact.tags().contains(catchTone), "good_catch tone from the real detail source");
            Optional<SocialExchange> fishExchange = SocialContent.select(fishColony, level, fishSpeaker,
                fishListener, now, RandomSource.create(1), new SocialTopics.Recent());
            helper.assertTrue(fishExchange.isPresent(), "participant speaks from good_catch");
            String fishParticipant = fishExchange.orElseThrow().speech().line().key();
            helper.assertTrue(fishParticipant.startsWith("folkways.facility_text.fish.good_catch.participant."),
                "event participant uses the good_catch first-person pool: " + fishParticipant);
            Optional<SocialExchange> fishHeard = SocialContent.select(fishColony, level, fishListener,
                fishSpeaker, now, RandomSource.create(2), new SocialTopics.Recent());
            helper.assertTrue(fishHeard.isPresent(), "non-participant hears good_catch");
            String fishHearsay = fishHeard.orElseThrow().speech().line().key();
            helper.assertTrue(fishHearsay.startsWith("folkways.facility_text.fish.good_catch.heard."),
                "non-participant uses the good_catch hearsay pool: " + fishHearsay);
            helper.assertTrue(!fishParticipant.contains(".heard.") && !fishHearsay.contains(".participant."),
                "fish voices never mix");
            helper.assertTrue(fishMemory.equals(fishColony.kept(FacilityMemory.OWNER)),
                "fish talk writes no memory");

            UUID pasture = claim(pastureColony, level, PASTURE, helper, 80);
            pastureSpeaker = resident(level, pastureColony, near);
            pastureListener = resident(level, pastureColony, near);
            helper.assertTrue(FacilityMemory.sink(pastureColony).report(pasture, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.NEGATIVE, FacilityMemoryContent.PASTURE_FEED, now, 1,
                1, List.of(), Optional.of(FacilityMemoryContent.FEED_LOW))),
                "feed_low event stored from the pasture feed source");
            CompoundTag pastureMemory = pastureColony.kept(FacilityMemory.OWNER).copy();
            ResourceLocation feedTone = SocialBuiltins.facilityTone("feed_low");
            SocialFact pastureFact = facilityFacts(new SocialContext(level, pastureColony, pastureSpeaker.id(),
                pastureListener.id(), now)).stream().findFirst().orElseThrow();
            helper.assertTrue(pastureFact.tags().contains(feedTone),
                "feed_low tone from the real detail source");
            Optional<SocialExchange> pastureExchange = SocialContent.select(pastureColony, level, pastureSpeaker,
                pastureListener, now, RandomSource.create(1), new SocialTopics.Recent());
            helper.assertTrue(pastureExchange.isPresent(), "uninvolved resident speaks from feed_low");
            String pastureKey = pastureExchange.orElseThrow().speech().line().key();
            helper.assertTrue(pastureKey.startsWith("folkways.facility_text.pasture.feed_low.heard."),
                "feed_low non-participant hearsay pool: " + pastureKey);
            helper.assertTrue(pastureMemory.equals(pastureColony.kept(FacilityMemory.OWNER)),
                "pasture talk writes no memory");

            UUID mine = claim(mineColony, level, MINE, helper, 80);
            mineSpeaker = resident(level, mineColony, near);
            mineListener = resident(level, mineColony, near);
            helper.assertTrue(FacilityMemory.sink(mineColony).report(mine, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.POSITIVE, FacilityMemoryContent.MINE_OUTPUT, now, 1,
                1, List.of(), Optional.of(FacilityMemoryContent.RICH_VEIN))),
                "rich_vein event stored from the mine output source");
            CompoundTag mineMemory = mineColony.kept(FacilityMemory.OWNER).copy();
            ResourceLocation veinTone = SocialBuiltins.facilityTone("rich_vein");
            SocialFact mineFact = facilityFacts(new SocialContext(level, mineColony, mineSpeaker.id(),
                mineListener.id(), now)).stream().findFirst().orElseThrow();
            helper.assertTrue(mineFact.tags().contains(veinTone),
                "rich_vein tone from the real detail source");
            Optional<SocialExchange> mineExchange = SocialContent.select(mineColony, level, mineSpeaker,
                mineListener, now, RandomSource.create(1), new SocialTopics.Recent());
            helper.assertTrue(mineExchange.isPresent(), "uninvolved resident speaks from rich_vein");
            String mineKey = mineExchange.orElseThrow().speech().line().key();
            helper.assertTrue(mineKey.startsWith("folkways.facility_text.mine.rich_vein.heard."),
                "rich_vein non-participant hearsay pool: " + mineKey);
            helper.assertTrue(mineMemory.equals(mineColony.kept(FacilityMemory.OWNER)),
                "mine talk writes no memory");
        } finally {
            if (fishSpeaker != null) {
                fishSpeaker.discard();
            }
            if (fishListener != null) {
                fishListener.discard();
            }
            if (pastureSpeaker != null) {
                pastureSpeaker.discard();
            }
            if (pastureListener != null) {
                pastureListener.discard();
            }
            if (mineSpeaker != null) {
                mineSpeaker.discard();
            }
            if (mineListener != null) {
                mineListener.discard();
            }
            cleanup(fishColony);
            cleanup(pastureColony);
            cleanup(mineColony);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void genericRepliesAreSixTransientLinesAndNeverWriteMemoryOrHeard(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            reset();
            long now = Math.max(1L, level.getGameTime());
            BlockPos near = helper.absolutePos(new BlockPos(2, 2, 2));
            UUID farm = claim(colony, level, FARM, helper, 80);
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, busy(now)), "visible facility fact exists");
            CompoundTag memoryBefore = colony.kept(FacilityMemory.OWNER).copy();
            ResourceLocation farmTopic = SocialBuiltins.facilityTopic(FARM);
            ResourceLocation busyTone = SocialBuiltins.facilityTone("busy");
            SocialTextEntry line = SocialTextPools.select(farmTopic, SocialVoice.PARTICIPANT, busyTone,
                SocialTextPools.ANY_LANGUAGE, RandomSource.create(1), null).orElseThrow();
            UUID speaker = UUID.randomUUID();
            UUID listener = UUID.randomUUID();
            SocialFact fact = new SocialFact(farmTopic, FacilityMemoryBridge.subject(farm),
                Set.of(FARM, busyTone, FacilityMemory.WORK_ACTIVITY_SOURCE), Set.of(speaker),
                SocialBuiltins.SCOPE_COLONY, now + 1000L, now);
            SocialTopic topic = new SocialTopic(farmTopic, SocialTopic.Category.FACILITY_STATUS, Set.of(FARM),
                Set.of(SocialVoice.PARTICIPANT, SocialVoice.NON_PARTICIPANT), SocialBuiltins.FACILITY_SOURCE,
                SocialTopic.Visibility.COLONY);
            SocialSpeech speech = new SocialSpeech(fact, topic, speaker, SocialVoice.PARTICIPANT, busyTone, line);
            SocialContext context = new SocialContext(level, colony, speaker, listener, now);

            Set<String> replies = new LinkedHashSet<>();
            Set<String> valid = new LinkedHashSet<>();
            for (int i = 1; i <= FacilityTextContent.REPLIES; i++) {
                valid.add(FacilityTextContent.replyKey(i));
            }
            for (int seed = 0; seed < 128; seed++) {
                Optional<SocialTextEntry> picked = SocialReplies.choose(speech, null, context,
                    RandomSource.create(seed));
                helper.assertTrue(picked.isPresent(), "generic facility reply exists");
                helper.assertTrue(valid.contains(picked.orElseThrow().key()),
                    "reply key is one of the six shipped entries: " + picked.orElseThrow().key());
                replies.add(picked.orElseThrow().key());
            }
            helper.assertValueEqual(replies.size(), 6, "all six generic reply lines are reachable");
            String previous = null;
            for (int seed = 0; seed < 16; seed++) {
                Optional<SocialTextEntry> picked = SocialReplies.choose(speech, listener, context,
                    RandomSource.create(seed));
                helper.assertTrue(picked.isPresent(), "listener-specific reply exists");
                String key = picked.orElseThrow().key();
                helper.assertTrue(valid.contains(key), "listener-specific reply is a shipped entry");
                if (previous != null) {
                    helper.assertTrue(!key.equals(previous), "same listener never gets two identical replies in a row");
                }
                previous = key;
            }
            helper.assertTrue(memoryBefore.equals(colony.kept(FacilityMemory.OWNER)),
                "generic replies never write facility memory");
            helper.assertTrue(ColonyTopics.recent(colony, now).isEmpty(),
                "generic replies never record colony topics or heard facts");
            var status = FacilityMemory.status(colony, farm, FARM, now);
            helper.assertTrue(status.events().stream().noneMatch(event -> event.participants().contains(listener)),
                "listener gains no participant or heard entry");
            helper.assertTrue(status.events().stream().noneMatch(event -> event.participants().contains(speaker)
                && event.detail().isPresent()), "no synthetic detail event is produced by replies");
            helper.assertTrue(level.getEntity(speaker) == null && level.getEntity(listener) == null,
                "reply selection needs no entities and stays on demand");
        } finally {
            cleanup(colony);
        }
        helper.succeed();
    }

    private static void reset() {
        FacilityMemorySettings.reset();
        FacilityMemoryTalkSettings.reset();
        SocialTopicSettings.reset();
        SocialContent.install();
        FacilityMemoryContent.install();
        FacilityTextContent.install();
    }

    private static void cleanup(Colony colony) {
        SocialTopicSettings.reset();
        FacilityMemoryTalkSettings.reset();
        FacilityMemorySettings.reset();
        colony.raze();
    }

    private static void enableTalk() {
        FacilityMemoryTalkSettings.set(new FacilityMemoryTalkSettings(true, 1.0D, 1000L, 1.0D));
        SocialTopicSettings.set(new SocialTopicSettings(true, 1.0D, 1000L, 8, 0L, true, 1.0D, "*",
            Map.of(), Map.of(), 0.0D, 0.0D));
    }

    private static List<SocialFact> facilityFacts(SocialContext context) {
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
}
