package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureSources;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.scenery.api.SceneryQualitySignal;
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
public final class FacilityMetricMoodGameTests {

    private static final ResourceLocation FARM = id("farm");
    private static final ResourceLocation THEME_WATER = id("theme.water");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityMetricMoodGameTests.class);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("folkways_test", path);
    }

    private static FacilityMetricSource scenerySource(String path, double score, ServerLevel level, BlockPos anchor,
            Set<ResourceLocation> tags) {
        return new FacilityMetricSource(id(path), FARM, tags, FacilityMetric.SCENERY, score, level.dimension(),
            anchor);
    }

    private static void publishRestaurant(ServerLevel level, BlockPos anchor) {
        LeisureFamily family = LeisureFamilies.required(LeisureContent.RESTAURANT);
        // evidence 4 + traits 4 = 8 raw leisure points.
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family,
            Map.of("seats", 3, "kitchen", 1, "lights", 1, "greenery", 1));
        if (evaluation.score(FacilityMetric.LEISURE) != 8.0D) {
            throw new AssertionError("test restaurant expected score 8.0, got "
                + evaluation.score(FacilityMetric.LEISURE));
        }
        if (evaluation.ownScenery() != 4.0D) {
            throw new AssertionError("test restaurant expected own scenery 4.0, got "
                + evaluation.ownScenery());
        }
        LeisureSources.publish(family, UUID.randomUUID(), level.dimension(), anchor, evaluation);
    }

    private static int stepMood(Mood mood, long now, int scenery, int leisureVenue) {
        return mood.step(now, 20, Rest.RESTED, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, scenery, leisureVenue, 0);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void disabledMetricMoodsLeaveMoodUnchanged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FacilityMetricField.clear();
        FacilityMetricMoodSettings.reset();
        // The shipped scenery tier is on, so the disabled path is taken explicitly here.
        FacilityMetricMoodSettings.set(FacilityMetric.SCENERY, FacilityMetricMoodSettings.quiet());
        FacilityMetricMoodSettings.set(FacilityMetric.LEISURE, FacilityMetricMoodSettings.quiet());
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            publishRestaurant(level, anchor);
            helper.assertTrue(FacilityMetricField.regionValue(FacilityMetric.LEISURE, level.dimension()) > 0.0D,
                "leisure data present");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 1
                    && FacilityMetricField.sources(FacilityMetric.SCENERY).getFirst()
                        .score(FacilityMetric.SCENERY) == 4.0D,
                "restaurant scenery traits publish the own scenery value as one SCENERY source");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), 0,
                "disabled leisure mood contributes zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
                "disabled scenery mood contributes zero");

            Mood plain = new Mood();
            Mood called = new Mood();
            for (int i = 0; i < 60; i++) {
                long now = 1000L + i * 20L;
                plain.step(now, 20, Rest.RESTED, 0, 0.0D, false);
                stepMood(called, now, FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY),
                    FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE));
            }
            helper.assertTrue(called.value == plain.value, "disabled metric moods leave mood value unchanged");
            helper.assertTrue(called.situations.equals(plain.situations),
                "disabled metric moods leave situations unchanged");
            helper.assertTrue(called.reasons.equals(plain.reasons), "disabled metric moods leave reasons unchanged");
            helper.assertFalse(called.reasons.containsKey("scenery"), "disabled mood has no scenery reason");
            helper.assertFalse(called.reasons.containsKey("leisure_venue"),
                "disabled mood has no leisure_venue reason");

            FacilityMetricField.clear();
            FacilityMetricMoodSettings.set(FacilityMetric.SCENERY,
                new FacilityMetricMoodSettings(true, "region", 4.0D, 0.0D, 1.0D));
            FacilityMetricMoodSettings.set(FacilityMetric.LEISURE,
                new FacilityMetricMoodSettings(true, "region", 100.0D, 0.0D, 1.0D));
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
                "no scenery data means zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), 0,
                "no leisure data means zero");
            Mood withoutData = new Mood();
            stepMood(withoutData, 1000L, 0, 0);
            helper.assertFalse(withoutData.reasons.containsKey("scenery"),
                "no scenery source does not add a reason");
            helper.assertFalse(withoutData.reasons.containsKey("leisure_venue"),
                "no leisure source does not add a reason");
        } finally {
            FacilityMetricField.clear();
            FacilityMetricMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void enabledSceneryMoodIsMildPositiveAndTunable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FacilityMetricField.clear();
        FacilityMetricMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos elsewhere = helper.absolutePos(new BlockPos(9, 2, 9));
        try {
            FacilityMetricField.register(scenerySource("source", 20.0D, level, anchor, Set.of()));
            double region = FacilityMetricField.regionValue(FacilityMetric.SCENERY, level.dimension());
            helper.assertTrue(region > 0.0D && region <= 1.0D, "region index present and normalized");
            double nearby = FacilityMetricField.localValue(FacilityMetric.SCENERY, level.dimension(), elsewhere);
            helper.assertTrue(nearby > 0.0D && nearby < region,
                "the shipped local radius reaches a resident position nearby without ever being the mood input: "
                    + nearby + " vs " + region);

            FacilityMetricMoodSettings strong = new FacilityMetricMoodSettings(true, "region", 10.0D, 0.0D, 1.0D);
            FacilityMetricMoodSettings weak = new FacilityMetricMoodSettings(true, "region", 5.0D, 0.0D, 1.0D);
            int strongAmount = FacilityMetricMoodSource.amount(region, strong);
            int weakAmount = FacilityMetricMoodSource.amount(region, weak);
            helper.assertTrue(strongAmount > 0, "enabled scenery source is positive with scenery data");
            helper.assertTrue(strongAmount <= 10, "scenery source is bounded by configured strength");
            helper.assertTrue(weakAmount < strongAmount, "weaker strength lowers the scenery contribution");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(region, FacilityMetricMoodSettings.quiet()), 0,
                "the quiet tier yields zero");
            FacilityMetricMoodSettings shipped = FacilityMetricMoodSettings.defaults(FacilityMetric.SCENERY);
            helper.assertTrue(shipped.enabled() && shipped.strength() > 0.0D,
                "the shipped scenery tier is enabled at a non-zero strength: " + shipped);
            helper.assertTrue(FacilityMetricMoodSource.amount(region, shipped) > 0,
                "the shipped scenery tier already turns this region index into mood points");
            FacilityMetricMoodSettings leisureTier = FacilityMetricMoodSettings.defaults(FacilityMetric.LEISURE);
            helper.assertTrue(leisureTier.enabled() && leisureTier.strength() > 0.0D,
                "the shipped life tier turns the leisure venue source on at a small strength: " + leisureTier);
            helper.assertTrue(leisureTier.strength() < shipped.strength(),
                "the leisure venue source stays the milder of the two: " + leisureTier + " vs " + shipped);
            helper.assertValueEqual(FacilityMetricMoodSource.amount(region,
                new FacilityMetricMoodSettings(true, "region", 0.0D, 0.0D, 1.0D)), 0, "zero strength yields zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(0.0D, strong), 0, "zero index yields zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(0.25D,
                new FacilityMetricMoodSettings(true, "region", 4.0D, 0.5D, 1.0D)), 0,
                "index below the configured interval yields zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(1.0D,
                new FacilityMetricMoodSettings(true, "region", 4.0D, 0.5D, 1.0D)), 4,
                "index at the top of the interval yields full strength");

            FacilityMetricMoodSettings.set(FacilityMetric.SCENERY, strong);
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), strongAmount,
                "live source reads the cached region index rather than the local value");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), 0,
                "enabling scenery mood leaves leisure mood off");

            Mood mood = new Mood();
            long t = 5000L;
            mood.step(t, 20, Rest.RESTED, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                stepMood(mood, t + i * 20L,
                    FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0);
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
            plain.step(t, 20, Rest.RESTED, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                stepMood(plain, t + i * 20L, 0, 0);
            }
            helper.assertTrue(plain.value == 60.0D && !plain.reasons.containsKey("scenery"),
                "zero scenery contribution keeps baseline mood");
        } finally {
            FacilityMetricField.clear();
            FacilityMetricMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void enabledLeisureMoodIsMildPositiveAndTunable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FacilityMetricField.clear();
        FacilityMetricMoodSettings.reset();
        // Only the leisure mood is under test here, so the shipped scenery tier is switched off explicitly.
        FacilityMetricMoodSettings.set(FacilityMetric.SCENERY, FacilityMetricMoodSettings.quiet());
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            publishRestaurant(level, anchor);
            double region = FacilityMetricField.regionValue(FacilityMetric.LEISURE, level.dimension());
            helper.assertTrue(region > 0.0D && region <= 1.0D, "region leisure index present and normalized");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 1
                    && FacilityMetricField.sources(FacilityMetric.SCENERY).getFirst()
                        .score(FacilityMetric.SCENERY) == 4.0D,
                "restaurant scenery traits publish one SCENERY source beside the leisure source");

            FacilityMetricMoodSettings strong = new FacilityMetricMoodSettings(true, "region", 100.0D, 0.0D, 1.0D);
            FacilityMetricMoodSettings weak = new FacilityMetricMoodSettings(true, "region", 50.0D, 0.0D, 1.0D);
            int strongAmount = FacilityMetricMoodSource.amount(region, strong);
            int weakAmount = FacilityMetricMoodSource.amount(region, weak);
            helper.assertValueEqual(strongAmount, 8, "strong leisure mood scales the 0.08 region index");
            helper.assertTrue(weakAmount > 0 && weakAmount < strongAmount,
                "weaker strength lowers the leisure mood contribution: " + weakAmount + " vs " + strongAmount);
            helper.assertValueEqual(FacilityMetricMoodSource.amount(region, FacilityMetricMoodSettings.quiet()), 0,
                "the quiet tier yields zero");
            FacilityMetricMoodSettings leisureTier = FacilityMetricMoodSettings.defaults(FacilityMetric.LEISURE);
            helper.assertTrue(leisureTier.enabled() && leisureTier.strength() > 0.0D
                    && FacilityMetricMoodSource.amount(region, leisureTier) > 0,
                "the shipped life tier already turns this leisure region index into mood points: " + leisureTier);
            helper.assertValueEqual(FacilityMetricMoodSource.amount(region,
                new FacilityMetricMoodSettings(true, "region", 0.0D, 0.0D, 1.0D)), 0, "zero strength yields zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(0.0D, strong), 0, "zero index yields zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(0.02D,
                new FacilityMetricMoodSettings(true, "region", 100.0D, 0.5D, 1.0D)), 0,
                "index below the configured interval yields zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(1.0D,
                new FacilityMetricMoodSettings(true, "region", 4.0D, 0.5D, 1.0D)), 4,
                "index at the top of the interval yields full strength");

            FacilityMetricMoodSettings.set(FacilityMetric.LEISURE, strong);
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), strongAmount,
                "live source reads the cached region index rather than a local value");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
                "enabling leisure mood leaves scenery mood off");

            Mood mood = new Mood();
            long t = 5000L;
            mood.step(t, 20, Rest.RESTED, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                stepMood(mood, t + i * 20L, 0,
                    FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE));
            }
            helper.assertValueEqual(mood.reasons.getOrDefault("leisure_venue", 0), strongAmount,
                "leisure_venue reason is positive and appears once");
            helper.assertTrue(mood.value > 60.0D, "mild positive leisure source lifts mood above baseline");
            helper.assertTrue(mood.value <= 60.0D + strongAmount, "mood stays bounded by the leisure source");
            helper.assertTrue(mood.situations.stream().anyMatch(part -> part.id().equals("leisure_venue")
                    && part.amount() == strongAmount && part.key().equals("folkways.mood.reason.leisure_venue")),
                "leisure_venue situation carries its panel translation key");
            Mood plainLeisure = new Mood();
            stepMood(plainLeisure, 1000L, 0, 0);
            helper.assertValueEqual(mood.reasons.getOrDefault("leisure", 0),
                plainLeisure.reasons.getOrDefault("leisure", 0),
                "leisure venue mood never disturbs the resident personal leisure reason");

            List<String> keys = new ArrayList<>();
            for (Component component : EffectLines.components(Effects.NONE, mood)) {
                collectKeys(component, keys);
            }
            helper.assertTrue(keys.contains("folkways.mood.reason.leisure_venue"),
                "resident effects panel line names the leisure venue mood source: " + keys);

            Mood plain = new Mood();
            plain.step(t, 20, Rest.RESTED, 0, 0.0D, false);
            for (int i = 1; i <= 120; i++) {
                stepMood(plain, t + i * 20L, 0, 0);
            }
            helper.assertTrue(plain.value == 60.0D && !plain.reasons.containsKey("leisure_venue"),
                "zero leisure contribution keeps baseline mood");
        } finally {
            FacilityMetricField.clear();
            FacilityMetricMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void metricMoodsAreIndependentlySwitchedAndKeepSeparateReasons(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FacilityMetricField.clear();
        FacilityMetricMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            publishRestaurant(level, anchor);
            FacilityMetricField.register(scenerySource("scenery", 20.0D, level, anchor, Set.of(THEME_WATER)));
            FacilityMetricMoodSettings scenery =
                new FacilityMetricMoodSettings(true, "region", 10.0D, 0.0D, 1.0D);
            FacilityMetricMoodSettings leisure =
                new FacilityMetricMoodSettings(true, "region", 100.0D, 0.0D, 1.0D);
            FacilityMetricMoodSettings.set(FacilityMetric.SCENERY, scenery);
            FacilityMetricMoodSettings.set(FacilityMetric.LEISURE, leisure);
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY), scenery,
                "scenery tuning is stored independently");
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.LEISURE), leisure,
                "leisure tuning is stored independently");
            helper.assertTrue(FacilityMetricMoodSource.reason(FacilityMetric.SCENERY).equals("scenery"),
                "scenery keeps its own reason id");
            helper.assertTrue(FacilityMetricMoodSource.reason(FacilityMetric.LEISURE).equals("leisure_venue"),
                "leisure keeps its own reason id and never reuses scenery or personal leisure");

            int sceneryAmount = FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY);
            int leisureAmount = FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE);
            helper.assertTrue(sceneryAmount > 0 && leisureAmount > 0, "both metrics contribute when enabled");
            helper.assertTrue(sceneryAmount != leisureAmount,
                "independent strengths keep the two reasons distinguishable");

            Mood both = new Mood();
            stepMood(both, 1000L, sceneryAmount, leisureAmount);
            helper.assertValueEqual(both.reasons.getOrDefault("scenery", 0), sceneryAmount,
                "scenery reason carries only the scenery metric");
            helper.assertValueEqual(both.reasons.getOrDefault("leisure_venue", 0), leisureAmount,
                "leisure_venue reason carries only the leisure metric");
            helper.assertTrue(both.situations.stream().anyMatch(part -> part.id().equals("scenery"))
                && both.situations.stream().anyMatch(part -> part.id().equals("leisure_venue")),
                "the two reasons stay separate mood situations");

            Mood onlyScenery = new Mood();
            stepMood(onlyScenery, 1000L, sceneryAmount, 0);
            helper.assertTrue(onlyScenery.reasons.containsKey("scenery")
                && !onlyScenery.reasons.containsKey("leisure_venue"),
                "scenery-only step adds no leisure_venue reason");
            Mood onlyLeisure = new Mood();
            stepMood(onlyLeisure, 1000L, 0, leisureAmount);
            helper.assertTrue(onlyLeisure.reasons.containsKey("leisure_venue")
                && !onlyLeisure.reasons.containsKey("scenery"),
                "leisure-only step adds no scenery reason");

            FacilityMetricMoodSettings.set(FacilityMetric.LEISURE, FacilityMetricMoodSettings.quiet());
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), 0,
                "disabling leisure leaves only leisure at zero");
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), sceneryAmount,
                "disabling leisure leaves scenery amount unchanged");
            FacilityMetricMoodSettings.set(FacilityMetric.SCENERY, FacilityMetricMoodSettings.quiet());
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
                "disabling scenery leaves scenery at zero");
        } finally {
            FacilityMetricField.clear();
            FacilityMetricMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void configurationIsReloadableAndRejectsInvalidValues(GameTestHelper helper) {
        FacilityMetricMoodSettings.reset();
        try {
            FacilityMetricMoodSettings sceneryDefaults = FacilityMetricMoodSettings.parse("test",
                JsonParser.parseString("{}").getAsJsonObject(), FacilityMetric.SCENERY);
            helper.assertValueEqual(sceneryDefaults, FacilityMetricMoodSettings.defaults(FacilityMetric.SCENERY),
                "omitted fields keep the shipped scenery tier");
            helper.assertTrue(sceneryDefaults.enabled() && sceneryDefaults.strength() == 5.0D,
                "the shipped scenery tier is enabled at the low strength: " + sceneryDefaults);
            helper.assertValueEqual(FacilityMetricMoodSettings.parse("test",
                JsonParser.parseString("{}").getAsJsonObject(), FacilityMetric.LEISURE),
                FacilityMetricMoodSettings.defaults(FacilityMetric.LEISURE),
                "omitted fields keep the leisure tier of the chosen experience tier");
            FacilityMetricMoodSettings parsed = FacilityMetricMoodSettings.parse("test", JsonParser.parseString(
                "{\"schema_version\":1,\"enabled\":true,\"scope\":\"region\",\"strength\":4.0,"
                    + "\"index_min\":0.25,\"index_max\":0.75}").getAsJsonObject(), FacilityMetric.SCENERY);
            helper.assertTrue(parsed.enabled() && parsed.strength() == 4.0D && parsed.indexMin() == 0.25D
                && parsed.indexMax() == 0.75D && parsed.scope().equals("region"), "valid metric mood config parsed");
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
                    FacilityMetricMoodSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject(),
                        FacilityMetric.SCENERY);
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid metric mood config: " + invalid);
            }

            FacilityMetricMoodSettings.reload(manager(Map.of(
                "folkways_test:folkways/metric/mood.json",
                "{\"schema_version\":1,\"leisure\":{\"enabled\":true,\"scope\":\"region\",\"strength\":4.0,"
                    + "\"index_min\":0.0,\"index_max\":1.0},"
                    + "\"scenery\":{\"enabled\":true,\"scope\":\"region\",\"strength\":6.0,"
                    + "\"index_min\":0.0,\"index_max\":1.0}}",
                "zzz_test:folkways/metric/mood.json", "{\"schema_version\":1,\"unknown\":1}")));
            helper.assertTrue(FacilityMetricMoodSettings.current(FacilityMetric.LEISURE).enabled()
                && FacilityMetricMoodSettings.current(FacilityMetric.LEISURE).strength() == 4.0D,
                "valid leisure section reloaded");
            helper.assertTrue(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY).enabled()
                && FacilityMetricMoodSettings.current(FacilityMetric.SCENERY).strength() == 6.0D,
                "valid scenery section reloaded independently");
            helper.assertValueEqual(FacilityMetricMoodSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(FacilityMetricMoodSettings.diagnostics().getFirst().code(),
                "invalid_metric_mood_config", "diagnostic code");

            FacilityMetricMoodSettings.reload(manager(Map.of(
                "folkways_test:folkways/metric/mood.json",
                "{\"schema_version\":1,\"scenery\":{\"enabled\":true,\"strength\":3.0}}")));
            helper.assertTrue(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY).enabled(),
                "partial root enables the present metric");
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.LEISURE),
                FacilityMetricMoodSettings.defaults(FacilityMetric.LEISURE),
                "an omitted leisure section follows the chosen experience tier");
            helper.assertTrue(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY).strength() == 3.0D,
                "a partial scenery section keeps the strength it names");

            FacilityMetricMoodSettings.reload(manager(Map.of(
                "folkways_test:folkways/metric/mood.json",
                "{\"schema_version\":1,\"leisure\":{\"scope\":\"local\"}}")));
            helper.assertValueEqual(FacilityMetricMoodSettings.diagnostics().getFirst().code(),
                "invalid_metric_mood_config", "invalid metric section is reported and skipped");
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.LEISURE),
                FacilityMetricMoodSettings.defaults(FacilityMetric.LEISURE),
                "invalid root leaves the shipped tiers active");

            FacilityMetricMoodSettings.reload(manager(Map.of()));
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.LEISURE),
                FacilityMetricMoodSettings.defaults(FacilityMetric.LEISURE),
                "reload without a file returns leisure to its shipped tier");
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY),
                FacilityMetricMoodSettings.defaults(FacilityMetric.SCENERY),
                "reload without a file returns scenery to its shipped tier");
            helper.assertTrue(FacilityMetricMoodSettings.diagnostics().isEmpty(),
                "no diagnostics after clean metric mood reload");
            FacilityMetricMoodSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.LEISURE),
                FacilityMetricMoodSettings.defaults(FacilityMetric.LEISURE),
                "bundled metric mood config names no tier field and follows the life tier");
            helper.assertValueEqual(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY),
                FacilityMetricMoodSettings.defaults(FacilityMetric.SCENERY),
                "bundled metric mood config ships the low scenery tier");
            helper.assertTrue(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY).enabled()
                    && FacilityMetricMoodSettings.current(FacilityMetric.SCENERY).strength() > 0.0D,
                "the bundled config enables the scenery mood source at a non-zero strength");
            helper.assertTrue(FacilityMetricMoodSettings.diagnostics().isEmpty(),
                "bundled metric mood config reloads cleanly");
        } finally {
            FacilityMetricMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void sceneryQualitySignalIsReadOnlyAndNeverSavedWithMood(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FacilityMetricField.clear();
        FacilityMetricMoodSettings.reset();
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            FacilityMetricField.register(scenerySource("source", 20.0D, level, at, Set.of(THEME_WATER)));
            List<FacilityMetricSource> before = FacilityMetricField.sources(FacilityMetric.SCENERY);
            double regionBefore = FacilityMetricField.regionValue(FacilityMetric.SCENERY, level.dimension());
            double localBefore = FacilityMetricField.localValue(FacilityMetric.SCENERY, level.dimension(), at);
            SceneryQualitySignal signal = SceneryQualitySignal.read(level.dimension(), at);
            helper.assertTrue(signal.localValue() > 0.0D, "signal carries the derived local value");
            helper.assertTrue(signal.regionIndex() == regionBefore, "signal matches the derived region index");
            helper.assertTrue(signal.themes().equals(List.of(THEME_WATER)), "signal exposes theme tags read only");
            helper.assertValueEqual(FacilityMetricField.sources(FacilityMetric.SCENERY), before,
                "reading the signal leaves sources unchanged");
            helper.assertTrue(FacilityMetricField.regionValue(FacilityMetric.SCENERY, level.dimension())
                == regionBefore, "reading the signal leaves the cached index unchanged");

            publishRestaurant(level, at);
            SceneryQualitySignal afterLeisure = SceneryQualitySignal.read(level.dimension(), at);
            helper.assertTrue(afterLeisure.localValue() == localBefore,
                "with local_top_n 1 the stronger source keeps the default local signal unchanged");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 2
                    && FacilityMetricField.sources(FacilityMetric.SCENERY).stream()
                        .anyMatch(source -> source.family().equals(LeisureContent.RESTAURANT)
                            && source.score(FacilityMetric.SCENERY) == 4.0D),
                "the restaurant's own scenery joins the SCENERY sources at the same anchor");
            helper.assertTrue(afterLeisure.regionIndex() > regionBefore,
                "a leisure facility's own scenery raises the regional scenery index");
            helper.assertTrue(afterLeisure.themes().equals(List.of(THEME_WATER,
                    ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "dining"))),
                "a leisure scenery source carries its family tag as a theme: " + afterLeisure.themes());

            FacilityMetricMoodSettings.set(FacilityMetric.SCENERY,
                new FacilityMetricMoodSettings(true, "region", 4.0D, 0.0D, 1.0D));
            Mood mood = new Mood();
            stepMood(mood, 1000L, FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0);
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
            FacilityMetricField.clear();
            FacilityMetricMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void metricMoodAddsNoPersistenceFieldAndKeepsSourceOwnership(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FacilityMetricField.clear();
        FacilityMetricMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            publishRestaurant(level, anchor);
            FacilityMetricMoodSettings.set(FacilityMetric.LEISURE,
                new FacilityMetricMoodSettings(true, "region", 100.0D, 0.0D, 1.0D));
            Mood mood = new Mood();
            stepMood(mood, 1000L, 0, FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE));
            double value = mood.value;
            int reason = mood.reasons.getOrDefault("leisure_venue", 0);
            helper.assertTrue(reason > 0, "enabled leisure mood adds its positive reason");
            for (String forbidden : List.of("leisure_venue", "leisure_display", "leisure_index",
                    "leisure_mood", "leisure_venue_index", "scenery_display", "scenery_index")) {
                helper.assertFalse(mood.save().contains(forbidden), "mood save has no extra field: " + forbidden);
            }
            CompoundTag saved = mood.save();
            helper.assertTrue(saved.getAllKeys().size() == 6,
                "mood save keeps the existing persistence shape: " + saved.getAllKeys());
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 1
                    && FacilityMetricField.sources(FacilityMetric.SCENERY).getFirst()
                        .score(FacilityMetric.SCENERY) == 4.0D
                    && Math.abs(FacilityMetricField.localDisplay(FacilityMetric.SCENERY, level.dimension(), anchor)
                        - 4.0D) < 1.0E-9D,
                "leisure venue publication contributes its own scenery value to the SCENERY metric");
            helper.assertTrue(FacilityMetricField.localDisplay(FacilityMetric.LEISURE, level.dimension(), anchor)
                > 0.0D, "leisure venue publication contributes to the leisure metric");
            helper.assertTrue(mood.value == value && mood.reasons.getOrDefault("leisure_venue", 0) == reason,
                "reading mood state does not change it");
        } finally {
            FacilityMetricField.clear();
            FacilityMetricMoodSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void shippedSceneryTierMovesMoodWithTheRegionIndexAndTurnsOffCleanly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FacilityMetricField.clear();
        FacilityMetricMoodSettings.reset();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        try {
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
                "no scenery source means the shipped tier contributes nothing");

            FacilityMetricField.register(scenerySource("source", 4.0D, level, anchor, Set.of()));
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 2,
                "one 4 point source moves the shipped tier by two mood points");
            FacilityMetricField.register(scenerySource("source", 8.0D, level, anchor, Set.of()));
            int doubled = FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY);
            helper.assertValueEqual(doubled, 4, "doubling the regional scenery doubles the shipped contribution");
            FacilityMetricField.register(scenerySource("source", 40.0D, level, anchor, Set.of()));
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 5,
                "the shipped tier stays bounded by its own strength");

            Mood lifted = new Mood();
            stepMood(lifted, 1000L, doubled, 0);
            helper.assertValueEqual(lifted.reasons.getOrDefault("scenery", 0), doubled,
                "the shipped tier adds its own scenery reason");

            FacilityMetricMoodSettings.set(FacilityMetric.SCENERY, FacilityMetricMoodSettings.quiet());
            helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
                "turning the shipped tier off returns it to zero");
            Mood quiet = new Mood();
            stepMood(quiet, 1000L, FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0);
            helper.assertFalse(quiet.reasons.containsKey("scenery"),
                "the turned off tier leaves no scenery reason behind");
        } finally {
            FacilityMetricField.clear();
            FacilityMetricMoodSettings.reset();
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
