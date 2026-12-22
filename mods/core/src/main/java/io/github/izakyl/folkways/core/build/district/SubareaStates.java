package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import io.github.izakyl.folkways.core.parcel.api.SubareaSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The states a subarea may be given and the one way one is written. The candidates come from the parent facility's
 * own configuration, or from its category's when the facility declares none; nothing is named here. Setting a state
 * writes it into the unified subarea and then asks the state's structure for its orders; a state whose area rule
 * allows splitting splits the subarea into connected pieces that all take the state, while a state that requires a
 * rectangle or a buildable structure is checked whole before anything is written. A subarea whose orders are still
 * out is under construction and cannot be given another state.
 */
public final class SubareaStates {

    /**
     * What setting a state did: whether it was written, why it was refused, whether orders were filed, and how many
     * subareas the state ended up on (1 when it was not split, 2 or more when it was).
     */
    public record Outcome(boolean applied, String reason, boolean filed, int split) {

        static Outcome refused(String reason) {
            return new Outcome(false, reason, false, 0);
        }
    }

    private record Target(Parcel parcel, Optional<SubareaBuilds.Draft> draft) {
    }

    private record Plan(List<Target> targets, int split, String refusal) {

        static Plan refused(String reason) {
            return new Plan(List.of(), 0, reason);
        }

        boolean refused() {
            return !refusal.isEmpty();
        }
    }

    private SubareaStates() {
    }

    /** The states the subareas of this district may take, as its parent facility's configuration offers them. */
    public static List<SubareaKindConfig> candidates(District district) {
        return SubareaKindConfigs.candidates(DistrictContents.content(district.kind()).facilityKind(),
            DistrictContents.category(district.kind()).id());
    }

    /** Whether an order of this subarea's state is still out, which keeps its state from being changed. */
    public static boolean underConstruction(ServerLevel level, Colony colony, District district, Parcel subarea) {
        return SubareaBuilds.open(level, colony, district, subarea);
    }

    /** Why a state cannot be set on this subarea now, or nothing when it can. */
    public static Optional<String> refused(ServerLevel level, Colony colony, District district, Parcel subarea,
            SubareaKindConfig state) {
        if (underConstruction(level, colony, district, subarea)) {
            return Optional.of("under_construction");
        }
        if (state == null) {
            return Optional.of("unknown_state");
        }
        Plan plan = resolve(level, colony, district, subarea, state);
        return plan.refused() ? Optional.of(plan.refusal()) : Optional.empty();
    }

    /**
     * Writes a state into an explicit subarea and files what its structure asks for. Ground over an auto-splitting
     * state's upper bound is split into connected pieces under that same state (the first keeps the original id and
     * the rest become new subareas). A subarea that is under construction, a state no data pack declares, ground the
     * state's rule does not take, a shape the state cannot stand on, a structure that is blocked or a change that
     * would pass the unified limit is refused whole, so nothing is ever half written.
     */
    public static Outcome apply(ServerLevel level, Colony colony, District district, String subareaId,
            ResourceLocation state) {
        if (subareaId == null || subareaId.isBlank() || state == null) {
            return Outcome.refused("invalid_arguments");
        }
        Optional<Parcel> held = Subareas.explicit(level, colony, district, subareaId);
        if (held.isEmpty()) {
            return Outcome.refused("unknown_subarea");
        }
        Parcel subarea = held.get();
        SubareaKindConfig config = SubareaKindConfigs.of(state).orElse(null);
        if (config == null) {
            return Outcome.refused("unknown_state");
        }
        if (subarea.kind().filter(state::equals).isPresent()) {
            return Outcome.refused("same_state");
        }
        if (underConstruction(level, colony, district, subarea)) {
            return Outcome.refused("under_construction");
        }
        Plan plan = resolve(level, colony, district, subarea, config);
        if (plan.refused()) {
            return Outcome.refused(plan.refusal());
        }
        List<Parcel> parcels = plan.targets().stream().map(Target::parcel).toList();
        Subareas.Outcome written = plan.split() > 1
            ? Subareas.replace(level, colony, district, subarea.id(), parcels)
            : Subareas.restate(level, colony, district, parcels.getFirst());
        if (!written.applied()) {
            return Outcome.refused(written.reason());
        }
        int expected = 0;
        int filed = 0;
        for (Target target : plan.targets()) {
            if (target.draft().isPresent()) {
                expected++;
                if (SubareaBuilds.file(level, colony, target.draft().get())) {
                    filed++;
                }
            }
        }
        return new Outcome(true, "", expected > 0 && filed == expected, plan.split());
    }

    // ------------------------------------------------------------------------------------------------- planning

