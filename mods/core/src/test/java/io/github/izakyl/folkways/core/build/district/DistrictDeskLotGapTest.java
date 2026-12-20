package io.github.izakyl.folkways.core.build.district;

import static org.junit.Assert.assertEquals;

import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.DistrictPlanner.Parameters;
import io.github.izakyl.folkways.core.build.district.DistrictPlanner.Range;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/** The reason a lot kind shows when it planned no lot, and the least ground it asks for. */
public final class DistrictDeskLotGapTest {

    // The shipped residential lot parameters: at least 17 by 17 cells on a 3 wide street.
    private static final Parameters RESIDENTIAL = new Parameters(new Range(17, 27), new Range(17, 36),
        1, 972, 3, 64, 0.8D, true);

    @Test
    public void groundSmallerThanTheLeastLotReportsArea() {
        assertEquals("area", DistrictDesk.lotGap(rect(10, 10), RESIDENTIAL, true));
        assertEquals("a floor below the least 17 by 17 lot is an area gap even before size or frontage",
            "area", DistrictDesk.lotGap(rect(16, 16), RESIDENTIAL, false));
    }

    @Test
    public void groundTooNarrowOrShallowReportsSize() {
        // 20 by 16: enough cells (320 >= 289) but no 17 by 17 rectangle fits.
        assertEquals("size", DistrictDesk.lotGap(rect(20, 16), RESIDENTIAL, true));
        assertEquals("size", DistrictDesk.lotGap(rect(16, 20), RESIDENTIAL, true));
    }

    @Test
    public void boundingBoxIsNotEnoughWhenTheGroundHasAHoleOrGap() {
        // 18 by 18 with its middle two columns missing: 324 - 36 = 288 cells, just below the least lot.
        Set<Cell> broken = rect(18, 18);
        for (int z = 0; z < 18; z++) {
            broken.remove(new Cell(8, z));
            broken.remove(new Cell(9, z));
        }
        assertEquals("a missing band reduces the floor below the least lot",
            "area", DistrictDesk.lotGap(broken, RESIDENTIAL, true));
        // 20 by 20 with a 2 by 2 hole in the middle: 396 cells enough in total, but no 17 by 17 rectangle
        // fits without the hole.
        Set<Cell> holed = rect(20, 20);
        for (int x = 9; x <= 10; x++) {
            for (int z = 9; z <= 10; z++) {
                holed.remove(new Cell(x, z));
            }
        }
        assertEquals("plenty of cells do not make a whole lot",
            "size", DistrictDesk.lotGap(holed, RESIDENTIAL, true));
    }

    @Test
    public void enoughGoodGroundWithoutARoadReportsFrontage() {
        assertEquals("frontage", DistrictDesk.lotGap(rect(20, 20), RESIDENTIAL, false));
        assertEquals("with a road side, ground that still planned no lot is reported by its size",
            "size", DistrictDesk.lotGap(rect(20, 20), RESIDENTIAL, true));
    }

    private static Set<Cell> rect(int width, int depth) {
        Set<Cell> cells = new HashSet<>();
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                cells.add(new Cell(x, z));
            }
        }
        return cells;
    }
}
