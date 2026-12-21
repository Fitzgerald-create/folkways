package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRefused;
import io.github.izakyl.folkways.core.parcel.api.ParcelRole;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.parcel.api.SubareaSet;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The one subarea query and writer. A held zone's {@link ZoneParts} and a district without a held zone both read the
 * unified {@link Parcel} model through this class; explicit records are the only truth when any exist. A district
 * with no explicit subareas falls back to the automatic split: two neighbouring columns belong to the same part
 * unless a fence, wall or other solid stands at their feet or their height jumps by more than one block; parts
 * smaller than the configured threshold fold into the part they share the longest edge with, or are dropped when
 * they touch none. Derived parts are computed on demand, never persisted and never truncated.
 */
public final class Subareas {

    /** How long a derived split stands before the ground is read again, in ticks. */
    private static final long REFRESH_TICKS = 100;

    /** The unified subareas of a district, largest first for an automatic split. */
    public record Listing(boolean explicit, List<Parcel> subareas) {

        public static final Listing EMPTY = new Listing(false, List.of());

        public Listing {
            subareas = List.copyOf(subareas);
        }

        public int count() {
            return subareas.size();
        }

        /** Whether the district shows subareas: explicit records, or an automatic split into more than one part. */
        public boolean divided() {
            return explicit || subareas.size() > 1;
        }

        public List<Integer> areas() {
            return subareas.stream().map(Subareas::area).toList();
        }
    }

    private record Cached(Set<SurfaceCell> cells, ResourceLocation kind, long revision, long at, Listing listing) {
    }

    private static final class Kept {
        final Colony colony;
        final Map<UUID, Cached> districts = new HashMap<>();

        Kept(Colony colony) {
            this.colony = colony;
        }
    }

    private static final Map<UUID, Kept> KEPT = new HashMap<>();

    private Subareas() {
    }

    /** The unified subareas of the district now, from explicit records or the automatic fallback. */
    public static Listing of(ServerLevel level, Colony colony, District district) {
        if (level == null || colony == null || district == null
                || !district.dimension().equals(level.dimension().location())) {
            return Listing.EMPTY;
        }
        Kept kept = kept(colony);
        long revision = colony.keptRevision(ColonyFront.KEEP);
        long now = level.getGameTime();
        Cached cached = kept.districts.get(district.id());
        if (cached != null && cached.cells() == district.cells() && cached.kind().equals(district.kind())
                && cached.revision() == revision && now >= cached.at() && now - cached.at() < REFRESH_TICKS) {
            return cached.listing();
        }
        Listing listing = query(level, colony, district);
        kept.districts.put(district.id(), new Cached(district.cells(), district.kind(), revision, now, listing));
        return listing;
    }

    /** The ground columns a subarea covers, the unit its area is counted in. */
    public static int area(Parcel parcel) {
        if (parcel == null) {
            return 0;
        }
        Set<Cell> columns = new HashSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        return columns.size();
    }

    private static Listing query(ServerLevel level, Colony colony, District district) {
        ColonyFront front = ColonyFront.of(colony);
        ColonyZone zone = zoneOf(colony, district);
        if (zone != null) {
            ZoneParts parts = zone.parts();
            if (!parts.explicitParcels().isEmpty()) {
                return new Listing(true, parts.parcels());
            }
            Map<Cell, Set<SubareaCell>> columns = zoneColumns(zone);
            return derive(level, heights(columns), columns, parts.defaultRole(), parts.defaultSettings(),
                SubareaOwner.heldZone(zone.id()));
        }
        SubareaOwner owner = SubareaOwner.district(district.id());
        Map<Cell, Set<SubareaCell>> columns = districtColumns(district);
        Set<SubareaCell> bounds = flatten(columns);
        ResourceLocation defaultRole = ParcelRoles.defaultRole(district.kind());
        ParcelSettings defaultSettings = ParcelSettings.empty();
        List<Parcel> stored = clipParcels(front.subareas(level, owner), bounds);
        if (!stored.isEmpty()) {
            SubareaSet set = SubareaSet.of(owner, defaultRole, defaultSettings, bounds, stored);
            return new Listing(true, set.parcels());
        }
        Map<Cell, Integer> ground = districtGround(district);
        if (!ground.isEmpty()) {
            return derive(level, ground, columns, defaultRole, defaultSettings, owner);
        }
        if (bounds.isEmpty()) {
            return Listing.EMPTY;
        }
        ParcelSettings settled = defaultSettings.conformedTo(ParcelRoles.require(defaultRole).schema());
        return new Listing(false, List.of(derivedParcel(1, defaultRole, settled, bounds, owner)));
    }