    private static Plan resolve(ServerLevel level, Colony colony, District district, Parcel subarea,
            SubareaKindConfig state) {
        if (level == null || colony == null || district == null || subarea == null) {
            return Plan.refused("invalid_arguments");
        }
        if (Subareas.groundColumns(level, colony, district) > FolkwaysConfig.maxDistrictCells()) {
            return Plan.refused("zone_too_large");
        }
        Map<Cell, Set<SubareaCell>> grouped = grouped(subarea);
        Set<Cell> columns = new TreeSet<>(grouped.keySet());
        int area = columns.size();
        SubareaKindConfig.AreaRule rule = state.areaRule();
        if (area < rule.minCells()) {
            return Plan.refused("area_too_small");
        }
        if (rule.bounded() && area > rule.maxCells() && !rule.autoSplit()) {
            return Plan.refused("area_too_large");
        }
        boolean split = rule.needsSplit(area);
        List<Set<Cell>> pieces;
        Subareas.Listing listing = null;
        if (split) {
            pieces = split(columns, rule.maxCells());
            if (pieces.size() <= 1) {
                return Plan.refused("area_cannot_split");
            }
            for (Set<Cell> piece : pieces) {
                if (piece.size() > rule.maxCells() || piece.size() < rule.minCells()) {
                    return Plan.refused("area_cannot_split");
                }
            }
            listing = Subareas.of(level, colony, district);
            if (listing.count() + pieces.size() - 1 > SubareaSet.MAX_SUBAREAS) {
                return Plan.refused("too_many_subareas");
            }
        } else {
            pieces = List.of(columns);
        }
        Set<String> used = new HashSet<>();
        used.add(SubareaSet.DEFAULT_ID);
        if (listing != null) {
            for (Parcel parcel : listing.subareas()) {
                used.add(parcel.id());
            }
        }
        ResourceLocation role = state.role().orElse(subarea.role());
        ParcelSettings settings = subarea.settings();
        for (Map.Entry<String, Value> entry : state.settings().entrySet()) {
            settings = settings.with(entry.getKey(), entry.getValue());
        }
        ParcelSettings settled = settings.conformedTo(ParcelRoles.require(role).schema());
        List<Parcel> parcels = new ArrayList<>(pieces.size());
        for (int index = 0; index < pieces.size(); index++) {
            Set<Cell> piece = pieces.get(index);
            String id = index == 0 ? subarea.id() : freshId(used);
            Set<SubareaCell> cells = new LinkedHashSet<>();
            for (Cell column : piece) {
                cells.addAll(grouped.getOrDefault(column, Set.of()));
            }
            parcels.add(new Parcel(id, role, cells, settled,
                index == 0 ? subarea.name() : Optional.empty(), Optional.empty(), Optional.of(state.id()),
                subarea.owner()));
        }
        List<Target> targets = new ArrayList<>(parcels.size());
        for (int index = 0; index < parcels.size(); index++) {
            Set<Cell> piece = pieces.get(index);
            if (state.rectangleOnly() && !rectangular(piece)) {
                return Plan.refused("not_rectangle");
            }
            Parcel parcel = parcels.get(index);
            Optional<SubareaBuilds.Draft> draft = SubareaBuilds.plan(level, district, parcel, state);
            if (draft.isPresent() && draft.get().blocked()) {
                return Plan.refused(draft.get().refusal());
            }
            targets.add(new Target(parcel, draft));
        }
        return new Plan(List.copyOf(targets), pieces.size(), "");
    }

    private static String freshId(Set<String> used) {
        for (int index = 1; ; index++) {
            String candidate = "subarea-" + index;
            if (!candidate.equals(SubareaSet.DEFAULT_ID) && used.add(candidate)) {
                return candidate;
            }
        }
    }

    private static Map<Cell, Set<SubareaCell>> grouped(Parcel subarea) {
        Map<Cell, Set<SubareaCell>> grouped = new LinkedHashMap<>();
        for (SubareaCell cell : subarea.subareaCells()) {
            Cell column = new Cell(cell.block().getX(), cell.block().getZ());
            grouped.computeIfAbsent(column, ignored -> new LinkedHashSet<>()).add(cell);
        }
        return grouped;
    }

    /** Splits ground columns into four-neighbour connected pieces, each no larger than the bound. */
    private static List<Set<Cell>> split(Set<Cell> columns, int maxCells) {
        Set<Cell> remaining = new TreeSet<>(columns);
        List<Set<Cell>> pieces = new ArrayList<>();
        while (!remaining.isEmpty()) {
            Cell start = remaining.iterator().next();
            remaining.remove(start);
            Set<Cell> piece = new LinkedHashSet<>();
            piece.add(start);
            ArrayDeque<Cell> queue = new ArrayDeque<>();
            queue.add(start);
            while (!queue.isEmpty() && piece.size() < maxCells) {
                Cell at = queue.removeFirst();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (piece.size() >= maxCells) {
                        break;
                    }
                    Cell next = at.move(side);
                    if (remaining.remove(next)) {
                        piece.add(next);
                        queue.add(next);
                    }
                }
            }
            pieces.add(piece);
        }
        return pieces;
    }

    /** Whether the ground columns fill their bounding grid completely, with no hole or missing corner. */
    private static boolean rectangular(Set<Cell> columns) {
        if (columns.isEmpty()) {
            return false;
        }
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Cell column : columns) {
            minX = Math.min(minX, column.x());
            maxX = Math.max(maxX, column.x());
            minZ = Math.min(minZ, column.z());
            maxZ = Math.max(maxZ, column.z());
        }
        long width = (long) maxX - minX + 1L;
        long depth = (long) maxZ - minZ + 1L;
        return width > 0 && depth > 0 && width * depth == columns.size();
    }
}
