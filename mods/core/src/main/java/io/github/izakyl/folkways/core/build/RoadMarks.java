package io.github.izakyl.folkways.core.build;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.DistrictReach;
import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * Manual road marks of a colony, painted with the district tool in the view from above. A mark is a set of ground
 * columns the player declared to be road without relying on block detection; each mark record becomes one road in
 * {@link Roads} (the same register, card and crowd plan as every built or district-grown road). Marks are kept in the
 * colony's optional {@code folkways_core:road_marks} kept bag and loaded lazily; nothing here runs per tick or on a
 * world load.
 */
public final class RoadMarks {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("folkways_core", "road_marks");
    private static final int FORMAT = 1;
    /** The most cells one road mark may hold; one stroke is bounded far below this. */
    private static final int MOST_CELLS = 65_536;

    /** One marked ground column and the ground height read when it was marked. */
    public record Point(int x, int y, int z) {
        public Cell cell() {
            return new Cell(x, z);
        }
    }

    /** One marked road: its stable id, its dimension and the ground columns it covers. */
    public record MarkedRoad(UUID id, ResourceLocation dimension, Set<Point> cells) {
        public MarkedRoad {
            cells = Set.copyOf(cells);
        }
    }

    /** What one paint did: whether it applied, the road touched when painting, or why it was refused. */
    public record Outcome(boolean applied, Optional<UUID> road, String reason) {
        static Outcome refused(String reason) {
            return new Outcome(false, Optional.empty(), reason);
        }
    }

    private static final class MutableRoad {
        final UUID id;
        final ResourceLocation dimension;
        final Map<Cell, Integer> cells = new TreeMap<>();

        MutableRoad(UUID id, ResourceLocation dimension) {
            this.id = id;
            this.dimension = dimension;
        }
    }

    private static final class Kept {
        final Colony colony;
        long revision = Long.MIN_VALUE;
        final Map<UUID, MutableRoad> roads = new LinkedHashMap<>();

        Kept(Colony colony) {
            this.colony = colony;
        }
    }

    private static final Map<UUID, Kept> KEPT = new HashMap<>();

    private RoadMarks() {
    }

    /** All manual road marks of the colony, ordered by id. */
    public static List<MarkedRoad> all(Colony colony) {
        if (colony == null) {
            return List.of();
        }
        Kept kept = kept(colony);
        synchronized (RoadMarks.class) {
            sync(colony, kept);
            List<MarkedRoad> roads = new ArrayList<>();
            for (MutableRoad road : kept.roads.values()) {
                if (road.dimension == null || road.cells.isEmpty()) {
                    continue;
                }
                Set<Point> points = new HashSet<>();
                road.cells.forEach((cell, y) -> points.add(new Point(cell.x(), y, cell.z())));
                roads.add(new MarkedRoad(road.id, road.dimension, points));
            }
            roads.sort(Comparator.comparing(road -> road.id().toString()));
            return List.copyOf(roads);
        }
    }

    /** The marked columns of the colony in one dimension, packed as x and z pairs for the tool overlay. */
    public static Set<Cell> cells(Colony colony, ResourceLocation dimension) {
        Set<Cell> cells = new TreeSet<>();
        if (colony == null || dimension == null) {
            return cells;
        }
        for (MarkedRoad road : all(colony)) {
            if (road.dimension().equals(dimension)) {
                road.cells().forEach(point -> cells.add(point.cell()));
            }
        }
        return cells;
    }

