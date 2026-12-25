package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.engine.Enrollments;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRefused;
import io.github.izakyl.folkways.core.parcel.api.ParcelRole;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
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

    /** The number of ground columns in the district, the unit its area is limited in. */
    public static int groundColumns(ServerLevel level, Colony colony, District district) {
        if (level == null || colony == null || district == null) {
            return 0;
        }
        try {
            return store(level, colony, district).ground().size();
        } catch (ParcelRefused refused) {
            return 0;
        }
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
     * Clips the explicit subareas stored for a district back inside its current ground and writes the result back
     * when it changed, as after the district's own cells were painted or erased. The existing clipping and storage
     * paths are reused, and a district whose stored records already lie inside its ground is left untouched.
     *
     * @return whether the stored records were rewritten
     */
    public static boolean clip(ServerLevel level, Colony colony, District district) {
        if (level == null || colony == null || district == null
                || !district.dimension().equals(level.dimension().location())) {
            return false;
        }
        Store store;
        try {
            store = store(level, colony, district);
        } catch (ParcelRefused refused) {
            return false;
        }
        List<Parcel> clipped = clipParcels(store.current(), store.bounds());
        ColonyFront front = ColonyFront.of(colony);
        if (clipped.equals(front.subareas(level, store.owner()))) {
            return false;
        }
        return commit(level, colony, store, clipped).applied();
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

    // ------------------------------------------------------------------------------------------ the brush

    /** What a brush stroke or a state change did, and why it was refused. */
    public record Outcome(boolean applied, String reason) {

        public static Outcome done() {
            return new Outcome(true, "");
        }

        public static Outcome refused(String reason) {
            return new Outcome(false, reason);
        }
    }

    /** Where a district's subareas are kept: its columns and ground, and the explicit records stored for it. */
    private record Store(ColonyFront front, ColonyZone zone, SubareaOwner owner,
            Map<Cell, Set<SubareaCell>> columns, Map<Cell, Integer> ground, Set<SubareaCell> bounds,
            List<Parcel> current, ResourceLocation defaultRole, ParcelSettings defaultSettings, UUID district) {
    }

    private static Store store(ServerLevel level, Colony colony, District district) {
        ColonyFront front = ColonyFront.of(colony);
        ColonyZone zone = zoneOf(colony, district);
        Map<Cell, Set<SubareaCell>> columns;
        Map<Cell, Integer> ground;
        List<Parcel> current;
        SubareaOwner owner;
        ResourceLocation defaultRole;
        ParcelSettings defaultSettings;
        if (zone != null) {
            columns = zoneColumns(zone);
            ground = heights(columns);
            ZoneParts parts = zone.parts();
            owner = SubareaOwner.heldZone(zone.id());
            current = List.copyOf(parts.explicitParcels());
            defaultRole = parts.defaultRole();
            defaultSettings = parts.defaultSettings();
        } else {
            columns = districtColumns(district);
            ground = districtGround(district);
            owner = SubareaOwner.district(district.id());
            defaultRole = ParcelRoles.defaultRole(district.kind());
            defaultSettings = ParcelSettings.empty();
            current = clipParcels(front.subareas(level, owner), flatten(columns));
        }
        return new Store(front, zone, owner, columns, ground, flatten(columns), current, defaultRole,
            defaultSettings, district.id());
    }

    /** Where a held zone's subareas are kept: its columns and ground, and the explicit records stored for it. */
    private static Store zoneStore(ColonyFront front, ColonyZone zone) {
        Map<Cell, Set<SubareaCell>> columns = zoneColumns(zone);
        ZoneParts parts = zone.parts();
        return new Store(front, zone, SubareaOwner.heldZone(zone.id()), columns, heights(columns),
            flatten(columns), List.copyOf(parts.explicitParcels()), parts.defaultRole(), parts.defaultSettings(),
            null);
    }

    /**
     * Writes the explicit records of a district, or refuses and leaves what is stored as it was: the records are
     * checked as a whole before anything is written, so a stroke that would break a rule changes nothing at all.
     */
    private static Outcome commit(ServerLevel level, Colony colony, Store store, List<Parcel> next) {
        try {
            if (store.zone() != null) {
                ZoneParts parts = store.zone().parts();
                ZoneParts rebuilt = ZoneParts.of(store.zone().id(), store.zone().delegation(),
                    store.zone().cells(), parts.defaultSettings(), parts.defaultRole(), next);
                store.front().setSubareas(level, store.owner(), rebuilt.explicitParcels());
            } else {
                SubareaSet set = SubareaSet.of(store.owner(), store.defaultRole(), store.defaultSettings(),
                    store.bounds(), next);
                store.front().setSubareas(level, store.owner(), set.explicitParcels());
            }
        } catch (ParcelRefused refused) {
            return Outcome.refused(reasonOf(refused));
        }
        if (store.district() != null) {
            forget(colony, store.district());
        }
        return Outcome.done();
    }

    private static String reasonOf(ParcelRefused refused) {
        return switch (refused.reason()) {
            case TOO_MANY -> "too_many_subareas";
            case OUT_OF_BOUNDS -> "outside_district";
            case OVERLAP -> "overlaps_subarea";
            default -> "refused";
        };
    }

    /**
     * Draws geometric subareas on the ground of a district, and nothing else: a stroke never writes a state. Every
     * cell asked for must lie on the district's ground, so a stroke that leaves the district is refused whole and
     * paints nothing. Cells already held by another subarea are left out of the stroke; when nothing of the stroke
     * remains it is refused whole, and when taking the rest would pass the owner's unified limit the stroke is
     * refused whole too. Each connected piece of what remains becomes a subarea of its own, with no state set; a
     * stroke that begins on an existing subarea grows that subarea, leaves its state as it stands and makes new
     * subareas of the pieces that do not touch it.
     */
    public static Outcome brush(ServerLevel level, Colony colony, District district, Set<Cell> cells, boolean erase,
            String subareaId) {
        if (level == null || colony == null || district == null || cells == null || cells.isEmpty()) {
            return Outcome.refused("invalid_arguments");
        }
        Store store;
        try {
            store = store(level, colony, district);
        } catch (ParcelRefused refused) {
            return Outcome.refused(reasonOf(refused));
        }
        return brush(level, colony, store, cells, erase, subareaId);
    }

    /**
     * Draws geometric subareas on the ground of a held zone, by the same rules as a district's: every cell asked for
     * must lie on the zone's ground, and cells another subarea already holds are left out of the stroke. A stroke
     * that leaves the zone is refused whole, as is one with nothing left after leaving those cells out or one that
     * would take the owner past the unified limit; a refused stroke paints nothing.
     */
    public static Outcome brush(ServerLevel level, Colony colony, ColonyZone zone, Set<Cell> cells, boolean erase,
            String subareaId) {
        if (level == null || colony == null || zone == null || cells == null || cells.isEmpty()) {
            return Outcome.refused("invalid_arguments");
        }
        Store store;
        try {
            store = zoneStore(ColonyFront.of(colony), zone);
        } catch (ParcelRefused refused) {
            return Outcome.refused(reasonOf(refused));
        }
        return brush(level, colony, store, cells, erase, subareaId);
    }

    private static Outcome brush(ServerLevel level, Colony colony, Store store, Set<Cell> cells, boolean erase,
            String subareaId) {
        Set<Cell> inside = new LinkedHashSet<>();
        for (Cell cell : cells) {
            if (!store.ground().containsKey(cell)) {
                return Outcome.refused("outside_district");
            }
            inside.add(cell);
        }
        Set<BlockPos> paintedBlocks = new HashSet<>();
        for (Cell cell : inside) {
            for (SubareaCell each : store.columns().getOrDefault(cell, Set.of())) {
                paintedBlocks.add(each.block());
            }
        }
        if (erase) {
            boolean touched = store.current().stream().anyMatch(parcel -> parcel.subareaCells().stream()
                .anyMatch(cell -> paintedBlocks.contains(cell.block())));
            if (!touched) {
                return Outcome.refused("nothing_to_erase");
            }
            List<Parcel> next = new ArrayList<>(store.current().size());
            for (Parcel parcel : store.current()) {
                Set<SubareaCell> kept = new LinkedHashSet<>();
                for (SubareaCell cell : parcel.subareaCells()) {
                    if (!paintedBlocks.contains(cell.block())) {
                        kept.add(cell);
                    }
                }
                if (kept.isEmpty()) {
                    continue;
                }
                next.add(kept.size() == parcel.subareaCells().size() ? parcel
                    : new Parcel(parcel.id(), parcel.role(), kept, parcel.settings(), parcel.name(),
                        parcel.parentParcel(), parcel.kind(), Optional.of(store.owner())));
            }
            return commit(level, colony, store, next);
        }
        Parcel target = target(store, subareaId);
        Set<Cell> free = free(store, inside, target);
        if (free.isEmpty()) {
            return Outcome.refused("covered_by_subarea");
        }
        List<Parcel> next = new ArrayList<>(store.current());
        List<Set<Cell>> pieces = strokes(free);
        if (target == null) {
            for (Set<Cell> piece : pieces) {
                next.add(fresh(next, cellsOf(store, piece), store));
            }
            return commit(level, colony, store, next);
        }
        Set<Cell> targetColumns = new HashSet<>();
        for (SubareaCell cell : target.subareaCells()) {
            targetColumns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        Set<SubareaCell> grown = new LinkedHashSet<>(target.subareaCells());
        for (Set<Cell> piece : pieces) {
            boolean touches = piece.stream().anyMatch(column -> targetColumns.contains(column)
                || Direction.Plane.HORIZONTAL.stream()
                    .anyMatch(side -> targetColumns.contains(column.move(side))));
            if (touches) {
                grown.addAll(cellsOf(store, piece));
            } else {
                next.add(fresh(next, cellsOf(store, piece), store));
            }
        }
        for (int index = 0; index < next.size(); index++) {
            if (next.get(index).id().equals(target.id())) {
                next.set(index, new Parcel(target.id(), target.role(), grown, target.settings(), target.name(),
                    target.parentParcel(), target.kind(), Optional.of(store.owner())));
                break;
            }
        }
        return commit(level, colony, store, next);
    }

    /** What a brush stroke would paint after leaving out cells held by other subareas, without writing anything. */
    public record BrushPreview(boolean allowed, String reason, Set<Cell> cells) {
        public BrushPreview {
            cells = Set.copyOf(cells);
        }
    }

    /**
     * The cells of a brush stroke that would actually land: every cell asked for must lie on the district's ground
     * (else {@code outside_district}), cells held by another subarea are left out, and a stroke with nothing left is
     * refused with {@code covered_by_subarea}. A target subarea's own cells are not avoided. Nothing is written.
     */
    public static BrushPreview preview(ServerLevel level, Colony colony, District district, Set<Cell> cells,
            boolean erase, String subareaId) {
        if (level == null || colony == null || district == null || cells == null || cells.isEmpty()) {
            return new BrushPreview(false, "invalid_arguments", Set.of());
        }
        Store store;
        try {
            store = store(level, colony, district);
        } catch (ParcelRefused refused) {
            return new BrushPreview(false, reasonOf(refused), Set.of());
        }
        Set<Cell> inside = new LinkedHashSet<>();
        for (Cell cell : cells) {
            if (!store.ground().containsKey(cell)) {
                return new BrushPreview(false, "outside_district", Set.of());
            }
            inside.add(cell);
        }
        if (erase) {
            return new BrushPreview(true, "", inside);
        }
        Set<Cell> free = free(store, inside, target(store, subareaId));
        if (free.isEmpty()) {
            return new BrushPreview(false, "covered_by_subarea", Set.of());
        }
        return new BrushPreview(true, "", free);
    }

    /** The subarea a stroke continues, or null when it begins a new one. */
    private static Parcel target(Store store, String subareaId) {
        String wanted = subareaId == null || subareaId.isBlank() ? null : subareaId;
        return wanted == null ? null
            : store.current().stream().filter(parcel -> parcel.id().equals(wanted)).findFirst().orElse(null);
    }

    /** The cells asked for that no subarea other than the target already holds. */
    private static Set<Cell> free(Store store, Set<Cell> inside, Parcel target) {
        Set<BlockPos> occupied = new HashSet<>();
        for (Parcel parcel : store.current()) {
            if (target != null && parcel.id().equals(target.id())) {
                continue;
            }
            for (SubareaCell cell : parcel.subareaCells()) {
                occupied.add(cell.block());
            }
        }
        Set<Cell> free = new LinkedHashSet<>();
        for (Cell cell : inside) {
            boolean held = false;
            for (SubareaCell each : store.columns().getOrDefault(cell, Set.of())) {
                if (occupied.contains(each.block())) {
                    held = true;
                    break;
                }
            }
            if (!held) {
                free.add(cell);
            }
        }
        return free;
    }

    /** The explicit subarea of that id, when the district holds one. */
    public static Optional<Parcel> explicit(ServerLevel level, Colony colony, District district, String id) {
        if (level == null || colony == null || district == null || id == null || id.isBlank()) {
            return Optional.empty();
        }
        try {
            return store(level, colony, district).current().stream()
                .filter(parcel -> parcel.id().equals(id)).findFirst();
        } catch (ParcelRefused refused) {
            return Optional.empty();
        }
    }

    /** The explicit subareas of a held zone, in the order they were drawn. */
    public static List<Parcel> explicit(ColonyZone zone) {
        return zone == null ? List.of() : List.copyOf(zone.parts().explicitParcels());
    }

    /** The explicit subarea of that id, when the held zone holds one. */
    public static Optional<Parcel> explicit(ColonyZone zone, String id) {
        if (zone == null || id == null || id.isBlank()) {
            return Optional.empty();
        }
        return zone.parts().explicitParcels().stream().filter(parcel -> parcel.id().equals(id)).findFirst();
    }

    /**
     * Gives one explicit subarea of a held zone another role, or refuses and changes nothing: a role no parcel role
     * registry knows, a subarea the zone does not hold and a role it already has are all refused.
     */
    public static Outcome role(ServerLevel level, Colony colony, ColonyZone zone, String subareaId,
            ResourceLocation role) {
        if (level == null || colony == null || zone == null || subareaId == null || subareaId.isBlank()
                || role == null) {
            return Outcome.refused("invalid_arguments");
        }
        ParcelRole wanted;
        try {
            wanted = ParcelRoles.require(role);
        } catch (ParcelRefused refused) {
            return Outcome.refused("unknown_role");
        }
        Store store;
        try {
            store = zoneStore(ColonyFront.of(colony), zone);
        } catch (ParcelRefused refused) {
            return Outcome.refused(reasonOf(refused));
        }
        Parcel held = store.current().stream().filter(parcel -> parcel.id().equals(subareaId)).findFirst().orElse(null);
        if (held == null) {
            return Outcome.refused("unknown_subarea");
        }
        if (held.role().equals(role)) {
            return Outcome.refused("same_role");
        }
        Parcel next = new Parcel(held.id(), role, held.subareaCells(),
            held.settings().conformedTo(wanted.schema()), held.name(), held.parentParcel(), held.kind(),
            held.owner());
        List<Parcel> list = new ArrayList<>(store.current().size());
        for (Parcel parcel : store.current()) {
            list.add(parcel.id().equals(subareaId) ? next : parcel);
        }
        return commit(level, colony, store, list);
    }

    /**
     * The roles a held zone's subareas may take: the role its delegation gives an undivided zone, then the roles the
     * subarea states declared for that delegation ask for. A delegation no data pack speaks of offers its own role.
     */
    public static List<ResourceLocation> roles(ColonyZone zone) {
        if (zone == null) {
            return List.of();
        }
        List<ResourceLocation> roles = new ArrayList<>();
        roles.add(zone.parts().defaultRole());
        ResourceLocation category = Enrollments.delegation(zone.delegation()).map(Delegation::category).orElse(null);
        for (SubareaKindConfig state : SubareaKindConfigs.candidates(zone.delegation(), category)) {
            state.role().filter(role -> !roles.contains(role)).ifPresent(roles::add);
        }
        return List.copyOf(roles);
    }

    /** Replaces one explicit subarea of a district with the record given, or refuses and changes nothing. */
    public static Outcome restate(ServerLevel level, Colony colony, District district, Parcel next) {
        if (level == null || colony == null || district == null || next == null) {
            return Outcome.refused("invalid_arguments");
        }
        Store store;
        try {
            store = store(level, colony, district);
        } catch (ParcelRefused refused) {
            return Outcome.refused(reasonOf(refused));
        }
        if (store.current().stream().noneMatch(parcel -> parcel.id().equals(next.id()))) {
            return Outcome.refused("unknown_subarea");
        }
        List<Parcel> list = new ArrayList<>(store.current().size());
        for (Parcel parcel : store.current()) {
            list.add(parcel.id().equals(next.id()) ? next : parcel);
        }
        return commit(level, colony, store, list);
    }

    /**
     * Replaces one explicit subarea with several records covering exactly the same cells, or refuses and changes
     * nothing. The whole replacement is checked by the same writer as every other subarea change, so the unified
     * limit, bounds and overlap rules hold for the set as a whole.
     */
    public static Outcome replace(ServerLevel level, Colony colony, District district, String originalId,
            List<Parcel> replacements) {
        if (level == null || colony == null || district == null || originalId == null || originalId.isBlank()
                || replacements == null || replacements.isEmpty()) {
            return Outcome.refused("invalid_arguments");
        }
        Store store;
        try {
            store = store(level, colony, district);
        } catch (ParcelRefused refused) {
            return Outcome.refused(reasonOf(refused));
        }
        Optional<Parcel> held = store.current().stream().filter(parcel -> parcel.id().equals(originalId))
            .findFirst();
        if (held.isEmpty()) {
            return Outcome.refused("unknown_subarea");
        }
        Set<SubareaCell> originalCells = held.get().subareaCells();
        Set<SubareaCell> covered = new HashSet<>();
        Set<String> replacementIds = new HashSet<>();
        for (Parcel parcel : replacements) {
            if (parcel == null || !replacementIds.add(parcel.id())) {
                return Outcome.refused("invalid_arguments");
            }
            for (SubareaCell cell : parcel.subareaCells()) {
                if (!covered.add(cell)) {
                    return Outcome.refused("invalid_arguments");
                }
            }
        }
        if (!covered.equals(originalCells)) {
            return Outcome.refused("invalid_arguments");
        }
        for (Parcel parcel : store.current()) {
            if (!parcel.id().equals(originalId) && replacementIds.contains(parcel.id())) {
                return Outcome.refused("refused");
            }
        }
        List<Parcel> list = new ArrayList<>(store.current().size() + replacements.size() - 1);
        for (Parcel parcel : store.current()) {
            if (parcel.id().equals(originalId)) {
                list.addAll(replacements);
            } else {
                list.add(parcel);
            }
        }
        return commit(level, colony, store, list);
    }

    /** The explicit records stored now, for restoring them whole when a state change is taken back. */
    static List<Parcel> stored(ServerLevel level, Colony colony, District district) {
        try {
            return List.copyOf(store(level, colony, district).current());
        } catch (ParcelRefused refused) {
            return List.of();
        }
    }

    /** Writes a previously stored list of explicit records back, as when a state change is rolled back. */
    static Outcome restore(ServerLevel level, Colony colony, District district, List<Parcel> previous) {
        if (level == null || colony == null || district == null || previous == null) {
            return Outcome.refused("invalid_arguments");
        }
        Store store;
        try {
            store = store(level, colony, district);
        } catch (ParcelRefused refused) {
            return Outcome.refused(reasonOf(refused));
        }
        return commit(level, colony, store, previous);
    }

    private static Set<SubareaCell> cellsOf(Store store, Set<Cell> piece) {
        Set<SubareaCell> cells = new LinkedHashSet<>();
        piece.forEach(column -> cells.addAll(store.columns().getOrDefault(column, Set.of())));
        return cells;
    }

    /** A new subarea of no state, taking the district's default role and settings. */
    private static Parcel fresh(List<Parcel> used, Set<SubareaCell> cells, Store store) {
        ParcelRole role = ParcelRoles.require(store.defaultRole());
        return new Parcel(freshId(used), store.defaultRole(), cells,
            store.defaultSettings().conformedTo(role.schema()), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.of(store.owner()));
    }

    /** The connected pieces of a stroke, each of which becomes a subarea of its own. */
    private static List<Set<Cell>> strokes(Set<Cell> columns) {
        Set<Cell> seen = new HashSet<>();
        List<Set<Cell>> pieces = new ArrayList<>();
        for (Cell start : new TreeSet<>(columns)) {
            if (!seen.add(start)) {
                continue;
            }
            Set<Cell> piece = new LinkedHashSet<>();
            ArrayDeque<Cell> pending = new ArrayDeque<>();
            pending.add(start);
            while (!pending.isEmpty()) {
                Cell at = pending.removeFirst();
                piece.add(at);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    Cell next = at.move(side);
                    if (columns.contains(next) && seen.add(next)) {
                        pending.add(next);
                    }
                }
            }
            pieces.add(piece);
        }
        return pieces;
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
