package io.github.izakyl.folkways.core.parcel.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class CropPlanTest {

    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");
    private static final ResourceLocation POTATOES = ResourceLocation.withDefaultNamespace("potatoes");

    @Test
    public void factoriesAndValidationCoverEveryKind() {
        assertEquals(CropPlan.Kind.SINGLE, CropPlan.single(WHEAT).kind());
        assertEquals(CropPlan.Kind.FALLOW, CropPlan.fallow().kind());
        assertTrue(CropPlan.fallow().rests());
        assertFalse(CropPlan.single(WHEAT).rests());
        assertTrue(CropPlan.fallow().crops().isEmpty());
        assertTrue(CropPlan.single(WHEAT).periods().isEmpty());
        assertEquals(List.of(CropPlan.Kind.SINGLE, CropPlan.Kind.MIX_STRIPES, CropPlan.Kind.MIX_CHECKER,
            CropPlan.Kind.ROTATION, CropPlan.Kind.FALLOW), List.of(CropPlan.Kind.values()));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.single(WHEAT).equals(
            new CropPlan(CropPlan.Kind.SINGLE, List.of(WHEAT, CARROTS), 0, CropPlan.Trigger.HARVEST, 1)));
        assertThrows(IllegalArgumentException.class, () -> new CropPlan(CropPlan.Kind.FALLOW, List.of(WHEAT), 0,
            CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.mixStripes(List.of(WHEAT)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.mixChecker(List.of(WHEAT)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.mixStripes(List.of(WHEAT, WHEAT)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(), 0, CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT), 64,
            CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT), 0,
            CropPlan.Trigger.HARVEST, 0));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT, CARROTS), 0,
            CropPlan.Trigger.HARVEST, List.of(1)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT, CARROTS), 0,
            CropPlan.Trigger.HARVEST, List.of(1, 0)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT), 0,
            CropPlan.Trigger.HARVEST, List.of(CropPlan.MAX_PERIOD + 1)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT, CARROTS, POTATOES,
            WHEAT), 0, CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(
            List.of(WHEAT, CARROTS, POTATOES, WHEAT, ResourceLocation.withDefaultNamespace("beetroots")), 0,
            CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.Kind.parse("unknown"));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.Kind.parse("nursery"));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.Trigger.parse("unknown"));
        assertEquals(5, CropPlan.Kind.values().length);
    }

    @Test
    public void stripesRunAlongTheLongAxisAndCheckerAlternatesCells() {
        CropPlan stripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS));
        assertEquals(0, stripes.patternIndex(0, 0, 4, 2));
        assertEquals(0, stripes.patternIndex(1, 1, 4, 2));
        assertEquals(1, stripes.patternIndex(2, 0, 4, 2));
        assertEquals(1, stripes.patternIndex(3, 1, 4, 2));
        // A parcel deeper than wide stripes along z.
        assertEquals(0, stripes.patternIndex(0, 0, 2, 4));
        assertEquals(0, stripes.patternIndex(1, 1, 2, 4));
        assertEquals(1, stripes.patternIndex(0, 2, 2, 4));
        assertEquals(1, stripes.patternIndex(1, 3, 2, 4));

        CropPlan checker = CropPlan.mixChecker(List.of(WHEAT, CARROTS, POTATOES));
        assertEquals(0, checker.patternIndex(0, 0, 3, 3));
        assertEquals(1, checker.patternIndex(1, 0, 3, 3));
        assertEquals(2, checker.patternIndex(2, 0, 3, 3));
        assertEquals(1, checker.patternIndex(0, 1, 3, 3));
        assertEquals(2, checker.patternIndex(1, 1, 3, 3));
        assertEquals(0, checker.patternIndex(2, 1, 3, 3));

        // On a rectangular parcel the actual-cell layout keeps the same pattern as the box formula.
        Set<BlockPos> box = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 2; z++) {
                box.add(new BlockPos(x, 0, z));
            }
        }
        Map<BlockPos, Integer> layout = stripes.assignments(box);
        assertEquals(box, layout.keySet());
        assertEquals(0, (int) layout.get(new BlockPos(0, 0, 0)));
        assertEquals(0, (int) layout.get(new BlockPos(1, 0, 1)));
        assertEquals(1, (int) layout.get(new BlockPos(2, 0, 0)));
        assertEquals(1, (int) layout.get(new BlockPos(3, 0, 1)));
        assertStripes(layout, box, 2);

        // Three crops band a side of eight columns into widths 3, 3, 2: the remainder goes to the first bands.
        CropPlan three = CropPlan.mixStripes(List.of(WHEAT, CARROTS, POTATOES));
        Set<BlockPos> row = new LinkedHashSet<>();
        for (int x = 0; x < 8; x++) {
            row.add(new BlockPos(x, 0, 0));
        }
        Map<BlockPos, Integer> rowLayout = three.assignments(row);
        assertEquals(0, (int) rowLayout.get(new BlockPos(0, 0, 0)));
        assertEquals(0, (int) rowLayout.get(new BlockPos(2, 0, 0)));
        assertEquals(1, (int) rowLayout.get(new BlockPos(3, 0, 0)));
        assertEquals(1, (int) rowLayout.get(new BlockPos(5, 0, 0)));
        assertEquals(2, (int) rowLayout.get(new BlockPos(6, 0, 0)));
        assertEquals(2, (int) rowLayout.get(new BlockPos(7, 0, 0)));
        assertStripes(rowLayout, row, 3);
    }

    @Test
    public void actualCellLayoutsStayRegularOnIrregularParcels() {
        CropPlan stripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS, POTATOES));
        CropPlan checker = CropPlan.mixChecker(List.of(WHEAT, CARROTS, POTATOES));

        // An L-shape: one long row and one long column; the box is four by four, so stripes split x into 2, 1, 1.
        Set<BlockPos> lShape = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            lShape.add(new BlockPos(x, 0, 0));
        }
        for (int z = 1; z < 4; z++) {
            lShape.add(new BlockPos(0, 0, z));
        }
        Map<BlockPos, Integer> lStripes = stripes.assignments(lShape);
        assertCovers(lStripes, lShape, 3);
        assertStripes(lStripes, lShape, 3);
        assertEquals(0, (int) lStripes.get(new BlockPos(0, 0, 0)));
        assertEquals(0, (int) lStripes.get(new BlockPos(1, 0, 0)));
        assertEquals(1, (int) lStripes.get(new BlockPos(2, 0, 0)));
        assertEquals(2, (int) lStripes.get(new BlockPos(3, 0, 0)));
        assertEquals(0, (int) lStripes.get(new BlockPos(0, 0, 3)));
        assertEquals(List.of(WHEAT, CARROTS, POTATOES), stripes.assignedCrops(lShape));
        Map<BlockPos, Integer> lChecker = checker.assignments(lShape);
        assertCovers(lChecker, lShape, 3);
        assertChecker(lChecker, lShape, 3);
        assertEquals(0, (int) lChecker.get(new BlockPos(3, 0, 0)));
        assertEquals(2, (int) lChecker.get(new BlockPos(0, 0, 2)));

        // A parcel cut in two by a road: straight equal-width bands ignore the gap and continue across it.
        Set<BlockPos> cut = new LinkedHashSet<>();
        for (int z = 0; z < 2; z++) {
            for (int x : new int[] {0, 4}) {
                cut.add(new BlockPos(x, 0, z));
                cut.add(new BlockPos(x + 1, 0, z));
            }
        }
        CropPlan twoStripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS));
        Map<BlockPos, Integer> cutLayout = twoStripes.assignments(cut);
        assertCovers(cutLayout, cut, 2);
        assertStripes(cutLayout, cut, 2);
        assertEquals(0, (int) cutLayout.get(new BlockPos(0, 0, 0)));
        assertEquals(0, (int) cutLayout.get(new BlockPos(1, 0, 1)));
        assertEquals(1, (int) cutLayout.get(new BlockPos(4, 0, 0)));
        assertEquals(1, (int) cutLayout.get(new BlockPos(5, 0, 1)));
        // A road cutting through the middle of a band leaves both remaining columns in the same straight band.
        Set<BlockPos> splitBand = new LinkedHashSet<>();
        for (int z = 0; z < 2; z++) {
            for (int x : new int[] {0, 2, 3, 5}) {
                splitBand.add(new BlockPos(x, 0, z));
            }
        }
        Map<BlockPos, Integer> splitLayout = twoStripes.assignments(splitBand);
        assertStripes(splitLayout, splitBand, 2);
        assertEquals(0, (int) splitLayout.get(new BlockPos(0, 0, 0)));
        assertEquals(0, (int) splitLayout.get(new BlockPos(2, 0, 1)));
        assertEquals(1, (int) splitLayout.get(new BlockPos(3, 0, 0)));
        assertEquals(1, (int) splitLayout.get(new BlockPos(5, 0, 1)));
        // A checkerboard keeps the same parity on both sides of the gap; the road only removes cells.
        Map<BlockPos, Integer> cutChecker = checker.assignments(cut);
        assertChecker(cutChecker, cut, 3);

        // A hole and a missing corner never repaint cells or rebalance stripes: the bands stay 2, 1, 1 wide.
        Set<BlockPos> holed = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                if (x == 0 && z == 0 || x == 2 && z == 1) {
                    continue;
                }
                holed.add(new BlockPos(x, 0, z));
            }
        }
        Map<BlockPos, Integer> holedStripes = stripes.assignments(holed);
        assertCovers(holedStripes, holed, 3);
        assertStripes(holedStripes, holed, 3);
        assertEquals(0, (int) holedStripes.get(new BlockPos(1, 0, 3)));
        assertEquals(1, (int) holedStripes.get(new BlockPos(2, 0, 3)));
        assertEquals(2, (int) holedStripes.get(new BlockPos(3, 0, 3)));
        Map<BlockPos, Integer> holedChecker = checker.assignments(holed);
        assertCovers(holedChecker, holed, 3);
        assertChecker(holedChecker, holed, 3);
        assertEquals(List.of(WHEAT, CARROTS, POTATOES), checker.assignedCrops(holed));

        // A single line every other column only reaches one checker parity: the pattern is kept and the other
        // crop stays unused rather than one cell being repainted out of the pattern.
        Set<BlockPos> sparse = new LinkedHashSet<>();
        sparse.add(new BlockPos(0, 0, 0));
        sparse.add(new BlockPos(2, 0, 0));
        sparse.add(new BlockPos(4, 0, 0));
        CropPlan twoCheckers = CropPlan.mixChecker(List.of(WHEAT, CARROTS));
        Map<BlockPos, Integer> sparseLayout = twoCheckers.assignments(sparse);
        assertChecker(sparseLayout, sparse, 2);
        assertEquals(0, (int) sparseLayout.get(new BlockPos(0, 0, 0)));
        assertEquals(0, (int) sparseLayout.get(new BlockPos(4, 0, 0)));
        assertEquals(List.of(WHEAT), twoCheckers.assignedCrops(sparse));

        // A side narrower than the crop count gives each column its own band and leaves later crops unused.
        Set<BlockPos> narrow = new LinkedHashSet<>();
        for (int z = 0; z < 2; z++) {
            narrow.add(new BlockPos(0, 0, z));
            narrow.add(new BlockPos(1, 0, z));
        }
        Map<BlockPos, Integer> narrowLayout = stripes.assignments(narrow);
        assertCovers(narrowLayout, narrow, 3);
        assertStripes(narrowLayout, narrow, 3);
        assertEquals(0, (int) narrowLayout.get(new BlockPos(0, 0, 1)));
        assertEquals(1, (int) narrowLayout.get(new BlockPos(1, 0, 1)));
        assertEquals(List.of(WHEAT, CARROTS), stripes.assignedCrops(narrow));

        // Fewer cells than crops: every cell gets exactly one crop; named crops without a cell are not counted.
        Set<BlockPos> single = Set.of(new BlockPos(0, 0, 0));
        Map<BlockPos, Integer> singleLayout = stripes.assignments(single);
        assertCovers(singleLayout, single, 3);
        assertEquals(0, (int) singleLayout.get(new BlockPos(0, 0, 0)));
        assertEquals(List.of(WHEAT), stripes.assignedCrops(single));
        assertEquals(Map.of(), CropPlan.fallow().assignments(lShape));
        assertTrue(CropPlan.fallow().assignedCrops(lShape).isEmpty());
        Map<BlockPos, Integer> rotationLayout = CropPlan.rotation(List.of(WHEAT, CARROTS), 0,
            CropPlan.Trigger.DAYS, List.of(2, 3)).assignments(lShape);
        assertCovers(rotationLayout, lShape, 1);
    }

    private static void assertCovers(Map<BlockPos, Integer> layout, Set<BlockPos> cells, int crops) {
        assertEquals("every cell gets exactly one crop", cells, layout.keySet());
        assertEquals("no cell outside the parcel is assigned", layout.size(), cells.size());
        assertTrue("crop indexes stay inside the plan",
            layout.values().stream().allMatch(index -> index >= 0 && index < crops));
    }

    /** Fixes the checker rule: from the box corner, a cell takes (dx + dz) mod crops; adjacent cells differ. */
    private static void assertChecker(Map<BlockPos, Integer> layout, Set<BlockPos> cells, int crops) {
        int minX = cells.stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int minZ = cells.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        for (BlockPos cell : cells) {
            int expected = Math.floorMod((cell.getX() - minX) + (cell.getZ() - minZ), crops);
            assertEquals("checker parity at " + cell, expected, (int) layout.get(cell));
        }
        for (BlockPos cell : cells) {
            for (BlockPos other : cells) {
                if (other.getY() == cell.getY()
                        && Math.abs(other.getX() - cell.getX()) + Math.abs(other.getZ() - cell.getZ()) == 1) {
                    assertTrue("neighbours " + cell + " and " + other + " grow different crops",
                        !layout.get(cell).equals(layout.get(other)));
                }
            }
        }
    }

    /**
     * Fixes the stripe rule: straight equal-width bands across the longer side of the box, the remainder on the
     * first bands; the band only depends on the column offset, never on how many cells the shape leaves it.
     */
    private static void assertStripes(Map<BlockPos, Integer> layout, Set<BlockPos> cells, int crops) {
        int minX = cells.stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int minZ = cells.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        int maxX = cells.stream().mapToInt(BlockPos::getX).max().orElseThrow();
        int maxZ = cells.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
        int width = maxX - minX + 1;
        int depth = maxZ - minZ + 1;
        boolean alongX = width >= depth;
        int span = alongX ? width : depth;
        for (BlockPos cell : cells) {
            int offset = (alongX ? cell.getX() - minX : cell.getZ() - minZ);
            int expected = span >= crops ? (int) ((long) offset * crops / span) : offset;
            assertEquals("stripe band at " + cell, expected, (int) layout.get(cell));
        }
        for (int band = 0; band < crops; band++) {
            int expectedWidth = span >= crops
                ? span / crops + (band < span % crops ? 1 : 0)
                : (band < span ? 1 : 0);
            int first = -1;
            int last = -1;
            for (BlockPos cell : cells) {
                if ((int) layout.get(cell) == band) {
                    int offset = alongX ? cell.getX() - minX : cell.getZ() - minZ;
                    if (first < 0 || offset < first) {
                        first = offset;
                    }
                    if (offset > last) {
                        last = offset;
                    }
                }
            }
            if (first >= 0) {
                int bandStart = 0;
                for (int earlier = 0; earlier < band; earlier++) {
                    bandStart += span >= crops
                        ? span / crops + (earlier < span % crops ? 1 : 0)
                        : (earlier < span ? 1 : 0);
                }
                assertTrue("band " + band + " stays inside its straight columns",
                    first >= bandStart && last < bandStart + expectedWidth);
            }
        }
    }

    @Test
    public void rotationCyclesWrapWithParcelOffsetsAndSkipFallowMarker() {
        CropPlan rotation = CropPlan.rotation(List.of(WHEAT, CARROTS, CropPlan.FALLOW_CROP), 4,
            CropPlan.Trigger.HARVEST, List.of(2, 3, 1));
        assertEquals(List.of(WHEAT, CARROTS), rotation.grownCrops());
        assertEquals(List.of(2, 3, 1), rotation.periods());
        assertEquals(2, rotation.stepPeriod(0));
        assertEquals(3, rotation.stepPeriod(1));
        assertEquals(1, rotation.stepPeriod(2));
        assertEquals(2, rotation.stepPeriod(3));
        assertEquals(WHEAT, rotation.rotationCrop(0, 0).orElseThrow());
        assertEquals(CARROTS, rotation.rotationCrop(1, 0).orElseThrow());
        assertTrue(rotation.rotationCrop(2, 0).isEmpty());
        assertEquals(WHEAT, rotation.rotationCrop(3, 0).orElseThrow());
        assertEquals(WHEAT, rotation.rotationCrop(2, 1).orElseThrow());
        assertEquals(CARROTS, rotation.rotationCrop(3, 1).orElseThrow());
        assertEquals(WHEAT, rotation.rotationCrop(1, 2).orElseThrow());
        assertEquals(POTATOES, CropPlan.rotation(List.of(POTATOES), 1, CropPlan.Trigger.DAYS, 30)
            .rotationCrop(2, 5).orElseThrow());
        assertEquals(List.of(30), CropPlan.rotation(List.of(POTATOES), 1, CropPlan.Trigger.DAYS, 30).periods());
        assertEquals(1, CropPlan.single(WHEAT).stepPeriod(4));
        assertTrue(CropPlan.single(WHEAT).rotationCrop(0, 0).isEmpty());
    }

    @Test
    public void plansSaveAndLoadWithFormatThreeAndLegacyFormats() {
        CropPlan original = CropPlan.rotation(List.of(WHEAT, CARROTS, CropPlan.FALLOW_CROP), 7,
            CropPlan.Trigger.DAYS, List.of(2, 3, 1)).withPreferPremium(true);
        CompoundTag saved = original.save();
        assertEquals(3, saved.getInt("format"));
        assertEquals(3, CropPlan.FORMAT);
        assertEquals(List.of(2, 3, 1), original.periods());
        assertTrue(saved.getBoolean("prefer_premium"));
        assertFalse("format three writes per-step periods, not the old single period", saved.contains("period"));
        assertEquals(List.of(2, 3, 1), saved.getList("periods", net.minecraft.nbt.Tag.TAG_INT).stream()
            .map(tag -> ((net.minecraft.nbt.IntTag) tag).getAsInt()).toList());
        assertEquals(original, CropPlan.load(saved));
        assertFalse(CropPlan.single(WHEAT).preferPremium());
        assertTrue(CropPlan.single(WHEAT).withPreferPremium(true).preferPremium());
        assertEquals(CropPlan.mixChecker(List.of(WHEAT, CARROTS)),
            CropPlan.load(CropPlan.mixChecker(List.of(WHEAT, CARROTS)).save()));
        assertEquals(CropPlan.fallow(), CropPlan.load(CropPlan.fallow().save()));

        CompoundTag legacyTwo = original.save();
        legacyTwo.putInt("format", 2);
        legacyTwo.remove("periods");
        legacyTwo.putInt("period", 5);
        CropPlan readTwo = CropPlan.load(legacyTwo);
        assertEquals(CropPlan.Kind.ROTATION, readTwo.kind());
        assertEquals("a format-two plan spreads its single period over every step", List.of(5, 5, 5),
            readTwo.periods());
        assertTrue("a format-two plan keeps its premium-first flag", readTwo.preferPremium());

        CompoundTag legacyOne = legacyTwo.copy();
        legacyOne.putInt("format", 1);
        legacyOne.remove("prefer_premium");
        CropPlan readOne = CropPlan.load(legacyOne);
        assertEquals(CropPlan.Kind.ROTATION, readOne.kind());
        assertEquals(List.of(5, 5, 5), readOne.periods());
        assertFalse("a legacy plan without the flag reads premium-first off", readOne.preferPremium());

        CompoundTag legacySingle = CropPlan.single(WHEAT).save();
        legacySingle.putInt("format", 2);
        legacySingle.remove("periods");
        legacySingle.putInt("period", 1);
        assertEquals(CropPlan.single(WHEAT), CropPlan.load(legacySingle));

        CompoundTag badFormat = original.save();
        badFormat.putInt("format", 4);
        assertThrows(IllegalArgumentException.class, () -> CropPlan.load(badFormat));
        CompoundTag badPeriods = original.save();
        net.minecraft.nbt.ListTag wrong = new net.minecraft.nbt.ListTag();
        wrong.add(net.minecraft.nbt.IntTag.valueOf(1));
        badPeriods.put("periods", wrong);
        assertThrows(IllegalArgumentException.class, () -> CropPlan.load(badPeriods));
        CompoundTag legacyNursery = new CompoundTag();
        legacyNursery.putInt("format", 1);
        legacyNursery.putString("kind", "nursery");
        legacyNursery.put("crops", new net.minecraft.nbt.ListTag());
        assertThrows(IllegalArgumentException.class, () -> CropPlan.load(legacyNursery));
        CompoundTag badKind = new CompoundTag();
        badKind.putInt("format", 3);
        badKind.putString("kind", "missing");
        assertThrows(IllegalArgumentException.class, () -> CropPlan.load(badKind));
    }
}
