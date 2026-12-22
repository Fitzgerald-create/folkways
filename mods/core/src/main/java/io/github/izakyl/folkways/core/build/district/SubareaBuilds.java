package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.build.BuildOrders;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The one way a subarea state files what its structure asks for, and the one way a subarea is told to be under
 * construction. A state that names a structure is handed to the planner registered for that structure, which files
 * its orders under the name {@link #orderName} so that they can be found again; a state whose structure has no
 * planner yet files nothing and says so. No order is ever filed for a state the player did not set.
 */
public final class SubareaBuilds {

    /** The most a drawing keeps of its name, which an order name has to fit within to be found again. */
    private static final int MOST_NAME = 64;

    /** Files what a state's structure asks for; false when nothing could be filed. */
    @FunctionalInterface
    public interface Planner {

        boolean file(ServerLevel level, Colony colony, District district, Parcel subarea, SubareaKindConfig state,
                String orderName);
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
     * Files what the state's structure asks for. A state with no structure, or whose structure no planner builds
     * yet, files nothing and says so; the state itself stands all the same.
     */
    public static boolean file(ServerLevel level, Colony colony, District district, Parcel subarea,
            SubareaKindConfig state) {
        Objects.requireNonNull(state, "state");
        if (state.build().isEmpty()) {
            return false;
        }
        Planner planner = PLANNERS.get(state.build().get().structure());
        if (planner == null) {
            return false;
        }
        return planner.file(level, colony, district, subarea, state, orderName(district.id(), subarea.id()));
    }

    /** Whether any order filed for this subarea is still out, anchored inside the ground it covers. */
    public static boolean open(ServerLevel level, Colony colony, District district, Parcel subarea) {
        if (level == null || colony == null || district == null || subarea == null
                || subarea.subareaCells().isEmpty()) {
            return false;
        }
        return BuildOrders.openWithin(colony, level, orderName(district.id(), subarea.id()), box(subarea));
    }
}
