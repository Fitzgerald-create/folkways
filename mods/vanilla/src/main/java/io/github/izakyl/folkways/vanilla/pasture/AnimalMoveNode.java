package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.handling.api.AnimalHandling;
import io.github.izakyl.folkways.core.handling.api.AnimalHandlings;
import io.github.izakyl.folkways.core.handling.api.HandlingMode;
import io.github.izakyl.folkways.core.handling.api.HandlingRefusal;
import io.github.izakyl.folkways.core.handling.api.PenCheck;
import io.github.izakyl.folkways.core.handling.api.PenFunction;
import io.github.izakyl.folkways.core.handling.api.PenRequirement;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.resident.api.RefusalKind;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.LaborRefusal;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Recourse;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One phase of a resident moving an animal to a chosen pen: a real walk or carry over walkable routes. */
abstract class AnimalMoveNode implements Node {

    enum Phase {
        MOVE_OUT_OF_NURSERY,
        APPROACH_ANIMAL,
        OPEN_GATE,
        CARRY_ANIMAL,
        MOVE_TO_PEN,
        LEAD_ANIMAL,
        RELEASE_ANIMAL
    }

    static final int RETRY_TICKS = 60;

    static final double REACH = 2.25D;

    static final double PICKUP = 1.6D;

    static final double HOLD_HEIGHT = 0.9D;

    static final double SETTLE = 1.5D;

    private final Runner runner = new Runner();

    private final NodeSpec spec;

    private final PasturePresence presence;

    final TransferState task;

    final Phase phase;

    private Outcome result;

    private Worker operator;

    private boolean closing;

    private int directTicks;

    private record Resolved(ZoneView zone, Parcel parcel) {
    }

    private static final class Runner implements Workload.Continuous {

        private AnimalMoveNode node;

        @Override
        public boolean holds(ServerLevel level, Worker who) {
            return node.holds(level, who);
        }
    }

    AnimalMoveNode(PasturePresence presence, TransferState task, Phase phase, WorldPos site, UUID facility) {
        this.presence = presence;
        this.task = task;
        this.phase = phase;
        runner.node = this;
        NodeSpec.Builder builder = NodeSpec.of(id(task, phase), PastureContent.ID,
                new WorkSite.AtEntity(task.animal, site), Stances.WHEREVER, runner)
            .vocation(PastureContent.trade())
            .gesture(WorkGesture.NONE)
            .doing(PastureContent.MOVING_ANIMAL);
        if (facility != null) {
            builder.facility(facility);
        }
        this.spec = builder.done();
    }