    private static ColonyZone zoneOf(Colony colony, District district) {
        DistrictKind kind = DistrictKinds.find(district.kind()).orElse(null);
        if (kind == null || kind.field() == null) {
            return null;
        }
        try {
            return ColonyFront.of(colony).zone(district.id()).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Map<Cell, Set<SubareaCell>> zoneColumns(ColonyZone zone) {
        Map<Cell, Set<SubareaCell>> columns = new LinkedHashMap<>();
        for (BlockPos at : zone.cells()) {
            columns.computeIfAbsent(new Cell(at.getX(), at.getZ()), ignored -> new TreeSet<>())
                .add(SubareaCell.of(at));
        }
        return columns;
    }

    private static Map<Cell, Set<SubareaCell>> districtColumns(District district) {
        Map<Cell, Set<SubareaCell>> columns = new LinkedHashMap<>();
        for (SurfaceCell surface : district.cells()) {
            columns.computeIfAbsent(surface.column(), ignored -> new TreeSet<>())
                .add(SubareaCell.of(surface.block(), surface.face()));
        }
        return columns;
    }

    /** The highest ground at each column of a grouped set, so a ridge or a cliff keeps its true step. */
    private static Map<Cell, Integer> heights(Map<Cell, Set<SubareaCell>> columns) {
        Map<Cell, Integer> heights = new LinkedHashMap<>();
        columns.forEach((column, cells) -> heights.put(column, cells.stream()
            .mapToInt(cell -> cell.block().getY()).max().orElse(0)));
        return heights;
    }

    /** The ground columns of a district: its painted floor cells, keeping the highest floor of each column. */
    private static Map<Cell, Integer> districtGround(District district) {
        Map<Cell, Integer> ground = new LinkedHashMap<>();
        for (SurfaceCell surface : district.cells()) {
            if (surface.floor()) {
                ground.merge(surface.column(), surface.block().getY(), Math::max);
            }
        }
        return ground;
    }

    private static Set<SubareaCell> flatten(Map<Cell, Set<SubareaCell>> columns) {
        Set<SubareaCell> cells = new LinkedHashSet<>();
        columns.values().forEach(cells::addAll);
        return Collections.unmodifiableSet(cells);
    }

    private static List<Parcel> clipParcels(List<Parcel> parcels, Set<SubareaCell> bounds) {
        if (parcels.isEmpty()) {
            return List.of();
        }
        Set<BlockPos> blocks = new HashSet<>();
        for (SubareaCell cell : bounds) {
            blocks.add(cell.block());
        }
        List<Parcel> clipped = new ArrayList<>(parcels.size());
        for (Parcel parcel : parcels) {
            parcel.clipTo(blocks).ifPresent(clipped::add);
        }
        return clipped;
    }

    /**
     * Paints or erases explicit subareas on the ground of a district. Cells outside the district's ground are
     * ignored. A blank or unknown id opens a new subarea; painting over cells of another subarea moves them into the
     * one painted. Erasing the last explicit cell hands the district back to the automatic split. Exceeding the
     * unified limit is refused without changing any stored subarea.
     */
    public static boolean paint(ServerLevel level, Colony colony, District district, Set<Cell> cells, boolean erase,
            String subareaId) {
        if (level == null || colony == null || district == null || cells == null || cells.isEmpty()) {
            return false;
        }
        ColonyFront front = ColonyFront.of(colony);
        ColonyZone zone = zoneOf(colony, district);
        Map<Cell, Set<SubareaCell>> columns;
        Map<Cell, Integer> ground;
        if (zone != null) {
            columns = zoneColumns(zone);
            ground = heights(columns);
        } else {
            columns = districtColumns(district);
            ground = districtGround(district);
        }
        Set<Cell> inside = new HashSet<>();
        for (Cell cell : cells) {
            if (ground.containsKey(cell)) {
                inside.add(cell);
            }
        }
        if (inside.isEmpty()) {
            return false;
        }
        Set<SubareaCell> paintedCells = new LinkedHashSet<>();
        for (Cell cell : inside) {
            paintedCells.addAll(columns.getOrDefault(cell, Set.of()));
        }
        if (paintedCells.isEmpty()) {
            return false;
        }
        Set<BlockPos> paintedBlocks = new HashSet<>();
        for (SubareaCell cell : paintedCells) {
            paintedBlocks.add(cell.block());
        }
        if (zone != null) {
            ZoneParts parts = zone.parts();
            SubareaOwner owner = SubareaOwner.heldZone(zone.id());
            List<Parcel> next = applied(parts.explicitParcels(), paintedBlocks, paintedCells, erase, subareaId,
                parts.defaultRole(), parts.defaultSettings(), owner);
            ZoneParts rebuilt = ZoneParts.of(zone.id(), zone.delegation(), zone.cells(), parts.defaultSettings(),
                parts.defaultRole(), next);
            front.setSubareas(level, owner, rebuilt.explicitParcels());
        } else {
            SubareaOwner owner = SubareaOwner.district(district.id());
            ResourceLocation defaultRole = ParcelRoles.defaultRole(district.kind());
            ParcelSettings defaultSettings = ParcelSettings.empty();
            Set<SubareaCell> bounds = flatten(columns);
            List<Parcel> current = clipParcels(front.subareas(level, owner), bounds);
            List<Parcel> next = applied(current, paintedBlocks, paintedCells, erase, subareaId,
                defaultRole, defaultSettings, owner);
            SubareaSet set = SubareaSet.of(owner, defaultRole, defaultSettings, bounds, next);
            front.setSubareas(level, owner, set.explicitParcels());
        }
        forget(colony, district.id());
        return true;
    }

    private static List<Parcel> applied(List<Parcel> current, Set<BlockPos> paintedBlocks,
            Set<SubareaCell> paintedCells, boolean erase, String subareaId, ResourceLocation defaultRole,
            ParcelSettings defaultSettings, SubareaOwner owner) {
        String targetId = subareaId == null || subareaId.isBlank() ? null : subareaId;
        boolean hasTarget = targetId != null && current.stream().anyMatch(parcel -> parcel.id().equals(targetId));
        List<Parcel> result = new ArrayList<>(current.size() + 1);
        for (Parcel parcel : current) {
            boolean target = hasTarget && parcel.id().equals(targetId);
            Set<SubareaCell> kept = new LinkedHashSet<>();
            if (target && !erase) {
                kept.addAll(parcel.subareaCells());
                kept.removeIf(cell -> paintedBlocks.contains(cell.block()));
                kept.addAll(paintedCells);
            } else {
                for (SubareaCell cell : parcel.subareaCells()) {
                    if (!paintedBlocks.contains(cell.block())) {
                        kept.add(cell);
                    }
                }
            }
            if (kept.isEmpty()) {
                continue;
            }
            if (!target && kept.size() == parcel.subareaCells().size()) {
                result.add(parcel);
            } else {
                result.add(new Parcel(parcel.id(), parcel.role(), kept, parcel.settings(), parcel.name(),
                    parcel.parentParcel(), parcel.kind(), Optional.of(owner)));
            }
        }
        if (erase || hasTarget) {
            return result;
        }
        String id = targetId != null && !targetId.equals(SubareaSet.DEFAULT_ID) ? targetId : freshId(result);
        ParcelRole role = ParcelRoles.require(defaultRole);
        result.add(new Parcel(id, defaultRole, paintedCells, defaultSettings.conformedTo(role.schema()),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(owner)));
        return result;
    }

    private static String freshId(List<Parcel> current) {
        Set<String> used = new HashSet<>();
        for (Parcel parcel : current) {
            used.add(parcel.id());
        }
        for (int index = 1; ; index++) {
            String candidate = "subarea-" + index;
            if (!candidate.equals(SubareaSet.DEFAULT_ID) && !used.contains(candidate)) {
                return candidate;
            }
        }
    }

    /** Lets go the derived or cached subareas of a district (or all of a colony's) without touching stored data. */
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

    /** Drops a deleted district's explicit subareas and cached split. */
    public static void remove(Colony colony, UUID districtId) {
        if (colony == null || districtId == null) {
            return;
        }
        Kept kept = kept(colony);
        kept.districts.remove(districtId);
        ColonyFront.of(colony).clearSubareas(districtId);
    }

    /** The configured smallest part that stands on its own, in ground cells. */
    public static int minCells() {
        return Math.max(1, FolkwaysConfig.subdistrictMinCells());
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

    // ----------------------------------------------------------------------------------------------- the split

    private static Listing derive(ServerLevel level, Map<Cell, Integer> heights,
            Map<Cell, Set<SubareaCell>> columns, ResourceLocation defaultRole, ParcelSettings defaultSettings,
            SubareaOwner owner) {
        if (heights.isEmpty()) {
            return Listing.EMPTY;
        }
        Set<Cell> walkable = new HashSet<>();
        for (var entry : heights.entrySet()) {
            if (!barrier(level, entry.getKey(), entry.getValue())) {
                walkable.add(entry.getKey());
            }
        }
        List<Set<Cell>> partColumns = new ArrayList<>();
        if (walkable.isEmpty()) {
            partColumns.add(new LinkedHashSet<>(heights.keySet()));
        } else {
            List<Set<Cell>> components = components(heights, walkable);
            int min = minCells();
            List<Set<Cell>> large = new ArrayList<>();
            List<Set<Cell>> small = new ArrayList<>();
            for (Set<Cell> component : components) {
                (component.size() >= min ? large : small).add(component);
            }
            if (large.isEmpty()) {
                Set<Cell> largest = components.stream()
                    .max(Comparator.comparingInt((Set<Cell> cells) -> cells.size())
                        .thenComparing(Subareas::minCell, Comparator.reverseOrder()))
                    .orElseThrow();
                partColumns.add(largest);
            } else {
                Map<Cell, Integer> ownedBy = new HashMap<>();
                for (int index = 0; index < large.size(); index++) {
                    for (Cell cell : large.get(index)) {
                        ownedBy.put(cell, index);
                    }
                }
                small.sort(Comparator.comparingInt((Set<Cell> cells) -> cells.size()).reversed()
                    .thenComparing(Subareas::minCell));
                for (Set<Cell> piece : small) {
                    Map<Integer, Integer> touches = new HashMap<>();
                    for (Cell cell : piece) {
                        for (Direction side : Direction.Plane.HORIZONTAL) {
                            Integer near = ownedBy.get(cell.move(side));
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
                        ownedBy.put(cell, best);
                    }
                }
                for (Set<Cell> group : large) {
                    if (!group.isEmpty()) {
                        partColumns.add(group);
                    }
                }
                partColumns.sort(Comparator.comparingInt((Set<Cell> group) -> group.size()).reversed()
                    .thenComparing(group -> minCell(group)));
            }
        }
        ParcelSettings settled = defaultSettings.conformedTo(ParcelRoles.require(defaultRole).schema());
        List<Parcel> parts = new ArrayList<>(partColumns.size());
        for (int index = 0; index < partColumns.size(); index++) {
            Set<SubareaCell> cells = new LinkedHashSet<>();
            for (Cell column : partColumns.get(index)) {
                cells.addAll(columns.getOrDefault(column, Set.of()));
            }
            if (!cells.isEmpty()) {
                parts.add(derivedParcel(index + 1, defaultRole, settled, cells, owner));
            }
        }
        return new Listing(false, parts);
    }

    private static Parcel derivedParcel(int index, ResourceLocation role, ParcelSettings settings,
            Set<SubareaCell> cells, SubareaOwner owner) {
        return new Parcel("auto-" + index, role, cells, settings, Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.of(owner));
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

    private static List<Set<Cell>> components(Map<Cell, Integer> heights, Set<Cell> walkable) {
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
                int y = heights.get(at);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    Cell next = at.move(side);
                    if (!walkable.contains(next) || seen.contains(next)
                            || Math.abs(y - heights.get(next)) > 1) {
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
}