    /**
     * Paints or erases manual road marks on loaded ground. Painting joins the existing marked road the brush touches
     * (or one four-neighbour adjacent to what it paints), or opens a new one; erasing removes the marked columns
     * under the brush and drops a road left empty.
     */
    public static Outcome paint(ServerLevel level, Colony colony, Set<Cell> columns, boolean erase) {
        if (level == null || colony == null || columns == null || columns.isEmpty()) {
            return Outcome.refused("invalid_arguments");
        }
        ResourceLocation dimension = level.dimension().location();
        Map<Cell, Integer> ground = new TreeMap<>();
        for (Cell cell : columns) {
            if (!level.hasChunkAt(cell.x(), cell.z())) {
                continue;
            }
            ground.put(cell, DistrictReach.stance(level, cell).getY());
        }
        if (ground.isEmpty()) {
            return Outcome.refused("not_loaded");
        }
        Kept kept = kept(colony);
        synchronized (RoadMarks.class) {
            sync(colony, kept);
            if (erase) {
                boolean removed = false;
                var iterator = kept.roads.entrySet().iterator();
                while (iterator.hasNext()) {
                    MutableRoad road = iterator.next().getValue();
                    if (!road.dimension.equals(dimension)) {
                        continue;
                    }
                    for (Cell cell : ground.keySet()) {
                        removed |= road.cells.remove(cell) != null;
                    }
                    if (road.cells.isEmpty()) {
                        iterator.remove();
                    }
                }
                if (!removed) {
                    return Outcome.refused("not_marked");
                }
                write(colony, kept);
                return new Outcome(true, Optional.empty(), "");
            }
            Set<Cell> around = new HashSet<>(ground.keySet());
            for (Cell cell : ground.keySet()) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    around.add(new Cell(cell.x() + side.getStepX(), cell.z() + side.getStepZ()));
                }
            }
            MutableRoad target = kept.roads.values().stream()
                .filter(road -> road.dimension.equals(dimension))
                .filter(road -> road.cells.keySet().stream().anyMatch(around::contains))
                .min(Comparator.comparing(road -> road.id.toString())).orElse(null);
            if (target == null) {
                UUID id = UUID.randomUUID();
                target = new MutableRoad(id, dimension);
                kept.roads.put(id, target);
            }
            int size = target.cells.size();
            for (Map.Entry<Cell, Integer> entry : ground.entrySet()) {
                if (!target.cells.containsKey(entry.getKey()) && size >= MOST_CELLS) {
                    return Outcome.refused("road_too_large");
                }
                if (target.cells.put(entry.getKey(), entry.getValue()) == null) {
                    size++;
                }
            }
            write(colony, kept);
            return new Outcome(true, Optional.of(target.id), "");
        }
    }

    /** Forgets what was loaded for one colony, without touching its marks. */
    public static synchronized void forget(Colony colony) {
        if (colony != null) {
            KEPT.remove(colony.id());
        }
    }

    /** Forgets every colony's loaded marks, as for tests or a server stopping. */
    public static synchronized void forgetAll() {
        KEPT.clear();
    }

    private static Kept kept(Colony colony) {
        Kept held = KEPT.get(colony.id());
        if (held != null && held.colony == colony) {
            return held;
        }
        held = new Kept(colony);
        KEPT.put(colony.id(), held);
        return held;
    }

    private static void sync(Colony colony, Kept kept) {
        long revision = colony.keptRevision(ID);
        if (kept.revision == revision) {
            return;
        }
        kept.roads.clear();
        Reader reader = Reader.of(colony.kept(ID));
        if (reader.integer("version").orElse(FORMAT) == FORMAT) {
            for (Reader entry : reader.children("roads")) {
                UUID id = entry.uuid("id").orElse(null);
                ResourceLocation dimension = entry.id("dimension").orElse(null);
                if (id == null || dimension == null) {
                    continue;
                }
                MutableRoad road = new MutableRoad(id, dimension);
                int[] packed = entry.intArray("cells").orElse(new int[0]);
                for (int at = 0; at + 2 < packed.length; at += 3) {
                    road.cells.put(new Cell(packed[at], packed[at + 2]), packed[at + 1]);
                }
                if (!road.cells.isEmpty()) {
                    kept.roads.put(id, road);
                }
            }
        }
        kept.revision = revision;
    }

    private static void write(Colony colony, Kept kept) {
        List<MutableRoad> roads = kept.roads.values().stream()
            .filter(road -> !road.cells.isEmpty()).sorted(Comparator.comparing(road -> road.id.toString()))
            .toList();
        var tag = Writer.of().integer("version", FORMAT).children("roads", roads, road -> {
            List<Map.Entry<Cell, Integer>> cells = new ArrayList<>(road.cells.entrySet());
            cells.sort(Map.Entry.comparingByKey());
            int[] packed = new int[cells.size() * 3];
            for (int at = 0; at < cells.size(); at++) {
                packed[at * 3] = cells.get(at).getKey().x();
                packed[at * 3 + 1] = cells.get(at).getValue();
                packed[at * 3 + 2] = cells.get(at).getKey().z();
            }
            return Writer.of().uuid("id", road.id).id("dimension", road.dimension).intArray("cells", packed).tag();
        }).tag();
        colony.keep(ID, tag);
        kept.revision = colony.keptRevision(ID);
    }
}