    private static UUID id(TransferState task, Phase phase) {
        String target = task.target == null ? "any" : task.target.zone() + "/" + task.target.parcel();
        String key = "folkways_vanilla:pasture/handling/" + task.animal + "/" + target + "/" + phase.name();
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public final NodeSpec spec() {
        return spec;
    }

    @Override
    public boolean staysAtWorkSite() {
        return false;
    }

    @Override
    public Outcome commit(ServerLevel level, Worker who) {
        if (result != null) {
            return result;
        }
        if (!holds(level, who)) {
            return result != null ? result : Outcome.done();
        }
        return Outcome.failed(HandlingRefusal.STUCK);
    }

    boolean holds(ServerLevel level, Worker who) {
        operator = who;
        result = null;
        task.clearFailure();
        boolean keep = advance(level, who);
        if (!keep) {
            if (task.phaseFailure != null) {
                result = Outcome.failed(task.phaseFailure);
            } else {
                result = Outcome.done();
            }
        }
        return keep;
    }

    @Override
    public Recourse failing(ServerLevel level, RefusalKind why) {
        HandlingRefusal reason = why instanceof HandlingRefusal handling ? handling : translate(why);
        task.stop(level);
        stopWorker(level);
        dropCarried(level);
        presence.recordFailure(task, reason);
        task.clearFailure();
        return Recourse.waitFor(RETRY_TICKS);
    }

    private static HandlingRefusal translate(RefusalKind why) {
        if (why == LaborRefusal.NO_WAY_THERE || why == LaborRefusal.NO_WAY_FOR) {
            return HandlingRefusal.UNREACHABLE;
        }
        return HandlingRefusal.STUCK;
    }

    @Override
    public void released(ServerLevel level, Worker who, Ending how) {
        task.stop(level);
        if (who != null && who.body() != null) {
            who.body().getNavigation().stop();
        }
    }

    @Override
    public void ended(ServerLevel level, Ending how) {
        if (task.completed || task.aborted) {
            return;
        }
        if (!(how instanceof Ending.Done)) {
            dropCarried(level);
            Mob closer = operator != null && operator.body() != null ? operator.body() : null;
            task.abort(level, closer);
        }
    }

    private void dropCarried(ServerLevel level) {
        boolean held = task.carrying;
        task.carrying = false;
        task.carrier = null;
        Entity found = level.getEntity(task.animal);
        if (found instanceof Mob mob) {
            mob.setNoAi(false);
            if (held) {
                mob.getNavigation().stop();
            }
        }
    }

    private boolean advance(ServerLevel level, Worker who) {
        if (task.completed || task.done.contains(phase) || task.aborted) {
            return false;
        }
        if (who == null || who.body() == null || !who.body().isAlive()) {
            return failAt(level, who, HandlingRefusal.STUCK);
        }
        return switch (phase) {
            case MOVE_OUT_OF_NURSERY -> moveOutOfNursery(level, who);
            case APPROACH_ANIMAL -> approachAnimal(level, who);
            case OPEN_GATE -> openGate(level, who);
            case CARRY_ANIMAL -> carryAnimal(level, who);
            case MOVE_TO_PEN -> moveToPen(level, who);
            case LEAD_ANIMAL -> leadAnimal(level, who);
            case RELEASE_ANIMAL -> releaseAnimal(level, who);
        };
    }

    private boolean moveOutOfNursery(ServerLevel level, Worker who) {
        Animal beast = animal(level);
        if (beast == null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_GONE);
        }
        FrontView front = Fronts.of(presence.colony());
        if (task.target == null) {
            Optional<io.github.izakyl.folkways.core.handling.api.PenRef> source =
                PastureTargeting.nursingPenHolding(front, level, beast);
            if (source.isEmpty()) {
                if (!task.manual) {
                    presence.complete(task);
                    task.completed = true;
                    return false;
                }
                return failAt(level, who, HandlingRefusal.NOT_IN_NURSERY);
            }
            UUID sourceZone = source.get().zone();
            PenFunction wanted = task.function == null ? PenFunction.ORDINARY : task.function;
            PenRequirement requirement = PastureTargeting.requirement(beast, wanted);
            PastureTargeting.Choice choice = PastureTargeting.findTarget(level, front, beast, requirement, sourceZone);
            if (!choice.found()) {
                return failAt(level, who, choice.refusal());
            }
            task.aim(sourceZone, choice.pen(), wanted);
            presence.aimed(task);
        }
        return done(level);
    }

