package io.github.izakyl.folkways.vanilla.scenery;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.front.api.FacilitySceneryLine;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.core.scenery.api.FacilitySceneryValue;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.output.FacilityCardSummary;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W77: every production facility panel shows one compact scenery line, and its value is the very own scenery
 * value the unified SCENERY metric publishes. A zero shows as 0, a facility that cannot be read shows the dash,
 * the panel keeps no second scenery value and no breakdown, and the listed sources add up to the total.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FacilitySceneryPanelGameTests {

    private static final Set<String> FARM_MECHANISMS = Set.of("M01", "M03", "M16", "M21");
    private static final Set<String> PASTURE_MECHANISMS =
        Set.of("M01", "M04", "M05", "M06", "M07", "M08", "M16", "M21");
    private static final Set<String> FORESTRY_MECHANISMS =
        Set.of("M01", "M09", "M10", "M11", "M12", "M16", "M17", "M21");
    private static final Set<String> MINE_MECHANISMS = Set.of("M13", "M14", "M15", "M16", "M21");
    private static final Set<String> FISH_MECHANISMS = Set.of("M14", "M16", "M21");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilitySceneryPanelGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void everyFamilyPanelShowsTheValueItsUnifiedPublishRegisters(GameTestHelper helper) {
        FacilityMetricField.clear();
        try {
            ServerLevel level = helper.getLevel();
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            List<BlockPos> cells = List.of(origin, origin.offset(2, 0, 0));

            assertPanelMatchesPublish(helper, level, cells, FarmingContent.PLOT, farm(), false);
            assertPanelMatchesPublish(helper, level, cells, PastureContent.PASTURE, pasture(), false);
            assertPanelMatchesPublish(helper, level, cells, MineContent.ID, mine(), false);
            assertPanelMatchesPublish(helper, level, cells, ForestryContent.FORESTRY, forestry(), true);
            assertPanelMatchesPublish(helper, level, cells, FishingContent.FISHERY, fish(), true);
        } finally {
            FacilityMetricField.clear();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void zeroShowsZeroAndAnUnreadableFacilityShowsTheDash(GameTestHelper helper) {
        FacilityMetricField.clear();
        try {
            ServerLevel level = helper.getLevel();
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            List<BlockPos> cells = List.of(origin, origin.offset(2, 0, 0));
            BuildingProfile profile = BuildingProfiles.required(FarmingContent.PLOT);
            BuildingEvaluation bare = BuildingEvaluator.evaluate(profile,
                BuildingInput.builder(0).self(BuildingMetrics.builder().build()).build());

            FacilitySceneryValue.Reading own = FacilitySceneryValue.of(bare);
            helper.assertTrue(own.total() == 0.0D && own.sum() == 0.0D && own.sources().isEmpty(),
                "a facility without scenery reads zero and lists no source: " + own);
            helper.assertValueEqual("0.0",
                argument(FacilityCardSummary.sceneryLine(profile, bare, level, cells), FacilitySceneryLine.KEY),
                "a zero value shows as 0.0 rather than as the dash");
            helper.assertTrue(FacilityScenerySources.publish(FarmingContent.PLOT, UUID.randomUUID(),
                    level.dimension(), cells, bare) == null,
                "a zero value publishes no SCENERY source");

            Line unreadable = FacilityCardSummary.unreadableSceneryLine();
            helper.assertValueEqual(FacilitySceneryLine.UNKNOWN, argument(unreadable, FacilitySceneryLine.KEY),
                "a facility that cannot be read shows the dash");
            helper.assertTrue(FacilityCardSummary.unreadableSceneryDetail().scenery().isEmpty(),
                "an unreadable facility detail carries no own value");
        } finally {
            FacilityMetricField.clear();
        }
        helper.succeed();
    }

    private static void assertPanelMatchesPublish(GameTestHelper helper, ServerLevel level, List<BlockPos> cells,
            ResourceLocation family, BuildingEvaluation evaluation, boolean beyondBeauty) {
        BuildingProfile profile = BuildingProfiles.required(family);
        FacilitySceneryValue.Reading own = FacilitySceneryValue.of(evaluation);
        Line panel = FacilityCardSummary.sceneryLine(profile, evaluation, level, cells);
        FacilityMetricSource published = FacilityScenerySources.publish(family, UUID.randomUUID(),
            level.dimension(), cells, evaluation);

        helper.assertTrue(published != null, family + " publishes one SCENERY source");
        assertClose(helper, published.score(FacilityMetric.SCENERY), own.total(),
            family + " publishes the value the breakdown totals");
        helper.assertValueEqual(format(published.score(FacilityMetric.SCENERY)),
            argument(panel, FacilitySceneryLine.KEY),
            family + " panel line shows the published value");
        helper.assertTrue(own.total() == own.sum(),
            family + " source parts add up to the total (" + own.sum() + " vs " + own.total() + ")");
        helper.assertTrue(!own.sources().isEmpty(), family + " lists its scenery sources");
        if (beyondBeauty) {
            helper.assertTrue(own.sources().stream()
                    .anyMatch(source -> !evaluation.activeBeauty().contains(source.id())),
                family + " counts a node or craft scenery source beyond the beauty entries: " + own.sources());
        }

        List<Line> raw = new ArrayList<>();
        FacilityCardSummary.append(raw, profile, evaluation);
        List<String> rawKeys = keys(raw);
        helper.assertTrue(rawKeys.contains(FacilitySceneryLine.KEY)
                && rawKeys.contains(FacilitySceneryLine.SOURCES_KEY),
            family + " raw card carries the value and its breakdown: " + rawKeys);

        List<Line> kept = new ArrayList<>(FacilityPanel.keep(raw,
            key -> FacilityPanel.cardKey("folkways.farm", key)));
        kept.add(panel);
        List<String> panelKeys = keys(kept);
        helper.assertTrue(panelKeys.stream().filter(FacilitySceneryLine.KEY::equals).count() == 1,
            family + " panel shows exactly one scenery line: " + panelKeys);
        helper.assertTrue(panelKeys.stream().noneMatch(FacilitySceneryLine.SOURCES_KEY::equals),
            family + " panel keeps no source breakdown: " + panelKeys);
    }

    private static BuildingEvaluation evaluate(ResourceLocation profileId, int grade, Set<String> mechanisms,
            BuildingMetrics metrics) {
        BuildingInput input = BuildingInput.builder(grade).self(metrics).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(BuildingProfiles.required(profileId), input);
    }

    private static BuildingEvaluation farm() {
        return evaluate(FarmingContent.PLOT, 1, FARM_MECHANISMS, BuildingMetrics.builder()
            .metric("sheltered_cells", 1)
            .metric("workstations", 1)
            .metric("containers", 1)
            .metric("signs_or_lamps", 1)
            .metric("border_deco_kinds", 2)
            .metric("border_deco_run", 2)
            .build());
    }

    private static BuildingEvaluation pasture() {
        return evaluate(PastureContent.PASTURE, 1, PASTURE_MECHANISMS, BuildingMetrics.builder()
            .metric("sheltered_cells", 1)
            .metric("workstations", 1)
            .metric("signs_or_lamps", 1)
            .build());
    }

    private static BuildingEvaluation mine() {
        return evaluate(MineContent.ID, 1, MINE_MECHANISMS, BuildingMetrics.builder()
            .metric("roofed_cells", 1)
            .metric("workstations", 1)
            .metric("signs_or_lamps", 1)
            .build());
    }

    private static BuildingEvaluation forestry() {
        return evaluate(ForestryContent.FORESTRY, 1, FORESTRY_MECHANISMS, BuildingMetrics.builder()
            .metric("intensity_ratio", 0.25D)
            .metric("tree_count", 1)
            .metric("species_kinds", 3)
            .metric("species_min_count", 1)
            .metric("canopy_layers", 2)
            .metric("understory_kinds", 2)
            .metric("light_gap_cells", 1)
            .metric("trail_run", 4)
            .metric("trail_amenities", 1)
            .build());
    }

    private static BuildingEvaluation fish() {
        return evaluate(FishingContent.FISHERY, 1, FISH_MECHANISMS, BuildingMetrics.builder()
            .metric("spots", 0)
            .metric("processing_marks", 0)
            .metric("seat_blocks", 1)
            .metric("decoration_kinds", 2)
            .metric("water_cells", 1)
            .metric("water_openness", 0.5D)
            .metric("roofed_cells", 1)
            .metric("lamp_blocks", 1)
            .build());
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static void assertClose(GameTestHelper helper, double expected, double actual, String message) {
        helper.assertTrue(Math.abs(expected - actual) <= 1.0E-9D,
            message + " (expected " + expected + ", got " + actual + ")");
    }

    private static List<String> keys(List<Line> lines) {
        List<String> keys = new ArrayList<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys);
            }
        }
        return keys;
    }

    private static void walk(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys);
        }
    }

    private static String argument(Line line, String key) {
        return line instanceof Line.Text text ? argument(text.component(), key) : null;
    }

    private static String argument(Component component, String key) {
        if (component.getContents() instanceof TranslatableContents translated) {
            if (translated.getKey().equals(key) && translated.getArgs().length > 0) {
                return String.valueOf(translated.getArgs()[0]);
            }
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    String found = argument(child, key);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            String found = argument(sibling, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
