package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.leisure.api.LeisureField;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueSources;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.leisure.LeisureContent;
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
public final class LeisureMoodGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(LeisureMoodGameTests.class);
    }

    private static void publishRestaurant(ServerLevel level, BlockPos anchor) {
        LeisureVenueFamily family = LeisureFamilies.required(LeisureContent.RESTAURANT);
        // evidence 4 + traits 4 = 8 raw leisure points.
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family,
            Map.of("seats", 3, "kitchen", 1, "lights", 1, "greenery", 1));
        if (evaluation.score() != 8.0D) {
            throw new AssertionError("test restaurant expected score 8.0, got " + evaluation.score());
        }
        LeisureVenueSources.publish(family, UUID.randomUUID(), level.dimension(), anchor, evaluation);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void disabledLeisureMoodLeavesMoodUnchanged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LeisureField.clear();
        SceneryField.clear();
        LeisureMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            publishRestaurant(level, anchor);
            helper.assertTrue(LeisureField.regionValue(level.dimension()) > 0.0D, "leisure data present");
            helper.assertTrue(SceneryField.sources().isEmpty(), "leisure mood setup never publishes scenery");
            helper.assertValueEqual(LeisureMoodSource.amount(level), 0, "disabled leisure mood contributes zero");

            Mood plain = new Mood();
            Mood called = new Mood();
            for (int i = 0; i < 60; i++) {
                long now = 1000L + i * 20L;
                plain.step(now, 20, 1000, 0, 0.0D, false);
                called.step(now, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0,
                    LeisureMoodSource.amount(level));
            }
            helper.assertTrue(called.value == plain.value, "disabled leisure mood value is unchanged");
            helper.assertTrue(called.situations.equals(plain.situations),
                "disabled leisure mood situations are unchanged");
            helper.assertTrue(called.reasons.equals(plain.reasons), "disabled leisure mood reasons are unchanged");
            helper.assertFalse(called.reasons.containsKey("leisure_venue"),
                "disabled leisure mood adds no leisure_venue reason");
            helper.assertValueEqual(called.reasons.getOrDefault("leisure", 0),
                plain.reasons.getOrDefault("leisure", 0),
                "leisure venue mood never disturbs the resident personal leisure reason");

            LeisureField.clear();
            LeisureMoodSettings.set(new LeisureMoodSettings(true, "region", 100.0D, 0.0D, 1.0D));
            helper.assertValueEqual(LeisureMoodSource.amount(level), 0, "no leisure data means zero");
            Mood withoutData = new Mood();
            withoutData.step(1000L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0,
                LeisureMoodSource.amount(level));
            helper.assertFalse(withoutData.reasons.containsKey("leisure_venue"),
                "no leisure source does not add a reason");
        } finally {
            LeisureField.clear();
            SceneryField.clear();
            LeisureMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void enabledLeisureMoodIsMildPositiveAndTunable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LeisureField.clear();
        SceneryField.clear();
        LeisureMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            publishRestaurant(level, anchor);
            double region = LeisureField.regionValue(level.dimension());
            helper.assertTrue(region > 0.0D && region <= 1.0D, "region leisure index present and normalized");

            LeisureMoodSettings strong = new LeisureMoodSettings(true, "region", 100.0D, 0.0D, 1.0D);
            LeisureMoodSettings weak = new LeisureMoodSettings(true, "region", 50.0D, 0.0D, 1.0D);
            int strongAmount = LeisureMoodSource.amount(region, strong);
            int weakAmount = LeisureMoodSource.amount(region, weak);
            helper.assertValueEqual(strongAmount, 8, "strong leisure mood scales the 0.08 region index");
            helper.assertTrue(weakAmount > 0 && weakAmount < strongAmount,
                "weaker strength lowers the leisure mood contribution: " + weakAmount + " vs " + strongAmount);
            helper.assertValueEqual(LeisureMoodSource.amount(region, LeisureMoodSettings.defaults()), 0,
                "default off yields zero");
            helper.assertValueEqual(LeisureMoodSource.amount(region,
                new LeisureMoodSettings(true, "region", 0.0D, 0.0D, 1.0D)), 0, "zero strength yields zero");
            helper.assertValueEqual(LeisureMoodSource.amount(0.0D, strong), 0, "zero index yields zero");
            helper.assertValueEqual(LeisureMoodSource.amount(0.02D,
                new LeisureMoodSettings(true, "region", 100.0D, 0.5D, 1.0D)), 0,
                "index below the configured interval yields zero");
            helper.assertValueEqual(LeisureMoodSource.amount(1.0D,
                new LeisureMoodSettings(true, "region", 4.0D, 0.5D, 1.0D)), 4,
                "index at the top of the interval yields full strength");

            LeisureMoodSettings.set(strong);
            helper.assertValueEqual(LeisureMoodSource.amount(level), strongAmount,
                "live source reads the cached region index rather than a local value");

            Mood mood = new Mood();
            long t = 5000L;
            mood.step(t, 20, 1000, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                mood.step(t + i * 20L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0,
                    LeisureMoodSource.amount(level));
            }
            helper.assertValueEqual(mood.reasons.getOrDefault("leisure_venue", 0), strongAmount,
                "leisure_venue reason is positive and appears once");
            helper.assertTrue(mood.value > 60.0D, "mild positive leisure source lifts mood above baseline");
            helper.assertTrue(mood.value <= 60.0D + strongAmount, "mood stays bounded by the leisure source");
            helper.assertTrue(mood.situations.stream().anyMatch(part -> part.id().equals("leisure_venue")
                    && part.amount() == strongAmount && part.key().equals("folkways.mood.reason.leisure_venue")),
                "leisure_venue situation carries its panel translation key");

            List<String> keys = new ArrayList<>();
            for (Component component : EffectLines.components(Effects.NONE, mood)) {
                collectKeys(component, keys);
            }
            helper.assertTrue(keys.contains("folkways.mood.reason.leisure_venue"),
                "resident effects panel line names the leisure venue mood source: " + keys);

            Mood plain = new Mood();
            plain.step(t, 20, 1000, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                plain.step(t + i * 20L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0);
            }
            helper.assertTrue(plain.value == 60.0D && !plain.reasons.containsKey("leisure_venue"),
                "zero leisure contribution keeps baseline mood");
        } finally {
            LeisureField.clear();
            SceneryField.clear();
            LeisureMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void configurationIsReloadableAndRejectsInvalidValues(GameTestHelper helper) {
        LeisureMoodSettings.reset();
        try {
            LeisureMoodSettings defaults = LeisureMoodSettings.parse("test",
                JsonParser.parseString("{}").getAsJsonObject());
            helper.assertValueEqual(defaults, LeisureMoodSettings.defaults(),
                "omitted fields keep the conservative defaults");
            LeisureMoodSettings parsed = LeisureMoodSettings.parse("test", JsonParser.parseString(
                "{\"schema_version\":1,\"enabled\":true,\"scope\":\"region\",\"strength\":4.0,"
                    + "\"index_min\":0.25,\"index_max\":0.75}").getAsJsonObject());
            helper.assertTrue(parsed.enabled() && parsed.strength() == 4.0D && parsed.indexMin() == 0.25D
                && parsed.indexMax() == 0.75D && parsed.scope().equals("region"), "valid leisure mood config parsed");
            for (String invalid : List.of(
                    "{\"unknown\":1}",
                    "{\"strength\":-1.0}",
                    "{\"index_min\":0.8,\"index_max\":0.2}",
                    "{\"index_min\":0.0,\"index_max\":1.5}",
                    "{\"scope\":\"local\"}",
                    "{\"schema_version\":2}",
                    "{\"enabled\":\"yes\"}")) {
                boolean rejected = false;
                try {
                    LeisureMoodSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid leisure mood config: " + invalid);
            }

            LeisureMoodSettings.reload(manager(Map.of(
                "folkways_test:folkways/leisure/mood.json",
                "{\"schema_version\":1,\"enabled\":true,\"scope\":\"region\",\"strength\":4.0,"
                    + "\"index_min\":0.0,\"index_max\":1.0}",
                "zzz_test:folkways/leisure/mood.json", "{\"schema_version\":1,\"unknown\":1}")));
            helper.assertTrue(LeisureMoodSettings.current().enabled()
                && LeisureMoodSettings.current().strength() == 4.0D, "valid leisure mood file reloaded");
            helper.assertValueEqual(LeisureMoodSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(LeisureMoodSettings.diagnostics().getFirst().code(),
                "invalid_leisure_mood_config", "diagnostic code");

            LeisureMoodSettings.reload(manager(Map.of()));
            helper.assertValueEqual(LeisureMoodSettings.current(), LeisureMoodSettings.defaults(),
                "reload without a file returns to defaults");
            helper.assertTrue(LeisureMoodSettings.diagnostics().isEmpty(),
                "no diagnostics after clean leisure mood reload");
            LeisureMoodSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(LeisureMoodSettings.current(), LeisureMoodSettings.defaults(),
                "bundled leisure mood config is the conservative disabled default");
            helper.assertTrue(LeisureMoodSettings.diagnostics().isEmpty(),
                "bundled leisure mood config reloads cleanly");
        } finally {
            LeisureMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void leisureMoodAddsNoPersistenceFieldAndLeavesSceneryPersistenceAlone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LeisureField.clear();
        SceneryField.clear();
        LeisureMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            publishRestaurant(level, anchor);
            LeisureMoodSettings.set(new LeisureMoodSettings(true, "region", 100.0D, 0.0D, 1.0D));
            Mood mood = new Mood();
            mood.step(1000L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0,
                LeisureMoodSource.amount(level));
            double value = mood.value;
            int reason = mood.reasons.getOrDefault("leisure_venue", 0);
            helper.assertTrue(reason > 0, "enabled leisure mood adds its positive reason");
            for (String forbidden : List.of("leisure_venue", "leisure_display", "leisure_index",
                    "leisure_mood", "leisure_venue_index")) {
                helper.assertFalse(mood.save().contains(forbidden), "mood save has no extra field: " + forbidden);
            }
            CompoundTag saved = mood.save();
            helper.assertTrue(saved.getAllKeys().size() == 6,
                "mood save keeps the existing persistence shape: " + saved.getAllKeys());
            helper.assertTrue(SceneryField.sources().isEmpty()
                    && SceneryField.localDisplay(level.dimension(), anchor) == 0.0D,
                "leisure mood source never contributes to scenery");
            helper.assertTrue(mood.value == value && mood.reasons.getOrDefault("leisure_venue", 0) == reason,
                "reading mood state does not change it");
        } finally {
            LeisureField.clear();
            SceneryField.clear();
            LeisureMoodSettings.reset();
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
