package io.github.izakyl.folkways.core.scenery.api;

import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.Subdistricts;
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
 * touches one of the four horizontal neighbours. The returned share is the reachable part area over the total part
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
        List<Set<Cell>> parts = parts(level, colony, zoneId, cells);
        int total = 0;
        int reachable = 0;
        for (Set<Cell> part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            total += part.size();
            if (touchesRoad(part, roads)) {
                reachable += part.size();
            }
        }
        return total == 0 ? 0.0D : (double) reachable / (double) total;
    }

    private static List<Set<Cell>> parts(ServerLevel level, Colony colony, UUID zoneId, Set<BlockPos> cells) {
        List<Set<Cell>> parts = new ArrayList<>();
        if (zoneId != null) {
            District district = null;
            for (District found : Districts.all(colony)) {
                if (found.id().equals(zoneId) && found.dimension().equals(level.dimension().location())) {
                    district = found;
                    break;
                }
            }
            if (district != null) {
                Subdistricts.Partition partition = Subdistricts.of(level, colony, district);
                for (Subdistricts.Part part : partition.parts()) {
                    if (!part.cells().isEmpty()) {
                        parts.add(part.cells());
                    }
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

    private static boolean touchesRoad(Set<Cell> part, Set<Cell> roads) {
        for (Cell cell : part) {
            if (roads.contains(cell)
                    || roads.contains(new Cell(cell.x() + 1, cell.z()))
                    || roads.contains(new Cell(cell.x() - 1, cell.z()))
                    || roads.contains(new Cell(cell.x(), cell.z() + 1))
                    || roads.contains(new Cell(cell.x(), cell.z() - 1))) {
                return true;
            }
        }
        return false;
    }
}
