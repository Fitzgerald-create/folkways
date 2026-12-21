package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRefused;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKinds;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.testing.Cleanup;
import java.util.ArrayList;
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
 * W66 + W75: a district's ground is divided into unified subareas by itself (fences, walls and height steps part
 * it), small parts fold into the part beside them or are left out, explicit subareas painted with the district tool
 * take priority, the facility card carries one quiet chip with the count and each part's area, and explicit
 * subareas share the one Parcel model (role/kind/owner/surface/height) with held-zone parcels.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class SubdistrictGameTests {

    private static final ResourceLocation RESIDENTIAL =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "residential");
    private static final ResourceLocation OLD_MARKS =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subdistrict_marks");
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
        Cleanup.on(helper, Subareas::forgetAll);
        UUID id = UUID.randomUUID();
        District park = fixture.paint(id, "zoo", fixture.rect(2, 1, 16, 12), new CompoundTag(), "");
        Set<Cell> zone = ColonyFront.of(fixture.colony).zone(id).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Subareas.forgetAll();

        Subareas.Listing whole = Subareas.of(fixture.level, fixture.colony, park);
        helper.assertFalse(whole.explicit(), "a park with no explicit subareas is split by itself");
        helper.assertValueEqual(whole.count(), 1, "an open park has one part");
        helper.assertValueEqual(whole.areas().getFirst(), zone.size(), "the open park's part is its whole ground");
        helper.assertTrue(Reader.of(fixture.colony.kept(OLD_MARKS)).keys().isEmpty(),
            "the old subdistrict_marks kept bag is absent");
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
        Subareas.forget(fixture.colony, id);
        Subareas.Listing fenced = Subareas.of(fixture.level, fixture.colony, park);
        helper.assertFalse(fenced.explicit(), "the fenced park is still split by itself");
        helper.assertValueEqual(fenced.count(), 2, "the inner fence parts the park in two");
        helper.assertTrue(fenced.subareas().stream().allMatch(part -> Subareas.area(part) >= 4),
            "both sides are large enough to stand: " + fenced.areas());
        Set<Cell> covered = new HashSet<>();
        fenced.subareas().forEach(part -> covered.addAll(columns(part)));
        Set<Cell> expected = new HashSet<>(zone);
        expected.removeAll(wall);
        helper.assertTrue(covered.equals(expected), "the two parts cover the ground outside the fence line");
        Line.Chip auto = subdistrictChip(facility.lines(fixture.level, Map.of())).orElseThrow();
        assertChip(helper, auto, fenced, "auto");

        // Explicit subareas take over completely; the rest of the ground forms one more part, kept across a reload.
        Set<Cell> marked = zone.stream().filter(cell -> !wall.contains(cell)).sorted().limit(3)
            .collect(Collectors.toCollection(HashSet::new));
        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, park, marked, false, null),
            "subareas inside the park are applied");
        Subareas.Listing explicit = Subareas.of(fixture.level, fixture.colony, park);
        helper.assertTrue(explicit.explicit(), "explicit subareas take priority over the automatic split");
        helper.assertValueEqual(explicit.count(), 2, "the marked group and the rest form two parts");
        helper.assertValueEqual(explicit.areas().getFirst(), 3, "the marked group keeps its own area");
        helper.assertValueEqual(explicit.areas().getLast(), zone.size() - 3, "the rest is one part");
        helper.assertTrue(keptMark(fixture.level, fixture.colony, id),
            "explicit subareas are kept in the colony's kept facilities data");
        helper.assertTrue(Reader.of(fixture.colony.kept(OLD_MARKS)).keys().isEmpty(),
            "explicit subareas never write the old subdistrict_marks kept bag");
        Line.Chip markedChip = subdistrictChip(facility.lines(fixture.level, Map.of())).orElseThrow();
        assertChip(helper, markedChip, explicit, "manual");

        Subareas.forgetAll();
        ColonyFront.forget(fixture.colony.id());
        Subareas.Listing reloaded = Subareas.of(fixture.level, fixture.colony, park);
        helper.assertTrue(reloaded.explicit() && reloaded.areas().equals(explicit.areas()),
            "explicit subareas are read back from the colony's kept facilities data: " + reloaded.areas());

        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, park, marked, true, null),
            "erasing the subareas is applied");
        Subareas.forget(fixture.colony, id);
        Subareas.Listing erased = Subareas.of(fixture.level, fixture.colony, park);
        helper.assertFalse(erased.explicit(), "erasing the last explicit cell hands the park back to the automatic split");
        helper.assertValueEqual(erased.count(), 2, "the inner fence still parts the park");

        // Taking the fence down leaves one part again, and a district without parts shows no chip.
        for (Cell cell : wall) {
            fixture.level.setBlockAndUpdate(new BlockPos(cell.x(), fixture.origin.getY(), cell.z()),
                Blocks.AIR.defaultBlockState());
        }
        Subareas.forget(fixture.colony, id);
        Subareas.Listing open = Subareas.of(fixture.level, fixture.colony, park);
        helper.assertValueEqual(open.count(), 1, "the park is whole again");
        helper.assertValueEqual(open.areas().getFirst(), zone.size(), "the open park's part is its whole ground");
        helper.assertTrue(subdistrictChip(facility.lines(fixture.level, Map.of())).isEmpty(),
            "one undivided part hides the chip again");

        // Deleting the district drops its explicit subareas.
        Set<Cell> again = new HashSet<>(marked);
        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, park, again, false, null),
            "the park can be marked again");
        helper.assertTrue(keptMark(fixture.level, fixture.colony, id), "the marked district is kept");
        Districts.delete(fixture.colony, id);
        helper.assertFalse(keptMark(fixture.level, fixture.colony, id),
            "deleting the district drops its explicit subareas");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void explicitSubareasGroupContinueAndErase(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 10);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        UUID id = UUID.randomUUID();
        District district = synthetic(fixture.level, id, flat(fixture, 0, 0, 6, 4));
        Subareas.forgetAll();

        Subareas.Listing initial = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertTrue(!initial.explicit() && initial.count() == 1 && initial.areas().getFirst() == 24,
            "an unmarked district splits by itself into its whole ground");

        Set<Cell> first = cells(fixture, 0, 0, 2, 1);
        first.add(column(fixture, 0, 1));
        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, district, first, false, null),
            "the first subarea stroke is applied");
        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, district,
            cells(fixture, 4, 0, 2, 1), false, null), "the second subarea stroke opens its own group");
        Subareas.Listing grouped = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertTrue(grouped.explicit(), "explicit subareas take over");
        helper.assertValueEqual(grouped.count(), 3, "two explicit groups and the rest");
        helper.assertValueEqual(grouped.areas().toString(), "[3, 2, 19]", "each group and the rest have their areas");
        String firstGroup = grouped.subareas().getFirst().id();
        helper.assertTrue(!firstGroup.isBlank() && !firstGroup.equals(ZoneParts.DEFAULT_ID),
            "an explicit part carries a stable id: " + firstGroup);
        helper.assertValueEqual(grouped.subareas().getLast().id(), ZoneParts.DEFAULT_ID, "the rest is the default part");

        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, district,
            Set.of(column(fixture, 2, 0)), false, firstGroup), "a stroke continuing a subarea keeps its id");
        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, district,
            Set.of(column(fixture, 4, 0)), false, firstGroup), "painting over another subarea moves its cell");
        Subareas.Listing moved = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(moved.areas().toString(), "[5, 1, 18]",
            "the continued subarea grew and took a cell from the other");

        Subareas.forgetAll();
        ColonyFront.forget(fixture.colony.id());
        Subareas.Listing reloaded = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertTrue(reloaded.explicit() && reloaded.areas().equals(moved.areas()),
            "explicit subareas survive forgetting the derived split and reloading the colony");

        helper.assertFalse(Subareas.paint(fixture.level, fixture.colony, district,
            Set.of(new Cell(fixture.origin.getX() + 99, fixture.origin.getZ() + 99)), false, null),
            "cells outside the district ground are ignored");
        Set<Cell> erase = cells(fixture, 0, 0, 6, 1);
        erase.add(column(fixture, 0, 1));
        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, district, erase, true, null),
            "erasing marked ground is applied");
        Subareas.Listing erased = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertFalse(erased.explicit(), "erasing every explicit cell hands the district back to the automatic split");
        helper.assertTrue(erased.count() == 1 && erased.areas().getFirst() == 24,
            "the unmarked district is whole again: " + erased.areas());
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void unifiedSubareasKeepSurfaceFacesKindAndOwner(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 10);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        UUID id = UUID.randomUUID();
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        Set<SurfaceCell> surfaces = new HashSet<>();
        ground.forEach((cell, y) -> surfaces.add(new SurfaceCell(new BlockPos(cell.x(), y, cell.z()), Direction.UP)));
        Cell corner = column(fixture, 0, 0);
        BlockPos top = new BlockPos(corner.x(), fixture.origin.getY() - 1, corner.z());
        BlockPos low = top.below(2);
        surfaces.add(new SurfaceCell(top, Direction.NORTH));
        surfaces.add(new SurfaceCell(low, Direction.DOWN));
        District district = syntheticSurfaces(fixture.level, id, surfaces);
        Subareas.forgetAll();

        Set<SubareaCell> keptCells = Set.of(SubareaCell.of(top, Direction.UP),
            SubareaCell.of(top, Direction.NORTH), SubareaCell.of(low, Direction.DOWN));
        Parcel kept = new Parcel("garden-1", ParcelRoles.CROP_PLOT, keptCells, ParcelSettings.empty(),
            Optional.of("Garden"), Optional.empty(), Optional.of(SubareaKinds.GARDEN),
            Optional.of(SubareaOwner.district(id)));
        ColonyFront front = ColonyFront.of(fixture.colony);
        front.setSubareas(fixture.level, SubareaOwner.district(id), List.of(kept));
        Subareas.forgetAll();

        Subareas.Listing listing = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertTrue(listing.explicit(), "stored district subareas stay explicit");
        helper.assertValueEqual(listing.count(), 2, "the explicit group and the unassigned rest form two parts");
        Parcel stored = front.subareas(fixture.level, SubareaOwner.district(id)).getFirst();
        helper.assertValueEqual(stored.kind(), Optional.of(SubareaKinds.GARDEN), "kind metadata is kept");
        helper.assertValueEqual(stored.role(), ParcelRoles.CROP_PLOT, "the parcel role is kept");
        helper.assertValueEqual(stored.owner(), Optional.of(SubareaOwner.district(id)), "the district owner is kept");
        helper.assertTrue(stored.subareaCells().equals(keptCells),
            "district surfaces keep their faces and heights: " + stored.subareaCells());
        helper.assertValueEqual(Subareas.area(stored), 1, "area counts the ground columns of the unified group");
        helper.assertValueEqual(Subareas.area(listing.subareas().getLast()), 7, "the rest is seven ground columns");

        // Painting a district column carries every stored surface of that column into the explicit group.
        UUID paintedId = UUID.randomUUID();
        Set<SurfaceCell> paintedSurfaces = new HashSet<>(surfaces);
        District painted = syntheticSurfaces(fixture.level, paintedId, paintedSurfaces);
        helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, painted, Set.of(corner), false, null),
            "painting a district column is applied");
        Subareas.Listing paintedListing = Subareas.of(fixture.level, fixture.colony, painted);
        Set<SubareaCell> paintedCells = paintedListing.subareas().getFirst().subareaCells();
        helper.assertTrue(paintedCells.contains(SubareaCell.of(top, Direction.UP))
                && paintedCells.contains(SubareaCell.of(top, Direction.NORTH))
                && paintedCells.contains(SubareaCell.of(low, Direction.DOWN)),
            "painting keeps every surface and height of the column: " + paintedCells);
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void unifiedSubareaLimitRefusesWithoutLosingBlocks(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 16, 8);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        UUID id = UUID.randomUUID();
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 13, 5);
        District district = synthetic(fixture.level, id, ground);
        Subareas.forgetAll();
        List<Cell> order = ground.keySet().stream().sorted().toList();
        for (int index = 0; index < 63; index++) {
            helper.assertTrue(Subareas.paint(fixture.level, fixture.colony, district, Set.of(order.get(index)),
                false, null), "subarea " + index + " is accepted");
        }
        Subareas.Listing allowed = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(allowed.count(), 64, "sixty-three explicit groups plus the implicit rest fit");
        helper.assertValueEqual(allowed.areas().stream().mapToInt(Integer::intValue).sum(), 65,
            "every ground column is accounted for");

        ParcelRefused refusal = null;
        try {
            Subareas.paint(fixture.level, fixture.colony, district, Set.of(order.get(63)), false, null);
        } catch (ParcelRefused refused) {
            refusal = refused;
        }
        helper.assertTrue(refusal != null && refusal.reason() == ParcelRefused.Reason.TOO_MANY,
            "a sixty-fifth subarea is refused explicitly");
        helper.assertValueEqual(ColonyFront.of(fixture.colony)
            .subareas(fixture.level, SubareaOwner.district(id)).size(), 63,
            "the refused stroke leaves stored subareas unchanged");
        Subareas.Listing after = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(after.count(), 64, "the refused stroke loses no subarea");
        helper.assertValueEqual(after.areas().stream().mapToInt(Integer::intValue).sum(), 65,
            "the refused stroke loses no ground column");
        helper.assertValueEqual(after.areas().getLast(), 2, "the implicit rest keeps its two unassigned columns");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void smallRaisedPartFoldsIntoThePartBesideIt(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 8);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 8, 4);
        // A strip of three steps up by two: too high to walk across, and smaller than the threshold.
        for (int x = 0; x < 3; x++) {
            ground.put(column(fixture, x, 2), fixture.origin.getY() + 1);
        }
        District district = synthetic(fixture.level, UUID.randomUUID(), ground);
        Subareas.forgetAll();
        Subareas.Listing partition = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertFalse(partition.explicit(), "no explicit subareas: split by itself");
        helper.assertValueEqual(partition.count(), 1, "the small raised strip folds into the part beside it");
        helper.assertValueEqual(partition.areas().getFirst(), 32, "no ground is lost in the fold");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void raisedPartAtTheThresholdStandsApart(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 10);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 10, 5);
        // A raised square of four cells: exactly the default threshold, so it stands on its own.
        for (int x = 2; x <= 3; x++) {
            for (int z = 2; z <= 3; z++) {
                ground.put(column(fixture, x, z), fixture.origin.getY() + 1);
            }
        }
        District district = synthetic(fixture.level, UUID.randomUUID(), ground);
        Subareas.forgetAll();
        Subareas.Listing partition = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(partition.count(), 2, "a part at the threshold stands apart");
        helper.assertValueEqual(partition.areas().toString(), "[46, 4]", "the raised square keeps its four cells");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void smallPocketWalledOffIsLeftOut(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 10);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 10, 6);
        District district = synthetic(fixture.level, UUID.randomUUID(), ground);
        // A two-cell pocket walled off from the large ground around it; it touches no other part.
        int[][] wall = {{3, 2}, {6, 2}, {4, 1}, {5, 1}, {4, 3}, {5, 3}};
        for (int[] at : wall) {
            fixture.level.setBlockAndUpdate(fixture.origin.offset(at[0], 0, at[1]),
                Blocks.STONE_BRICKS.defaultBlockState());
        }
        Subareas.forgetAll();
        Subareas.Listing partition = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(partition.count(), 1, "the walled-off pocket is left out");
        helper.assertValueEqual(partition.areas().getFirst(), 52,
            "the large ground keeps its cells and the walls and pocket are left out");
        Set<Cell> covered = columns(partition.subareas().getFirst());
        helper.assertFalse(covered.contains(column(fixture, 4, 2)) || covered.contains(column(fixture, 5, 2)),
            "the pocket is not part of any subarea");
        helper.succeed();
    }

    private static boolean keptMark(ServerLevel level, Colony colony, UUID id) {
        ColonyFront front = ColonyFront.of(colony);
        return !front.subareas(level, SubareaOwner.district(id)).isEmpty()
            || !front.subareas(level, SubareaOwner.heldZone(id)).isEmpty();
    }

    private static Set<Cell> columns(Parcel parcel) {
        Set<Cell> columns = new HashSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        return columns;
    }

    private static void assertChip(GameTestHelper helper, Line.Chip chip, Subareas.Listing listing,
            String source) {
        TranslatableContents title = contents(chip.title());
        helper.assertValueEqual(title.getKey(), CHIP, "the subdistrict chip names its count and areas");
        helper.assertValueEqual(title.getArgs()[0].toString(), String.valueOf(listing.count()),
            "the chip counts the parts");
        helper.assertValueEqual(title.getArgs()[1], listing.areas().stream().map(String::valueOf)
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
        return syntheticSurfaces(level, id, cells);
    }

    private static District syntheticSurfaces(ServerLevel level, UUID id, Set<SurfaceCell> cells) {
        return new District(id, RESIDENTIAL, level.dimension().location(), new CompoundTag(), 0L, cells,
            null, 0, null, Map.of(), Map.of(), false, false);
    }
}
