package io.github.izakyl.folkways.vanilla.facility;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryBridge;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryMode;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTalkSettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTone;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialFactSources;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.living.SocialContent;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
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
import net.minecraft.resources.ResourceLocation;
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
public final class FacilityMemoryTalkGameTests {

    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityMemoryTalkGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void talkConfigIsConservativeAndReloadable(GameTestHelper helper) {
        try {
            FacilityMemoryTalkSettings.reset();
            FacilityMemoryTalkSettings defaults = FacilityMemoryTalkSettings.current();
            helper.assertValueEqual(defaults, FacilityMemoryTalkSettings.defaults(), "defaults loaded");
            helper.assertTrue(!defaults.enabled() && defaults.chance() == 0.0D
                && defaults.cooldownTicks() == 0L && defaults.weight() == 1.0D,
                "factory default is the conservative disabled tier");
            helper.assertTrue(FacilityMemoryTalkSettings.diagnostics().isEmpty(), "no diagnostics by default");

            for (String invalid : List.of(
                    "{\"schema_version\":2}",
                    "{\"unknown\":true}",
                    "{\"enabled\":true}",
                    "{\"enabled\":true,\"chance\":0.0,\"cooldown_ticks\":100}",
                    "{\"enabled\":true,\"chance\":1.0,\"cooldown_ticks\":0}",
                    "{\"chance\":1.5}",
                    "{\"cooldown_ticks\":-1}",
                    "{\"weight\":-0.1}",
                    "{\"enabled\":\"yes\"}",
                    "{\"chance\":\"half\"}",
                    "{\"cooldown_ticks\":1.5}")) {
                boolean rejected = false;
                try {
                    FacilityMemoryTalkSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid facility talk config: " + invalid);
            }

            FacilityMemoryTalkSettings.reload(manager(Map.of(
                "folkways_test:folkways/facility_memory/talk.json",
                "{\"schema_version\":1,\"enabled\":true,\"chance\":0.25,\"cooldown_ticks\":2400,"
                    + "\"weight\":0.5}",
                "zzz_test:folkways/facility_memory/talk.json", "{\"schema_version\":1,\"unknown\":1}")));
            FacilityMemoryTalkSettings loaded = FacilityMemoryTalkSettings.current();
            helper.assertTrue(loaded.enabled() && loaded.chance() == 0.25D && loaded.cooldownTicks() == 2400L
                && loaded.weight() == 0.5D, "valid file reloaded");
            helper.assertValueEqual(FacilityMemoryTalkSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(FacilityMemoryTalkSettings.diagnostics().getFirst().code(),
                FacilityMemoryTalkSettings.DIAGNOSTIC_CODE, "diagnostic code");

            FacilityMemoryTalkSettings.reload(manager(Map.of()));
            helper.assertValueEqual(FacilityMemoryTalkSettings.current(), FacilityMemoryTalkSettings.defaults(),
                "reload without a file returns to defaults");
            FacilityMemoryTalkSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(FacilityMemoryTalkSettings.current(), FacilityMemoryTalkSettings.defaults(),
                "bundled talk config is the conservative disabled default");
        } finally {
            FacilityMemoryTalkSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void withoutTalkFacilityStatusDegradesSilently(GameTestHelper helper) {
        var level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            FacilityMemorySettings.reset();
            FacilityMemoryTalkSettings.reset();
            SocialContent.install();
            helper.assertTrue(!FacilityMemory.talkAvailable(), "the vanilla test runtime has no talk module");
            helper.assertValueEqual(FacilityMemory.effectiveMode(), FacilityMemoryMode.PANEL,
                "panel and talk degrades to panel without talk");

            BlockPos at = helper.absolutePos(new BlockPos(4, 2, 4));
            UUID farm = UUID.randomUUID();
            colony.putArea(farm, FARM, new Claimed.Area(Set.of(WorldPos.of(level, at))));
            long now = Math.max(1L, level.getGameTime());
            helper.assertTrue(FacilityMemory.sink(colony).report(farm, new FacilityMemoryEvent(
                FacilityMemoryKind.BUSY, FacilityMemoryTone.NEUTRAL, FacilityMemory.WORK_ACTIVITY_SOURCE,
                now, 0, 1, List.of(), Optional.empty())), "real busy event stored");
            CompoundTag before = colony.kept(FacilityMemory.OWNER).copy();

            FacilityMemoryTalkSettings.set(new FacilityMemoryTalkSettings(true, 1.0D, 1000L, 1.0D));
            helper.assertTrue(FacilityMemory.recentTopics(colony, now, 8).isEmpty(),
                "no talk does not project facility status facts");
            helper.assertTrue(before.equals(colony.kept(FacilityMemory.OWNER)),
                "projection attempt is read-only even without talk");
            SocialContext context = new SocialContext(level, colony, UUID.randomUUID(), UUID.randomUUID(), now);
            helper.assertTrue(SocialFactSources.facts(context, 8).stream()
                .noneMatch(fact -> SocialBuiltins.isFacilityTopic(fact.topic())),
                "no facility topic fact is derived without talk");
            helper.assertTrue(FacilityMemoryBridge.selected(farm, FARM, "busy", now,
                FacilityMemory.WORK_ACTIVITY_SOURCE, List.of(), UUID.randomUUID(), now).isEmpty(),
                "optional talk bridge returns empty without talk, never crashes");
            helper.assertTrue(!FacilityMemoryBridge.talkAvailable(), "bridge reports talk unavailable");

            helper.assertValueEqual(FacilityMemoryBridge.factKind("busy"),
                ResourceLocation.fromNamespaceAndPath("folkways_core", "facility_status/fact/busy"),
                "structured fact kind");
            helper.assertTrue(FacilityMemoryBridge.isFactKind(FacilityMemoryBridge.factKind("busy")),
                "structured fact kind recognised");
            helper.assertValueEqual(FacilityMemoryBridge.statusId(FacilityMemoryBridge.factKind("busy")), "busy",
                "structured status id round trip");
            helper.assertValueEqual(FacilityMemoryBridge.facilityOf(FacilityMemoryBridge.subject(farm)).orElseThrow(),
                farm, "facility subject round trip");
            helper.assertValueEqual(FacilityMemoryBridge.whenLabel(0L), "just now", "time label now");
            helper.assertValueEqual(FacilityMemoryBridge.whenLabel(1_200L), "earlier today", "time label earlier");
        } finally {
            FacilityMemoryTalkSettings.reset();
            FacilityMemorySettings.reset();
            colony.raze();
        }
        helper.succeed();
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
