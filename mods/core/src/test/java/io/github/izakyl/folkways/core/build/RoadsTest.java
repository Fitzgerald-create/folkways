package io.github.izakyl.folkways.core.build;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.Test;

public final class RoadsTest {

    @Test
    public void neighboursAreTheFourHorizontalCells() {
        Cell centre = new Cell(4, -2);
        Set<Cell> neighbours = Set.copyOf(Roads.neighbours(centre));
        assertEquals(Set.of(new Cell(5, -2), new Cell(3, -2), new Cell(4, -1), new Cell(4, -3)), neighbours);
    }

    @Test
    public void touchesCoversTheColumnItselfAndItsFourNeighboursOnly() {
        Set<Cell> roads = Set.of(new Cell(0, 0));
        assertTrue(Roads.touches(roads, new Cell(0, 0)));
        assertTrue(Roads.touches(roads, new Cell(1, 0)));
        assertTrue(Roads.touches(roads, new Cell(-1, 0)));
        assertTrue(Roads.touches(roads, new Cell(0, 1)));
        assertTrue(Roads.touches(roads, new Cell(0, -1)));
        assertFalse(Roads.touches(roads, new Cell(1, 1)));
        assertFalse(Roads.touches(roads, new Cell(2, 0)));
        assertFalse(Roads.touches(Set.of(), new Cell(0, 0)));
    }

    @Test
    public void touchesAnyReportsWhetherAnyCellTouchesARoad() {
        Set<Cell> roads = Set.of(new Cell(3, 3));
        assertFalse(Roads.touchesAny(roads, List.of(new Cell(0, 0), new Cell(5, 5))));
        assertTrue(Roads.touchesAny(roads, List.of(new Cell(0, 0), new Cell(4, 3))));
        assertFalse(Roads.touchesAny(Set.of(), List.of(new Cell(3, 3))));
        assertFalse(Roads.touchesAny(roads, List.of()));
    }

    @Test
    public void nearestChoosesClosestThenNaturalOrderAndRespectsTheFilter() {
        Cell centre = new Cell(0, 0);
        List<Cell> roads = List.of(new Cell(2, 0), new Cell(-2, 0), new Cell(0, 3), new Cell(5, 0));
        Optional<Cell> nearest = Roads.nearest(roads, centre, cell -> true);
        assertTrue(nearest.isPresent());
        assertEquals(new Cell(-2, 0), nearest.get());
        Optional<Cell> filtered = Roads.nearest(roads, centre, cell -> cell.x() >= 0);
        assertEquals(new Cell(2, 0), filtered.get());
        assertTrue(Roads.nearest(roads, centre, cell -> cell.distance(centre) > 10).isEmpty());
    }
}
