package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.Subdistricts;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.testing.Cleanup;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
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

/**
 * W66: a district's ground is divided into subdistricts by itself (fences, walls and height steps part it), small
 * parts fold into the part beside them or are left out, manual marks painted with the district tool take priority,
 * and the facility card carries one quiet chip with the count and each part's area.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class SubdistrictGameTests {

    private static final ResourceLocation RESIDENTIAL =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "residential");
    private static final String CHIP = "folkways.district.subdistrict.chip";
    private static final String DETAIL = "folkways.district.subdistrict.chip.detail";

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SubdistrictGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2000)
    public static void zooGroundSplitsByItsFenceAndCardShowsOneChip(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 22, 16);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subdistricts::forgetAll);
        UUID id = UUID.randomUUID();
        District park = fixture.paint(id, "zoo", fixture.rect(2, 1, 16, 12), new CompoundTag(), "");
        Set<Cell> zone = ColonyFront.of(fixture.colony).zone(id).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Subdistricts.forgetAll();

        Subdistricts.Partition whole = Subdistricts.of(fixture.level, fixture.colony, park);
        helper.assertFalse(whole.manual(), "a park with no marks is split by itself");
        helper.assertValueEqual(whole.count(), 1, "an open park has one part");
        helper.assertValueEqual(whole.areas().getFirst(), zone.size(), "the open park's part is its whole ground");
        Operating operating = Operations.find(fixture.colony, id).orElseThrow();
        DistrictFacilities.DistrictFacility facility = (DistrictFacilities.DistrictFacility) operating;
        helper.assertTrue(subdistrictChip(facility.lines(fixture.level, Map.of())).isEmpty(),
            "one undivided part shows no subdistrict chip");

        // A fence line across the inner ground parts it in two: each side is its own part.
        Set<Cell> wall = new HashSet<>();
        for (int z = 2; z <= 11; z++) {
            wall.add(column(fixture, 9, z));
            fixture.level.setBlockAndUpdate(fixture.origin.offset(9, 0, z), Blocks.STONE_BRICKS.defaultBlockState());
        }
        Subdistricts.forget(fixture.colony, id);
        Subdistricts.Partition fenced = Subdistricts.of(fixture.level, fixture.colony, park);
        helper.assertFalse(fenced.manual(), "the fenced park is still split by itself");
        helper.assertValueEqual(fenced.count(), 2, "the inner fence parts the park in two");
        helper.assertTrue(fenced.parts().stream().allMatch(part -> part.area() >= 4),
            "both sides are large enough to stand: " + fenced.areas());
        Set<Cell> covered = new HashSet<>();
        fenced.parts().forEach(part -> covered.addAll(part.cells()));
        Set<Cell> expected = new HashSet<>(zone);
        expected.removeAll(wall);
        helper.assertTrue(covered.equals(expected), "the two parts cover the ground outside the fence line");
        Line.Chip auto = subdistrictChip(facility.lines(fixture.level, Map.of())).orElseThrow();
        assertChip(helper, auto, fenced, "auto");

        // Manual marks take over completely; the rest of the ground forms one more part, kept across a reload.
        Set<Cell> marked = zone.stream().filter(cell -> !wall.contains(cell)).sorted().limit(3)
            .collect(Collectors.toCollection(HashSet::new));
        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, park, marked, false, null),
            "marks inside the park are applied");
        Subdistricts.Partition manual = Subdistricts.of(fixture.level, fixture.colony, park);
        helper.assertTrue(manual.manual(), "manual marks take priority over the automatic split");
        helper.assertValueEqual(manual.count(), 2, "the marked group and the rest form two parts");
        helper.assertValueEqual(manual.areas().getFirst(), 3, "the marked group keeps its own area");
        helper.assertValueEqual(manual.areas().getLast(), zone.size() - 3, "the rest is one part");
        helper.assertTrue(fixture.colony.kept(Subdistricts.ID).getInt("version") == 1,
            "manual marks are kept in the colony's kept data");
        Line.Chip markedChip = subdistrictChip(facility.lines(fixture.level, Map.of())).orElseThrow();
        assertChip(helper, markedChip, manual, "manual");

        Subdistricts.forgetAll();
        Subdistricts.Partition reloaded = Subdistricts.of(fixture.level, fixture.colony, park);
        helper.assertTrue(reloaded.manual() && reloaded.areas().equals(manual.areas()),
            "manual marks are read back from the colony's kept data: " + reloaded.areas());

        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, park, marked, true, null),
            "erasing the marks is applied");
        Subdistricts.forget(fixture.colony, id);
        Subdistricts.Partition erased = Subdistricts.of(fixture.level, fixture.colony, park);
        helper.assertFalse(erased.manual(), "erasing the last mark hands the park back to the automatic split");
        helper.assertValueEqual(erased.count(), 2, "the inner fence still parts the park");

        // Taking the fence down leaves one part again, and a district without parts shows no chip.
        for (Cell cell : wall) {
            fixture.level.setBlockAndUpdate(new BlockPos(cell.x(), fixture.origin.getY(), cell.z()),
                Blocks.AIR.defaultBlockState());
        }
        Subdistricts.forget(fixture.colony, id);
        Subdistricts.Partition open = Subdistricts.of(fixture.level, fixture.colony, park);
        helper.assertValueEqual(open.count(), 1, "the park is whole again");
        helper.assertValueEqual(open.areas().getFirst(), zone.size(), "the open park's part is its whole ground");
        helper.assertTrue(subdistrictChip(facility.lines(fixture.level, Map.of())).isEmpty(),
            "one undivided part hides the chip again");

        // Deleting the district drops its manual marks.
        Set<Cell> again = new HashSet<>(marked);
        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, park, again, false, null),
            "the park can be marked again");
        helper.assertTrue(keptMark(fixture.colony, id), "the marked district is kept");
        Districts.delete(fixture.colony, id);
        helper.assertFalse(keptMark(fixture.colony, id), "deleting the district drops its manual marks");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void manualMarksGroupContinueAndErase(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 10);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subdistricts::forgetAll);
        UUID id = UUID.randomUUID();
        District district = synthetic(fixture.level, id, flat(fixture, 0, 0, 6, 4));
        Subdistricts.forgetAll();

        Subdistricts.Partition initial = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertTrue(!initial.manual() && initial.count() == 1 && initial.areas().getFirst() == 24,
            "an unmarked district splits by itself into its whole ground");

        Set<Cell> first = cells(fixture, 0, 0, 2, 1);
        first.add(column(fixture, 0, 1));
        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, district, first, false, null),
            "the first mark stroke is applied");
        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, district,
            cells(fixture, 4, 0, 2, 1), false, null), "the second mark stroke opens its own group");
        Subdistricts.Partition grouped = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertTrue(grouped.manual(), "marks take over");
        helper.assertValueEqual(grouped.count(), 3, "two marked groups and the rest");
        helper.assertValueEqual(grouped.areas().toString(), "[3, 2, 19]", "each group and the rest have their areas");
        int firstGroup = grouped.parts().getFirst().group();
        helper.assertTrue(firstGroup >= 0, "a marked part carries its group number");
        helper.assertValueEqual(grouped.parts().getLast().group(), -1, "the rest is group -1");

        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, district,
            Set.of(column(fixture, 2, 0)), false, firstGroup), "a stroke continuing a group keeps its number");
        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, district,
            Set.of(column(fixture, 4, 0)), false, firstGroup), "painting over another group moves its cell");
        Subdistricts.Partition moved = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(moved.areas().toString(), "[5, 1, 18]",
            "the continued group grew and took a cell from the other");

        Subdistricts.forgetAll();
        Subdistricts.Partition reloaded = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertTrue(reloaded.manual() && reloaded.areas().equals(moved.areas()),
            "marks survive forgetting the derived split");

        helper.assertFalse(Subdistricts.paint(fixture.level, fixture.colony, district,
            Set.of(new Cell(fixture.origin.getX() + 99, fixture.origin.getZ() + 99)), false, null),
            "cells outside the district ground are ignored");
        Set<Cell> erase = cells(fixture, 0, 0, 6, 1);
        erase.add(column(fixture, 0, 1));
        helper.assertTrue(Subdistricts.paint(fixture.level, fixture.colony, district, erase, true, null),
            "erasing marked ground is applied");
        Subdistricts.Partition erased = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertFalse(erased.manual(), "erasing every mark hands the district back to the automatic split");
        helper.assertTrue(erased.count() == 1 && erased.areas().getFirst() == 24,
            "the unmarked district is whole again: " + erased.areas());
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void smallRaisedPartFoldsIntoThePartBesideIt(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 8);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subdistricts::forgetAll);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 8, 4);
        // A strip of three steps up by two: too high to walk across, and smaller than the threshold.
        for (int x = 0; x < 3; x++) {
            ground.put(column(fixture, x, 2), fixture.origin.getY() + 1);
        }
        District district = synthetic(fixture.level, UUID.randomUUID(), ground);
        Subdistricts.forgetAll();
        Subdistricts.Partition partition = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertFalse(partition.manual(), "no marks: split by itself");
        helper.assertValueEqual(partition.count(), 1, "the small raised strip folds into the part beside it");
        helper.assertValueEqual(partition.areas().getFirst(), 32, "no ground is lost in the fold");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void raisedPartAtTheThresholdStandsApart(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 10);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subdistricts::forgetAll);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 10, 5);
        // A raised square of four cells: exactly the default threshold, so it stands on its own.
        for (int x = 2; x <= 3; x++) {
            for (int z = 2; z <= 3; z++) {
                ground.put(column(fixture, x, z), fixture.origin.getY() + 1);
            }
        }
        District district = synthetic(fixture.level, UUID.randomUUID(), ground);
        Subdistricts.forgetAll();
        Subdistricts.Partition partition = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(partition.count(), 2, "a part at the threshold stands apart");
        helper.assertValueEqual(partition.areas().toString(), "[46, 4]", "the raised square keeps its four cells");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void smallPocketWalledOffIsLeftOut(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 10);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subdistricts::forgetAll);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 10, 6);
        District district = synthetic(fixture.level, UUID.randomUUID(), ground);
        // A two-cell pocket walled off from the large ground around it; it touches no other part.
        int[][] wall = {{3, 2}, {6, 2}, {4, 1}, {5, 1}, {4, 3}, {5, 3}};
        for (int[] at : wall) {
            fixture.level.setBlockAndUpdate(fixture.origin.offset(at[0], 0, at[1]),
                Blocks.STONE_BRICKS.defaultBlockState());
        }
        Subdistricts.forgetAll();
        Subdistricts.Partition partition = Subdistricts.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(partition.count(), 1, "the walled-off pocket is left out");
        helper.assertValueEqual(partition.areas().getFirst(), 52,
            "the large ground keeps its cells and the walls and pocket are left out");
        Set<Cell> covered = partition.parts().getFirst().cells();
        helper.assertFalse(covered.contains(column(fixture, 4, 2)) || covered.contains(column(fixture, 5, 2)),
            "the pocket is not part of any subdistrict");
        helper.succeed();
    }

    private static boolean keptMark(Colony colony, UUID id) {
        return Reader.of(colony.kept(Subdistricts.ID)).children("districts").stream()
            .anyMatch(entry -> entry.uuid("id").map(id::equals).orElse(false));
    }

    private static void assertChip(GameTestHelper helper, Line.Chip chip, Subdistricts.Partition partition,
            String source) {
        TranslatableContents title = contents(chip.title());
        helper.assertValueEqual(title.getKey(), CHIP, "the subdistrict chip names its count and areas");
        helper.assertValueEqual(title.getArgs()[0].toString(), String.valueOf(partition.count()),
            "the chip counts the parts");
        helper.assertValueEqual(title.getArgs()[1], partition.areas().stream().map(String::valueOf)
            .collect(Collectors.joining(" / ")), "the chip lists each part's area");
        TranslatableContents detail = contents(chip.detail());
        helper.assertValueEqual(detail.getKey(), DETAIL, "the chip's detail explains how the parts were made");
        Component made = (Component) detail.getArgs()[0];
        helper.assertValueEqual(contents(made).getKey(), "folkways.district.subdistrict.source." + source,
            "the chip names whether the parts are automatic or manual");
        helper.assertValueEqual(detail.getArgs()[1], title.getArgs()[1], "the detail repeats the areas");
        helper.assertValueEqual(chip.tone(), Line.Tone.NEUTRAL, "the subdistrict chip stays quiet");
    }

    private static Optional<Line.Chip> subdistrictChip(List<Line> lines) {
        for (Line line : lines) {
            if (line instanceof Line.Chips chips) {
                for (Line.Chip chip : chips.chips()) {
                    if (contents(chip.title()).getKey().equals(CHIP)) {
                        return Optional.of(chip);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static TranslatableContents contents(Component component) {
        if (component.getContents() instanceof TranslatableContents contents) {
            return contents;
        }
        throw new AssertionError("expected a translatable component, got " + component);
    }

    private static Cell column(DistrictGrowthGameTests.Fixture fixture, int x, int z) {
        return new Cell(fixture.origin.getX() + x, fixture.origin.getZ() + z);
    }

    private static Set<Cell> cells(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width, int depth) {
        Set<Cell> cells = new HashSet<>();
        for (int a = x; a < x + width; a++) {
            for (int b = z; b < z + depth; b++) {
                cells.add(column(fixture, a, b));
            }
        }
        return cells;
    }

    private static Map<Cell, Integer> flat(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width,
            int depth) {
        Map<Cell, Integer> ground = new HashMap<>();
        cells(fixture, x, z, width, depth).forEach(cell -> ground.put(cell, fixture.origin.getY() - 1));
        return ground;
    }

    private static District synthetic(ServerLevel level, UUID id, Map<Cell, Integer> ground) {
        Set<SurfaceCell> cells = new HashSet<>();
        ground.forEach((cell, y) -> cells.add(new SurfaceCell(new BlockPos(cell.x(), y, cell.z()), Direction.UP)));
        return new District(id, RESIDENTIAL, level.dimension().location(), new CompoundTag(), 0L, cells,
            null, 0, null, Map.of(), Map.of(), false, false);
    }
}
