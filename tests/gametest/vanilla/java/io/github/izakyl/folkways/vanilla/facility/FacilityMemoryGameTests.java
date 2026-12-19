package io.github.izakyl.folkways.vanilla.facility;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.ClaimRelease;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryMode;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySources;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryStatus;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTone;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.testing.Nodes;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.LinkedHashMap;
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
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FacilityMemoryGameTests {

    private static final List<ResourceLocation> TRACKED = List.of(FarmingContent.PLOT, PastureContent.PASTURE,
        MineContent.ID, FishingContent.FISHERY, ForestryContent.FORESTRY);

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityMemoryGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void shippedConfigIsConservativeAndReloadable(GameTestHelper helper) {
        try {
            FacilityMemorySettings.reset();
            FacilityMemorySettings defaults = FacilityMemorySettings.current();
            helper.assertValueEqual(defaults, FacilityMemorySettings.defaults(), "defaults loaded");
            helper.assertValueEqual(defaults.mode(), FacilityMemoryMode.PANEL_AND_TALK, "default mode");
            helper.assertValueEqual(defaults.maxEvents(), 12, "default bound");
            helper.assertValueEqual(defaults.idleAfterTicks(), 24000L, "default idle threshold");
            helper.assertTrue(!defaults.gentleLinkHints(), "gentle link hints are off by default");
            helper.assertValueEqual(defaults.trackedFacilityKinds(), TRACKED, "only the five production facilities");
            for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
                FacilityMemorySettings.Category category = defaults.category(kind);
                helper.assertTrue(category.ttlDays() >= 2.0D && category.ttlDays() <= 5.0D,
                    "every category TTL stays between 2 and 5 days");
            }
            helper.assertTrue(FacilityMemorySettings.diagnostics().isEmpty(), "no diagnostics by default");
            helper.assertTrue(!FacilityMemory.talkAvailable(), "the test runtime has no talk module");
            helper.assertValueEqual(FacilityMemory.effectiveMode(), FacilityMemoryMode.PANEL,
                "panel and talk degrades to panel without talk");

            for (String invalid : List.of(
                    "{\"schema_version\":2}",
                    "{\"unknown\":true}",
                    "{\"mode\":\"loud\"}",
                    "{\"max_events\":7}",
                    "{\"max_events\":17}",
                    "{\"max_events\":\"12\"}",
                    "{\"idle_after_ticks\":-1}",
                    "{\"gentle_link_hints\":\"yes\"}",
                    "{\"tracked_facility_kinds\":[\"not a id\"]}",
                    "{\"categories\":{\"unknown\":{}}}",
                    "{\"categories\":{\"incident\":{\"ttl_days\":1.5}}}",
                    "{\"categories\":{\"incident\":{\"ttl_days\":5.5}}}",
                    "{\"categories\":{\"incident\":{\"weight\":-1.0}}}",
                    "{\"categories\":{\"incident\":{\"merge_window_ticks\":-1}}}",
                    "{\"categories\":{\"incident\":{\"unknown\":1}}}",
                    "{\"categories\":{\"busy\":{\"enabled\":\"yes\"}}}")) {
                boolean rejected = false;
                try {
                    FacilityMemorySettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid facility memory config: " + invalid);
            }

            FacilityMemorySettings.reload(manager(Map.of(
                "folkways_test:folkways/facility_memory/config.json",
                "{\"schema_version\":1,\"mode\":\"panel\",\"max_events\":8,\"idle_after_ticks\":1200,"
                    + "\"gentle_link_hints\":true,\"tracked_facility_kinds\":[\"folkways_vanilla:farm\"],"
                    + "\"categories\":{\"incident\":{\"enabled\":false,\"ttl_days\":5,\"weight\":4.0,"
                    + "\"merge_window_ticks\":300}}}",
                "zzz_test:folkways/facility_memory/config.json", "{\"schema_version\":1,\"unknown\":1}")));
            FacilityMemorySettings loaded = FacilityMemorySettings.current();
            helper.assertValueEqual(loaded.mode(), FacilityMemoryMode.PANEL, "mode reloaded");
            helper.assertValueEqual(loaded.maxEvents(), 8, "bound reloaded");
            helper.assertValueEqual(loaded.idleAfterTicks(), 1200L, "idle threshold reloaded");
            helper.assertTrue(loaded.gentleLinkHints(), "gentle hints reloaded");
            helper.assertValueEqual(loaded.trackedFacilityKinds(), List.of(FarmingContent.PLOT),
                "tracked kinds reloaded");
            helper.assertTrue(!loaded.category(FacilityMemoryKind.INCIDENT).enabled()
                && loaded.category(FacilityMemoryKind.INCIDENT).mergeWindowTicks() == 300L,
                "category override reloaded");
            helper.assertValueEqual(FacilityMemorySettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(FacilityMemorySettings.diagnostics().getFirst().code(),
                "invalid_facility_memory_config", "diagnostic code");

            FacilityMemorySettings.reload(manager(Map.of()));
            helper.assertValueEqual(FacilityMemorySettings.current(), FacilityMemorySettings.defaults(),
                "reload without a file returns to defaults");
            FacilityMemorySettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(FacilityMemorySettings.current(), FacilityMemorySettings.defaults(),
                "bundled facility memory config matches factory defaults");
            helper.assertTrue(FacilityMemorySettings.diagnostics().isEmpty(), "bundled config is valid");
        } finally {
            FacilityMemorySettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void modesAgreeAndDegradeWithoutTalk(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            UUID farm = claim(colony, level, FarmingContent.PLOT, helper, 2);
            long now = 1000L;

            FacilityMemoryMode[] modes = {FacilityMemoryMode.PANEL, FacilityMemoryMode.PANEL_AND_TALK,
                FacilityMemoryMode.GENTLE_LINK};
            for (FacilityMemoryMode mode : modes) {
                FacilityMemorySettings.set(withMode(mode, mode == FacilityMemoryMode.GENTLE_LINK));
                FacilityMemoryStatus status = FacilityMemory.status(colony, farm, FarmingContent.PLOT, now);
                helper.assertValueEqual(status.configuredMode(), mode, "configured mode reported");
                helper.assertValueEqual(status.effectiveMode(), FacilityMemoryMode.PANEL,
                    "talk modes degrade to panel without talk");
                helper.assertTrue(status.panelVisible() && !status.talkActive() && !status.gentleHint(),
                    "panel stays visible while talk and gentle hint stay off");
                FacilityMemorySettings.set(withMode(mode, false));
                helper.assertTrue(FacilityMemory.effectiveMode().showsPanel(), "panel visible for mode " + mode);
            }

            FacilityMemorySettings.set(withMode(FacilityMemoryMode.OFF, false));
            helper.assertValueEqual(FacilityMemory.effectiveMode(), FacilityMemoryMode.OFF, "off stays off");
            boolean refused = FacilityMemory.sink(colony).report(farm, busy(now));
            helper.assertTrue(!refused, "off refuses new events");
            FacilityMemory.activityStarted(colony, farm, FarmingContent.PLOT, now);
            FacilityMemoryStatus off = FacilityMemory.status(colony, farm, FarmingContent.PLOT, now);
            helper.assertTrue(off.events().isEmpty() && off.summaries().isEmpty() && !off.panelVisible(),
                "off records and shows nothing");
            helper.assertTrue(FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level).isEmpty(),
                "card shows no recent line while off");
        } finally {
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void eventsMergeBoundExpireAndTrim(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            UUID merge = claim(colony, level, FarmingContent.PLOT, helper, 2);
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();
            ResourceLocation detail = ResourceLocation.fromNamespaceAndPath("folkways_test", "crop");
            helper.assertTrue(FacilityMemory.sink(colony).report(merge, new FacilityMemoryEvent(
                FacilityMemoryKind.BUSY, FacilityMemoryTone.NEUTRAL, FacilityMemory.WORK_ACTIVITY_SOURCE,
                100L, 0, 1, List.of(first), Optional.of(detail))), "first report kept");
            helper.assertTrue(FacilityMemory.sink(colony).report(merge, new FacilityMemoryEvent(
                FacilityMemoryKind.BUSY, FacilityMemoryTone.NEUTRAL, FacilityMemory.WORK_ACTIVITY_SOURCE,
                150L, 1, 2, List.of(second), Optional.empty())), "second report kept");
            FacilityMemoryStatus merged = FacilityMemory.status(colony, merge, FarmingContent.PLOT, 150L);
            helper.assertValueEqual(merged.events().size(), 1, "short-window same-kind same-source events merge");
            FacilityMemoryEvent one = merged.events().getFirst();
            helper.assertTrue(one.at() == 150L && one.count() == 3 && one.severity() == 1
                && one.participants().size() == 2 && one.detail().equals(Optional.of(detail)),
                "merged event keeps latest time, sums count, preserves max severity, participants and detail");
            helper.assertTrue(FacilityMemory.sink(colony).report(merge, busy(1000L)), "distant event kept");
            helper.assertValueEqual(FacilityMemory.status(colony, merge, FarmingContent.PLOT, 1000L)
                .events().size(), 2, "events outside the merge window stay separate");

            UUID capped = claim(colony, level, FarmingContent.PLOT, helper, 3);
            for (int index = 0; index < 13; index++) {
                helper.assertTrue(FacilityMemory.sink(colony).report(capped, custom(1000L + index * 500L)),
                    "custom report kept");
            }
            FacilityMemoryStatus bounded = FacilityMemory.status(colony, capped, FarmingContent.PLOT, 7000L);
            helper.assertValueEqual(bounded.events().size(), 12, "facility event ring is bounded at max_events");
            helper.assertTrue(bounded.events().stream().noneMatch(event -> event.at() == 1000L),
                "oldest event is trimmed first");

            UUID shortLived = claim(colony, level, FarmingContent.PLOT, helper, 4);
            helper.assertTrue(FacilityMemory.sink(colony).report(shortLived, busy(1000L)), "busy kept");
            helper.assertValueEqual(FacilityMemory.status(colony, shortLived, FarmingContent.PLOT, 1000L)
                .events().size(), 1, "event fresh at its own time");
            long expired = 1000L + 2L * 24000L + 1L;
            helper.assertTrue(FacilityMemory.status(colony, shortLived, FarmingContent.PLOT, expired)
                .events().isEmpty(), "event expires after its category TTL");
            helper.assertTrue(colony.kept(FacilityMemory.OWNER).get(shortLived.toString()) == null,
                "entry with no events and no activity is cleaned up");
        } finally {
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void persistenceKeepsMemoryAndIgnoresOldOrUnknownData(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var reloaded = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
            UUID farm = UUID.randomUUID();
            colony.putArea(farm, FarmingContent.PLOT, new Claimed.Area(Set.of(WorldPos.of(level, at))));
            FacilityMemory.activityStarted(colony, farm, FarmingContent.PLOT, 500L);
            helper.assertValueEqual(FacilityMemory.status(colony, farm, FarmingContent.PLOT, 500L)
                .events().size(), 1, "started activity recorded");
            CompoundTag saved = colony.kept(FacilityMemory.OWNER).copy();

            reloaded.putArea(farm, FarmingContent.PLOT, new Claimed.Area(Set.of(WorldPos.of(level, at))));
            reloaded.keep(FacilityMemory.OWNER, saved.copy());
            FacilityMemoryStatus restored = FacilityMemory.status(reloaded, farm, FarmingContent.PLOT, 500L);
            helper.assertValueEqual(restored.events().size(), 1, "events survive a reload");
            helper.assertValueEqual(restored.events().getFirst().kind(), FacilityMemoryKind.BUSY,
                "restored kind matches");
            FacilityMemoryStatus idleLater = FacilityMemory.status(reloaded, farm, FarmingContent.PLOT,
                500L + 24000L);
            helper.assertTrue(idleLater.events().stream().anyMatch(event -> event.kind() == FacilityMemoryKind.IDLE),
                "restored last status time still starts the idle window");

            CompoundTag oldVersion = new CompoundTag();
            oldVersion.putInt("version", 0);
            oldVersion.putLong("lastStatusChangedAt", 100L);
            ListTag oldEvents = new ListTag();
            oldEvents.add(busy(600L).save());
            oldVersion.put("events", oldEvents);
            reloaded.keepEntry(FacilityMemory.OWNER, farm.toString(), Optional.of(oldVersion));
            helper.assertTrue(FacilityMemory.status(reloaded, farm, FarmingContent.PLOT, 600L).events().isEmpty(),
                "an older stored format reads as empty");

            CompoundTag noVersion = new CompoundTag();
            ListTag unversioned = new ListTag();
            unversioned.add(busy(600L).save());
            noVersion.put("events", unversioned);
            reloaded.keepEntry(FacilityMemory.OWNER, farm.toString(), Optional.of(noVersion));
            helper.assertTrue(FacilityMemory.status(reloaded, farm, FarmingContent.PLOT, 600L).events().isEmpty(),
                "a stored entry without a version reads as empty");

            CompoundTag unknownRaw = new CompoundTag();
            unknownRaw.putString("kind", "future_kind");
            unknownRaw.putString("tone", "neutral");
            unknownRaw.putString("source", FacilityMemory.WORK_ACTIVITY_SOURCE.toString());
            unknownRaw.putLong("at", 1000L);
            unknownRaw.putInt("severity", 0);
            unknownRaw.putInt("count", 1);
            CompoundTag mixed = new CompoundTag();
            mixed.putInt("version", FacilityMemory.FORMAT_VERSION);
            mixed.putLong("lastStatusChangedAt", 0L);
            ListTag rawEvents = new ListTag();
            rawEvents.add(unknownRaw.copy());
            mixed.put("events", rawEvents);
            reloaded.keepEntry(FacilityMemory.OWNER, farm.toString(), Optional.of(mixed));
            helper.assertTrue(FacilityMemory.status(reloaded, farm, FarmingContent.PLOT, 1000L).events().isEmpty(),
                "an unknown kind is not shown");
            helper.assertTrue(FacilityMemory.sink(reloaded).report(farm, custom(1100L)), "known report accepted");
            CompoundTag after = reloaded.kept(FacilityMemory.OWNER).getCompound(farm.toString());
            ListTag storedEvents = after.getList("events", Tag.TAG_COMPOUND);
            boolean keptUnknown = false;
            for (int index = 0; index < storedEvents.size(); index++) {
                if ("future_kind".equals(storedEvents.getCompound(index).getString("kind"))) {
                    keptUnknown = true;
                }
            }
            helper.assertTrue(keptUnknown, "an unknown stored event is preserved untouched");
        } finally {
            FacilityMemorySettings.reset();
            colony.raze();
            reloaded.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void sourceStatusesExplainAvailability(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        ResourceLocation testSource = ResourceLocation.fromNamespaceAndPath("folkways_test", "incident_source");
        try {
            FacilityMemorySettings.reset();
            FacilityMemoryContent.install();
            FacilityMemoryContent.install();
            UUID farm = claim(colony, level, FarmingContent.PLOT, helper, 2);
            Map<FacilityMemoryKind, FacilityMemoryStatus.SourceStatus> sources = FacilityMemory.sourceStatuses();
            helper.assertTrue(sources.get(FacilityMemoryKind.BUSY).available()
                && sources.get(FacilityMemoryKind.IDLE).available(), "work activity explains busy and idle");
            helper.assertTrue(!sources.get(FacilityMemoryKind.INCIDENT).available()
                && "no_source".equals(sources.get(FacilityMemoryKind.INCIDENT).reason()),
                "incident has no source and says so");
            helper.assertTrue(!sources.get(FacilityMemoryKind.OUTPUT).available()
                && "requires_output_baseline".equals(sources.get(FacilityMemoryKind.OUTPUT).reason()),
                "output explains its missing baseline and stays unwired from M21");
            helper.assertTrue(!sources.get(FacilityMemoryKind.STAFF).available()
                && "no_reliable_staff_source".equals(sources.get(FacilityMemoryKind.STAFF).reason()),
                "staff explains its missing reliable source");

            FacilityMemoryEvent incident = new FacilityMemoryEvent(FacilityMemoryKind.INCIDENT,
                FacilityMemoryTone.NEGATIVE, testSource, 1000L, 1, 1, List.of(), Optional.empty());
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, incident),
                "an event from an unregistered source is stored");
            helper.assertTrue(FacilityMemory.status(colony, farm, FarmingContent.PLOT, 1000L).events().isEmpty(),
                "an unregistered source event is ignored while displaying");
            FacilityMemorySources.register(testSource,
                FacilityMemorySources.available(testSource, Set.of(FacilityMemoryKind.INCIDENT)));
            FacilityMemoryStatus shown = FacilityMemory.status(colony, farm, FarmingContent.PLOT, 1000L);
            helper.assertValueEqual(shown.events().size(), 1, "registering the source reveals its stored event");
            helper.assertTrue(shown.source(FacilityMemoryKind.INCIDENT).available(),
                "status explains the source is now available");
        } finally {
            FacilityMemorySources.uninstall(testSource);
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void cardShowsOneOrTwoTypedSentencesOrNothing(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            FacilityMemoryContent.install();
            long now = level.getGameTime();
            UUID farm = claim(colony, level, FarmingContent.PLOT, helper, 2);
            helper.assertTrue(FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level).isEmpty(),
                "a facility with no event shows no recent line");
            FacilityMemoryStatus empty = FacilityMemory.status(colony, farm, FarmingContent.PLOT, now);
            helper.assertTrue(empty.events().isEmpty() && empty.summaries().isEmpty(),
                "an unworked facility does not invent busy or idle");

            FacilityMemory.activityStarted(colony, farm, FarmingContent.PLOT, now);
            Optional<Line> single = FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level);
            helper.assertTrue(single.isPresent(), "a facility with a recent event shows its line");
            helper.assertValueEqual(cardKey(single.get()), "folkways.facility_memory.card.busy",
                "one summary renders one typed sentence");

            helper.assertTrue(FacilityMemory.sink(colony).report(farm, new FacilityMemoryEvent(
                FacilityMemoryKind.INCIDENT, FacilityMemoryTone.NEGATIVE, FacilityMemory.WORK_ACTIVITY_SOURCE,
                now, 1, 1, List.of(), Optional.empty())), "incident reported");
            Optional<Line> pair = FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level);
            helper.assertTrue(pair.isPresent(), "two summaries render one line");
            TranslatableContents contents = (TranslatableContents) cardComponent(pair.get()).getContents();
            helper.assertValueEqual(contents.getKey(), "folkways.facility_memory.card.pair",
                "two summaries join with the pair sentence");
            helper.assertValueEqual(contents.getArgs().length, 2, "pair carries two typed sentences");
            helper.assertValueEqual(((TranslatableContents) ((Component) contents.getArgs()[0]).getContents())
                .getKey(), "folkways.facility_memory.card.incident", "heavier incident leads the pair");
            helper.assertValueEqual(((TranslatableContents) ((Component) contents.getArgs()[1]).getContents())
                .getKey(), "folkways.facility_memory.card.busy", "busy follows the incident");

            Map<FacilityMemoryKind, FacilityMemorySettings.Category> disabled = new EnumMap<>(
                FacilityMemoryKind.class);
            FacilityMemorySettings.Category old = FacilityMemorySettings.defaults()
                .category(FacilityMemoryKind.INCIDENT);
            disabled.put(FacilityMemoryKind.INCIDENT,
                new FacilityMemorySettings.Category(false, old.ttlDays(), old.weight(), old.mergeWindowTicks()));
            FacilityMemorySettings.set(with(FacilityMemoryMode.PANEL_AND_TALK, false, 12, 24000L, disabled));
            helper.assertTrue(!FacilityMemory.sink(colony).report(farm, new FacilityMemoryEvent(
                FacilityMemoryKind.INCIDENT, FacilityMemoryTone.NEGATIVE, FacilityMemory.WORK_ACTIVITY_SOURCE,
                now, 1, 1, List.of(), Optional.empty())), "a disabled category refuses new events");
            Optional<Line> masked = FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level);
            helper.assertTrue(masked.isPresent(), "remaining category still shows");
            helper.assertValueEqual(cardKey(masked.get()), "folkways.facility_memory.card.busy",
                "a disabled negative category drops out of the line");
            FacilityMemorySettings.reset();

            List<ResourceLocation> tracked = List.of(FarmingContent.PLOT, PastureContent.PASTURE, MineContent.ID,
                FishingContent.FISHERY, ForestryContent.FORESTRY);
            int slot = 3;
            for (ResourceLocation kind : tracked) {
                UUID id = claim(colony, level, kind, helper, slot++);
                FacilityMemory.activityStarted(colony, id, kind, now);
                helper.assertTrue(FacilityMemoryCard.lines(colony, id, kind, level).isPresent(),
                    "tracked facility shows its recent line: " + kind);
            }
            UUID apiary = claim(colony, level, PastureContent.APIARY, helper, slot);
            FacilityMemory.activityStarted(colony, apiary, PastureContent.APIARY, now);
            helper.assertTrue(FacilityMemoryCard.lines(colony, apiary, PastureContent.APIARY, level).isEmpty(),
                "an untracked facility kind stays blank");
            for (ResourceLocation kind : List.of(FishingContent.FISHERY, ForestryContent.FORESTRY,
                    MineContent.ID, PastureContent.PASTURE)) {
                helper.assertTrue(FacilityMemorySettings.defaults().tracks(kind),
                    "bundled tracking covers " + kind);
            }
            helper.assertTrue(FacilityMemorySettings.defaults().tracks(FarmingContent.PLOT),
                "bundled tracking covers the farm");
            helper.assertTrue(!FacilityMemorySettings.defaults().tracks(PastureContent.APIARY),
                "the apiary is not a tracked production facility");
        } finally {
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void workActivityIdleAndRemovalClearMemory(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
            UUID farm = UUID.randomUUID();
            colony.putArea(farm, FarmingContent.PLOT, new Claimed.Area(Set.of(WorldPos.of(level, at))));
            helper.assertTrue(!colony.facilityWorking(farm), "fresh facility has no standing work");
            NodeSpec spec = NodeSpec.of(UUID.randomUUID(), FarmingContent.PLOT, WorkSite.at(level, at),
                Stances.WHEREVER, Workload.Once.of(1)).done();
            Node node = Nodes.done(spec);
            colony.submit(FarmingContent.PLOT, level.dimension(), Grown.of(node).atFacility(farm),
                (id, how) -> { });
            helper.assertTrue(colony.facilityWorking(farm), "submitted work marks the facility active");
            long now = level.getServer().overworld().getGameTime();
            FacilityMemoryStatus busy = FacilityMemory.status(colony, farm, FarmingContent.PLOT, now);
            helper.assertTrue(busy.events().stream().anyMatch(event -> event.kind() == FacilityMemoryKind.BUSY
                && event.source().equals(FacilityMemory.WORK_ACTIVITY_SOURCE)),
                "colony work submission reports busy through the work activity source");
            helper.assertValueEqual(busy.summaryKinds(), List.of(FacilityMemoryKind.BUSY),
                "busy is summarized from real work");

            colony.release(farm, ClaimRelease.LET_GO);
            helper.assertTrue(!colony.facilityWorking(farm), "removed facility is no longer active");
            helper.assertTrue(colony.kept(FacilityMemory.OWNER).get(farm.toString()) == null,
                "removed facility memory is cleared");
            helper.assertTrue(FacilityMemoryCard.lines(colony, farm, FarmingContent.PLOT, level).isEmpty(),
                "removed facility shows no recent line");

            UUID replacement = claim(colony, level, FarmingContent.PLOT, helper, 3);
            FacilityMemoryStatus fresh = FacilityMemory.status(colony, replacement, FarmingContent.PLOT, now);
            helper.assertTrue(fresh.events().isEmpty() && fresh.summaries().isEmpty(),
                "a new facility UUID inherits nothing from the removed one");

            FacilityMemory.activityStarted(colony, replacement, FarmingContent.PLOT, 1000L);
            FacilityMemory.activityStopped(colony, replacement, FarmingContent.PLOT, 2000L);
            FacilityMemoryStatus beforeIdle = FacilityMemory.status(colony, replacement, FarmingContent.PLOT,
                2000L + 23999L);
            helper.assertTrue(beforeIdle.events().stream().noneMatch(event -> event.kind() == FacilityMemoryKind.IDLE),
                "idle is not inferred before the threshold");
            FacilityMemoryStatus idle = FacilityMemory.status(colony, replacement, FarmingContent.PLOT,
                2000L + 24000L);
            helper.assertTrue(idle.events().stream().anyMatch(event -> event.kind() == FacilityMemoryKind.IDLE),
                "idle is derived on demand after the configured quiet window");
            helper.assertValueEqual(idle.summaryKinds(), List.of(FacilityMemoryKind.IDLE),
                "idle becomes the leading summary after work stops");
        } finally {
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    private static UUID claim(Colony colony, ServerLevel level, ResourceLocation owner, GameTestHelper helper,
            int offsetX) {
        UUID id = UUID.randomUUID();
        BlockPos at = helper.absolutePos(new BlockPos(offsetX, 2, 2));
        colony.putArea(id, owner, new Claimed.Area(Set.of(WorldPos.of(level, at))));
        return id;
    }

    private static FacilityMemoryEvent busy(long at) {
        return new FacilityMemoryEvent(FacilityMemoryKind.BUSY, FacilityMemoryTone.NEUTRAL,
            FacilityMemory.WORK_ACTIVITY_SOURCE, at, 0, 1, List.of(), Optional.empty());
    }

    private static FacilityMemoryEvent custom(long at) {
        return new FacilityMemoryEvent(FacilityMemoryKind.CUSTOM, FacilityMemoryTone.NEUTRAL,
            FacilityMemory.WORK_ACTIVITY_SOURCE, at, 0, 1, List.of(), Optional.empty());
    }

    private static FacilityMemorySettings withMode(FacilityMemoryMode mode, boolean gentle) {
        return with(mode, gentle, FacilityMemorySettings.defaults().maxEvents(),
            FacilityMemorySettings.defaults().idleAfterTicks(), Map.of());
    }

    private static FacilityMemorySettings with(FacilityMemoryMode mode, boolean gentle, int maxEvents, long idle,
            Map<FacilityMemoryKind, FacilityMemorySettings.Category> overrides) {
        FacilityMemorySettings base = FacilityMemorySettings.defaults();
        EnumMap<FacilityMemoryKind, FacilityMemorySettings.Category> categories = new EnumMap<>(
            FacilityMemoryKind.class);
        categories.putAll(base.categories());
        categories.putAll(overrides);
        return new FacilityMemorySettings(mode, maxEvents, idle, gentle, base.trackedFacilityKinds(), categories);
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
