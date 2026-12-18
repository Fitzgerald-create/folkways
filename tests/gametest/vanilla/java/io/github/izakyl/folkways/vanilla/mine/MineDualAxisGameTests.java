package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.output.api.OutputBatch;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class MineDualAxisGameTests {

    private static final ResourceLocation CONFLICT_PROFILE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w29_style_conflict");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(MineDualAxisGameTests.class);
    }

    private static void clearArea(ServerLevel level, BlockPos origin, int radiusX, int radiusZ, int height) {
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-radiusX, 0, -radiusZ),
                origin.offset(radiusX, 0, radiusZ))) {
            level.setBlockAndUpdate(floor.below(), Blocks.STONE.defaultBlockState());
            for (int dy = 0; dy <= height; dy++) {
                level.setBlockAndUpdate(floor.above(dy), Blocks.AIR.defaultBlockState());
            }
        }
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

    private static List<String> keys(List<Line> lines) {
        List<String> keys = new ArrayList<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys);
            }
        }
        return keys;
    }

    private static ZoneView viewOf(ColonyFront front, ServerLevel level, UUID zone) {
        return front.zonesIn(level).stream().filter(found -> found.id().equals(zone)).findFirst().orElseThrow();
    }

    private static BuildingMetrics.Builder base(double woodRatio, double mechanicalRatio, double skyExposure) {
        return BuildingMetrics.builder()
            .metric("wood_ratio", woodRatio, 10)
            .metric("mechanical_ratio", mechanicalRatio, 10)
            .metric("sky_exposure_ratio", skyExposure, 10)
            .metric("mine_cells", 10, 10);
    }

    private static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics metrics, int grade,
            Collection<String> mechanisms) {
        return MineStyles.evaluate(profile, metrics, grade, mechanisms);
    }

    private static boolean hasContribution(BuildingEvaluation evaluation, String source, ResourceLocation stat) {
        return evaluation.contributions().stream().anyMatch(contribution ->
            contribution.sourceId().equals(source) && contribution.effect().stat().equals(stat));
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void styleAndModeAxesAreIndependentAtThresholds(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(MineContent.PROFILE);
        helper.assertTrue(BuildingProfiles.staticConflicts(profile).isEmpty(),
            "the mine profile has no static root conflicts: " + BuildingProfiles.staticConflicts(profile));

        // Style axis boundaries: wood at wood 60% / mechanical 20%, mechanical at mechanical 60% / wood 40%.
        BuildingEvaluation woodEdge = evaluate(profile, base(0.60D, 0.20D, 0.50D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(woodEdge.style().status(), BuildingEvaluation.AxisStatus.MATCHED,
            "the wood ratio boundary matches the wood style");
        helper.assertValueEqual(woodEdge.style().matched().orElseThrow(), "wood", "wood style is matched");
        helper.assertValueEqual(woodEdge.mode().orElseThrow().status(),
            BuildingEvaluation.AxisStatus.UNDETERMINED, "50% sky exposure leaves the mode undetermined");
        helper.assertTrue(hasContribution(woodEdge, "wood", FacilityEffectKeys.HIGH_TIER_CHANCE),
            "the wood root raises the high-tier chance: " + woodEdge.contributions());
        helper.assertTrue(woodEdge.contributions().stream().noneMatch(contribution ->
                contribution.effect().stat().equals(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT)),
            "the wood root does not raise the primary count: " + woodEdge.contributions());
        helper.assertTrue(woodEdge.contributions().stream().noneMatch(contribution ->
                contribution.layer() == BuildingEvaluation.Layer.MODE),
            "a matched mode root contributes no numeric effect: " + woodEdge.contributions());

        BuildingEvaluation woodJustBelow = evaluate(profile, base(0.59D, 0.10D, 0.50D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(woodJustBelow.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "one percent below the wood threshold is undetermined");
        BuildingEvaluation woodMechTooHigh = evaluate(profile, base(0.80D, 0.21D, 0.50D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(woodMechTooHigh.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "wood with too much machinery is undetermined");

        BuildingEvaluation mechEdge = evaluate(profile, base(0.40D, 0.60D, 0.50D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(mechEdge.style().status(), BuildingEvaluation.AxisStatus.MATCHED,
            "the mechanical ratio boundary matches the mechanical style");
        helper.assertValueEqual(mechEdge.style().matched().orElseThrow(), "mechanical",
            "mechanical style is matched");
        helper.assertTrue(hasContribution(mechEdge, "mechanical", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "the mechanical root raises the primary count: " + mechEdge.contributions());
        helper.assertTrue(mechEdge.contributions().stream().noneMatch(contribution ->
                contribution.effect().stat().equals(FacilityEffectKeys.HIGH_TIER_CHANCE)),
            "the mechanical root does not raise the high-tier chance: " + mechEdge.contributions());

        BuildingEvaluation mechWoodTooHigh = evaluate(profile, base(0.41D, 0.80D, 0.50D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(mechWoodTooHigh.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "mechanical with too much timber is undetermined");
        BuildingEvaluation mixed = evaluate(profile, base(0.50D, 0.50D, 0.50D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(mixed.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "the middle band stays undetermined rather than conflicting");
        BuildingEvaluation bothHigh = evaluate(profile, base(0.80D, 0.80D, 0.50D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(bothHigh.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "both high stays undetermined because the limits are mutually exclusive");
        helper.assertValueEqual(mixed.mode().orElseThrow().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "the mode axis is evaluated independently while the style is undetermined");

        // Mode axis boundaries: sky exposure <= 40% is shaft, >= 60% is open pit, 40-60% is undetermined.
        BuildingEvaluation shaftEdge = evaluate(profile, base(0.60D, 0.20D, 0.40D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(shaftEdge.mode().orElseThrow().status(), BuildingEvaluation.AxisStatus.MATCHED,
            "40% sky exposure matches the shaft mode");
        helper.assertValueEqual(shaftEdge.mode().orElseThrow().matched().orElseThrow(), "shaft",
            "shaft mode is matched at 60% roof cover");
        BuildingEvaluation shaftBelow = evaluate(profile, base(0.60D, 0.20D, 0.41D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(shaftBelow.mode().orElseThrow().status(),
            BuildingEvaluation.AxisStatus.UNDETERMINED, "41% sky exposure leaves the mode undetermined");
        BuildingEvaluation openBelow = evaluate(profile, base(0.60D, 0.20D, 0.59D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(openBelow.mode().orElseThrow().status(),
            BuildingEvaluation.AxisStatus.UNDETERMINED, "59% sky exposure leaves the mode undetermined");
        BuildingEvaluation openEdge = evaluate(profile, base(0.60D, 0.20D, 0.60D).build(), 1,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(openEdge.mode().orElseThrow().status(), BuildingEvaluation.AxisStatus.MATCHED,
            "60% sky exposure matches the open pit mode");
        helper.assertValueEqual(openEdge.mode().orElseThrow().matched().orElseThrow(), "open_pit",
            "open pit mode is matched at 60% sky exposure");

        // The two axes combine freely.
        assertCombination(helper, profile, 0.60D, 0.20D, 0.40D, "wood", "shaft");
        assertCombination(helper, profile, 0.60D, 0.20D, 0.60D, "wood", "open_pit");
        assertCombination(helper, profile, 0.40D, 0.60D, 0.40D, "mechanical", "shaft");
        assertCombination(helper, profile, 0.40D, 0.60D, 0.60D, "mechanical", "open_pit");

        // Minimum sample: ratios measured over fewer than nine cells stay undetermined even at the thresholds.
        BuildingMetrics tooFew = BuildingMetrics.builder()
            .metric("wood_ratio", 0.70D, 8)
            .metric("mechanical_ratio", 0.10D, 8)
            .metric("sky_exposure_ratio", 0.30D, 8)
            .metric("mine_cells", 8, 8)
            .metric("storage_blocks", 0, 8)
            .build();
        BuildingEvaluation small = evaluate(profile, tooFew, 1, MineStyles.MECHANISMS);
        helper.assertValueEqual(small.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "eight cells do not meet the nine-cell minimum sample for the style");
        helper.assertValueEqual(small.mode().orElseThrow().status(),
            BuildingEvaluation.AxisStatus.UNDETERMINED,
            "eight cells do not meet the nine-cell minimum sample for the mode");
        helper.succeed();
    }

    private static void assertCombination(GameTestHelper helper, BuildingProfile profile, double woodRatio,
            double mechanicalRatio, double skyExposure, String style, String mode) {
        BuildingEvaluation evaluation = evaluate(profile,
            base(woodRatio, mechanicalRatio, skyExposure).build(), 1, MineStyles.MECHANISMS);
        helper.assertValueEqual(evaluation.style().status(), BuildingEvaluation.AxisStatus.MATCHED,
            "combined style axis is matched");
        helper.assertValueEqual(evaluation.style().matched().orElseThrow(), style,
            "combined style is " + style);
        helper.assertValueEqual(evaluation.mode().orElseThrow().status(), BuildingEvaluation.AxisStatus.MATCHED,
            "combined mode axis is matched");
        helper.assertValueEqual(evaluation.mode().orElseThrow().matched().orElseThrow(), mode,
            "combined mode is " + mode);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void nodesCraftAndBeautyRespectAxesGradeAndMechanisms(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(MineContent.PROFILE);

        BuildingMetrics woodSupport = base(0.60D, 0.20D, 0.40D)
            .metric("wood_support_density", 0.30D, 10)
            .metric("wood_beams", 1, 1)
            .metric("light_level", 8, 1)
            .build();
        BuildingEvaluation wood = evaluate(profile, woodSupport, 1, MineStyles.MECHANISMS);
        helper.assertValueEqual(wood.entry("wood_support").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "wood support activates under a wood mine");
        helper.assertTrue(hasContribution(wood, "wood_support", FacilityEffectKeys.HIGH_TIER_CHANCE),
            "wood support raises the high-tier chance: " + wood.contributions());

        BuildingMetrics mechanicalMining = base(0.40D, 0.60D, 0.40D)
            .metric("mechanical_capacity", 1.0D, 10)
            .metric("machine_actuators", 0.5D, 10)
            .metric("machine_work_area", 0.25D, 10)
            .build();
        BuildingEvaluation mechanical = evaluate(profile, mechanicalMining, 1, MineStyles.MECHANISMS);
        helper.assertValueEqual(mechanical.entry("mechanical_mining").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "mechanical mining activates under a mechanical mine");
        helper.assertTrue(hasContribution(mechanical, "mechanical_mining", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "mechanical mining raises the primary count: " + mechanical.contributions());
        helper.assertValueEqual(mechanical.entry("continuous").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "continuous operation needs grade two");

        BuildingMetrics continuous = base(0.40D, 0.60D, 0.40D)
            .metric("mechanical_capacity", 1.0D, 10)
            .metric("machine_actuators", 0.5D, 10)
            .metric("machine_work_area", 1.0D, 10)
            .metric("machine_transmission", 1.0D, 10)
            .metric("storage_blocks", 1, 10)
            .build();
        BuildingEvaluation continuousReady = evaluate(profile, continuous, 2, MineStyles.MECHANISMS);
        helper.assertValueEqual(continuousReady.entry("continuous").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "continuous operation activates at grade two");
        helper.assertTrue(hasContribution(continuousReady, "continuous", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "continuous operation raises the primary count: " + continuousReady.contributions());

        BuildingMetrics orphan = base(0.40D, 0.60D, 0.40D)
            .metric("machine_transmission", 1.0D, 10)
            .metric("machine_work_area", 1.0D, 10)
            .metric("storage_blocks", 1, 10)
            .build();
        BuildingEvaluation orphaned = evaluate(profile, orphan, 2, MineStyles.MECHANISMS);
        helper.assertValueEqual(orphaned.entry("mechanical_mining").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "mechanical mining is unsatisfied without its parts");
        helper.assertValueEqual(orphaned.entry("continuous").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.PARENT_INACTIVE, "continuous operation needs mechanical mining active");

        BuildingMetrics deepShaft = base(0.60D, 0.20D, 0.40D)
            .metric("shaft_depth", 2, 1)
            .metric("accessible_layers", 2, 1)
            .metric("support_blocks", 1, 1)
            .metric("light_level", 8, 1)
            .build();
        BuildingEvaluation deep = evaluate(profile, deepShaft, 1, MineStyles.MECHANISMS);
        helper.assertValueEqual(deep.entry("deep_shaft").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "deep shaft activates under a shaft mode");
        helper.assertTrue(hasContribution(deep, "deep_shaft", FacilityEffectKeys.HIGH_TIER_CHANCE),
            "deep shaft raises the high-tier chance: " + deep.contributions());
        helper.assertValueEqual(deep.entry("prospect").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "prospecting needs grade two");

        BuildingMetrics prospect = base(0.60D, 0.20D, 0.40D)
            .metric("shaft_depth", 2, 1)
            .metric("accessible_layers", 2, 1)
            .metric("support_blocks", 1, 1)
            .metric("light_level", 8, 1)
            .metric("exposed_veins", 1, 1)
            .metric("ore_storage", 1, 1)
            .build();
        BuildingEvaluation prospectReady = evaluate(profile, prospect, 2, MineStyles.MECHANISMS);
        helper.assertValueEqual(prospectReady.entry("prospect").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "prospecting activates at grade two with a vein and storage");
        helper.assertTrue(hasContribution(prospectReady, "prospect", FacilityEffectKeys.HIGH_TIER_CHANCE),
            "prospecting raises the high-tier chance: " + prospectReady.contributions());

        BuildingMetrics stripping = base(0.60D, 0.20D, 0.60D)
            .metric("rock_face_cells", 1, 1)
            .metric("access_cells", 1, 1)
            .build();
        BuildingEvaluation strip = evaluate(profile, stripping, 1, MineStyles.MECHANISMS);
        helper.assertValueEqual(strip.entry("stripping").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "stripping activates under an open pit mode");
        helper.assertTrue(hasContribution(strip, "stripping", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "stripping raises the primary count: " + strip.contributions());

        BuildingMetrics quarry = base(0.60D, 0.20D, 0.60D)
            .metric("rock_face_cells", 9, 10)
            .metric("open_rock_cells", 9, 10)
            .metric("open_levels", 2, 1)
            .metric("access_cells", 1, 1)
            .build();
        BuildingEvaluation quarryReady = evaluate(profile, quarry, 2, MineStyles.MECHANISMS);
        helper.assertValueEqual(quarryReady.entry("quarry").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "quarry activates at grade two with two open levels");
        helper.assertTrue(hasContribution(quarryReady, "quarry", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "quarry raises the primary count: " + quarryReady.contributions());

        BuildingMetrics smelting = base(0.50D, 0.50D, 0.50D)
            .metric("craft_stations", 1, 1)
            .metric("fuel_sources", 1, 1)
            .metric("storage_blocks", 2, 1)
            .build();
        Set<String> withoutProcessing = Set.of("M13", "M15", "M16", "M21");
        BuildingEvaluation notReady = evaluate(profile, smelting, 0, withoutProcessing);
        helper.assertValueEqual(notReady.entry("smelting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY,
            "smelting reports mechanism not ready while M14 is absent");
        helper.assertTrue(notReady.entry("smelting").orElseThrow().missingMechanisms().contains("M14"),
            "smelting names the missing M14 mechanism");
        helper.assertTrue(notReady.contributions().stream().noneMatch(contribution ->
                contribution.sourceId().equals("smelting")),
            "a not-ready smelting entry contributes no effect");
        helper.assertTrue(MineStyles.MECHANISMS.contains("M14"),
            "the mine mechanisms include M14 after W30");
        BuildingEvaluation smeltingReady = evaluate(profile, smelting, 0, MineStyles.MECHANISMS);
        helper.assertValueEqual(smeltingReady.entry("smelting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "smelting activates with M14 ready");
        helper.assertTrue(hasContribution(smeltingReady, "smelting", FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
            "smelting raises the primary count: " + smeltingReady.contributions());

        BuildingMetrics beauty = base(0.50D, 0.50D, 0.50D)
            .metric("roofed_cells", 1, 1)
            .metric("workstations", 1, 1)
            .metric("signs_or_lamps", 1, 1)
            .metric("lamp_run", 3, 1)
            .build();
        BuildingEvaluation decorated = evaluate(profile, beauty, 0, MineStyles.MECHANISMS);
        helper.assertValueEqual(decorated.activeCraft().size(), 0, "no craft entry is active without stations");
        helper.assertValueEqual(decorated.activeBeauty().size(), 1,
            "only one beauty entry may be active at a time: " + decorated.activeBeauty());
        helper.assertTrue(decorated.entry("shed").orElseThrow().status() == BuildingEvaluation.EntryStatus.OVER_LIMIT
                || decorated.entry("mine_lamp").orElseThrow().status() == BuildingEvaluation.EntryStatus.OVER_LIMIT,
            "the extra beauty entry reports over the slot limit");
        helper.assertValueEqual(decorated.scenery(), 1.0D, "the active beauty entry adds one scenery point");
        helper.assertTrue(decorated.contributions().stream().anyMatch(contribution ->
                contribution.effect().stat().equals(FacilityEffectKeys.SCENERY)),
            "the active beauty entry contributes scenery: " + decorated.contributions());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void realSamplingMeasuresAxesAndHoldsHysteresis(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 4, 14);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos cell : BlockPos.betweenClosed(origin, origin.offset(2, 0, 2))) {
            cells.add(cell.immutable());
        }
        List<BlockPos> ordered = new ArrayList<>(cells);
        for (int index = 0; index < 6; index++) {
            level.setBlockAndUpdate(ordered.get(index), Blocks.OAK_PLANKS.defaultBlockState());
        }
        for (int index = 6; index < 9; index++) {
            level.setBlockAndUpdate(ordered.get(index), Blocks.STONE.defaultBlockState());
        }
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = front.addZone(level, MineContent.ID, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the mine zone is added"));
            ZoneView view = viewOf(front, level, zone.id());
            MineStyles styles = new MineStyles();
            try {
                MineStyles.Reading first = styles.observe(level, view, List.of());
                helper.assertTrue(first != null, "the first observation samples the mine");
                helper.assertValueEqual(first.evaluation().style().status(),
                    BuildingEvaluation.AxisStatus.MATCHED, "six of nine wood cells match the wood style");
                helper.assertValueEqual(first.evaluation().style().matched().orElseThrow(), "wood",
                    "the sampled style is wood");
                helper.assertValueEqual(first.evaluation().mode().orElseThrow().status(),
                    BuildingEvaluation.AxisStatus.MATCHED, "an uncovered mine matches a mode");
                helper.assertValueEqual(first.evaluation().mode().orElseThrow().matched().orElseThrow(),
                    "open_pit", "an uncovered mine is an open pit");
                double woodRatio = first.metrics().self().of("wood_ratio").orElseThrow().value();
                double mechanicalRatio = first.metrics().self().of("mechanical_ratio").orElseThrow().value();
                double skyRatio = first.metrics().self().of("sky_exposure_ratio").orElseThrow().value();
                helper.assertTrue(Math.abs(woodRatio - 6.0D / 9.0D) < 1.0E-9D,
                    "wood ratio is measured over the mine cells: " + woodRatio);
                helper.assertValueEqual(mechanicalRatio, 0.0D, "no mechanical block is present yet");
                helper.assertTrue(Math.abs(skyRatio - 1.0D) < 1.0E-9D,
                    "an uncovered open pit exposes all its sky: " + skyRatio);

                for (int index = 0; index < 6; index++) {
                    level.setBlockAndUpdate(ordered.get(index), Blocks.REDSTONE_BLOCK.defaultBlockState());
                }
                for (int index = 6; index < 9; index++) {
                    level.setBlockAndUpdate(ordered.get(index), Blocks.OAK_PLANKS.defaultBlockState());
                }
                for (BlockPos cell : ordered) {
                    level.setBlockAndUpdate(cell.above(), Blocks.STONE.defaultBlockState());
                }
                styles.markDirty(zone.id());
                MineStyles.Reading pending = styles.observe(level, view, List.of());
                helper.assertValueEqual(pending.evaluation().style().matched().orElseThrow(), "wood",
                    "the first changed sample keeps the confirmed wood style");
                helper.assertValueEqual(pending.evaluation().mode().orElseThrow().matched().orElseThrow(),
                    "open_pit", "the first changed sample keeps the confirmed open pit mode");
                MineStyles.Reading switched = styles.observe(level, view, List.of());
                helper.assertValueEqual(switched.evaluation().style().status(),
                    BuildingEvaluation.AxisStatus.MATCHED, "the second changed sample confirms the new style");
                helper.assertValueEqual(switched.evaluation().style().matched().orElseThrow(), "mechanical",
                    "the new style is mechanical");
                helper.assertValueEqual(switched.evaluation().mode().orElseThrow().matched().orElseThrow(),
                    "shaft", "the roofed mine is a shaft");

                MineStyles.Reading measured = MineStyles.read(level, view, 0, MineStyles.MECHANISMS);
                double newWood = measured.metrics().self().of("wood_ratio").orElseThrow().value();
                double newMechanical = measured.metrics().self().of("mechanical_ratio").orElseThrow().value();
                double newSky = measured.metrics().self().of("sky_exposure_ratio").orElseThrow().value();
                helper.assertTrue(Math.abs(newWood - 3.0D / 9.0D) < 1.0E-9D,
                    "wood ratio follows the replaced cells: " + newWood);
                helper.assertTrue(Math.abs(newMechanical - 6.0D / 9.0D) < 1.0E-9D,
                    "mechanical ratio follows the mechanical cells: " + newMechanical);
                helper.assertValueEqual(newSky, 0.0D, "a roofed mine exposes no sky");
                helper.assertTrue(hasContribution(switched.evaluation(), "mechanical",
                        FacilityEffectKeys.PRIMARY_OUTPUT_COUNT),
                    "the switched evaluation publishes the mechanical root effect");
            } finally {
                styles.close();
            }
        } finally {
            clearArea(level, origin, 4, 4, 14);
            ColonyFront.forget(colony.id());
            colony.raze();
            MineStyles.clearPublished();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void woodFavoursHighTierAndMechanicalFavoursQuantity(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(MineContent.PROFILE);
        BuildingEvaluation wood = evaluate(profile, base(0.70D, 0.10D, 0.50D).build(), 0,
            MineStyles.MECHANISMS);
        BuildingEvaluation mechanical = evaluate(profile, base(0.10D, 0.70D, 0.50D).build(), 0,
            MineStyles.MECHANISMS);
        helper.assertValueEqual(wood.style().matched().orElseThrow(), "wood", "the wood sample matches wood");
        helper.assertValueEqual(mechanical.style().matched().orElseThrow(), "mechanical",
            "the mechanical sample matches mechanical");
        UUID woodZone = new UUID(0L, 0x29A1L);
        UUID mechanicalZone = new UUID(0L, 0x29A2L);
        MineStyles.installSource();
        MineStyles.publish(woodZone, wood);
        MineStyles.publish(mechanicalZone, mechanical);
        try {
            long woodHigh = 0;
            long mechanicalHigh = 0;
            long woodTotal = 0;
            long mechanicalTotal = 0;
            for (int index = 0; index < 200; index++) {
                long seed = 0x29B000L + index * 7919L;
                OutputBatch woodBatch = MineProduction.settle(woodZone, 0, 0, 1.0D, 64, seed)
                    .orElseThrow(() -> new AssertionError("the wood mine settles"));
                OutputBatch mechanicalBatch = MineProduction.settle(mechanicalZone, 0, 0, 1.0D, 64, seed)
                    .orElseThrow(() -> new AssertionError("the mechanical mine settles"));
                woodTotal += woodBatch.totalUnits();
                mechanicalTotal += mechanicalBatch.totalUnits();
                woodHigh += woodBatch.units().stream().filter(OutputBatch.Unit::highTier).count();
                mechanicalHigh += mechanicalBatch.units().stream().filter(OutputBatch.Unit::highTier).count();
            }
            helper.assertTrue(woodHigh > mechanicalHigh,
                "the wood style yields more high-tier units over the same seeds: "
                    + woodHigh + " vs " + mechanicalHigh);
            helper.assertTrue(mechanicalTotal > woodTotal,
                "the mechanical style yields more total units over the same seeds: "
                    + mechanicalTotal + " vs " + woodTotal);
        } finally {
            MineStyles.unpublish(woodZone);
            MineStyles.unpublish(mechanicalZone);
            MineStyles.clearPublished();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void cardShowsTwoBadgesAndEntryStates(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(MineContent.PROFILE);

        BuildingMetrics activeMetrics = base(0.60D, 0.20D, 0.40D)
            .metric("wood_support_density", 0.30D, 10)
            .metric("wood_beams", 1, 1)
            .metric("light_level", 8, 1)
            .build();
        BuildingEvaluation active = evaluate(profile, activeMetrics, 1, MineStyles.MECHANISMS);
        List<String> activeKeys = keys(MineCardLines.lines(profile, active, activeMetrics, 1));
        helper.assertTrue(activeKeys.contains("folkways.mine.card.style_active"),
            "the card shows the style badge: " + activeKeys);
        helper.assertTrue(activeKeys.contains("folkways.mine.card.mode_active"),
            "the card shows the mode badge: " + activeKeys);
        helper.assertTrue(activeKeys.contains("folkways.mine.card.entry_active"),
            "the card shows the active node: " + activeKeys);

        BuildingMetrics undeterminedMetrics = base(0.50D, 0.50D, 0.50D).build();
        BuildingEvaluation undetermined = evaluate(profile, undeterminedMetrics, 1, MineStyles.MECHANISMS);
        List<String> undeterminedKeys = keys(MineCardLines.lines(profile, undetermined, undeterminedMetrics, 1));
        helper.assertTrue(undeterminedKeys.contains("folkways.mine.card.style_undetermined"),
            "the card shows an undetermined style: " + undeterminedKeys);
        helper.assertTrue(undeterminedKeys.contains("folkways.mine.card.mode_undetermined"),
            "the card shows an undetermined mode: " + undeterminedKeys);

        BuildingMetrics mechanicalMetrics = base(0.40D, 0.60D, 0.40D)
            .metric("mechanical_capacity", 1.0D, 10)
            .metric("machine_actuators", 0.5D, 10)
            .metric("machine_work_area", 0.25D, 10)
            .build();
        BuildingEvaluation graded = evaluate(profile, mechanicalMetrics, 1, MineStyles.MECHANISMS);
        List<String> gradedKeys = keys(MineCardLines.lines(profile, graded, mechanicalMetrics, 1));
        helper.assertTrue(gradedKeys.contains("folkways.mine.card.entry_grade"),
            "the card shows a node below its grade: " + gradedKeys);
        helper.assertTrue(gradedKeys.contains("folkways.mine.card.entry_unsatisfied"),
            "the card shows an unmet mode node: " + gradedKeys);

        BuildingMetrics orphanMetrics = base(0.40D, 0.60D, 0.40D)
            .metric("machine_transmission", 1.0D, 10)
            .metric("machine_work_area", 1.0D, 10)
            .metric("storage_blocks", 1, 10)
            .build();
        BuildingEvaluation orphan = evaluate(profile, orphanMetrics, 2, MineStyles.MECHANISMS);
        List<String> orphanKeys = keys(MineCardLines.lines(profile, orphan, orphanMetrics, 2));
        helper.assertTrue(orphanKeys.contains("folkways.mine.card.entry_parent"),
            "the card shows a node whose prerequisite is inactive: " + orphanKeys);

        BuildingMetrics extraMetrics = base(0.50D, 0.50D, 0.50D)
            .metric("roofed_cells", 1, 1)
            .metric("workstations", 1, 1)
            .metric("signs_or_lamps", 1, 1)
            .metric("lamp_run", 3, 1)
            .metric("craft_stations", 1, 1)
            .metric("fuel_sources", 1, 1)
            .metric("storage_blocks", 2, 1)
            .build();
        BuildingEvaluation extra = evaluate(profile, extraMetrics, 0, Set.of("M13", "M15", "M16", "M21"));
        List<String> extraKeys = keys(MineCardLines.lines(profile, extra, extraMetrics, 0));
        helper.assertTrue(extraKeys.contains("folkways.mine.card.entry_not_ready"),
            "the card shows smelting as mechanism not ready when M14 is absent: " + extraKeys);
        helper.assertTrue(extraKeys.contains("folkways.mine.card.entry_over_limit"),
            "the card shows a beauty entry over the slot limit: " + extraKeys);
        BuildingEvaluation extraReady = evaluate(profile, extraMetrics, 0, MineStyles.MECHANISMS);
        List<String> extraReadyKeys = keys(MineCardLines.lines(profile, extraReady, extraMetrics, 0));
        helper.assertValueEqual(extraReady.entry("smelting").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "smelting is active with M14 ready");
        helper.assertTrue(!extraReadyKeys.contains("folkways.mine.card.entry_not_ready"),
            "the ready card does not show smelting as not ready: " + extraReadyKeys);

        BuildingProfile conflict = BuildingProfiles.required(CONFLICT_PROFILE);
        helper.assertTrue(!BuildingProfiles.staticConflicts(conflict).isEmpty(),
            "two overlapping style roots are reported as a static conflict");
        BuildingMetrics conflictMetrics = BuildingMetrics.builder()
            .metric("wood_ratio", 0.70D, 10)
            .metric("mine_cells", 4, 10)
            .build();
        BuildingEvaluation conflicted = evaluate(conflict, conflictMetrics, 0, MineStyles.MECHANISMS);
        helper.assertValueEqual(conflicted.style().status(), BuildingEvaluation.AxisStatus.CONFLICT,
            "both overlapping style roots hold at once");
        helper.assertValueEqual(conflicted.entry("only_style").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "a node on a conflicted axis is unmatched");
        List<String> conflictKeys = keys(MineCardLines.lines(conflict, conflicted, conflictMetrics, 0));
        helper.assertTrue(conflictKeys.contains("folkways.mine.card.style_conflict"),
            "the card shows a style conflict: " + conflictKeys);
        helper.assertTrue(conflictKeys.contains("folkways.mine.card.root_conflict"),
            "the card marks each conflicting root: " + conflictKeys);
        helper.succeed();
    }
}
