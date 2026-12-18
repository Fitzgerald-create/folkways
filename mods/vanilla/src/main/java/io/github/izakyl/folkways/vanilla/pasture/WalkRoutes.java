package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.Footing;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Walkable routes between feet cells: real steps, a step up or a short drop, and openable doors and gates. */
final class WalkRoutes {

    static final int SEARCH_MARGIN = 20;

    static final int DROP_DEPTH = 4;

    record Route(List<BlockPos> steps, Set<BlockPos> doorways) {

        Route {
            steps = List.copyOf(steps);
            doorways = Set.copyOf(doorways);
        }

        static Route empty(BlockPos at) {
            return new Route(List.of(at), Set.of());
        }
    }

    private WalkRoutes() {
    }

    static BlockPos feet(Entity entity) {
        return BlockPos.containing(entity.getX(), entity.getY() + 0.05D, entity.getZ());
    }

    static BlockPos doorwayBase(ServerLevel level, BlockPos pos) {
        return doorwayBase(level.getBlockState(pos), pos);
    }

    static BlockPos doorwayBase(BlockState state, BlockPos pos) {
        if (state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) {
            return pos.below();
        }
        return pos;
    }

    static boolean isDoorway(ServerLevel level, BlockPos pos) {
        return Enclosure.doorway(level.getBlockState(pos));
    }

    /** Whether a body can stand in this feet cell, passing through an openable doorway when allowed. */
    static boolean traversable(ServerLevel level, BlockPos feet, boolean passesDoor) {
        if (!level.isLoaded(feet) || !level.isInWorldBounds(feet)) {
            return false;
        }
        BlockState state = level.getBlockState(feet);
        BlockState above = level.getBlockState(feet.above());
        BlockState floor = level.getBlockState(feet.below());
        if (Enclosure.doorway(floor)) {
            return false;
        }
        if (Enclosure.doorway(state)) {
            if (!passesDoor || !io.github.izakyl.folkways.vanilla.person.walk.OpenDoorwayGoal.openableByHand(state)) {
                return false;
            }
            if (state.getBlock() instanceof DoorBlock) {
                if (state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) {
                    return false;
                }
                if (!(above.getBlock() instanceof DoorBlock)
                        || above.getValue(DoorBlock.HALF) != DoubleBlockHalf.UPPER) {
                    return false;
                }
            } else if (!Footing.isPassable(level, feet.above())) {
                return false;
            }
            return Footing.holdsAbove(level, feet.below());
        }
        if (Enclosure.doorway(above)) {
            return false;
        }
        return Enclosure.standable(level, feet);
    }

    static Optional<Route> find(ServerLevel level, BlockPos start, Set<BlockPos> goals, boolean passesDoor) {
        if (goals.isEmpty() || !level.isLoaded(start)) {
            return Optional.empty();
        }
        if (goals.contains(start)) {
            return Optional.of(new Route(List.of(start), Set.of()));
        }
        int minX = start.getX();
        int maxX = start.getX();
        int minY = start.getY();
        int maxY = start.getY();
        int minZ = start.getZ();
        int maxZ = start.getZ();
        for (BlockPos goal : goals) {
            minX = Math.min(minX, goal.getX());
            maxX = Math.max(maxX, goal.getX());
            minY = Math.min(minY, goal.getY());
            maxY = Math.max(maxY, goal.getY());
            minZ = Math.min(minZ, goal.getZ());
            maxZ = Math.max(maxZ, goal.getZ());
        }
        int lowX = minX - SEARCH_MARGIN;
        int highX = maxX + SEARCH_MARGIN;
        int lowY = minY - 4;
        int highY = maxY + 4;
        int lowZ = minZ - SEARCH_MARGIN;
        int highZ = maxZ + SEARCH_MARGIN;
        Map<BlockPos, BlockPos> parent = new HashMap<>();
        Queue<BlockPos> open = new ArrayDeque<>();
        BlockPos seed = start.immutable();
        parent.put(seed, seed);
        open.add(seed);
        BlockPos found = null;
        while (!open.isEmpty() && parent.size() < 50_000) {
            BlockPos at = open.poll();
            if (goals.contains(at)) {
                found = at;
                break;
            }
            for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos next = nextStep(level, at, side, passesDoor, lowX, highX, lowY, highY, lowZ, highZ);
                if (next != null && !parent.containsKey(next)) {
                    parent.put(next, at);
                    open.add(next);
                }
            }
        }
        if (found == null) {
            return Optional.empty();
        }
        List<BlockPos> reversed = new java.util.ArrayList<>();
        Set<BlockPos> doorways = new LinkedHashSet<>();
        for (BlockPos at = found; !at.equals(seed); at = parent.get(at)) {
            reversed.add(at);
            if (isDoorway(level, at)) {
                doorways.add(doorwayBase(level, at));
            }
        }
        reversed.add(seed);
        java.util.Collections.reverse(reversed);
        return Optional.of(new Route(reversed, doorways));
    }

    private static BlockPos nextStep(ServerLevel level, BlockPos at, net.minecraft.core.Direction side,
            boolean passesDoor, int lowX, int highX, int lowY, int highY, int lowZ, int highZ) {
        BlockPos beside = at.relative(side);
        if (beside.getX() < lowX || beside.getX() > highX || beside.getZ() < lowZ || beside.getZ() > highZ) {
            return null;
        }
        if (beside.getY() >= lowY && beside.getY() <= highY && traversable(level, beside, passesDoor)) {
            return beside.immutable();
        }
        BlockPos up = beside.above();
        if (up.getY() <= highY && Footing.isPassable(level, at.above())
                && traversable(level, up, passesDoor)) {
            return up.immutable();
        }
        if (beside.getY() > lowY && Footing.isPassable(level, at.above()) && Footing.isPassable(level, beside)) {
            for (int depth = 1; depth <= DROP_DEPTH; depth++) {
                BlockPos below = beside.below(depth);
                if (below.getY() < lowY) {
                    break;
                }
                if (traversable(level, below, passesDoor)) {
                    return below.immutable();
                }
                if (!Footing.isPassable(level, below) && !isDoorway(level, below)) {
                    break;
                }
            }
        }
        return null;
    }
}
