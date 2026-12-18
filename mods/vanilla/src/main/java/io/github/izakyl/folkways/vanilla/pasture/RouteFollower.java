package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.handling.api.HandlingRefusal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;

/** Walks one mob along a planned route with vanilla navigation, opening gates and never relocating it. */
final class RouteFollower {

    static final int STUCK_TICKS = 180;

    private final UUID entity;

    private final List<BlockPos> steps;

    private final double speed;

    private int index;

    private int repath;

    private int stuck;

    private double closest = Double.MAX_VALUE;

    private HandlingRefusal failure;

    RouteFollower(UUID entity, List<BlockPos> steps, double speed) {
        this.entity = entity;
        this.steps = steps;
        this.speed = speed;
        this.repath = 0;
    }

    UUID entity() {
        return entity;
    }

    boolean arrived() {
        return failure == null && index >= steps.size();
    }

    HandlingRefusal failure() {
        return failure;
    }

    boolean walking() {
        return failure == null && index < steps.size();
    }

    void stop(Mob mob) {
        if (mob != null) {
            mob.getNavigation().stop();
        }
    }

    HandlingRefusal tick(ServerLevel level, Mob mob, TransferState gates, Mob opener, boolean animalMissing) {
        if (failure != null) {
            return failure;
        }
        if (mob == null || !mob.isAlive() || mob.isRemoved()) {
            failure = animalMissing ? HandlingRefusal.ANIMAL_GONE : HandlingRefusal.STUCK;
            return failure;
        }
        if (index >= steps.size()) {
            return null;
        }
        boolean advanced = false;
        while (index < steps.size() && close(level, mob, steps.get(index))) {
            index++;
            advanced = true;
        }
        if (advanced) {
            closest = Double.MAX_VALUE;
            stuck = 0;
            repath = 0;
        }
        if (index >= steps.size()) {
            mob.getNavigation().stop();
            return null;
        }
        BlockPos next = steps.get(index);
        if (WalkRoutes.isDoorway(level, next)) {
            gates.openGate(level, WalkRoutes.doorwayBase(level, next), opener != null ? opener : mob);
        }
        if (repath <= 0 || mob.getNavigation().isDone()) {
            Path path = mob.getNavigation().createPath(Set.of(next), 0);
            if (path != null) {
                mob.getNavigation().moveTo(path, speed);
                repath = 20;
            } else {
                repath = 4;
            }
        } else {
            repath--;
        }
        double dx = mob.getX() - (next.getX() + 0.5D);
        double dy = mob.getY() - next.getY();
        double dz = mob.getZ() - (next.getZ() + 0.5D);
        double distance = dx * dx + dy * dy + dz * dz;
        if (distance < closest - 0.02D) {
            closest = distance;
            stuck = 0;
        } else if (++stuck >= STUCK_TICKS) {
            failure = HandlingRefusal.STUCK;
            mob.getNavigation().stop();
            return failure;
        }
        return null;
    }

    private static boolean close(ServerLevel level, Mob mob, BlockPos cell) {
        double dx = mob.getX() - (cell.getX() + 0.5D);
        double dz = mob.getZ() - (cell.getZ() + 0.5D);
        return dx * dx + dz * dz <= 0.64D && Math.abs(mob.getY() - cell.getY()) <= 1.2D;
    }
}
