package io.github.izakyl.folkways.vanilla.facility;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityActiveTag;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySources;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryStatus;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTone;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityTagSettings;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * M27/W45 preset text library v0.4 and activeTag coverage with no Talk module: all 30 tags x 3 views x 3 lines plus
 * six generic replies are shipped, a facility holds at most one activeTag, specific tags beat busy/idle fallback,
 * blank when untagged, only real sources feed concrete tags, card lines are cached preset sentences or blank and the
 * mapping config is reloadable without writing any new state.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FacilityTextGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityTextGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void presetLibraryCoversEveryTagEveryViewAndAllSixReplies(GameTestHelper helper) {
        try {
            FacilityMemorySettings.reset();
            FacilityTagSettings.reset();
            FacilityMemoryContent.install();
            FacilityTextContent.install();
            FacilityTextContent.install();
            int tags = 0;
            for (Map.Entry<ResourceLocation, List<String>> facility : FacilityActiveTag.table().entrySet()) {
                helper.assertValueEqual(facility.getValue().size(), 6, "six states per production facility");
                for (String state : facility.getValue()) {
                    tags++;
                    FacilityActiveTag tag = FacilityActiveTag.of(facility.getKey(), state).orElseThrow();
                    for (SocialVoice voice : List.of(SocialVoice.CARD, SocialVoice.PARTICIPANT,
                            SocialVoice.NON_PARTICIPANT)) {
                        String view = view(voice);
                        List<SocialTextEntry> entries = FacilityTextContent.entries(tag, voice);
                        helper.assertValueEqual(entries.size(), 3, "three preset lines: " + tag.id() + "/" + view);
                        for (int i = 1; i <= 3; i++) {
                            String expected = FacilityTextContent.key(facility.getKey(), state, view, i);
                            helper.assertValueEqual(entries.get(i - 1).key(), expected,
                                "shipped key order for " + tag.id() + "/" + view);
                            helper.assertTrue(entries.get(i - 1).key().contains("." + view + "."),
                                "voice pool holds only its own view: " + view);
                        }
                    }
                    helper.assertValueEqual(FacilityTextContent.cardKeys(tag).size(), 3, "three card keys");
                    RandomSource random = RandomSource.create(11);
                    SocialTextEntry first = FacilityTextContent.selectCard(tag, random, null).orElseThrow();
                    helper.assertTrue(first.key().startsWith("folkways.facility_text." + facility.getKey().getPath()
                        + "." + state + ".card."), "card selects its own neutral pool only");
                    SocialTextEntry second = FacilityTextContent.selectCard(tag, random, first.id()).orElseThrow();
                    helper.assertTrue(!second.key().equals(first.key()),
                        "exclusion avoids repeating the immediately previous line");
                }
            }
            helper.assertValueEqual(tags, 30, "five production facilities x six states");
            helper.assertValueEqual(FacilityTextContent.REPLIES, 6, "six generic listener replies");
            Set<String> replies = new LinkedHashSet<>();
            for (int i = 1; i <= 6; i++) {
                String key = FacilityTextContent.replyKey(i);
                replies.add(key);
                helper.assertTrue(key.startsWith("folkways.facility_text.reply."), "reply key shape");
            }
            helper.assertValueEqual(replies.size(), 6, "six distinct reply keys");
            helper.assertTrue(SocialTextPools.select(SocialBuiltins.facilityTopic(FarmingContent.PLOT),
                SocialVoice.CARD, SocialBuiltins.facilityTone("not_a_shipped_state"), SocialTextPools.ANY_LANGUAGE,
                RandomSource.create(1), null).isEmpty(), "a missing pool returns no line and never invents text");
            helper.assertTrue(SocialTextPools.select(SocialBuiltins.facilityTopic(PastureContent.APIARY),
                SocialVoice.CARD, SocialBuiltins.facilityTone("busy"), SocialTextPools.ANY_LANGUAGE,
                RandomSource.create(1), null).isEmpty(), "venues get no W45 text pool");
            helper.assertTrue(FacilityActiveTag.of(PastureContent.APIARY, "busy").isEmpty(),
                "venues have no active tag");
            FacilityTagSettings defaults = FacilityTagSettings.defaults();
            helper.assertValueEqual(defaults.stateForKind(FacilityMemoryKind.BUSY).orElseThrow(), "busy", "busy map");
            helper.assertValueEqual(defaults.stateForKind(FacilityMemoryKind.IDLE).orElseThrow(), "idle", "idle map");
            helper.assertValueEqual(defaults.stateForKind(FacilityMemoryKind.INCIDENT).orElseThrow(), "incident",
                "incident map");
            helper.assertValueEqual(defaults.stateForKind(FacilityMemoryKind.STAFF).orElseThrow(), "staff_change",
                "staff map");
            helper.assertTrue(defaults.stateForKind(FacilityMemoryKind.CUSTOM).isEmpty(),
                "custom events need a typed detail");
            helper.assertValueEqual(defaults.stateForActivity(FarmingContent.PLANTING).orElseThrow(), "planting",
                "planting doing maps");
            helper.assertValueEqual(defaults.stateForActivity(FarmingContent.HARVESTING).orElseThrow(), "harvest",
                "harvesting doing maps");
            helper.assertValueEqual(defaults.stateForActivity(ForestryContent.REPLANTING).orElseThrow(),
                "replanting", "replanting doing maps");
            helper.assertValueEqual(defaults.stateForActivity(ForestryContent.LOGGING).orElseThrow(), "logging",
                "logging doing maps");
            helper.assertTrue(defaults.stateForActivity(FarmingContent.TILLING).isEmpty(),
                "unmapped activity produces no tag");
            helper.assertTrue(defaults.stateForActivity(ResourceLocation.parse("folkways_test:unknown")).isEmpty(),
                "arbitrary activity produces no tag");
        } finally {
            FacilityTagSettings.reset();
            FacilityMemorySettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void activeTagIsSingleSpecificFirstThenBusyIdleOrBlankReadOnly(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        ResourceLocation testSource = ResourceLocation.fromNamespaceAndPath("folkways_test", "incident_source");
        try {
            FacilityMemorySettings.reset();
            FacilityTagSettings.reset();
            FacilityMemoryContent.install();
            FacilityMemoryCard.clearCache();
            long now = Math.max(1L, level.getGameTime());
            UUID farm = claim(colony, level, FarmingContent.PLOT, helper, 2);
            UUID pasture = claim(colony, level, PastureContent.PASTURE, helper, 3);
            helper.assertTrue(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now, List.of()).isEmpty(),
                "a facility with no event, activity or work has no active tag");
            helper.assertTrue(FacilityMemory.status(colony, farm, FarmingContent.PLOT, now).events().isEmpty(),
                "no event is invented");
            helper.assertTrue(FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level).isEmpty(),
                "blank active tag renders no card line");

            FacilityMemory.activityStarted(colony, farm, FarmingContent.PLOT, now);
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now, List.of())
                .orElseThrow().id(), "farm.busy", "busy fallback comes from the real work activity event");
            Optional<Line> busyLine = FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level);
            helper.assertTrue(busyLine.isPresent(), "busy tag renders a card line");
            helper.assertTrue(cardKey(busyLine.get()).startsWith("folkways.facility_text.farm.busy.card."),
                "busy card line comes from the shipped neutral card pool");
            helper.assertValueEqual(cardComponent(busyLine.get()).getContents() instanceof TranslatableContents text
                ? text.getArgs().length : -1, 0, "no legacy pair concatenation remains");

            CompoundTag keptBeforeRead = colony.kept(FacilityMemory.OWNER).copy();
            FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now, List.of(FarmingContent.PLANTING));
            FacilityMemory.recentTopics(colony, now, 4);
            helper.assertTrue(keptBeforeRead.equals(colony.kept(FacilityMemory.OWNER)),
                "activeTag and talk projection are read-only");

            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now,
                List.of(FarmingContent.PLANTING)).orElseThrow().state(), "planting",
                "real planting work overrides busy");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now,
                List.of(FarmingContent.HARVESTING)).orElseThrow().state(), "harvest",
                "real harvesting work maps to harvest");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now,
                List.of(FarmingContent.TILLING)).orElseThrow().state(), "busy",
                "unmapped work falls back to busy");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now,
                List.of(ForestryContent.LOGGING)).orElseThrow().state(), "busy",
                "a doing from another facility is ignored for this facility kind");

            FacilityMemorySources.register(testSource,
                FacilityMemorySources.available(testSource, Set.of(FacilityMemoryKind.INCIDENT)));
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, new FacilityMemoryEvent(
                FacilityMemoryKind.INCIDENT, FacilityMemoryTone.NEGATIVE, testSource, now, 1, 1, List.of(),
                Optional.empty())), "incident reported");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now, List.of())
                .orElseThrow().state(), "incident", "specific incident beats busy fallback");
            helper.assertTrue(cardKey(FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level)
                .orElseThrow()).startsWith("folkways.facility_text.farm.incident.card."),
                "specific tag replaces the card line");
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.NEGATIVE, FacilityMemoryContent.PASTURE_FEED, now, 1,
                1, List.of(), Optional.of(FacilityMemoryContent.FEED_LOW))), "cross-facility detail stored");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now, List.of())
                .orElseThrow().state(), "incident",
                "a state that does not belong to this facility kind cannot override its active tag");

            FacilityMemory.activityStarted(colony, pasture, PastureContent.PASTURE, now);
            FacilityMemory.activityStopped(colony, pasture, PastureContent.PASTURE, now);
            long idleAt = now + FacilityMemorySettings.defaults().idleAfterTicks();
            FacilityMemory.status(colony, pasture, PastureContent.PASTURE, idleAt);
            helper.assertValueEqual(FacilityMemory.activeTag(colony, pasture, PastureContent.PASTURE, idleAt,
                List.of()).orElseThrow().state(), "idle", "idle fallback after the real quiet window");
            UUID apiary = claim(colony, level, PastureContent.APIARY, helper, 4);
            helper.assertTrue(FacilityMemory.activeTag(colony, apiary, PastureContent.APIARY, now, List.of())
                .isEmpty(), "the apiary has no active tag");
        } finally {
            FacilityMemorySources.uninstall(testSource);
            FacilityTagSettings.reset();
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void realSourcesProvideConcreteTagsAndUnbackedTagsNeverTrigger(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            FacilityTagSettings.reset();
            FacilityMemoryContent.install();
            FacilityMemoryCard.clearCache();
            long now = Math.max(1L, level.getGameTime());
            helper.assertTrue(FacilityMemorySources.find(FacilityMemoryContent.PASTURE_FEED).map(
                source -> source.available()).orElse(false), "pasture feed ledger source is available");
            helper.assertTrue(FacilityMemorySources.find(FacilityMemoryContent.MINE_OUTPUT).map(
                source -> source.available()).orElse(false), "mine output source is available");
            helper.assertTrue(FacilityMemorySources.find(FacilityMemoryContent.FISH_CATCH).map(
                source -> source.available()).orElse(false), "fishing catch source is available");
            helper.assertTrue(!FacilityMemorySources.find(FacilityMemoryContent.OUTPUT_BASELINE).map(
                source -> source.available()).orElse(true), "output baseline stays unavailable");
            helper.assertTrue(!FacilityMemorySources.find(FacilityMemoryContent.STAFF_IDENTITY).map(
                source -> source.available()).orElse(true), "staff source stays unavailable");
            Set<ResourceLocation> customSources = new LinkedHashSet<>(
                FacilityMemorySources.idsFor(FacilityMemoryKind.CUSTOM));
            helper.assertTrue(customSources.contains(FacilityMemoryContent.PASTURE_FEED)
                && customSources.contains(FacilityMemoryContent.MINE_OUTPUT)
                && customSources.contains(FacilityMemoryContent.FISH_CATCH), "only three concrete real sources");
            for (ResourceLocation unbacked : List.of(FacilityMemoryContent.SLOW_CATCH,
                    FacilityMemoryContent.CALF_BOOM, FacilityMemoryContent.JUST_REPAIRED)) {
                helper.assertTrue(FacilityMemorySources.find(unbacked).isEmpty(),
                    "unbacked tag has no reporting source: " + unbacked);
            }

            UUID pasture = claim(colony, level, PastureContent.PASTURE, helper, 2);
            helper.assertTrue(FacilityMemory.sink(colony).report(pasture, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.NEGATIVE, FacilityMemoryContent.PASTURE_FEED, now, 1,
                1, List.of(), Optional.of(FacilityMemoryContent.FEED_LOW))), "feed_low reported by real pasture source");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, pasture, PastureContent.PASTURE, now, List.of())
                .orElseThrow().state(), "feed_low", "pasture feed_low active tag");
            FacilityMemoryStatus feedStatus = FacilityMemory.status(colony, pasture, PastureContent.PASTURE, now);
            helper.assertTrue(feedStatus.events().stream().anyMatch(event ->
                event.detail().equals(Optional.of(FacilityMemoryContent.FEED_LOW))
                    && event.source().equals(FacilityMemoryContent.PASTURE_FEED)),
                "feed_low event keeps typed detail and source");

            UUID mine = claim(colony, level, MineContent.ID, helper, 3);
            helper.assertTrue(FacilityMemory.sink(colony).report(mine, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.POSITIVE, FacilityMemoryContent.MINE_OUTPUT, now, 1,
                1, List.of(), Optional.of(FacilityMemoryContent.RICH_VEIN))), "rich_vein reported by real mine source");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, mine, MineContent.ID, now, List.of())
                .orElseThrow().state(), "rich_vein", "mine rich_vein active tag");

            UUID catcher = UUID.randomUUID();
            UUID fish = claim(colony, level, FishingContent.FISHERY, helper, 4);
            helper.assertTrue(FacilityMemory.sink(colony).report(fish, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.POSITIVE, FacilityMemoryContent.FISH_CATCH, now, 1,
                1, List.of(catcher), Optional.of(FacilityMemoryContent.GOOD_CATCH))),
                "good_catch reported by real fishing source");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, fish, FishingContent.FISHERY, now, List.of())
                .orElseThrow().state(), "good_catch", "fish good_catch active tag");
            FacilityMemoryStatus catchStatus = FacilityMemory.status(colony, fish, FishingContent.FISHERY, now);
            helper.assertTrue(catchStatus.events().stream().anyMatch(event ->
                event.participants().contains(catcher)
                    && event.detail().equals(Optional.of(FacilityMemoryContent.GOOD_CATCH))),
                "good_catch keeps the catcher as participant and customers feed_low entries intact");
            helper.assertTrue(cardKey(FacilityMemoryCard.lines(colony, fish, FishingContent.FISHERY, level)
                .orElseThrow()).startsWith("folkways.facility_text.fish.good_catch.card."),
                "real source tag drives the card line");

            UUID farm = claim(colony, level, FarmingContent.PLOT, helper, 5);
            UUID forestry = claim(colony, level, ForestryContent.FORESTRY, helper, 6);
            for (UUID id : List.of(farm, forestry)) {
                ResourceLocation kind = id.equals(farm) ? FarmingContent.PLOT : ForestryContent.FORESTRY;
                FacilityMemory.activityStarted(colony, id, kind, now);
                String state = FacilityMemory.activeTag(colony, id, kind, now, List.of()).orElseThrow().state();
                helper.assertValueEqual(state, "busy", "busy fallback only, no invented specific tag for " + kind);
                helper.assertTrue(!Set.of("slow_catch", "calf_boom", "just_repaired", "staff_change", "incident")
                    .contains(state), "unbacked source tags never trigger");
            }
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now,
                List.of(ForestryContent.LOGGING)).orElseThrow().state(), "busy",
                "another facility's real doing cannot trigger a mismatched tag");
        } finally {
            FacilityTagSettings.reset();
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void cardCachesSelectionAvoidsRepeatsAndRedrawsOnlyOnTagOrTuningChange(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            FacilityTagSettings.reset();
            FacilityMemoryContent.install();
            FacilityMemoryCard.clearCache();
            long now = Math.max(1L, level.getGameTime());
            UUID farmOne = claim(colony, level, FarmingContent.PLOT, helper, 2);
            UUID farmTwo = claim(colony, level, FarmingContent.PLOT, helper, 3);
            UUID blank = claim(colony, level, FarmingContent.PLOT, helper, 4);
            helper.assertTrue(FacilityMemoryCard.lines(colony, blank, FarmingContent.PLOT, level).isEmpty(),
                "untagged facility stays blank");
            FacilityMemory.activityStarted(colony, farmOne, FarmingContent.PLOT, now);
            FacilityMemory.activityStarted(colony, farmTwo, FarmingContent.PLOT, now);
            String first = cardKey(FacilityMemoryCard.lines(colony, farmOne, FarmingContent.PLOT, level).orElseThrow());
            helper.assertTrue(first.startsWith("folkways.facility_text.farm.busy.card."), "busy card key");
            String cached = cardKey(FacilityMemoryCard.lines(colony, farmOne, FarmingContent.PLOT, level).orElseThrow());
            helper.assertValueEqual(cached, first, "same active tag reuses the cached preset line");
            String second = cardKey(FacilityMemoryCard.lines(colony, farmTwo, FarmingContent.PLOT, level).orElseThrow());
            helper.assertTrue(second.startsWith("folkways.facility_text.farm.busy.card."), "second busy card key");
            helper.assertTrue(!second.equals(first), "consecutive picks from the same tag pool avoid repeating");
            helper.assertValueEqual(cardKey(FacilityMemoryCard.lines(colony, farmOne, FarmingContent.PLOT, level)
                .orElseThrow()), first, "first facility keeps its cached line");

            helper.assertTrue(FacilityMemory.sink(colony).report(farmOne, new FacilityMemoryEvent(
                FacilityMemoryKind.INCIDENT, FacilityMemoryTone.NEGATIVE, FacilityMemory.WORK_ACTIVITY_SOURCE, now,
                1, 1, List.of(), Optional.empty())), "incident reported");
            String incident = cardKey(FacilityMemoryCard.lines(colony, farmOne, FarmingContent.PLOT, level).orElseThrow());
            helper.assertTrue(incident.startsWith("folkways.facility_text.farm.incident.card."),
                "tag change redraws from the new specific pool");
            helper.assertValueEqual(cardKey(FacilityMemoryCard.lines(colony, farmOne, FarmingContent.PLOT, level)
                .orElseThrow()), incident, "new tag line is cached too");
            FacilityTagSettings.reset();
            String redrawn = cardKey(FacilityMemoryCard.lines(colony, farmOne, FarmingContent.PLOT, level).orElseThrow());
            helper.assertTrue(redrawn.startsWith("folkways.facility_text.farm.incident.card."),
                "tuning revision redraws the same tag");
            helper.assertTrue(!redrawn.equals(incident), "redraw still avoids the immediately previous line");
        } finally {
            FacilityTagSettings.reset();
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void tagMappingConfigIsValidatedReloadableAndReadOnly(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            FacilityTagSettings.reset();
            FacilityMemoryContent.install();
            FacilityMemoryCard.clearCache();
            for (String invalid : List.of(
                    "{\"schema_version\":2}",
                    "{\"unknown\":1}",
                    "{\"kind_states\":{\"unknown\":\"busy\"}}",
                    "{\"kind_states\":{\"busy\":\"missing_state\"}}",
                    "{\"detail_states\":{\"not a id\":\"busy\"}}",
                    "{\"detail_states\":{\"folkways_vanilla:harvesting\":\"missing_state\"}}")) {
                boolean rejected = false;
                try {
                    FacilityTagSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid facility tag config: " + invalid);
            }
            FacilityTagSettings custom = FacilityTagSettings.parse("test", JsonParser.parseString(
                "{\"schema_version\":1,\"kind_states\":{\"busy\":\"idle\"},"
                    + "\"detail_states\":{\"folkways_vanilla:harvesting\":\"planting\"}}").getAsJsonObject());
            helper.assertValueEqual(custom.stateForKind(FacilityMemoryKind.BUSY).orElseThrow(), "idle",
                "kind mapping comes from the file");
            helper.assertValueEqual(custom.stateForActivity(FarmingContent.HARVESTING).orElseThrow(), "planting",
                "detail mapping comes from the file");

            long before = FacilityTagSettings.revision();
            FacilityTagSettings.reload(manager(Map.of(
                "folkways_test:folkways/facility_memory/tags.json",
                "{\"schema_version\":1,\"detail_states\":{\"folkways_vanilla:harvesting\":\"planting\"}}")));
            helper.assertTrue(FacilityTagSettings.revision() > before, "reload bumps revision");
            helper.assertTrue(FacilityTagSettings.diagnostics().isEmpty(), "valid file has no diagnostics");
            helper.assertValueEqual(FacilityTagSettings.current()
                .stateForActivity(FarmingContent.HARVESTING).orElseThrow(), "planting", "reloaded detail mapping");
            helper.assertValueEqual(FacilityTagSettings.current()
                .stateForKind(FacilityMemoryKind.BUSY).orElseThrow(), "busy", "omitted kind mapping stays default");

            long now = Math.max(1L, level.getGameTime());
            UUID farm = claim(colony, level, FarmingContent.PLOT, helper, 2);
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, new FacilityMemoryEvent(
                FacilityMemoryKind.CUSTOM, FacilityMemoryTone.NEUTRAL, FacilityMemory.WORK_ACTIVITY_SOURCE, now, 1,
                1, List.of(), Optional.of(FarmingContent.HARVESTING))), "typed detail event stored");
            helper.assertValueEqual(FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now, List.of())
                .orElseThrow().state(), "planting", "reloaded mapping takes effect in activeTag");
            CompoundTag kept = colony.kept(FacilityMemory.OWNER).copy();
            FacilityMemory.activeTag(colony, farm, FarmingContent.PLOT, now, List.of(FarmingContent.HARVESTING));
            helper.assertTrue(kept.equals(colony.kept(FacilityMemory.OWNER)), "mapping reads write nothing");

            FacilityTagSettings.reload(manager(Map.of(
                "zzz_test:folkways/facility_memory/tags.json",
                "{\"schema_version\":1,\"kind_states\":{\"busy\":\"bogus\"}}")));
            helper.assertValueEqual(FacilityTagSettings.diagnostics().size(), 1, "invalid file is diagnosed");
            helper.assertValueEqual(FacilityTagSettings.diagnostics().getFirst().code(),
                FacilityTagSettings.DIAGNOSTIC_CODE, "diagnostic code");
            helper.assertValueEqual(FacilityTagSettings.current(), FacilityTagSettings.defaults(),
                "invalid reload falls back to shipped defaults like facility memory config");
        } finally {
            FacilityTagSettings.reset();
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    private static String view(SocialVoice voice) {
        return switch (voice) {
            case CARD -> "card";
            case PARTICIPANT -> "participant";
            case NON_PARTICIPANT -> "heard";
            default -> throw new IllegalArgumentException("unexpected voice " + voice);
        };
    }

    private static UUID claim(Colony colony, ServerLevel level, ResourceLocation owner, GameTestHelper helper,
            int offsetX) {
        UUID id = UUID.randomUUID();
        BlockPos at = helper.absolutePos(new BlockPos(offsetX, 2, 2));
        colony.putArea(id, owner, new Claimed.Area(Set.of(WorldPos.of(level, at))));
        return id;
    }

    private static String cardKey(Line line) {
        return ((TranslatableContents) cardComponent(line).getContents()).getKey();
    }

    private static Component cardComponent(Line line) {
        return ((Line.Text) line).component();
    }

    private static ResourceManager manager(Map<String, String> files) {
        Map<ResourceLocation, Resource> resources = new LinkedHashMap<>();
        files.forEach((key, text) -> resources.put(ResourceLocation.parse(key), resource(text)));
        return new ResourceManager() {
            @Override
            public Set<String> getNamespaces() {
                return resources.keySet().stream().map(ResourceLocation::getNamespace).collect(Collectors.toSet());
            }

            @Override
            public List<Resource> getResourceStack(ResourceLocation location) {
                Resource found = resources.get(location);
                return found == null ? List.of() : List.of(found);
            }

            @Override
            public Map<ResourceLocation, Resource> listResources(String path, Predicate<ResourceLocation> filter) {
                String prefix = path + "/";
                Map<ResourceLocation, Resource> listed = new LinkedHashMap<>();
                resources.forEach((id, resource) -> {
                    if (id.getPath().startsWith(prefix) && filter.test(id)) {
                        listed.put(id, resource);
                    }
                });
                return listed;
            }

            @Override
            public Map<ResourceLocation, List<Resource>> listResourceStacks(String path,
                    Predicate<ResourceLocation> filter) {
                Map<ResourceLocation, List<Resource>> listed = new LinkedHashMap<>();
                listResources(path, filter).forEach((id, resource) -> listed.put(id, List.of(resource)));
                return listed;
            }

            @Override
            public Stream<PackResources> listPacks() {
                return Stream.empty();
            }

            @Override
            public Optional<Resource> getResource(ResourceLocation location) {
                return Optional.ofNullable(resources.get(location));
            }
        };
    }

    private static Resource resource(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new Resource(null, () -> new ByteArrayInputStream(bytes));
    }
}
