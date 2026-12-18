package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.handling.api.HandlingRefusal;
import io.github.izakyl.folkways.core.handling.api.PenFunction;
import io.github.izakyl.folkways.core.handling.api.PenRef;
import io.github.izakyl.folkways.vanilla.person.walk.OpenDoorwayGoal;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** State shared by the phases of one animal move: its chosen pen, its walkers and the gates opened for it. */
final class TransferState {

    final UUID animal;

    volatile UUID sourceZone;

    volatile PenRef target;

    volatile PenFunction function;

    volatile UUID carrier;

    volatile boolean carrying;

    volatile boolean manual;

    volatile boolean completed;

    volatile boolean aborted;

    volatile long waitUntil = Long.MIN_VALUE;

    volatile boolean startled;

    volatile HandlingRefusal phaseFailure;

    final Set<AnimalMoveNode.Phase> done = EnumSet.noneOf(AnimalMoveNode.Phase.class);

    volatile WalkRoutes.Route approachRoute;

    volatile WalkRoutes.Route openRoute;

    volatile WalkRoutes.Route carryRoute;

    volatile WalkRoutes.Route animalRoute;

    volatile WalkRoutes.Route workerRoute;

    volatile BlockPos leadEnd;

    volatile RouteFollower workerFollower;

    volatile RouteFollower animalFollower;

    private final Set<BlockPos> openedDoors = new LinkedHashSet<>();

    TransferState(UUID animal, UUID sourceZone, PenRef target, PenFunction function) {
        this.animal = animal;
        this.sourceZone = sourceZone;
        this.target = target;
        this.function = function;
    }

    void aim(UUID sourceZone, PenRef target, PenFunction function) {
        boolean moved = target != null && !target.equals(this.target);
        this.sourceZone = sourceZone;
        this.target = target;
        this.function = function;
        if (moved) {
            forgetWalk();
            done.clear();
            approachRoute = null;
            openRoute = null;
            carryRoute = null;
            animalRoute = null;
            workerRoute = null;
        }
    }

    /** Opens a shut gate or door for the move and remembers it so the move closes it when done. */
    void openGate(ServerLevel level, BlockPos doorway, Mob opener) {
        BlockPos lower = WalkRoutes.doorwayBase(level, doorway);
        BlockState state = level.getBlockState(lower);
        if (!OpenDoorwayGoal.openableByHand(state) || !state.hasProperty(BlockStateProperties.OPEN)
                || state.getValue(BlockStateProperties.OPEN)) {
            return;
        }
        OpenDoorwayGoal.setOpen(opener, level, lower, true);
        openedDoors.add(lower.immutable());
    }

    void closeGates(ServerLevel level, Mob closer) {
        if (closer == null) {
            return;
        }
        for (BlockPos doorway : Set.copyOf(openedDoors)) {
            if (!level.isLoaded(doorway)) {
                continue;
            }
            BlockState state = level.getBlockState(doorway);
            if (OpenDoorwayGoal.openableByHand(state) && state.hasProperty(BlockStateProperties.OPEN)
                    && state.getValue(BlockStateProperties.OPEN)) {
                OpenDoorwayGoal.setOpen(closer, level, doorway, false);
            }
        }
        openedDoors.clear();
    }

    Set<BlockPos> openedDoors() {
        return Set.copyOf(openedDoors);
    }

    void forgetWalk() {
        workerFollower = null;
        animalFollower = null;
        leadEnd = null;
    }

    void stop(ServerLevel level) {
        RouteFollower worker = workerFollower;
        RouteFollower beast = animalFollower;
        workerFollower = null;
        animalFollower = null;
        if (worker != null && level.getEntity(worker.entity()) instanceof Mob mob) {
            worker.stop(mob);
        }
        if (beast != null && level.getEntity(beast.entity()) instanceof Mob mob) {
            beast.stop(mob);
        }
    }

    void clearFailure() {
        phaseFailure = null;
    }

    void abort(ServerLevel level, Mob closer) {
        if (aborted || completed) {
            return;
        }
        aborted = true;
        stop(level);
        carrying = false;
        carrier = null;
        Entity beast = level.getEntity(animal);
        if (beast instanceof Mob mob) {
            mob.setNoAi(false);
            mob.getNavigation().stop();
        }
        if (beast != null && beast.getVehicle() != null) {
            beast.stopRiding();
        }
        closeGates(level, closer);
    }
}
