package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The parts a district's ground divides into. A field district uses the ground of its held field zone (the fence
 * ring and the way in from each gate are already left out); any other district uses its painted floor cells. With
 * no manual marks the ground is split by itself: two neighbouring cells belong to the same part unless a fence,
 * wall or other solid stands at their feet or their height jumps by more than one block; parts smaller than the
 * configured threshold are folded into the part they share the longest edge with, or dropped when they touch none.
 * Manual marks, painted with the district tool, take over completely when a district has any: each mark group is a
 * part and the rest of the ground forms one more part. Both are worked out on demand and kept for a short while, so
 * nothing is recomputed every tick or on load.
 */
public final class Subdistricts {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subdistrict_marks");
    private static final int FORMAT = 1;
    /** How long a derived split stands before the ground is read again, in ticks. */
    private static final long REFRESH_TICKS = 100;

    /** One part of a district: its ground cells, and the manual entry it belongs to (-1 for automatic or the rest). */
    public record Part(int group, Set<Cell> cells) {

        public Part {
            cells = Set.copyOf(cells);
        }

        public int area() {
            return cells.size();
        }
    }

    /** All the parts of a district, in the order they are shown: largest first for an automatic split. */
    public record Partition(boolean manual, List<Part> parts) {

        public static final Partition EMPTY = new Partition(false, List.of());

        public Partition {
            parts = List.copyOf(parts);
        }

        public int count() {
            return parts.size();
        }

        /** Whether the district is divided into subdistricts worth showing: by hand, or into more than one part. */
        public boolean divided() {
            return manual || parts.size() > 1;
        }

        public List<Integer> areas() {
            return parts.stream().map(Part::area).toList();
        }
    }

    private static final class Marks {
        int next = 1;
        final Map<Integer, Set<Cell>> groups = new TreeMap<>();

        boolean empty() {
            return groups.isEmpty();
        }

        Marks copy() {
            Marks copy = new Marks();
            copy.next = next;
            groups.forEach((id, cells) -> copy.groups.put(id, new HashSet<>(cells)));
            return copy;
        }
    }

    private record Cached(Set<SurfaceCell> cells, long marksRevision, long at, Partition partition) {
    }

    private static final class Kept {
        final Colony colony;
        long marksRevision = Long.MIN_VALUE;
        final Map<UUID, Marks> marks = new HashMap<>();
        final Map<UUID, Cached> districts = new HashMap<>();

        Kept(Colony colony) {
            this.colony = colony;
        }
    }

    private static final Map<UUID, Kept> KEPT = new HashMap<>();

    private Subdistricts() {
    }

    /** The parts of the district now, worked out from its ground and the world when no cache stands. */
    public static Partition of(ServerLevel level, Colony colony, District district) {
        if (level == null || colony == null || district == null
                || !district.dimension().equals(level.dimension().location())) {
            return Partition.EMPTY;
        }
        Kept kept = kept(colony);
        long marksRevision = colony.keptRevision(ID);
        long now = level.getGameTime();
        Cached cached = kept.districts.get(district.id());
        if (cached != null && cached.cells() == district.cells() && cached.marksRevision() == marksRevision
                && now >= cached.at() && now - cached.at() < REFRESH_TICKS) {
            return cached.partition();
        }
        Partition derived = derive(level, colony, district, marks(colony, district.id()));
        kept.districts.put(district.id(), new Cached(district.cells(), marksRevision, now, derived));
        return derived;
    }

    /**
     * Paints or erases manual subdistrict marks on the ground of a district. Cells outside the district's ground
     * are ignored. A new group is opened when {@code group} is null or negative; painting over cells of another
     * group moves them into the one painted. Erasing the last mark hands the district back to the automatic split.
     */
    public static boolean paint(ServerLevel level, Colony colony, District district, Set<Cell> cells, boolean erase,
            Integer group) {
        if (level == null || colony == null || district == null || cells == null || cells.isEmpty()) {
            return false;
        }
        Map<Cell, Integer> ground = ground(district, level, colony);
        Set<Cell> inside = new HashSet<>();
        for (Cell cell : cells) {
            if (ground.containsKey(cell)) {
                inside.add(cell);
            }
        }
        if (inside.isEmpty()) {
            return false;
        }
        Kept kept = kept(colony);
        Marks marks = marks(colony, district.id()).copy();
        if (erase) {
            marks.groups.values().forEach(cellsOfGroup -> cellsOfGroup.removeAll(inside));
            marks.groups.values().removeIf(Set::isEmpty);
        } else {
            int entry;
            if (group != null && group >= 0) {
                entry = group;
                marks.next = Math.max(marks.next, entry + 1);
            } else {
                entry = marks.next++;
            }
            for (var iterator = marks.groups.entrySet().iterator(); iterator.hasNext();) {
                var existing = iterator.next();
                if (existing.getKey() != entry) {
                    existing.getValue().removeAll(inside);
                    if (existing.getValue().isEmpty()) {
                        iterator.remove();
                    }
                }
            }
            marks.groups.computeIfAbsent(entry, ignored -> new HashSet<>()).addAll(inside);
        }
        if (marks.empty()) {
            kept.marks.remove(district.id());
        } else {
            kept.marks.put(district.id(), marks);
        }
        write(colony, kept);
        kept.districts.remove(district.id());
        return true;
    }

