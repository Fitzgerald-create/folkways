package io.github.izakyl.folkways.vanilla.house;

import io.github.izakyl.folkways.core.house.api.HouseGenerator;
import io.github.izakyl.folkways.core.house.api.HouseGeneratorSettings;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class HouseGeneratorGameTests {

    private static final int SIZE = 13;
    private static final int FLOOR = 15;

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(HouseGeneratorGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 400)
    public static void bundledPatternUsesConservativeDefaultsAndIsStable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        prepareFloor(helper);
        HouseGeneratorSettings defaults = HouseGeneratorSettings.defaults();
        helper.assertTrue(HouseGeneratorSettings.diagnostics().isEmpty(),
            "shipped house generator config loads cleanly: " + HouseGeneratorSettings.diagnostics());
        helper.assertTrue(defaults.equals(HouseGeneratorSettings.current()),
            "shipped config keeps the conservative baseline weights");

        Map<BlockPos, BlockState> before = worldSnapshot(helper, level);
        HouseGenerator.Outcome first = HouseGenerator.generate(level, at(helper, 0, 1, 0),
            at(helper, SIZE - 1, 1, SIZE - 1), Direction.NORTH, 42L, defaults);
        helper.assertTrue(first instanceof HouseGenerator.Outcome.Placed,
            "first conservative generation draws: " + first);
        HouseGenerator.Outcome.Placed placed = (HouseGenerator.Outcome.Placed) first;
        helper.assertValueEqual(new HouseGenerator.Selection("gable", "none", "none", "plain", "none"),
            placed.units(), "conservative baseline units");
        helper.assertTrue(placed.cells().size() > 100, "house actually draws cells: " + placed.cells().size());
        helper.assertTrue(placed.moduleVersion().length() == 64,
            "module version fingerprints the pattern sources: " + placed.moduleVersion());
        helper.assertTrue(placed.reports().containsKey("style=timber"), "style is reported");
        helper.assertTrue(before.equals(worldSnapshot(helper, level)),
            "prototype generation neither places blocks nor persists anything");

        HouseGenerator.Outcome second = HouseGenerator.generate(level, at(helper, 0, 1, 0),
            at(helper, SIZE - 1, 1, SIZE - 1), Direction.NORTH, 42L, defaults);
        helper.assertTrue(second.equals(first), "same seed, module version and settings reproduce the same house");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void reloadedWeightsPickStructuralUnitsDeterministically(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        prepareFloor(helper);
        HouseGeneratorSettings all = HouseGeneratorSettings.parse("test", com.google.gson.JsonParser.parseString("""
            {
              "schema_version": 1,
              "style": "timber",
              "units": {
                "roof": [{"id": "gable", "weight": 1}, {"id": "hip", "weight": 1},
                         {"id": "shed", "weight": 1}, {"id": "flat", "weight": 1}],
                "wing": [{"id": "none", "weight": 1}, {"id": "left", "weight": 1},
                         {"id": "right", "weight": 1}],
                "porch": [{"id": "none", "weight": 1}, {"id": "canopy", "weight": 1}],
                "facade": [{"id": "plain", "weight": 1}, {"id": "trimmed", "weight": 1}],
                "detail": [{"id": "none", "weight": 1}, {"id": "chimney", "weight": 1}]
              }
            }
            """).getAsJsonObject());
        Set<HouseGenerator.Selection> seen = new LinkedHashSet<>();
        HouseGenerator.Outcome.Placed repeated = null;
        for (long seed = 0; seed < 16; seed++) {
            HouseGenerator.Outcome outcome = generate(helper, level, seed, all);
            helper.assertTrue(outcome instanceof HouseGenerator.Outcome.Placed, "seed " + seed + " draws: " + outcome);
            HouseGenerator.Outcome.Placed placed = (HouseGenerator.Outcome.Placed) outcome;
            for (String slot : HouseGeneratorSettings.SLOTS) {
                helper.assertTrue(HouseGeneratorSettings.SUPPORTED_UNITS.get(slot).contains(placed.units().get(slot)),
                    "seed " + seed + " picks a supported " + slot + " unit: " + placed.units());
            }
            seen.add(placed.units());
            if (seed == 7L) {
                repeated = placed;
            }
        }
        helper.assertTrue(seen.size() > 1, "weighted units vary with the seed: " + seen);
        HouseGenerator.Outcome again = generate(helper, level, 7L, all);
        helper.assertTrue(again.equals(repeated), "same seed reproduces the same weighted selection and cells");

        HouseGeneratorSettings forced = HouseGeneratorSettings.parse("test", com.google.gson.JsonParser.parseString("""
            {
              "schema_version": 1,
              "units": {
                "roof": [{"id": "hip", "weight": 1}],
                "wing": [{"id": "left", "weight": 1}],
                "porch": [{"id": "canopy", "weight": 1}],
                "facade": [{"id": "trimmed", "weight": 1}],
                "detail": [{"id": "chimney", "weight": 1}]
              }
            }
            """).getAsJsonObject());
        HouseGenerator.Outcome.Placed optional = (HouseGenerator.Outcome.Placed) generate(helper, level, 5L, forced);
        helper.assertValueEqual(new HouseGenerator.Selection("hip", "left", "canopy", "trimmed", "chimney"),
            optional.units(), "forced optional units");
        helper.assertTrue(!optional.cells().equals(repeated.cells()), "optional units change the drawn house");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void everySupportedRoofAndWingUnitDraws(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        prepareFloor(helper);
        for (String roof : HouseGeneratorSettings.SUPPORTED_UNITS.get("roof")) {
            HouseGenerator.Outcome.Placed placed = (HouseGenerator.Outcome.Placed) generate(helper, level, 3L,
                only("roof", roof));
            helper.assertTrue(placed.units().roof().equals(roof), "roof unit " + roof + " selected");
            helper.assertTrue(placed.cells().size() > 100, "roof unit " + roof + " draws cells");
        }
        for (String wing : HouseGeneratorSettings.SUPPORTED_UNITS.get("wing")) {
            HouseGenerator.Outcome.Placed placed = (HouseGenerator.Outcome.Placed) generate(helper, level, 3L,
                only("wing", wing));
            helper.assertTrue(placed.units().wing().equals(wing), "wing unit " + wing + " selected");
            helper.assertTrue(placed.cells().size() > 100, "wing unit " + wing + " draws cells");
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1600)
    public static void everySupportedStyleDrawsAndRedrawsFromItsFrozenSelection(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        prepareFloor(helper);
        HouseGenerator.Outcome.Placed timber = (HouseGenerator.Outcome.Placed) generate(helper, level, 9L,
            HouseGeneratorSettings.defaults());
        for (String style : HouseGeneratorSettings.styles()) {
            HouseGeneratorSettings settings = HouseGeneratorSettings.currentFor(style);
            HouseGenerator.Outcome outcome = generate(helper, level, 9L, settings);
            helper.assertTrue(outcome instanceof HouseGenerator.Outcome.Placed,
                style + " style draws: " + outcome);
            HouseGenerator.Outcome.Placed placed = (HouseGenerator.Outcome.Placed) outcome;
            helper.assertTrue(placed.reports().containsKey("style=" + style),
                style + " is reported: " + placed.reports().keySet());
            helper.assertTrue(placed.cells().size() > 100, style + " draws cells: " + placed.cells().size());
            helper.assertValueEqual(new HouseGenerator.Selection("gable", "none", "none", "plain", "none"),
                placed.units(), style + " conservative baseline units");
            helper.assertTrue(placed.moduleVersion().length() == 64, style + " module version is a fingerprint");
            HouseGenerator.Outcome again = generate(helper, level, 9L, settings);
            helper.assertTrue(again.equals(outcome), style + " same seed and settings reproduce the house");
            if (style.equals("timber")) {
                helper.assertValueEqual(placed.cells(), timber.cells(), "timber style is unchanged");
            } else {
                helper.assertTrue(!placed.cells().equals(timber.cells()),
                    style + " style draws with its own palette");
            }
        }
        HouseGeneratorSettings med = HouseGeneratorSettings.currentFor("med");
        HouseGenerator.Outcome.Placed original = (HouseGenerator.Outcome.Placed) generate(helper, level, 9L, med);
        HouseGeneratorSettings forced = HouseGeneratorSettings.forced("med", original.units().asMap()).orElseThrow();
        HouseGenerator.Outcome.Placed redrawn = (HouseGenerator.Outcome.Placed) generate(helper, level, 9L, forced);
        helper.assertValueEqual(redrawn.cells(), original.cells(),
            "a frozen med selection redraws exactly the same house");
        helper.succeed();
    }

    private static HouseGenerator.Outcome generate(GameTestHelper helper, ServerLevel level, long seed,
            HouseGeneratorSettings settings) {
        return HouseGenerator.generate(level, at(helper, 0, 1, 0),
            at(helper, SIZE - 1, 1, SIZE - 1), Direction.NORTH, seed, settings);
    }

    private static HouseGeneratorSettings only(String slot, String id) {
        return HouseGeneratorSettings.parse("test", com.google.gson.JsonParser.parseString(
            "{\"schema_version\": 1, \"units\": {\"" + slot + "\": [{\"id\": \"" + id
                + "\", \"weight\": 1}]}}").getAsJsonObject());
    }

    private static void prepareFloor(GameTestHelper helper) {
        for (int x = 0; x < FLOOR; x++) {
            for (int z = 0; z < FLOOR; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE.defaultBlockState());
            }
        }
    }

    private static Map<BlockPos, BlockState> worldSnapshot(GameTestHelper helper, ServerLevel level) {
        Map<BlockPos, BlockState> states = new HashMap<>();
        for (int y = 0; y <= 20; y++) {
            for (int z = 0; z < FLOOR; z++) {
                for (int x = 0; x < FLOOR; x++) {
                    BlockPos pos = helper.absolutePos(new BlockPos(x, y, z));
                    states.put(pos, level.getBlockState(pos));
                }
            }
        }
        return states;
    }

    private static BlockPos at(GameTestHelper helper, int x, int y, int z) {
        return helper.absolutePos(new BlockPos(x, y, z));
    }
}
