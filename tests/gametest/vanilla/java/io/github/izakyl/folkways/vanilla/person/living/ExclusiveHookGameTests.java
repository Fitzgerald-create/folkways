package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.assignment.api.AssignmentState;
import io.github.izakyl.folkways.core.assignment.api.ResidentFacilityAssignments;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.effect.Stats;
import io.github.izakyl.folkways.core.resident.api.Body;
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
import java.util.ArrayList;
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
public final class ExclusiveHookGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ExclusiveHookGameTests.class);
    }

    private static Body.WorkIdentity workAt(ServerLevel level, BlockPos at, UUID facility) {
        var trade = Vocations.required(Vocations.HAULING);
        var work = NodeSpec.of(UUID.randomUUID(), LivingContent.ID, WorkSite.at(level, at),
            Stances.at(level, at), Workload.Once.of(40)).vocation(trade).done();
        return new Body.WorkIdentity(trade.id(), work.doing(), Optional.of(facility));
    }

    private static ExclusiveHookSettings focusOnly(double factor) {
        return new ExclusiveHookSettings(true, factor, false, 0L, 0);
    }

    private static ExclusiveHookSettings isolationOnly(long threshold, int mood) {
        return new ExclusiveHookSettings(false, 1.0D, true, threshold, mood);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void exclusiveHookIsDormantWithoutBindingOrDefaults(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        var a = PersonBody.RESIDENT.get().create(level);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        if (a == null) {
            throw new AssertionError("resident type missing");
        }
        a.moveTo(at.getX(), at.getY(), at.getZ());
        level.addFreshEntity(a);
        a.joinColony(colony.id());
        UUID facility = UUID.randomUUID();
        ExclusiveHookSettings.reset();
        try {
            a.activeWork(Optional.of(workAt(level, at, facility)));
            // Default settings: everything off even with a resident-side Exclusive binding.
            helper.assertTrue(ResidentFacilityAssignments.set(colony, a.id(), facility, AssignmentState.EXCLUSIVE),
                "resident can be bound exclusively");
            helper.assertTrue(Relationships.parts(living, level, a).stream()
                .noneMatch(part -> part.source().equals("social/exclusive")),
                "default settings add no focus modifier");
            helper.assertValueEqual(ExclusiveHooks.isolation(living, a, level.getGameTime(),
                ExclusiveHookSettings.current()), 0, "default settings add no isolation mood");
            helper.assertValueEqual(ExclusiveHookSettings.current().summary(), "off", "default summary is off");

            // Focus enabled without a binding stays dormant: facility-only states never produce a binding.
            ExclusiveHookSettings.set(focusOnly(1.04D));
            ResidentFacilityAssignments.set(colony, a.id(), facility, AssignmentState.PRIORITY);
            helper.assertTrue(Relationships.parts(living, level, a).stream()
                .noneMatch(part -> part.source().equals("social/exclusive")),
                "no resident-side binding means zero change");
            helper.assertTrue(ResidentFacilityAssignments.set(colony, a.id(), facility, AssignmentState.NORMAL),
                "binding can be cleared");
            helper.assertTrue(Relationships.parts(living, level, a).stream()
                .noneMatch(part -> part.source().equals("social/exclusive")),
                "cleared binding leaves the hook dormant");
            helper.assertFalse(ExclusiveHookSettings.current().focusWorkSpeed() == 1.0D
                && ExclusiveHookSettings.current().focusEnabled(), "enabled focus uses a configured factor");
        } finally {
            ExclusiveHookSettings.reset();
            a.discard();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void exclusiveFocusTakesMaxWithFriendAndOnlyAtBoundWork(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        var a = PersonBody.RESIDENT.get().create(level);
        var b = PersonBody.RESIDENT.get().create(level);
        if (a == null || b == null) {
            throw new AssertionError("resident type missing");
        }
        a.moveTo(at.getX(), at.getY(), at.getZ());
        b.moveTo(at.getX() + 1, at.getY(), at.getZ());
        level.addFreshEntity(a);
        level.addFreshEntity(b);
        a.joinColony(colony.id());
        b.joinColony(colony.id());
        UUID facility = UUID.randomUUID();
        ExclusiveHookSettings.reset();
        SocialSettings.reset();
        try {
            var identity = workAt(level, at, facility);
            a.activeWork(Optional.of(identity));
            b.activeWork(Optional.of(identity));
            Relationships.interact(living, level, a.id(), b.id(), Relationships.Interaction.DEEP_TALK);
            Relationships.interact(living, level, a.id(), b.id(), Relationships.Interaction.DEEP_TALK);
            helper.assertTrue(Relationships.read(living, level, a.id(), b.id()).opinion() >= 20,
                "a and b are friends");
            helper.assertTrue(ResidentFacilityAssignments.set(colony, a.id(), facility, AssignmentState.EXCLUSIVE),
                "resident-side exclusive binding is stored");

            ExclusiveHookSettings.set(focusOnly(1.04D));
            var focus = Relationships.parts(living, level, a);
            helper.assertTrue(focus.stream().anyMatch(part -> part.source().equals("social/exclusive")),
                "binding at the bound work adds the focus modifier");
            helper.assertTrue(focus.stream().noneMatch(part -> part.source().equals("social/friend")),
                "focus replaces rather than stacks with the friend modifier");
            helper.assertTrue(Effects.of(focus).value(Stats.WORK_SPEED, Vocations.HAULING) == 1.04D,
                "focus factor applies once");

            ExclusiveHookSettings.set(focusOnly(1.02D));
            var friend = Relationships.parts(living, level, a);
            helper.assertTrue(friend.stream().anyMatch(part -> part.source().equals("social/friend")),
                "a stronger friend modifier keeps the positive slot");
            helper.assertTrue(friend.stream().noneMatch(part -> part.source().equals("social/exclusive")),
                "a smaller focus modifier never stacks");
            helper.assertTrue(Effects.of(friend).value(Stats.WORK_SPEED, Vocations.HAULING) == 1.03D,
                "highest positive modifier wins");

            ExclusiveHookSettings.set(focusOnly(1.04D));
            a.activeWork(Optional.of(workAt(level, at, UUID.randomUUID())));
            helper.assertTrue(Relationships.parts(living, level, a).stream()
                .noneMatch(part -> part.source().equals("social/exclusive")),
                "focus needs work at the bound facility");
            a.activeWork(Optional.of(identity));
            ResidentFacilityAssignments.set(colony, a.id(), facility, AssignmentState.PRIORITY);
            helper.assertTrue(Relationships.parts(living, level, a).stream()
                .noneMatch(part -> part.source().equals("social/exclusive")),
                "a Priority state is not an Exclusive binding");
        } finally {
            ExclusiveHookSettings.reset();
            SocialSettings.reset();
            a.discard();
            b.discard();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void exclusiveIsolationIsOptionalMoodSource(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        var a = PersonBody.RESIDENT.get().create(level);
        if (a == null) {
            throw new AssertionError("resident type missing");
        }
        a.moveTo(at.getX(), at.getY(), at.getZ());
        level.addFreshEntity(a);
        a.joinColony(colony.id());
        UUID facility = UUID.randomUUID();
        ExclusiveHookSettings.reset();
        try {
            var identity = workAt(level, at, facility);
            a.activeWork(Optional.of(identity));
            ResidentFacilityAssignments.set(colony, a.id(), facility, AssignmentState.EXCLUSIVE);
            ExclusiveHookSettings settings = isolationOnly(Mood.DAY, -6);
            long now = 5000L;
            helper.assertValueEqual(ExclusiveHooks.isolation(living, a, now, settings), -6,
                "long without a chat memory gives the isolation source");
            Mood mood = living.assignMood(a.id());
            mood.remember(Mood.Kind.CHATTED, 4, now);
            helper.assertValueEqual(ExclusiveHooks.isolation(living, a, now, settings), 0,
                "a recent chat clears isolation");
            helper.assertValueEqual(ExclusiveHooks.isolation(living, a, now + Mood.DAY + 1L, settings), -6,
                "isolation returns once the threshold passes");
            a.activeWork(Optional.of(workAt(level, at, UUID.randomUUID())));
            helper.assertValueEqual(ExclusiveHooks.isolation(living, a, now, settings), 0,
                "isolation needs work at the bound facility");
            a.activeWork(Optional.of(identity));
            helper.assertValueEqual(ExclusiveHooks.isolation(living, a, now, ExclusiveHookSettings.defaults()), 0,
                "isolation is off by default");

            long start = 5000L;
            Mood plain = new Mood();
            Mood zero = new Mood();
            Mood isolated = new Mood();
            plain.step(start, 20, 1000, 0, 0.0D, false);
            zero.step(start, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0);
            isolated.step(start, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0, -6);
            for (int i = 1; i <= 120; i++) {
                long tick = start + i * 20L;
                plain.step(tick, 20, 1000, 0, 0.0D, false);
                zero.step(tick, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0);
                isolated.step(tick, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0, -6);
            }
            helper.assertTrue(plain.value == zero.value, "zero isolation leaves mood value unchanged");
            helper.assertTrue(plain.situations.equals(zero.situations), "zero isolation adds no situation");
            helper.assertFalse(zero.reasons.containsKey("isolation"), "zero isolation adds no reason");
            helper.assertValueEqual(isolated.reasons.get("isolation"), -6, "isolation adds a negative reason");
            helper.assertTrue(isolated.value < plain.value, "isolation lowers mood below baseline");
            helper.assertTrue(isolated.situations.stream().anyMatch(part -> part.id().equals("isolation")
                && part.amount() == -6 && part.key().equals("folkways.mood.reason.isolation")),
                "isolation carries its panel translation key");
            List<String> keys = new ArrayList<>();
            for (Component component : EffectLines.components(Effects.NONE, isolated)) {
                collectKeys(component, keys);
            }
            helper.assertTrue(keys.contains("folkways.mood.reason.isolation"),
                "resident effects panel names the isolation mood source");
            CompoundTag saved = isolated.save();
            helper.assertFalse(saved.contains("isolation") || saved.contains("exclusive"),
                "mood save adds no exclusive hook field");
            helper.assertTrue(saved.contains("mood") && saved.contains("leisure") && saved.contains("times")
                && saved.contains("memories") && saved.contains("events") && saved.contains("activities"),
                "mood save keeps the existing shape");
        } finally {
            ExclusiveHookSettings.reset();
            a.discard();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void exclusiveSettingsAreReloadableAndConservativeByDefault(GameTestHelper helper) {
        ExclusiveHookSettings.reset();
        try {
            helper.assertValueEqual(ExclusiveHookSettings.parse("test",
                JsonParser.parseString("{}").getAsJsonObject()), ExclusiveHookSettings.defaults(),
                "omitted fields keep the most conservative defaults");
            ExclusiveHookSettings defaults = ExclusiveHookSettings.defaults();
            helper.assertValueEqual(defaults.summary(), "off", "default summary is off");
            helper.assertValueEqual(defaults.focusWorkSpeed(), 1.0D, "default focus factor is neutral");
            helper.assertValueEqual(defaults.isolationThresholdTicks(), 0L, "default isolation threshold is zero");
            helper.assertValueEqual(defaults.isolationMood(), 0, "default isolation mood is zero");

            ExclusiveHookSettings parsed = ExclusiveHookSettings.parse("test", JsonParser.parseString(
                "{\"schema_version\":1,\"focus_enabled\":true,\"focus_work_speed\":1.04,"
                    + "\"isolation_enabled\":true,\"isolation_threshold_ticks\":24000,"
                    + "\"isolation_mood\":-6}").getAsJsonObject());
            helper.assertTrue(parsed.focusEnabled() && parsed.focusWorkSpeed() == 1.04D
                && parsed.isolationEnabled() && parsed.isolationThresholdTicks() == 24000L
                && parsed.isolationMood() == -6, "valid config parsed");
            helper.assertValueEqual(parsed.summary(), "standard", "both effects enabled is standard");
            helper.assertValueEqual(focusOnly(1.04D).summary(), "reduced", "focus only is reduced");
            helper.assertValueEqual(isolationOnly(Mood.DAY, -6).summary(), "reduced", "isolation only is reduced");

            for (String invalid : List.of(
                    "{\"unknown\":1}",
                    "{\"schema_version\":2}",
                    "{\"focus_enabled\":true}",
                    "{\"focus_work_speed\":0.9}",
                    "{\"focus_enabled\":true,\"focus_work_speed\":1.0}",
                    "{\"isolation_enabled\":true}",
                    "{\"isolation_threshold_ticks\":-1}",
                    "{\"isolation_mood\":1}",
                    "{\"isolation_enabled\":true,\"isolation_threshold_ticks\":1,\"isolation_mood\":0}",
                    "{\"isolation_enabled\":true,\"isolation_threshold_ticks\":-1,\"isolation_mood\":-6}",
                    "{\"focus_enabled\":\"yes\"}",
                    "{\"focus_work_speed\":\"fast\"}",
                    "{\"isolation_mood\":\"cold\"}",
                    "{\"isolation_threshold_ticks\":1.5}")) {
                boolean rejected = false;
                try {
                    ExclusiveHookSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid exclusive hook config: " + invalid);
            }

            ExclusiveHookSettings.reload(manager(Map.of(
                "folkways_test:folkways/social/exclusive.json",
                "{\"schema_version\":1,\"focus_enabled\":true,\"focus_work_speed\":1.04}",
                "zzz_test:folkways/social/exclusive.json", "{\"schema_version\":1,\"unknown\":1}")));
            helper.assertTrue(ExclusiveHookSettings.current().focusEnabled()
                && ExclusiveHookSettings.current().focusWorkSpeed() == 1.04D, "valid file reloaded");
            helper.assertValueEqual(ExclusiveHookSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(ExclusiveHookSettings.diagnostics().getFirst().code(),
                "invalid_exclusive_settings_config", "diagnostic code");

            ExclusiveHookSettings.reload(manager(Map.of()));
            helper.assertValueEqual(ExclusiveHookSettings.current(), ExclusiveHookSettings.defaults(),
                "reload without a file returns to defaults");
            ExclusiveHookSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(ExclusiveHookSettings.current(), ExclusiveHookSettings.defaults(),
                "bundled exclusive config is the conservative disabled default");
        } finally {
            ExclusiveHookSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void panelSummaryPreservesExistingSocialAndPreferenceFields(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        UUID id = UUID.fromString("eeeeeeee-ffff-0000-1111-222222222222");
        ExclusiveHookSettings.reset();
        SocialSettings.reset();
        ResidentPreferenceSettings.reset();
        try {
            CompoundTag off = living.reading(id, colony.view(level));
            helper.assertValueEqual(off.getString("exclusive_summary"), "off", "panel reports exclusive hook off");
            helper.assertTrue(off.contains("social_summary"), "existing social summary remains");
            helper.assertFalse(off.contains("preference_summary"), "disabled preference panel field stays absent");

            ExclusiveHookSettings.set(focusOnly(1.04D));
            helper.assertValueEqual(living.reading(id, colony.view(level)).getString("exclusive_summary"),
                "reduced", "panel reports a single active hook effect");
            ExclusiveHookSettings.set(new ExclusiveHookSettings(true, 1.04D, true, Mood.DAY, -6));
            ResidentPreferenceSettings standardPreferences = new ResidentPreferenceSettings(true, 1, 1, true, 4, -2,
                false, 0, 0.0D, 0, 0.0D, 0.0D, true);
            ResidentPreferenceSettings.set(standardPreferences);
            CompoundTag both = living.reading(id, colony.view(level));
            helper.assertValueEqual(both.getString("exclusive_summary"), "standard",
                "panel reports both hook effects active");
            helper.assertValueEqual(both.getString("preference_summary"), "standard",
                "preference summary still sent alongside the hook");
            helper.assertTrue(both.contains("preferences"), "preference entries remain");
            helper.assertTrue(both.contains("social_summary"), "social summary remains when hook is enabled");
        } finally {
            ExclusiveHookSettings.reset();
            SocialSettings.reset();
            ResidentPreferenceSettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    private static void collectKeys(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    collectKeys(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            collectKeys(sibling, keys);
        }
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
