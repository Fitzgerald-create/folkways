package io.github.izakyl.folkways.core.scenery.api;

import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.Subdistricts;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Whether a field or venue zone actually reaches a road. A zone is split into its subdistricts (the same parts the
 * district tool shows: held field zone ground for a field district, painted floor cells otherwise, or the zone's own
 * cells when no district carries that id). A part counts as reachable when any of its cells is a road column, or
 * touches one of the four horizontal neighbours; a district's own ground left outside its parts (a field's fence
 * ring and gate ground, between the held zone and the road beside it) also bridges that last step, so a fenced
 * park beside a road is reached. The returned share is the reachable part area over the total part
 * area: 1 when every part touches a road, 0 when none does, and the accessible fraction for a partly connected zone.
 * The road columns come from {@link Districts#roads(Colony, ServerLevel)}, the same unified road judgement every
 * gate and approach check reads, and nothing here caches beyond that call: the callers' own scenery/presence caches
 * already refresh on road mark, district and building revisions.
 */
public final class SceneryAccess {

    private SceneryAccess() {
    }

    /** The reachable share of a zone in 0..1: 1 when it touches a road, 0 when none of its parts does. */
    public static double share(ServerLevel level, Colony colony, UUID zoneId, Set<BlockPos> cells) {
        if (level == null || colony == null || cells == null || cells.isEmpty()) {
            return 0.0D;
        }
        Set<Cell> roads = Districts.roads(colony, level);
        if (roads.isEmpty()) {
            return 0.0D;
        }
        District district = districtOf(level, colony, zoneId);
        List<Set<Cell>> parts = parts(level, colony, district, cells);
        Set<Cell> apron = apron(district, parts);
        int total = 0;
        int reachable = 0;
        for (Set<Cell> part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            total += part.size();
            if (touchesRoad(part, apron, roads)) {
                reachable += part.size();
            }
        }
        return total == 0 ? 0.0D : (double) reachable / (double) total;
    }

    private static District districtOf(ServerLevel level, Colony colony, UUID zoneId) {
        if (zoneId == null) {
            return null;
        }
        for (District found : Districts.all(colony)) {
            if (found.id().equals(zoneId) && found.dimension().equals(level.dimension().location())) {
                return found;
            }
        }
        return null;
    }

    private static List<Set<Cell>> parts(ServerLevel level, Colony colony, District district, Set<BlockPos> cells) {
        List<Set<Cell>> parts = new ArrayList<>();
        if (district != null) {
            Subdistricts.Partition partition = Subdistricts.of(level, colony, district);
            for (Subdistricts.Part part : partition.parts()) {
                if (!part.cells().isEmpty()) {
                    parts.add(part.cells());
                }
            }
        }
        if (parts.isEmpty()) {
            Set<Cell> whole = new HashSet<>();
            for (BlockPos pos : cells) {
                whole.add(new Cell(pos.getX(), pos.getZ()));
            }
            if (!whole.isEmpty()) {
                parts.add(whole);
            }
        }
        return parts;
    }

    /**
     * The district's floor columns left outside its parts: a field district's fence ring and gate ground.
     * Another part is never part of the apron, so a wall between two parts still keeps the far one apart.
     */
    private static Set<Cell> apron(District district, List<Set<Cell>> parts) {
        Set<Cell> apron = new HashSet<>();
        if (district == null) {
            return apron;
        }
        Set<Cell> inParts = new HashSet<>();
        for (Set<Cell> part : parts) {
            inParts.addAll(part);
        }
        for (SurfaceCell surface : district.cells()) {
            if (surface.floor()) {
                Cell column = surface.column();
                if (!inParts.contains(column)) {
                    apron.add(column);
                }
            }
        }
        return apron;
    }

    private static final int[][] STEPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static boolean touchesRoad(Set<Cell> part, Set<Cell> apron, Set<Cell> roads) {
        for (Cell cell : part) {
            if (roads.contains(cell)) {
                return true;
            }
            for (int[] step : STEPS) {
                Cell near = new Cell(cell.x() + step[0], cell.z() + step[1]);
                if (roads.contains(near)) {
                    return true;
                }
                if (!apron.contains(near)) {
                    continue;
                }
                for (int[] beyond : STEPS) {
                    if (roads.contains(new Cell(near.x() + beyond[0], near.z() + beyond[1]))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
