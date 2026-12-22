package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.build.Blueprint;
import io.github.izakyl.folkways.core.build.BlueprintBlock;
import io.github.izakyl.folkways.core.build.BlueprintVolume;
import io.github.izakyl.folkways.core.build.BuildOrders;
import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.DistrictDemolition;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The one way a subarea state files what its structure asks for, and the one way a subarea is told to be under
 * construction. A state that names a structure is handed to the planner registered for that structure, which plans
 * its orders under the name {@link #orderName} without changing the world; the plan is checked before the state is
 * written so a blocked structure refuses the whole change, and filed only once the state stands. A state whose
 * structure has no planner yet files nothing and says so. No order is ever filed for a state the player did not set.
 *
 * <p>A built structure is recorded in a {@link Building} whose source names its district and subarea and whose
 * settings hold the placed blocks. Changing the state demolishes only recorded blocks that still match the record,
 * then files the new structure behind the demolition order. The configuration a structure was built with is never
 * stored: it is read from the record and compared with the current configuration's planned shape only when the
 * state menu is opened or a rebuild is asked for.
 */
public final class SubareaBuilds {

    /** The source prefix of orders and records that build a subarea's structure. */
    public static final String BUILD_PREFIX = "subarea:";

    /** The source prefix of orders that take down a subarea's recorded structure. */
    public static final String DEMOLITION_PREFIX = "subarea-demolition:";

    /** The most a drawing keeps of its name, which an order name has to fit within to be found again. */
    private static final int MOST_NAME = 64;

    /**
     * What a planner made of a structure: a confirmed drawing and the anchor it is placed at, or the reason the
     * structure cannot be built on the subarea as it stands. Planning never changes the world.
     */
    public record Draft(Blueprint blueprint, WorldPos anchor, String refusal) {

        public Draft {
            refusal = refusal == null ? "" : refusal;
        }

        public static Draft ready(Blueprint blueprint, WorldPos anchor) {
            Objects.requireNonNull(blueprint, "blueprint");
            Objects.requireNonNull(anchor, "anchor");
            return new Draft(blueprint, anchor, "");
        }

        public static Draft refused(String reason) {
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("a refusal needs a reason");
            }
            return new Draft(null, null, reason);
        }

        public boolean blocked() {
            return !refusal.isEmpty();
        }
    }

    /**
     * Plans what a state's structure asks for; a blocked plan explains why nothing can be filed. A planner may also
     * answer the pure shape question, which ignores whatever already stands in the world so an old structure can be
     * replaced or compared with the current configuration; by default the shape is the ordinary plan.
     */
    @FunctionalInterface
    public interface Planner {

        Draft plan(ServerLevel level, Parcel subarea, SubareaKindConfig state, String orderName);

        default Draft shape(ServerLevel level, Parcel subarea, SubareaKindConfig state, String orderName) {
            return plan(level, subarea, state, orderName);
        }
    }

    /** One open order as the under-construction check reads it: its source, drawing name, anchor and drawing. */
    public record OpenOrder(String source, String name, WorldPos anchor, Blueprint blueprint) {
    }

    /** A prepared demolition drawing and where it is anchored, both inside the old subarea's box. */
    public record Demolition(Blueprint blueprint, WorldPos anchor) {
    }

    private static final Map<ResourceLocation, Planner> PLANNERS = new ConcurrentHashMap<>();

    private SubareaBuilds() {
    }

    /** Registers (or replaces) what builds a structure; the same structure may be registered again harmlessly. */
    public static void register(ResourceLocation structure, Planner planner) {
        Objects.requireNonNull(structure, "structure");
        Objects.requireNonNull(planner, "planner");
        PLANNERS.put(structure, planner);
    }

    public static void unregister(ResourceLocation structure) {
        if (structure != null) {
            PLANNERS.remove(structure);
        }
    }

    public static Optional<Planner> planner(ResourceLocation structure) {
        return structure == null ? Optional.empty() : Optional.ofNullable(PLANNERS.get(structure));
    }

    /** The source an order that builds this subarea's structure carries, and its completed record keeps. */
    public static String buildSource(UUID district, String subarea) {
        return BUILD_PREFIX + district + ":" + subarea;
    }

    /** The source an order that takes down this subarea's recorded structure carries. */
    public static String demolitionSource(UUID district, String subarea) {
        return DEMOLITION_PREFIX + district + ":" + subarea;
    }

    public static boolean isSubareaSource(String source) {
        return source != null && (source.startsWith(BUILD_PREFIX) || source.startsWith(DEMOLITION_PREFIX));
    }

    /** Whether a source builds a subarea's structure; demolition orders are deliberately not build sources. */
    public static boolean isSubareaBuilding(String source) {
        return source != null && source.startsWith(BUILD_PREFIX);
    }

    /**
     * The name the orders of one subarea are filed under, so that they can be found again. A subarea holds one
     * state at a time and cannot be given another while its orders are out, so one name per subarea finds every
     * order that belongs to it. The name always fits what a drawing keeps of its name: a drawing cuts a longer
     * name short, and a cut name would never be found again.
     */
    public static String orderName(UUID district, String subarea) {
        String name = ("subarea:" + district + ":" + subarea).trim();
        if (name.length() <= MOST_NAME) {
            return name;
        }
        return "subarea:" + UUID.nameUUIDFromBytes((district + "/" + subarea).getBytes(StandardCharsets.UTF_8));
    }

    /** The box a subarea's cells lie in, which its orders are anchored inside; empty when it holds no cell. */
    public static BoundingBox box(Parcel subarea) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (SubareaCell cell : subarea.subareaCells()) {
            BlockPos at = cell.block();
            minX = Math.min(minX, at.getX());
            minY = Math.min(minY, at.getY());
            minZ = Math.min(minZ, at.getZ());
            maxX = Math.max(maxX, at.getX());
            maxY = Math.max(maxY, at.getY());
            maxZ = Math.max(maxZ, at.getZ());
        }
        if (minX > maxX) {
            return new BoundingBox(0, 0, 0, -1, -1, -1);
        }
        return new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Plans what the state's structure asks for without changing anything. Empty when the state names no
     * structure or no planner is registered for it; otherwise the planner's draft, which may be blocked.
     */
    public static Optional<Draft> plan(ServerLevel level, Parcel subarea, SubareaKindConfig state, String orderName) {
        Objects.requireNonNull(state, "state");
        if (state.build().isEmpty()) {
            return Optional.empty();
        }
        Planner planner = PLANNERS.get(state.build().get().structure());
        if (planner == null) {
            return Optional.empty();
        }
        Draft draft = planner.plan(level, subarea, state, orderName);
        return Optional.of(draft == null ? Draft.refused("not_filed") : draft);
    }

    /** Plans one subarea's structure under the name its orders are found by. */
    public static Optional<Draft> plan(ServerLevel level, District district, Parcel subarea,
            SubareaKindConfig state) {
        if (district == null || subarea == null) {
            return Optional.empty();
        }
        return plan(level, subarea, state, orderName(district.id(), subarea.id()));
    }

    /**
     * Plans the pure shape of what the state's structure asks for, ignoring whatever already stands in the world.
     * Used when an old structure is about to be replaced or compared with the current configuration.
     */
    public static Optional<Draft> shape(ServerLevel level, Parcel subarea, SubareaKindConfig state,
            String orderName) {
        Objects.requireNonNull(state, "state");
        if (state.build().isEmpty()) {
            return Optional.empty();
        }
        Planner planner = PLANNERS.get(state.build().get().structure());
        if (planner == null) {
            return Optional.empty();
        }
        Draft draft = planner.shape(level, subarea, state, orderName);
        return Optional.of(draft == null ? Draft.refused("not_filed") : draft);
    }

    public static Optional<Draft> shape(ServerLevel level, District district, Parcel subarea,
            SubareaKindConfig state) {
        if (district == null || subarea == null) {
            return Optional.empty();
        }
        return shape(level, subarea, state, orderName(district.id(), subarea.id()));
    }

    /** Files a prepared, unblocked draft; false when the drawing could not be placed on the order book. */
    public static boolean file(ServerLevel level, Colony colony, Draft draft) {
        if (level == null || colony == null || draft == null || draft.blocked() || draft.blueprint() == null
                || draft.anchor() == null) {
            return false;
        }
        return BuildOrders.fileOnce(colony, level, draft.blueprint(), draft.anchor());
    }

    /**
     * Plans and files what the state's structure asks for. A state with no structure, or whose structure no
     * planner builds yet, files nothing and says so; the state itself stands all the same.
     */
    public static boolean file(ServerLevel level, Colony colony, District district, Parcel subarea,
            SubareaKindConfig state) {
        Objects.requireNonNull(state, "state");
        Optional<Draft> draft = plan(level, district, subarea, state);
        return draft.isPresent() && !draft.get().blocked() && file(level, colony, draft.get());
    }

    /** The completed record of this subarea's structure, when one was built since W90. */
    public static Optional<Building> record(Colony colony, UUID district, String subarea) {
        if (colony == null || district == null || subarea == null) {
            return Optional.empty();
        }
        String source = buildSource(district, subarea);
        return Buildings.all(colony).stream().filter(building -> building.source().equals(source)).findFirst();
    }

    /** Every recorded subarea structure of one district, read from the cached building list. */
    public static List<Building> records(Colony colony, UUID district) {
        if (colony == null || district == null) {
            return List.of();
        }
        String prefix = buildSource(district, "");
        return Buildings.all(colony).stream().filter(building -> building.source().startsWith(prefix)).toList();
    }

    /** Whether the state built into this subarea's current kind declares a structure at all. */
    public static boolean declaresBuild(Parcel subarea) {
        return subarea != null && subarea.kind().flatMap(SubareaKindConfigs::of)
            .flatMap(SubareaKindConfig::build).isPresent();
    }

    /**
     * Whether changing this subarea's state replaces a structure: it has a recorded build, or its current state
     * declares one (an older structure built before records existed). Such a change plans the new state's pure
     * shape, so the old structure itself never refuses the change.
     */
    public static boolean rebuilding(Colony colony, UUID district, Parcel subarea) {
        if (subarea == null) {
            return false;
        }
        return record(colony, district, subarea.id()).isPresent() || declaresBuild(subarea);
    }

    /**
     * Whether the recorded structure no longer matches the pure shape the current state's configuration plans. Only
     * asked when the state menu is opened or a rebuild is pressed; never on tick, load or listing. False when the
     * subarea has no record, no build, no planner, or its current configuration cannot plan a shape at all.
     */
    public static boolean stale(ServerLevel level, Colony colony, UUID district, Parcel subarea) {
        if (level == null || colony == null || district == null || subarea == null) {
            return false;
        }
        Optional<Building> record = record(colony, district, subarea.id());
        SubareaKindConfig state = subarea.kind().flatMap(SubareaKindConfigs::of).orElse(null);
        if (record.isEmpty() || state == null) {
            return false;
        }
        Optional<Draft> draft = shape(level, subarea, state, orderName(district, subarea.id()));
        if (draft.isEmpty() || draft.get().blocked() || draft.get().blueprint() == null
                || draft.get().anchor() == null) {
            return false;
        }
        Map<BlockPos, BlockState> planned = absolute(level, draft.get());
        Map<BlockPos, BlockState> built = DistrictDemolition.placed(level, record.get());
        return !planned.equals(built);
    }

    private static Map<BlockPos, BlockState> absolute(ServerLevel level, Draft draft) {
        Map<BlockPos, BlockState> result = new HashMap<>();
        BlockPos anchor = draft.anchor().block(level);
        for (BlueprintBlock block : draft.blueprint().blocks()) {
            if (!block.state().isAir()) {
                result.put(anchor.offset(block.offset()), block.state());
            }
        }
        return result;
    }

    /**
     * Prepares the all-air demolition drawing for the blocks of a recorded structure that still match the record.
     * Its name stays the old subarea's order name and its anchor stays inside the old subarea's box, so the old
     * binding remains findable during a split. Empty when nothing matches.
     */
    public static Optional<Demolition> demolition(ServerLevel level, UUID district, String subarea,
            BoundingBox box, Map<BlockPos, BlockState> matching) {
        if (level == null || district == null || subarea == null || box == null || matching == null
                || matching.isEmpty()) {
            return Optional.empty();
        }
        int minX = box.minX();
        int minY = box.minY();
        int minZ = box.minZ();
        for (BlockPos at : matching.keySet()) {
            minX = Math.min(minX, at.getX());
            minY = Math.min(minY, at.getY());
            minZ = Math.min(minZ, at.getZ());
        }
        BlockPos anchor = new BlockPos(minX, minY, minZ);
        List<BlueprintBlock> blocks = matching.keySet().stream().sorted()
            .map(at -> new BlueprintBlock(at.subtract(anchor), Blocks.AIR.defaultBlockState())).toList();
        Optional<BlueprintVolume> volume = BlueprintVolume.around(
            blocks.stream().map(BlueprintBlock::offset).toList());
        if (volume.isEmpty()) {
            return Optional.empty();
        }
        Blueprint blueprint = new Blueprint(UUID.randomUUID(), orderName(district, subarea), blocks, List.of(),
            List.of(), volume.get(), level.getGameTime(), true);
        return Optional.of(new Demolition(blueprint, WorldPos.of(level, anchor)));
    }

    /** Every open order as one snapshot, so a listing can judge many subareas without rereading the book. */
    public static List<OpenOrder> openOrders(Colony colony, ServerLevel level) {
        return BuildOrders.openOrders(colony, level);
    }

    /** One snapshot of the open orders for judging every subarea of a district in O(1) each. */
    public static Activity activity(UUID district, List<OpenOrder> orders) {
        return new Activity(district, orders == null ? List.of() : orders);
    }

    /**
     * Open orders of one district as a snapshot: exact source matches, legacy name-plus-anchor matches, and the
     * ground columns of subarea orders so a split's pieces stay under construction whatever ids they took. Built
     * once per district and read once per subarea: exact sources are a set, legacy orders are indexed by their
     * drawing name, and the covered columns of this district's subarea orders are gathered once, so judging a
     * subarea costs its own cells rather than another pass over every open order.
     */
    public static final class Activity {

        private final UUID district;
        private final List<OpenOrder> orders;
        private final Set<String> sources;
        private final Map<String, List<OpenOrder>> byName = new HashMap<>();
        private Set<Long> covered;

        Activity(UUID district, List<OpenOrder> orders) {
            this.district = district;
            this.orders = List.copyOf(orders);
            Set<String> open = new HashSet<>();
            for (OpenOrder order : this.orders) {
                if (order.source() != null) {
                    open.add(order.source());
                }
                if (order.name() != null) {
                    byName.computeIfAbsent(order.name(), key -> new ArrayList<>()).add(order);
                }
            }
            this.sources = open;
        }

        public boolean underConstruction(ServerLevel level, Parcel subarea) {
            if (level == null || district == null || subarea == null || subarea.subareaCells().isEmpty()) {
                return false;
            }
            if (sources.contains(buildSource(district, subarea.id()))
                    || sources.contains(demolitionSource(district, subarea.id()))) {
                return true;
            }
            List<OpenOrder> sameName = byName.get(orderName(district, subarea.id()));
            if (sameName != null) {
                BoundingBox box = null;
                for (OpenOrder order : sameName) {
                    if (order.anchor() == null || !order.anchor().in(level)) {
                        continue;
                    }
                    if (box == null) {
                        box = box(subarea);
                    }
                    if (box.isInside(order.anchor().block(level))) {
                        return true;
                    }
                }
            }
            if (covered == null) {
                covered = new HashSet<>();
                for (OpenOrder order : orders) {
                    if (!belongsToDistrict(order.source()) || order.blueprint() == null
                            || order.anchor() == null || !order.anchor().in(level)) {
                        continue;
                    }
                    BlockPos anchor = order.anchor().block(level);
                    for (BlueprintBlock block : order.blueprint().blocks()) {
                        covered.add(column(anchor.offset(block.offset())));
                    }
                }
            }
            if (covered.isEmpty()) {
                return false;
            }
            for (SubareaCell cell : subarea.subareaCells()) {
                if (covered.contains(column(cell.block()))) {
                    return true;
                }
            }
            return false;
        }

        private boolean belongsToDistrict(String source) {
            if (source == null) {
                return false;
            }
            return source.startsWith(BUILD_PREFIX + district + ":")
                || source.startsWith(DEMOLITION_PREFIX + district + ":");
        }

        private static long column(BlockPos at) {
            return ((long) at.getX() << 32) | (at.getZ() & 0xFFFFFFFFL);
        }
    }

    /** Whether any order filed for this subarea is still out, anchored inside the ground it covers. */
    public static boolean open(ServerLevel level, Colony colony, District district, Parcel subarea) {
        if (level == null || colony == null || district == null || subarea == null
                || subarea.subareaCells().isEmpty()) {
            return false;
        }
        return activity(district.id(), openOrders(colony, level)).underConstruction(level, subarea);
    }
}