    /** Lets go the derived split of a district (or all of a colony's) without touching its marks. */
    public static void forget(Colony colony, UUID districtId) {
        if (colony == null) {
            return;
        }
        Kept kept = kept(colony);
        if (districtId == null) {
            kept.districts.clear();
        } else {
            kept.districts.remove(districtId);
        }
    }

    /** Forgets everything kept for every colony, as on a server stopping. */
    public static void forgetAll() {
        KEPT.clear();
    }

    /** Drops a deleted district's manual marks and derived split. */
    public static void remove(Colony colony, UUID districtId) {
        if (colony == null || districtId == null) {
            return;
        }
        Kept kept = kept(colony);
        Marks held = marks(colony, districtId);
        if (!held.empty()) {
            kept.marks.remove(districtId);
            write(colony, kept);
        }
        kept.districts.remove(districtId);
    }

    /** The configured smallest part that stands on its own, in ground cells. */
    public static int minCells() {
        return Math.max(1, FolkwaysConfig.subdistrictMinCells());
    }

    // ----------------------------------------------------------------------------------------------- the split

    private static Partition derive(ServerLevel level, Colony colony, District district, Marks marks) {
        Map<Cell, Integer> ground = ground(district, level, colony);
        if (ground.isEmpty()) {
            return Partition.EMPTY;
        }
        if (!marks.empty()) {
            Set<Cell> marked = new HashSet<>();
            List<Part> parts = new ArrayList<>();
            for (var entry : marks.groups.entrySet()) {
                Set<Cell> clipped = new HashSet<>();
                for (Cell cell : entry.getValue()) {
                    if (ground.containsKey(cell)) {
                        clipped.add(cell);
                        marked.add(cell);
                    }
                }
                if (!clipped.isEmpty()) {
                    parts.add(new Part(entry.getKey(), clipped));
                }
            }
            Set<Cell> rest = new LinkedHashSet<>(ground.keySet());
            rest.removeAll(marked);
            if (!rest.isEmpty()) {
                parts.add(new Part(-1, rest));
            }
            return new Partition(true, parts);
        }
        Set<Cell> walkable = new HashSet<>();
        for (var entry : ground.entrySet()) {
            if (!barrier(level, entry.getKey(), entry.getValue())) {
                walkable.add(entry.getKey());
            }
        }
        if (walkable.isEmpty()) {
            return new Partition(false, List.of(new Part(-1, ground.keySet())));
        }
        List<Set<Cell>> components = components(ground, walkable);
        int min = minCells();
        List<Set<Cell>> large = new ArrayList<>();
        List<Set<Cell>> small = new ArrayList<>();
        for (Set<Cell> component : components) {
            (component.size() >= min ? large : small).add(component);
        }
        if (large.isEmpty()) {
            Set<Cell> largest = components.stream()
                .max(Comparator.comparingInt((Set<Cell> cells) -> cells.size())
                    .thenComparing(Subdistricts::minCell, Comparator.reverseOrder()))
                .orElseThrow();
            return new Partition(false, List.of(new Part(-1, largest)));
        }
        Map<Cell, Integer> owner = new HashMap<>();
        for (int index = 0; index < large.size(); index++) {
            for (Cell cell : large.get(index)) {
                owner.put(cell, index);
            }
        }
        small.sort(Comparator.comparingInt((Set<Cell> cells) -> cells.size()).reversed()
            .thenComparing(Subdistricts::minCell));
        for (Set<Cell> piece : small) {
            Map<Integer, Integer> touches = new HashMap<>();
            for (Cell cell : piece) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    Integer near = owner.get(cell.move(side));
                    if (near != null) {
                        touches.merge(near, 1, Integer::sum);
                    }
                }
            }
            if (touches.isEmpty()) {
                continue;
            }
            int best = touches.entrySet().stream()
                .max(Comparator.<Map.Entry<Integer, Integer>>comparingInt(Map.Entry::getValue)
                    .thenComparing(entry -> minCell(large.get(entry.getKey())), Comparator.reverseOrder()))
                .orElseThrow().getKey();
            for (Cell cell : piece) {
                large.get(best).add(cell);
                owner.put(cell, best);
            }
        }
        List<Part> parts = new ArrayList<>();
        for (Set<Cell> group : large) {
            if (!group.isEmpty()) {
                parts.add(new Part(-1, group));
            }
        }
        parts.sort(Comparator.comparingInt((Part part) -> part.area()).reversed()
            .thenComparing(part -> minCell(part.cells())));
        return new Partition(false, parts);
    }

    /** Whether something solid stands at a column's feet; a column whose chunk is not loaded is taken as open. */
    private static boolean barrier(ServerLevel level, Cell cell, int groundY) {
        if (!level.hasChunkAt(cell.x(), cell.z())) {
            return false;
        }
        BlockPos feet = new BlockPos(cell.x(), groundY + 1, cell.z());
        BlockState state = level.getBlockState(feet);
        return !state.getCollisionShape(level, feet).isEmpty();
    }

    private static List<Set<Cell>> components(Map<Cell, Integer> ground, Set<Cell> walkable) {
        Set<Cell> seen = new HashSet<>();
        List<Set<Cell>> components = new ArrayList<>();
        for (Cell start : new TreeSet<>(walkable)) {
            if (!seen.add(start)) {
                continue;
            }
            Set<Cell> component = new HashSet<>();
            ArrayDeque<Cell> pending = new ArrayDeque<>();
            pending.add(start);
            while (!pending.isEmpty()) {
                Cell at = pending.removeFirst();
                component.add(at);
                int y = ground.get(at);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    Cell next = at.move(side);
                    if (!walkable.contains(next) || seen.contains(next)
                            || Math.abs(y - ground.get(next)) > 1) {
                        continue;
                    }
                    seen.add(next);
                    pending.add(next);
                }
            }
            components.add(component);
        }
        return components;
    }

    private static Cell minCell(Set<Cell> cells) {
        return cells.stream().min(Comparator.naturalOrder()).orElse(new Cell(0, 0));
    }

    /** The ground columns of a district: its held field zone when it has one, else its painted floor cells. */
    private static Map<Cell, Integer> ground(District district, ServerLevel level, Colony colony) {
        Map<Cell, Integer> ground = new LinkedHashMap<>();
        DistrictKind kind = DistrictKinds.find(district.kind()).orElse(null);
        if (kind != null && kind.field() != null) {
            try {
                ColonyFront.of(colony).zone(district.id()).ifPresent(zone -> {
                    for (BlockPos at : zone.cells()) {
                        ground.putIfAbsent(new Cell(at.getX(), at.getZ()), at.getY());
                    }
                });
            } catch (RuntimeException unavailable) {
                // A zone that cannot be read falls back to the painted floor.
            }
        }
        if (ground.isEmpty()) {
            for (SurfaceCell surface : district.cells()) {
                if (surface.floor()) {
                    ground.merge(surface.column(), surface.block().getY(), Math::max);
                }
            }
        }
        return ground;
    }

    // ------------------------------------------------------------------------------------------------ the marks

    private static Kept kept(Colony colony) {
        Kept held = KEPT.get(colony.id());
        if (held != null && held.colony == colony) {
            return held;
        }
        held = new Kept(colony);
        KEPT.put(colony.id(), held);
        return held;
    }

    private static Marks marks(Colony colony, UUID districtId) {
        Kept kept = kept(colony);
        long revision = colony.keptRevision(ID);
        if (kept.marksRevision != revision) {
            kept.marks.clear();
            load(colony, kept);
            kept.marksRevision = revision;
        }
        return kept.marks.getOrDefault(districtId, new Marks());
    }

    private static void load(Colony colony, Kept kept) {
        Reader reader = Reader.of(colony.kept(ID));
        if (reader.integer("version").orElse(FORMAT) != FORMAT) {
            return;
        }
        for (Reader entry : reader.children("districts")) {
            UUID id = entry.uuid("id").orElse(null);
            if (id == null) {
                continue;
            }
            Marks marks = new Marks();
            marks.next = Math.max(1, entry.integer("next").orElse(1));
            for (Reader group : entry.children("groups")) {
                int number = group.integer("group").orElse(0);
                Set<Cell> cells = unpack(group.intArray("cells").orElse(new int[0]));
                if (!cells.isEmpty()) {
                    marks.groups.put(number, cells);
                }
            }
            if (!marks.empty()) {
                kept.marks.put(id, marks);
            }
        }
    }

    private static void write(Colony colony, Kept kept) {
        List<Map.Entry<UUID, Marks>> entries = kept.marks.entrySet().stream()
            .filter(entry -> !entry.getValue().empty()).sorted(Map.Entry.comparingByKey()).toList();
        CompoundTag tag = Writer.of().integer("version", FORMAT).children("districts", entries, entry -> {
            Marks marks = entry.getValue();
            return Writer.of().uuid("id", entry.getKey()).integer("next", marks.next)
                .children("groups", marks.groups.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList(),
                    group -> Writer.of().integer("group", group.getKey())
                        .intArray("cells", pack(group.getValue())).tag()).tag();
        }).tag();
        colony.keep(ID, tag);
        kept.marksRevision = colony.keptRevision(ID);
    }

    private static int[] pack(Set<Cell> cells) {
        return new TreeSet<>(cells).stream()
            .flatMapToInt(cell -> java.util.stream.IntStream.of(cell.x(), cell.z())).toArray();
    }

    private static Set<Cell> unpack(int[] packed) {
        Set<Cell> cells = new HashSet<>();
        for (int i = 0; i + 1 < packed.length; i += 2) {
            cells.add(new Cell(packed[i], packed[i + 1]));
        }
        return cells;
    }
}
