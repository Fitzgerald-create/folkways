package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.SceneryQualitySignal;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
public final class SceneryMoodGameTests {

    private static final ResourceLocation FARM = id("farm");
    private static final ResourceLocation THEME_WATER = id("theme.water");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SceneryMoodGameTests.class);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("folkways_test", path);
    }

    private static ScenerySource source(String path, double score, ServerLevel level, BlockPos anchor, Set<ResourceLocation> tags) {
        return new ScenerySource(id(path), FARM, tags, score, level.dimension(), anchor);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void disabledSceneryMoodLeavesMoodUnchanged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SceneryField.clear();
        SceneryMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            SceneryField.register(source("source", 20.0D, level, anchor, Set.of()));
            helper.assertTrue(SceneryField.regionValue(level.dimension()) > 0.0D, "scenery data present");
            helper.assertValueEqual(SceneryMoodSource.amount(level), 0, "disabled source contributes zero");

            Mood plain = new Mood();
            Mood called = new Mood();
            for (int i = 0; i < 60; i++) {
                long now = 1000L + i * 20L;
                plain.step(now, 20, 1000, 0, 0.0D, false);
                called.step(now, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0);
            }
            helper.assertTrue(called.value == plain.value, "disabled mood value is unchanged");
            helper.assertTrue(called.situations.equals(plain.situations), "disabled situations are unchanged");
            helper.assertTrue(called.reasons.equals(plain.reasons), "disabled reasons are unchanged");
            helper.assertFalse(called.reasons.containsKey("scenery"), "disabled mood has no scenery reason");

            SceneryField.clear();
            SceneryMoodSettings.set(new SceneryMoodSettings(true, "region", 4.0D, 0.0D, 1.0D));
            helper.assertValueEqual(SceneryMoodSource.amount(level), 0, "no scenery data means zero");
            Mood withoutData = new Mood();
            withoutData.step(1000L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, SceneryMoodSource.amount(level));
            helper.assertFalse(withoutData.reasons.containsKey("scenery"), "no sky/ground source does not add a reason");
        } finally {
            SceneryField.clear();
            SceneryMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void enabledSceneryMoodIsMildPositiveAndTunable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SceneryField.clear();
        SceneryMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos elsewhere = helper.absolutePos(new BlockPos(9, 2, 9));
        try {
            SceneryField.register(source("source", 20.0D, level, anchor, Set.of()));
            double region = SceneryField.regionValue(level.dimension());
            helper.assertTrue(region > 0.0D && region <= 1.0D, "region index present and normalized");
            helper.assertTrue(SceneryField.localValue(level.dimension(), elsewhere) == 0.0D,
                "resident position has no local scenery value");

            SceneryMoodSettings strong = new SceneryMoodSettings(true, "region", 10.0D, 0.0D, 1.0D);
            SceneryMoodSettings weak = new SceneryMoodSettings(true, "region", 5.0D, 0.0D, 1.0D);
            int strongAmount = SceneryMoodSource.amount(region, strong);
            int weakAmount = SceneryMoodSource.amount(region, weak);
            helper.assertTrue(strongAmount > 0, "enabled source is positive with scenery data");
            helper.assertTrue(strongAmount <= 10, "source is bounded by configured strength");
            helper.assertTrue(weakAmount < strongAmount, "weaker strength lowers the contribution");
            helper.assertValueEqual(SceneryMoodSource.amount(region, SceneryMoodSettings.defaults()), 0,
                "default off yields zero");
            helper.assertValueEqual(SceneryMoodSource.amount(region,
                new SceneryMoodSettings(true, "region", 0.0D, 0.0D, 1.0D)), 0, "zero strength yields zero");
            helper.assertValueEqual(SceneryMoodSource.amount(0.0D, strong), 0, "zero index yields zero");
            helper.assertValueEqual(SceneryMoodSource.amount(0.25D,
                new SceneryMoodSettings(true, "region", 4.0D, 0.5D, 1.0D)), 0,
                "index below the configured interval yields zero");
            helper.assertValueEqual(SceneryMoodSource.amount(1.0D,
                new SceneryMoodSettings(true, "region", 4.0D, 0.5D, 1.0D)), 4,
                "index at the top of the interval yields full strength");

            SceneryMoodSettings.set(strong);
            helper.assertValueEqual(SceneryMoodSource.amount(level), strongAmount,
                "live source reads the cached region index rather than the local value");

            Mood mood = new Mood();
            long t = 5000L;
            mood.step(t, 20, 1000, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                mood.step(t + i * 20L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0,
                    SceneryMoodSource.amount(level));
            }
            helper.assertValueEqual(mood.reasons.getOrDefault("scenery", 0), strongAmount,
                "scenery reason is positive and appears once");
            helper.assertTrue(mood.value > 60.0D, "mild positive source lifts mood above baseline");
            helper.assertTrue(mood.value <= 60.0D + strongAmount, "mood stays bounded by the source");
            helper.assertTrue(mood.situations.stream().anyMatch(part -> part.id().equals("scenery")
                && part.amount() == strongAmount && part.key().equals("folkways.mood.reason.scenery")),
                "scenery situation carries its panel translation key");

            List<String> keys = new ArrayList<>();
            for (Component component : EffectLines.components(Effects.NONE, mood)) {
                collectKeys(component, keys);
            }
            helper.assertTrue(keys.contains("folkways.mood.reason.scenery"),
                "resident effects panel line names the scenery mood source");

            Mood plain = new Mood();
            plain.step(t, 20, 1000, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                plain.step(t + i * 20L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0);
            }
            helper.assertTrue(plain.value == 60.0D && !plain.reasons.containsKey("scenery"),
                "zero scenery contribution keeps baseline mood");
        } finally {
            SceneryField.clear();
            SceneryMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void configurationIsReloadableAndRejectsInvalidValues(GameTestHelper helper) {
        SceneryMoodSettings.reset();
        try {
            SceneryMoodSettings defaults = SceneryMoodSettings.parse("test",
                JsonParser.parseString("{}").getAsJsonObject());
            helper.assertValueEqual(defaults, SceneryMoodSettings.defaults(),
                "omitted fields keep the conservative defaults");
            SceneryMoodSettings parsed = SceneryMoodSettings.parse("test", JsonParser.parseString(
                "{\"schema_version\":1,\"enabled\":true,\"scope\":\"region\",\"strength\":4.0,"
                    + "\"index_min\":0.25,\"index_max\":0.75}").getAsJsonObject());
            helper.assertTrue(parsed.enabled() && parsed.strength() == 4.0D && parsed.indexMin() == 0.25D
                && parsed.indexMax() == 0.75D && parsed.scope().equals("region"), "valid config parsed");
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
                    SceneryMoodSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid mood config: " + invalid);
            }

            SceneryMoodSettings.reload(manager(Map.of(
                "folkways_test:folkways/scenery/mood.json",
                "{\"schema_version\":1,\"enabled\":true,\"scope\":\"region\",\"strength\":4.0,"
                    + "\"index_min\":0.0,\"index_max\":1.0}",
                "zzz_test:folkways/scenery/mood.json", "{\"schema_version\":1,\"unknown\":1}")));
            helper.assertTrue(SceneryMoodSettings.current().enabled()
                && SceneryMoodSettings.current().strength() == 4.0D, "valid file reloaded");
            helper.assertValueEqual(SceneryMoodSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(SceneryMoodSettings.diagnostics().getFirst().code(),
                "invalid_scenery_mood_config", "diagnostic code");

            SceneryMoodSettings.reload(manager(Map.of()));
            helper.assertValueEqual(SceneryMoodSettings.current(), SceneryMoodSettings.defaults(),
                "reload without a file returns to defaults");
            helper.assertTrue(SceneryMoodSettings.diagnostics().isEmpty(), "no diagnostics after clean reload");
            SceneryMoodSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(SceneryMoodSettings.current(), SceneryMoodSettings.defaults(),
                "bundled mood config is the conservative disabled default");
        } finally {
            SceneryMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void qualitySignalIsReadOnlyAndNeverSavedWithMood(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SceneryField.clear();
        SceneryMoodSettings.reset();
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            SceneryField.register(source("source", 20.0D, level, at, Set.of(THEME_WATER)));
            List<ScenerySource> before = SceneryField.sources();
            double regionBefore = SceneryField.regionValue(level.dimension());
            SceneryQualitySignal signal = SceneryQualitySignal.read(level.dimension(), at);
            helper.assertTrue(signal.localValue() > 0.0D, "signal carries the derived local value");
            helper.assertTrue(signal.regionIndex() == regionBefore, "signal matches the derived region index");
            helper.assertTrue(signal.themes().equals(List.of(THEME_WATER)), "signal exposes theme tags read only");
            helper.assertValueEqual(SceneryField.sources(), before, "reading the signal leaves sources unchanged");
            helper.assertTrue(SceneryField.regionValue(level.dimension()) == regionBefore,
                "reading the signal leaves the cached index unchanged");

            SceneryMoodSettings.set(new SceneryMoodSettings(true, "region", 4.0D, 0.0D, 1.0D));
            Mood mood = new Mood();
            mood.step(1000L, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0,
                SceneryMoodSource.amount(level));
            double value = mood.value;
            int sceneryReason = mood.reasons.getOrDefault("scenery", 0);
            SceneryQualitySignal.read(level.dimension(), at);
            SceneryQualitySignal.region(level.dimension());
            helper.assertTrue(mood.value == value && mood.reasons.getOrDefault("scenery", 0) == sceneryReason,
                "reading the signal changes no mood state");

            CompoundTag saved = mood.save();
            for (String forbidden : List.of("quality", "signal", "scenery", "scenery_quality", "scenery_index")) {
                helper.assertFalse(saved.contains(forbidden), "mood save has no extra field: " + forbidden);
            }
            helper.assertTrue(saved.contains("mood") && saved.contains("leisure") && saved.contains("memories")
                && saved.contains("events") && saved.contains("times") && saved.contains("activities"),
                "mood save keeps the existing persistence shape");
        } finally {
            SceneryField.clear();
            SceneryMoodSettings.reset();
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
