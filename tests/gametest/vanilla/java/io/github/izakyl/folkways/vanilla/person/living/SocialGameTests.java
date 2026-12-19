package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.effect.Stats;
import io.github.izakyl.folkways.core.vocation.api.Vocations;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class SocialGameTests {
    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SocialGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void memoriesAreAsymmetricAndPersist(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        try {
            for (int i = 0; i < 4; i++) {
                Relationships.interact(living, level, a, b, Relationships.Interaction.CHITCHAT);
            }
            helper.assertValueEqual(Relationships.read(living, level, a, b).opinion(), 20, "friend threshold");
            helper.assertValueEqual(Relationships.read(living, level, a, b).label(), "friend", "derived friend");
            Relationships.interact(living, level, a, b, Relationships.Interaction.SLIGHT);
            helper.assertValueEqual(Relationships.read(living, level, a, b).opinion(), 12, "initiator opinion");
            helper.assertValueEqual(Relationships.read(living, level, b, a).opinion(), 0, "recipient opinion");
            Mood restored = new Mood();
            restored.load(io.github.izakyl.folkways.core.base.persist.Reader.of(living.mood(a).save()));
            helper.assertValueEqual(restored.about(b, level.getGameTime()).size(), 5, "saved about");
            helper.assertTrue(restored.about(b, level.getGameTime() + 13L * Mood.DAY).isEmpty(), "expires");
            helper.assertValueEqual(List.of(Relationships.Interaction.values()),
                List.of(Relationships.Interaction.CHITCHAT, Relationships.Interaction.DEEP_TALK,
                    Relationships.Interaction.SLIGHT), "only three interactions");
        } finally {
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void familyAndFriendWorkParts(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        var a = PersonBody.RESIDENT.get().create(level);
        var b = PersonBody.RESIDENT.get().create(level);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        a.moveTo(at.getX(), at.getY(), at.getZ());
        b.moveTo(at.getX() + 1, at.getY(), at.getZ());
        level.addFreshEntity(a);
        level.addFreshEntity(b);
        a.joinColony(colony.id());
        b.joinColony(colony.id());
        try {
            var interaction = Relationships.choose(living, level, a, b);
            Relationships.interact(living, level, a.id(), b.id(), interaction);
            helper.assertTrue(!living.mood(a.id()).about(b.id(), level.getGameTime()).isEmpty()
                && !living.mood(b.id()).about(a.id(), level.getGameTime()).isEmpty(), "server interaction is bilateral");
            a.family(b.id(), ResidentEntity.Family.SIBLING);
            for (int i = 0; i < 4; i++) {
                Relationships.interact(living, level, a.id(), b.id(), Relationships.Interaction.DEEP_TALK);
            }
            var copy = PersonBody.RESIDENT.get().create(level);
            copy.load(a.saveWithoutId(new CompoundTag()));
            helper.assertValueEqual(copy.family().get(b.id()), ResidentEntity.Family.SIBLING, "family survives save");
            var trade = Vocations.required(Vocations.HAULING);
            var work = NodeSpec.of(UUID.randomUUID(), LivingContent.ID, WorkSite.at(level, at), Stances.at(level, at),
                Workload.Once.of(40)).vocation(trade).done();
            var identity = new io.github.izakyl.folkways.core.resident.api.Body.WorkIdentity(trade.id(), work.doing(), work.facility());
            a.activeWork(Optional.of(identity));
            b.activeWork(Optional.of(identity));
            helper.assertTrue(Relationships.parts(living, level, a).stream()
                .anyMatch(part -> part.source().equals("social/friend")), "friend work part");
            helper.assertTrue(io.github.izakyl.folkways.core.effect.Effects.of(Relationships.parts(living, level, a))
                .value(Stats.WORK_SPEED, trade.id()) == 1.03, "friend factor");
        } finally {
            a.discard();
            b.discard();
            colony.raze();
        }
        helper.succeed();
    }

    private static SocialSettings separated(boolean familiarityEnabled, boolean frictionEnabled) {
        return new SocialSettings(false,
            familiarityEnabled, 12, 1.02D,
            frictionEnabled, 8, Mood.DAY, 0.98D,
            true, 20, 1.03D,
            true, 20, 0.97D,
            true, 1.15D, 60);
    }

    private static final SocialSettings SHIPPED = separated(true, false);

    private static io.github.izakyl.folkways.core.resident.api.Body.WorkIdentity identity(
            ServerLevel level, BlockPos at) {
        var trade = Vocations.required(Vocations.HAULING);
        var work = NodeSpec.of(UUID.randomUUID(), LivingContent.ID, WorkSite.at(level, at), Stances.at(level, at),
            Workload.Once.of(40)).vocation(trade).done();
        return new io.github.izakyl.folkways.core.resident.api.Body.WorkIdentity(trade.id(), work.doing(),
            work.facility());
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void workedTogetherFeedsFamiliarityNotAffinityAndCompatKeepsOldBehavior(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        long now = level.getGameTime();
        try {
            SocialSettings.set(separated(true, false));
            for (int i = 0; i < 3; i++) {
                living.assignMood(a).remember(Mood.Kind.WORKED_TOGETHER, b, 4, now);
            }
            var separatedRead = Relationships.read(living, level, a, b);
            helper.assertValueEqual(separatedRead.opinion(), 0, "shared work alone no longer raises affinity");
            helper.assertValueEqual(separatedRead.label(), "neutral", "no friend label from work alone");
            helper.assertValueEqual(Relationships.familiarity(living.mood(a), b, now), 12, "familiarity sums work");
            helper.assertTrue(Relationships.tags(living.mood(a), b, separatedRead.opinion(), now)
                .contains("partner"), "familiarity threshold adds the partner tag");

            // Compatibility mode still counts shared work toward affinity, as before W39.
            SocialSettings.set(new SocialSettings(true, true, 12, 1.02D, false, 8, Mood.DAY, 0.98D,
                true, 20, 1.03D, true, 20, 0.97D, true, 1.15D, 60));
            for (int i = 0; i < 2; i++) {
                living.assignMood(a).remember(Mood.Kind.WORKED_TOGETHER, b, 4, now);
            }
            var compat = Relationships.read(living, level, a, b);
            helper.assertValueEqual(compat.opinion(), 20, "compat mode keeps workedTogether in opinion");
            helper.assertValueEqual(compat.label(), "friend", "compat mode keeps friend threshold");

            Mood saved = living.mood(a);
            CompoundTag tag = saved.save();
            for (String forbidden : List.of("familiarity", "friction", "partner", "partnerTag")) {
                helper.assertFalse(tag.contains(forbidden), "no new persisted relationship field: " + forbidden);
            }
            Mood restored = new Mood();
            restored.load(io.github.izakyl.folkways.core.base.persist.Reader.of(tag));
            helper.assertValueEqual(Relationships.familiarity(restored, b, now), 20,
                "familiarity derives from loaded memories without new storage");
        } finally {
            SocialSettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void workPartsTakeOnePositiveAndOneNegativeWithFrictionOffByDefault(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        var a = PersonBody.RESIDENT.get().create(level);
        var b = PersonBody.RESIDENT.get().create(level);
        var c = PersonBody.RESIDENT.get().create(level);
        var d = PersonBody.RESIDENT.get().create(level);
        var e = PersonBody.RESIDENT.get().create(level);
        var f = PersonBody.RESIDENT.get().create(level);
        List<ResidentEntity> people = List.of(a, b, c, d, e, f);
        for (int i = 0; i < people.size(); i++) {
            people.get(i).moveTo(at.getX() + (i % 3), at.getY(), at.getZ() + (i / 3));
            level.addFreshEntity(people.get(i));
            people.get(i).joinColony(colony.id());
        }
        try {
            SocialSettings.set(separated(true, false));
            long now = level.getGameTime();
            var work = identity(level, at);
            for (ResidentEntity person : people) {
                person.activeWork(Optional.of(work));
            }
            // a and b: friends and familiar through different axes.
            Relationships.interact(living, level, a.id(), b.id(), Relationships.Interaction.DEEP_TALK);
            Relationships.interact(living, level, a.id(), b.id(), Relationships.Interaction.DEEP_TALK);
            for (int i = 0; i < 3; i++) {
                living.assignMood(a.id()).remember(Mood.Kind.WORKED_TOGETHER, b.id(), 4, now);
                living.assignMood(b.id()).remember(Mood.Kind.WORKED_TOGETHER, a.id(), 4, now);
            }
            var positive = Relationships.parts(living, level, a);
            helper.assertTrue(positive.stream().anyMatch(part -> part.source().equals("social/friend")),
                "friend provides the positive modifier");
            helper.assertTrue(positive.stream().noneMatch(part -> part.source().equals("social/familiarity")),
                "familiarity does not stack with friend");
            helper.assertTrue(Effects.of(positive).value(Stats.WORK_SPEED, Vocations.HAULING) == 1.03D,
                "friend factor applies once");

            // c and d: rival; a recent slight also exists for c about d.
            Relationships.interact(living, level, d.id(), c.id(), Relationships.Interaction.SLIGHT);
            helper.assertTrue(Relationships.read(living, level, c.id(), d.id()).opinion() <= -20, "rival opinion");
            var negativeOff = Relationships.parts(living, level, c);
            helper.assertTrue(negativeOff.stream().anyMatch(part -> part.source().equals("social/rival")),
                "rival provides the negative modifier");
            helper.assertTrue(negativeOff.stream().noneMatch(part -> part.source().equals("social/friction")),
                "friction is off by default");
            helper.assertTrue(Effects.of(negativeOff).value(Stats.WORK_SPEED, Vocations.HAULING) == 0.97D,
                "rival factor applies once");

            // e and f: a recent slight without rival status produces friction only when enabled.
            Relationships.interact(living, level, e.id(), f.id(), Relationships.Interaction.SLIGHT);
            helper.assertValueEqual(Relationships.read(living, level, e.id(), f.id()).opinion(), -8,
                "one slight is not yet rivalry");
            helper.assertTrue(Relationships.tags(living.mood(e.id()), f.id(), -8, now).isEmpty(),
                "friction tag absent while disabled");
            helper.assertTrue(Relationships.parts(living, level, e).stream()
                .noneMatch(part -> part.source().equals("social/friction")), "disabled friction has no part");

            SocialSettings.set(separated(true, true));
            helper.assertTrue(Relationships.tags(living.mood(e.id()), f.id(), -8, now).contains("friction"),
                "enabled friction adds the friction tag within its window");
            var friction = Relationships.parts(living, level, e);
            helper.assertTrue(friction.stream().anyMatch(part -> part.source().equals("social/friction")),
                "enabled friction provides a negative modifier");
            helper.assertTrue(Effects.of(friction).value(Stats.WORK_SPEED, Vocations.HAULING) == 0.98D,
                "friction factor applies once");
            var rivalWithFriction = Relationships.parts(living, level, c);
            helper.assertTrue(rivalWithFriction.stream().noneMatch(part -> part.source().equals("social/friction")),
                "rival takes priority over friction");
            helper.assertTrue(Relationships.tags(living.mood(e.id()), f.id(), -8, now + Mood.DAY + 1).isEmpty(),
                "friction decays out after the configured window");
        } finally {
            for (ResidentEntity person : people) {
                person.discard();
            }
            SocialSettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void socialSettingsAreReloadableAndRejectInvalidValues(GameTestHelper helper) {
        SocialSettings.reset();
        try {
            helper.assertValueEqual(SocialSettings.parse("test", JsonParser.parseString("{}").getAsJsonObject()),
                SocialSettings.defaults(), "omitted fields keep the pre-W39 behavior");
            SocialSettings parsed = SocialSettings.parse("test", JsonParser.parseString(
                "{\"schema_version\":1,\"worked_together_counts_as_affinity\":false,"
                    + "\"familiarity_enabled\":true,\"familiarity_threshold\":16,"
                    + "\"friction_enabled\":true,\"friction_window_ticks\":48000}").getAsJsonObject());
            helper.assertTrue(!parsed.workedTogetherCountsAsAffinity() && parsed.familiarityEnabled()
                && parsed.familiarityThreshold() == 16 && parsed.frictionEnabled()
                && parsed.frictionWindowTicks() == 48000L, "valid config parsed");
            for (String invalid : List.of(
                    "{\"unknown\":1}",
                    "{\"familiarity_threshold\":0}",
                    "{\"rival_threshold\":-2}",
                    "{\"companion_threshold\":10}",
                    "{\"friction_window_ticks\":0}",
                    "{\"friend_work_speed\":0.0}",
                    "{\"friend_work_speed\":\"fast\"}",
                    "{\"schema_version\":2}",
                    "{\"familiarity_enabled\":\"yes\"}")) {
                boolean rejected = false;
                try {
                    SocialSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid social config: " + invalid);
            }

            SocialSettings.reload(manager(Map.of(
                "folkways_test:folkways/social/relationships.json",
                "{\"schema_version\":1,\"friction_enabled\":true}",
                "zzz_test:folkways/social/relationships.json", "{\"schema_version\":1,\"unknown\":1}")));
            helper.assertTrue(SocialSettings.current().frictionEnabled(), "valid file reloaded");
            helper.assertValueEqual(SocialSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(SocialSettings.diagnostics().getFirst().code(),
                "invalid_social_settings_config", "diagnostic code");

            SocialSettings.reload(manager(Map.of()));
            helper.assertValueEqual(SocialSettings.current(), SocialSettings.defaults(),
                "reload without a file returns to defaults");
            SocialSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(SocialSettings.current(), SHIPPED, "bundled social config is the conservative tier");

            helper.assertValueEqual(SocialSettings.defaults().summary(), "reduced", "legacy config summary");
            helper.assertValueEqual(SHIPPED.summary(), "reduced", "default friction off reports reduced");
            helper.assertValueEqual(separated(true, true).summary(), "standard", "all effects enabled is standard");
            helper.assertValueEqual(new SocialSettings(false, false, 12, 1.0D, false, 8, Mood.DAY, 1.0D,
                false, 20, 1.0D, false, 20, 1.0D, false, 1.0D, 60).summary(), "off", "all disabled is off");
        } finally {
            SocialSettings.reset();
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