    private boolean approachAnimal(ServerLevel level, Worker who) {
        Animal beast = animal(level);
        if (beast == null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_GONE);
        }
        if (playerHandling(beast)) {
            return failAt(level, who, HandlingRefusal.PLAYER_HANDLING);
        }
        if (task.target != null && PastureTargeting.inside(Fronts.of(presence.colony()), level, task.target, beast)) {
            presence.complete(task);
            task.completed = true;
            return false;
        }
        HandlingRefusal refused = targetRefusal(level, beast);
        if (refused != null) {
            return failAt(level, who, refused);
        }
        Boolean close = approach(level, who, beast);
        if (close == null) {
            return true;
        }
        if (!close) {
            return false;
        }
        task.approachRoute = null;
        task.workerFollower = null;
        if (who.body() != null) {
            who.body().getNavigation().stop();
        }
        return done(level);
    }

    /** Walks the worker near the animal: null while walking, true when close, false when a failure was set. */
    private Boolean approach(ServerLevel level, Worker who, Animal beast) {
        return approach(level, who, beast, REACH);
    }

    private Boolean approach(ServerLevel level, Worker who, Animal beast, double reach) {
        Mob worker = who.body();
        task.phaseFailure = null;
        if (worker.distanceToSqr(beast) <= reach * reach) {
            worker.getNavigation().stop();
            task.approachRoute = null;
            task.workerFollower = null;
            closing = false;
            directTicks = 0;
            return Boolean.TRUE;
        }
        if (closing) {
            steer(worker, beast);
            if (++directTicks > 60) {
                failAt(level, who, HandlingRefusal.STUCK);
                return Boolean.FALSE;
            }
            return null;
        }
        WalkRoutes.Route route = task.approachRoute;
        if (route == null) {
            Set<BlockPos> goals = nearAnimal(level, beast);
            route = WalkRoutes.find(level, WalkRoutes.feet(worker), goals, true).orElse(null);
            if (route == null) {
                failAt(level, who, HandlingRefusal.UNREACHABLE);
                return Boolean.FALSE;
            }
            task.approachRoute = route;
            openAll(level, route, worker);
        }
        if (task.workerFollower == null) {
            task.workerFollower = new RouteFollower(worker.getUUID(), route.steps(), 1.1D);
        }
        HandlingRefusal failure = task.workerFollower.tick(level, worker, task, worker, false);
        if (failure != null) {
            failAt(level, who, failure);
            return Boolean.FALSE;
        }
        if (worker.distanceToSqr(beast) <= reach * reach) {
            worker.getNavigation().stop();
            task.approachRoute = null;
            task.workerFollower = null;
            closing = false;
            directTicks = 0;
            return Boolean.TRUE;
        }
        if (task.workerFollower.arrived()) {
            // The route ended within its cell tolerance but not close to the animal: step straight in.
            worker.getNavigation().stop();
            task.approachRoute = null;
            task.workerFollower = null;
            closing = true;
            directTicks = 0;
            steer(worker, beast);
        }
        return null;
    }

    private static void steer(Mob worker, Animal beast) {
        double dx = beast.getX() - worker.getX();
        double dz = beast.getZ() - worker.getZ();
        if (dx * dx + dz * dz > 1.0E-6D) {
            worker.getMoveControl().setWantedPosition(beast.getX(), beast.getY(), beast.getZ(), 1.1D);
        }
    }

    private boolean openGate(ServerLevel level, Worker who) {
        Animal beast = animal(level);
        if (beast == null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_GONE);
        }
        if (playerHandling(beast)) {
            return failAt(level, who, HandlingRefusal.PLAYER_HANDLING);
        }
        Optional<Resolved> resolved = resolved(level);
        if (resolved.isEmpty()) {
            return failAt(level, who, HandlingRefusal.TARGET_CHANGED);
        }
        WalkRoutes.Route route = task.openRoute;
        if (route == null) {
            Set<BlockPos> goals = goalCells(level, resolved.get());
            if (goals.isEmpty()) {
                return failAt(level, who, HandlingRefusal.UNREACHABLE);
            }
            AnimalHandling handling = AnimalHandlings.of(beast);
            boolean passes = handling.passesDoor(beast);
            route = WalkRoutes.find(level, WalkRoutes.feet(beast), goals, passes).orElse(null);
            if (route == null) {
                if (!passes) {
                    Optional<WalkRoutes.Route> openable = WalkRoutes.find(level, WalkRoutes.feet(beast), goals, true);
                    if (openable.isPresent() && !openable.get().doorways().isEmpty()) {
                        return failAt(level, who, HandlingRefusal.PASSES_NO_DOOR);
                    }
                }
                return failAt(level, who, HandlingRefusal.UNREACHABLE);
            }
            if (!passes && !route.doorways().isEmpty()) {
                return failAt(level, who, HandlingRefusal.PASSES_NO_DOOR);
            }
            task.openRoute = route;
        }
        openAll(level, route, who.body());
        return done(level);
    }

    private boolean carryAnimal(ServerLevel level, Worker who) {
        Animal beast = animal(level);
        if (beast == null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_GONE);
        }
        if (playerHandling(beast)) {
            return failAt(level, who, HandlingRefusal.PLAYER_HANDLING);
        }
        HandlingRefusal refused = targetRefusal(level, beast);
        if (refused != null) {
            return failAt(level, who, refused);
        }
        AnimalHandling handling = AnimalHandlings.of(beast);
        if (handling.mode(beast) != HandlingMode.CARRY) {
            return failAt(level, who, HandlingRefusal.CANNOT_CARRY);
        }
        if (!handling.carryable(beast)) {
            return failAt(level, who, HandlingRefusal.TOO_LARGE);
        }
        Mob worker = who.body();
        if (!hasTool(worker, handling, beast)) {
            return failAt(level, who, HandlingRefusal.NO_TOOL);
        }
        if (startle(level, handling, beast)) {
            if (beast instanceof Mob mobile) {
                mobile.setNoAi(true);
                mobile.getNavigation().stop();
            }
            return true;
        }
        if (beast instanceof Mob still) {
            still.setNoAi(true);
            still.getNavigation().stop();
        }
        if (task.carrying && worker.getUUID().equals(task.carrier)) {
            hold(beast, worker);
            return done(level);
        }
        if (beast.getVehicle() != null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_TAKEN);
        }
        if (worker.distanceToSqr(beast) > PICKUP * PICKUP) {
            Boolean close = approach(level, who, beast, PICKUP);
            if (close == null) {
                return true;
            }
            if (!close) {
                return false;
            }
        }
        if (beast instanceof Mob mobile) {
            mobile.getNavigation().stop();
            mobile.setNoAi(true);
        }
        task.carrying = true;
        task.carrier = worker.getUUID();
        hold(beast, worker);
        worker.getNavigation().stop();
        return done(level);
    }

    private boolean moveToPen(ServerLevel level, Worker who) {
        Animal beast = animal(level);
        if (beast == null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_GONE);
        }
        if (playerHandling(beast)) {
            return failAt(level, who, HandlingRefusal.PLAYER_HANDLING);
        }
        Mob worker = who.body();
        if (!task.carrying || !worker.getUUID().equals(task.carrier) || beast.getVehicle() != null) {
            return failAt(level, who, HandlingRefusal.STUCK);
        }
        WalkRoutes.Route route = task.carryRoute;
        if (route == null) {
            Optional<Resolved> resolved = resolved(level);
            if (resolved.isEmpty()) {
                return failAt(level, who, HandlingRefusal.TARGET_CHANGED);
            }
            Set<BlockPos> goals = goalCells(level, resolved.get());
            if (goals.isEmpty()) {
                return failAt(level, who, HandlingRefusal.UNREACHABLE);
            }
            route = WalkRoutes.find(level, WalkRoutes.feet(worker), goals, true).orElse(null);
            if (route == null) {
                return failAt(level, who, HandlingRefusal.UNREACHABLE);
            }
            if (!AnimalHandlings.of(beast).passesDoor(beast) && !route.doorways().isEmpty()) {
                return failAt(level, who, HandlingRefusal.PASSES_NO_DOOR);
            }
            task.carryRoute = route;
            openAll(level, route, worker);
        }
        if (task.workerFollower == null) {
            task.workerFollower = new RouteFollower(worker.getUUID(), route.steps(), 1.1D);
        }
        HandlingRefusal failure = task.workerFollower.tick(level, worker, task, worker, false);
        if (failure != null) {
            return failAt(level, who, failure);
        }
        hold(beast, worker);
        if (task.workerFollower.arrived() || atEnd(worker, route)) {
            worker.getNavigation().stop();
            hold(beast, worker);
            task.workerFollower = null;
            task.carryRoute = null;
            return done(level);
        }
        return true;
    }

    private boolean leadAnimal(ServerLevel level, Worker who) {
        Animal beast = animal(level);
        if (beast == null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_GONE);
        }
        if (playerHandling(beast)) {
            return failAt(level, who, HandlingRefusal.PLAYER_HANDLING);
        }
        HandlingRefusal refused = targetRefusal(level, beast);
        if (refused != null) {
            return failAt(level, who, refused);
        }
        AnimalHandling handling = AnimalHandlings.of(beast);
        if (!handling.canLead(beast)) {
            return failAt(level, who, HandlingRefusal.CANNOT_LEAD);
        }
        if (!(beast instanceof Mob walker)) {
            return failAt(level, who, HandlingRefusal.CANNOT_LEAD);
        }
        Mob worker = who.body();
        if (!hasTool(worker, handling, beast)) {
            return failAt(level, who, HandlingRefusal.NO_TOOL);
        }
        if (startle(level, handling, beast)) {
            if (beast instanceof Mob mobile) {
                mobile.setNoAi(true);
                mobile.getNavigation().stop();
            }
            return true;
        }
        if (beast instanceof Mob awake) {
            awake.setNoAi(false);
        }
        WalkRoutes.Route animalPath = task.animalRoute;
        WalkRoutes.Route workerPath = task.workerRoute;
        if (animalPath == null || workerPath == null) {
            Optional<Resolved> resolved = resolved(level);
            if (resolved.isEmpty()) {
                return failAt(level, who, HandlingRefusal.TARGET_CHANGED);
            }
            Set<BlockPos> goals = goalCells(level, resolved.get());
            if (goals.isEmpty()) {
                return failAt(level, who, HandlingRefusal.UNREACHABLE);
            }
            boolean passes = handling.passesDoor(beast);
            animalPath = WalkRoutes.find(level, WalkRoutes.feet(walker), goals, passes).orElse(null);
            if (animalPath == null) {
                if (!passes) {
                    Optional<WalkRoutes.Route> openable = WalkRoutes.find(level, WalkRoutes.feet(walker), goals, true);
                    if (openable.isPresent() && !openable.get().doorways().isEmpty()) {
                        return failAt(level, who, HandlingRefusal.PASSES_NO_DOOR);
                    }
                }
                return failAt(level, who, HandlingRefusal.UNREACHABLE);
            }
            if (!passes && !animalPath.doorways().isEmpty()) {
                return failAt(level, who, HandlingRefusal.PASSES_NO_DOOR);
            }
            Set<BlockPos> workerGoals = new LinkedHashSet<>();
            for (int index = animalPath.steps().size() - 2; index >= 0; index--) {
                BlockPos step = animalPath.steps().get(index);
                if (!goals.contains(step)) {
                    workerGoals.add(step);
                    break;
                }
            }
            if (workerGoals.isEmpty()) {
                workerGoals.addAll(goals);
            }
            workerPath = WalkRoutes.find(level, WalkRoutes.feet(worker), workerGoals, true).orElse(null);
            if (workerPath == null) {
                return failAt(level, who, HandlingRefusal.UNREACHABLE);
            }
            task.animalRoute = animalPath;
            task.workerRoute = workerPath;
            openAll(level, animalPath, worker);
            openAll(level, workerPath, worker);
        }
        if (task.animalFollower == null) {
            task.animalFollower = new RouteFollower(walker.getUUID(), animalPath.steps(), 1.0D);
        }
        if (task.workerFollower == null) {
            task.workerFollower = new RouteFollower(worker.getUUID(), workerPath.steps(), 1.1D);
        }
        HandlingRefusal animalFailure = task.animalFollower.tick(level, walker, task, worker, true);
        if (animalFailure != null) {
            return failAt(level, who, animalFailure);
        }
        HandlingRefusal workerFailure = task.workerFollower.tick(level, worker, task, worker, false);
        if (workerFailure != null) {
            return failAt(level, who, workerFailure);
        }
        if (task.animalFollower.arrived() && task.workerFollower.arrived()) {
            walker.getNavigation().stop();
            worker.getNavigation().stop();
            task.leadEnd = animalPath.steps().getLast();
            task.animalFollower = null;
            task.workerFollower = null;
            task.animalRoute = null;
            task.workerRoute = null;
            return done(level);
        }
        return true;
    }

    private boolean releaseAnimal(ServerLevel level, Worker who) {
        Animal beast = animal(level);
        if (beast == null) {
            return failAt(level, who, HandlingRefusal.ANIMAL_GONE);
        }
        if (playerHandling(beast)) {
            return failAt(level, who, HandlingRefusal.PLAYER_HANDLING);
        }
        Optional<Resolved> resolved = resolved(level);
        if (resolved.isEmpty()) {
            return failAt(level, who, HandlingRefusal.TARGET_CHANGED);
        }
        Resolved target = resolved.get();
        HandlingRefusal refused = targetRefusal(level, beast);
        if (refused != null) {
            return failAt(level, who, refused);
        }
        Mob worker = who.body();
        if (task.carrying) {
            if (!worker.getUUID().equals(task.carrier)) {
                return failAt(level, who, HandlingRefusal.STUCK);
            }
            BlockPos cell = releaseCell(level, target, worker, beast);
            if (cell == null) {
                return failAt(level, who, HandlingRefusal.NO_ROOM);
            }
            if (beast.getVehicle() != null) {
                beast.stopRiding();
            }
            place(beast, cell);
            if (!PastureTargeting.contains(level, target.zone(), target.parcel(), WalkRoutes.feet(beast))
                    || !Enclosure.standable(level, WalkRoutes.feet(beast))) {
                return failAt(level, who, HandlingRefusal.NO_ROOM);
            }
        } else {
            BlockPos feet = WalkRoutes.feet(beast);
            boolean inside = PastureTargeting.contains(level, target.zone(), target.parcel(), feet);
            boolean standing = Enclosure.standable(level, feet);
            if (!inside || !standing) {
                BlockPos end = task.leadEnd;
                if (end == null || distanceSqr(beast, end) > SETTLE * SETTLE
                        || !PastureTargeting.contains(level, target.zone(), target.parcel(), end)
                        || !safeFor(level, end, beast, worker)) {
                    return failAt(level, who, HandlingRefusal.STUCK);
                }
                place(beast, end);
                if (!PastureTargeting.contains(level, target.zone(), target.parcel(), WalkRoutes.feet(beast))
                        || !Enclosure.standable(level, WalkRoutes.feet(beast))) {
                    return failAt(level, who, HandlingRefusal.NO_ROOM);
                }
            }
        }
        if (beast instanceof Mob mobile) {
            mobile.setNoAi(false);
            mobile.getNavigation().stop();
        }
        worker.getNavigation().stop();
        task.stop(level);
        task.carrying = false;
        task.carrier = null;
        task.leadEnd = null;
        task.completed = true;
        task.done.add(phase);
        task.clearFailure();
        task.closeGates(level, worker);
        presence.complete(task);
        return false;
    }

    private BlockPos releaseCell(ServerLevel level, Resolved target, Mob worker, Animal beast) {
        Set<BlockPos> goals = goalCells(level, target);
        if (goals.isEmpty()) {
            return null;
        }
        BlockPos workerFeet = WalkRoutes.feet(worker);
        List<BlockPos> ordered = new ArrayList<>(goals);
        ordered.sort(Comparator.comparingDouble(cell -> distanceSqr(beast, cell)));
        BlockPos fallback = null;
        for (BlockPos cell : ordered) {
            if (!PastureTargeting.contains(level, target.zone(), target.parcel(), cell)) {
                continue;
            }
            if (!safeFor(level, cell, beast, worker)) {
                continue;
            }
            if (cell.equals(workerFeet)) {
                if (fallback == null) {
                    fallback = cell;
                }
                continue;
            }
            if (distanceSqr(beast, cell) <= 4.0D) {
                return cell;
            }
        }
        return fallback;
    }

    private boolean safeFor(ServerLevel level, BlockPos cell, Entity moving, Entity worker) {
        if (!level.isLoaded(cell) || !Enclosure.standable(level, cell)) {
            return false;
        }
        for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class, new AABB(cell),
                found -> found != null && found.isAlive() && found != moving && found != worker)) {
            return false;
        }
        return true;
    }

    private static void hold(Animal beast, Mob worker) {
        beast.setPos(worker.getX(), worker.getY() + HOLD_HEIGHT, worker.getZ());
        beast.setDeltaMovement(Vec3.ZERO);
        beast.fallDistance = 0.0F;
        if (beast instanceof Mob mobile) {
            mobile.getNavigation().stop();
        }
    }

    private static void place(Animal beast, BlockPos cell) {
        if (WalkRoutes.feet(beast).equals(cell)) {
            beast.getNavigation().stop();
            return;
        }
        beast.setPos(cell.getX() + 0.5D, cell.getY(), cell.getZ() + 0.5D);
        beast.setDeltaMovement(Vec3.ZERO);
        beast.fallDistance = 0.0F;
        beast.setYRot(beast.getYRot());
        beast.setXRot(beast.getXRot());
    }

    private boolean startle(ServerLevel level, AnimalHandling handling, Animal beast) {
        int ticks = handling.startleTicks(beast);
        if (ticks <= 0) {
            return false;
        }
        long now = level.getGameTime();
        if (!task.startled) {
            task.startled = true;
            task.waitUntil = now + ticks;
        }
        return now < task.waitUntil;
    }

    private HandlingRefusal targetRefusal(ServerLevel level, Animal beast) {
        if (task.target == null) {
            return HandlingRefusal.TARGET_CHANGED;
        }
        PenFunction function = task.function == null ? PenFunction.ORDINARY : task.function;
        PenRequirement requirement = PastureTargeting.requirement(beast, function);
        PenCheck result = PastureTargeting.check(level, Fronts.of(presence.colony()), beast, task.target, requirement);
        return result instanceof PenCheck.Refused refused ? refused.why() : null;
    }

    private Optional<Resolved> resolved(ServerLevel level) {
        if (task.target == null) {
            return Optional.empty();
        }
        return PastureTargeting.zone(Fronts.of(presence.colony()), level, task.target.zone())
            .flatMap(zone -> task.target.parcel(zone).map(parcel -> new Resolved(zone, parcel)));
    }

    private Set<BlockPos> goalCells(ServerLevel level, Resolved target) {
        return PastureTargeting.feetCells(level, target.zone(), target.parcel());
    }

    private Set<BlockPos> nearAnimal(ServerLevel level, Animal beast) {
        BlockPos feet = WalkRoutes.feet(beast);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                BlockPos candidate = feet.offset(dx, 0, dz);
                if (WalkRoutes.traversable(level, candidate, true)) {
                    cells.add(candidate.immutable());
                }
            }
        }
        for (int dy : new int[] {-1, 1}) {
            BlockPos candidate = feet.above(dy);
            if (WalkRoutes.traversable(level, candidate, true)) {
                cells.add(candidate.immutable());
            }
        }
        if (cells.isEmpty()) {
            cells.add(feet);
        }
        return cells;
    }

    private void openAll(ServerLevel level, WalkRoutes.Route route, Mob opener) {
        for (BlockPos doorway : route.doorways()) {
            task.openGate(level, doorway, opener);
        }
    }

    private boolean atEnd(Mob mob, WalkRoutes.Route route) {
        BlockPos end = route.steps().getLast();
        return WalkRoutes.feet(mob).equals(end) && mob.getNavigation().isDone();
    }

    private static double distanceSqr(Entity entity, BlockPos cell) {
        double dx = entity.getX() - (cell.getX() + 0.5D);
        double dy = entity.getY() - cell.getY();
        double dz = entity.getZ() - (cell.getZ() + 0.5D);
        return dx * dx + dy * dy + dz * dz;
    }

    private static boolean hasTool(Mob worker, AnimalHandling handling, Animal beast) {
        Optional<ItemSpec> tool = handling.tool(beast);
        if (tool.isEmpty()) {
            return true;
        }
        ItemSpec wanted = tool.get();
        ItemStack main = worker.getMainHandItem();
        if (!main.isEmpty() && Goods.matches(main, wanted)) {
            return true;
        }
        ItemStack off = worker.getOffhandItem();
        return !off.isEmpty() && Goods.matches(off, wanted);
    }

    static boolean playerHandling(Entity animal) {
        if (animal.getFirstPassenger() instanceof Player) {
            return true;
        }
        if (animal.getControllingPassenger() instanceof Player) {
            return true;
        }
        if (animal instanceof Mob mob && mob.isLeashed()) {
            Entity holder = mob.getLeashHolder();
            if (holder instanceof Player) {
                return true;
            }
        }
        return false;
    }

    private Animal animal(ServerLevel level) {
        Entity found = level.getEntity(task.animal);
        if (found instanceof Animal beast && beast.isAlive() && !beast.isRemoved()) {
            return beast;
        }
        return null;
    }

    private boolean done(ServerLevel level) {
        task.done.add(phase);
        task.clearFailure();
        presence.phaseDone(task);
        if (phase != Phase.RELEASE_ANIMAL && operator != null && operator.body() != null) {
            operator.body().getNavigation().stop();
        }
        return false;
    }

    private boolean failAt(ServerLevel level, Worker who, HandlingRefusal why) {
        task.phaseFailure = why;
        task.stop(level);
        stopWorker(level);
        task.forgetWalk();
        closing = false;
        directTicks = 0;
        task.approachRoute = null;
        task.openRoute = null;
        task.carryRoute = null;
        task.animalRoute = null;
        task.workerRoute = null;
        return false;
    }

    private void stopWorker(ServerLevel level) {
        if (operator != null && operator.body() != null) {
            operator.body().getNavigation().stop();
        }
    }
}
