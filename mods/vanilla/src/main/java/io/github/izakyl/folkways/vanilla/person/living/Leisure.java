package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.work.api.Urge;
import io.github.izakyl.folkways.core.work.api.WorkEffort;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.world.api.Footing;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.world.api.WorldSpaces;
import io.github.izakyl.folkways.core.effect.Stats;
import io.github.izakyl.folkways.core.colony.charter.Charters;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.resident.api.Gait;
import io.github.izakyl.folkways.core.schedule.api.ScheduleClock;
import io.github.izakyl.folkways.core.schedule.api.ScheduleGate;
import io.github.izakyl.folkways.vanilla.combat.ThreatMap;
import io.github.izakyl.folkways.vanilla.leisure.LeisureContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureBounds;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Parrot;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.level.pathfinder.Path;

// Reservations live only while actions do. Cancellation and unloading release reservations.
final class Leisure {
    static final ResourceLocation URGE = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "leisure");
    // A venue is a walk and a stay: farther than this, a resident stays in its own neighbourhood.
    private static final int VENUE_REACH = 48;
    // How long a resident lingers once it is there, as long as the local activities.
    private static final int VENUE_STAY = 400;
    // How many venues one choice may ask the pathfinder about.
    private static final int VENUE_PROBES = 3;
    private final Colony colony;
    private final LivingPresence living;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, UUID> pets = new HashMap<>();
    private final Map<WorldPos, UUID> positions = new HashMap<>();
    private final Map<UUID, Long> nextTry = new HashMap<>();
    // Which venue each resident is visiting, and the slot it last went out in.
    private final Map<UUID, UUID> visiting = new HashMap<>();
    private final Map<UUID, Long> venueSlots = new HashMap<>();

    Leisure(Colony colony, LivingPresence living) { this.colony = colony; this.living = living; }

    Optional<Urge> urge(Worker who, ColonyView view) {
        return urge(who, view, false);
    }

    /**
     * A resident on a schedule takes no short break out of work: a slot with no work left is a whole fallback,
     * not a pause in the middle of one, so the ordinary rest break never becomes an ordinary urge.
     */
    Optional<Urge> urge(Worker who, ColonyView view, boolean scheduled) {
        UUID id = who.resident().id();
        Session active = sessions.get(id);
        if (active != null) {
            if (active.cancelled || unsafe(who, true)
                    || view.level().getGameTime() > active.expires) {
                cancel(id); return Optional.empty();
            }
            boolean restBreak = active.restBreak && !scheduled;
            return Optional.of(new Urge(URGE, restBreak ? Urge.SPARE : Urge.IDLE, false,
                () -> new Activity(id, active, view.level()), restBreak ? Urge.Priority.ORDINARY : Urge.Priority.IDLE));
        }
        long now = view.level().getGameTime();
        Mood mood = living.mood(id);
        boolean restBreak = !scheduled && mood.leisure < 20 && now >= mood.nextBreak;
        if (now < nextTry.getOrDefault(id, 0L) || unsafe(who, false)) {
            return Optional.empty();
        }
        return Optional.of(new Urge(URGE, restBreak ? Urge.SPARE : Urge.IDLE, false,
            () -> choose(who, view, restBreak), restBreak ? Urge.Priority.ORDINARY : Urge.Priority.IDLE));
    }

    private boolean unsafe(Worker who, boolean underway) {
        if (who.body().getLastHurtByMob() != null
                && who.body().tickCount - who.body().getLastHurtByMobTimestamp() < 200) { return true; }
        // Stagger ongoing checks; a newly offered activity always checks immediately.
        if (underway && (who.body().tickCount + who.body().getId()) % 20 != 0) { return false; }
        return ThreatMap.of(colony).nearest(who.body(), 10).isPresent();
    }

    static int firstActivity(ServerLevel level) {
        return level.random.nextInt(2);
    }

    private Node choose(Worker who, ColonyView view, boolean restBreak) {
        ServerLevel level = view.level();
        UUID id = who.resident().id();
        // The urge may have been offered before an activity was selected.
        if (sessions.containsKey(id)) { return new Activity(id, sessions.get(id), level); }
        long now = level.getGameTime();
        BlockPos from = WorldSpaces.at(who.body()).block(level);
        // Leisure never opens a pen: whoever is outside stays out, and whoever work left inside strolls there.
        PastureBounds pastures = PastureBounds.of(colony, view);
        Session selected = null;
        int first = firstActivity(level);
        for (int offset = 0; offset < 2 && selected == null; offset++) {
            int kind = (first + offset) % 2;
            if (kind == 0) {
                for (TamableAnimal pet : level.getEntitiesOfClass(TamableAnimal.class,
                        who.body().getBoundingBox().inflate(10), pet -> pet instanceof Cat || pet instanceof Wolf || pet instanceof Parrot)) {
                    boolean memberPet = pet.isTame() && pet.getOwnerUUID() != null
                        && Charters.member(level.getServer(), colony, pet.getOwnerUUID());
                    boolean colonyPet = !pet.isTame() && ColonyPets.belongsTo(pet, colony);
                    if ((!memberPet && !colonyPet) || !pet.isAlive() || pet.getTarget() != null
                            || pet.getHealth() < pet.getMaxHealth() || pets.containsKey(pet.getUUID())
                            || pet.isPassenger()) { continue; }
                    BlockPos at = beside(level, WorldSpaces.at(pet).block(level));
                    if (at == null || pastures.crossed(from, at)) { continue; }
                    selected = new Session("petting", 400, 20, pet.getUUID(), at, now + 800, restBreak);
                    pets.put(pet.getUUID(), id);
                    break;
                }
            } else {
                // A public venue the colony already holds comes first; without one the resident strolls where
                // it stands, exactly as it did before.
                Optional<Spot> venue = venue(who, view);
                BlockPos at = venue.map(Spot::at)
                    .orElseGet(() -> walkTo(who, level, from, pastures));
                if (at != null) {
                    boolean garden = !level.getBlockState(at.below()).isAir()
                        && BlockPos.betweenClosedStream(at.offset(-2, 0, -2), at.offset(2, 1, 2))
                            .anyMatch(pos -> level.getBlockState(pos).is(BlockTags.FLOWERS));
                    selected = new Session(garden ? "relaxing" : "strolling", 400, garden ? 15 : 8,
                        null, at, now + 1000 + venue.map(Spot::walkTicks).orElse(0), restBreak);
                }
            }
        }
        if (selected == null) {
            selected = new Session("relaxing", 300, 10, null, from, now + 600, restBreak);
        }
        positions.put(WorldPos.of(level, selected.at), id);
        sessions.put(id, selected);
        return new Activity(id, selected, level);
    }

    /** Where a venue visit goes, and how long the walk there is thought to take. */
    private record Spot(BlockPos at, int walkTicks) { }

    /** A venue of the colony's own that this resident could go to, nearest first. */
    private record Candidate(ZoneView zone, BlockPos at, double apart) { }

    /**
     * A public leisure venue the colony already holds that this resident can walk to and stay in before its slot
     * ends: one visit per slot, one resident per venue, a loaded cell to stand on and a path that is really there.
     * Empty when there is none, and the resident strolls where it stands instead; nothing is ever forced and
     * nothing is ever moved for it.
     */
    private Optional<Spot> venue(Worker who, ColonyView view) {
        ServerLevel level = view.level();
        UUID id = who.resident().id();
        // Only a resident whose day is scheduled goes out to a venue; a world that keeps no schedule is left to
        // the rules it had.
        if (ScheduleGate.now(colony, level, who.resident()).isEmpty()) {
            return Optional.empty();
        }
        long slot = ScheduleClock.absoluteSlot(level.getDayTime());
        if (venueSlots.getOrDefault(id, Long.MIN_VALUE) == slot) {
            return Optional.empty();
        }
        int left = ScheduleClock.SLOT_TICKS
            - (int) Math.floorMod(level.getDayTime(), (long) ScheduleClock.SLOT_TICKS);
        BlockPos here = WorldSpaces.at(who.body()).block(level);
        List<Candidate> candidates = new ArrayList<>();
        for (ZoneView zone : Fronts.of(colony).zonesIn(level)) {
            if (zone.cells().isEmpty() || !LeisureContent.FAMILIES.contains(zone.delegation())
                    || visiting.containsValue(zone.id())) {
                continue;
            }
            BlockPos at = standing(level, zone, here);
            if (at == null) {
                continue;
            }
            double apart = Math.sqrt(here.distSqr(at));
            if (apart <= VENUE_REACH) {
                candidates.add(new Candidate(zone, at, apart));
            }
        }
        candidates.sort(Comparator.comparingDouble(Candidate::apart).thenComparing(candidate -> candidate.zone().id()));
        int probes = 0;
        for (Candidate candidate : candidates) {
            if (probes >= VENUE_PROBES) {
                break;
            }
            if (Gait.ticksToWalk(candidate.apart()) + VENUE_STAY > left) {
                continue;
            }
            probes++;
            Path path = who.body().getNavigation().createPath(Set.of(candidate.at()), 0);
            // The probe asks the live navigation; the walk itself starts its own route from scratch.
            who.body().getNavigation().stop();
            // A path that only gets as near as it can is no way in: the resident would stand outside the
            // wall for the whole visit, so only a route that really ends on the venue cell counts.
            if (path == null || !path.canReach() || !path.getEndNode().asBlockPos().equals(candidate.at())) {
                continue;
            }
            int walk = Gait.ticksToWalk(length(path));
            if (walk + VENUE_STAY > left) {
                continue;
            }
            venueSlots.put(id, slot);
            visiting.put(id, candidate.zone().id());
            return Optional.of(new Spot(candidate.at(), walk));
        }
        return Optional.empty();
    }

    /** The loaded cell of this venue nearest the resident that a body can stand on and nobody has taken. */
    private BlockPos standing(ServerLevel level, ZoneView zone, BlockPos here) {
        BlockPos best = null;
        double nearest = Double.MAX_VALUE;
        for (BlockPos cell : zone.cells()) {
            for (BlockPos feet : List.of(cell, cell.above())) {
                if (!level.isLoaded(feet) || !Footing.withFeetAt(level, feet)
                        || !level.getFluidState(feet).isEmpty()
                        || positions.containsKey(WorldPos.of(level, feet))) {
                    continue;
                }
                double apart = here.distSqr(feet);
                if (apart < nearest) {
                    nearest = apart;
                    best = feet.immutable();
                }
            }
        }
        return best;
    }

    private static double length(Path path) {
        double total = 0.0D;
        for (int index = 1; index < path.getNodeCount(); index++) {
            total += Math.sqrt(path.getNodePos(index - 1).distSqr(path.getNodePos(index)));
        }
        return total;
    }

    private static BlockPos beside(ServerLevel level, BlockPos at) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos feet = at.relative(side);
            if (level.isLoaded(feet) && Footing.withFeetAt(level, feet) && level.getFluidState(feet).isEmpty()) { return feet; }
        }
        return null;
    }

    private static BlockPos walkTo(Worker who, ServerLevel level, BlockPos from, PastureBounds pastures) {
        for (int i = 0; i < 12; i++) {
            BlockPos at = from.offset(level.random.nextInt(13) - 6, level.random.nextInt(3) - 1, level.random.nextInt(13) - 6);
            if (!level.isLoaded(at) || !Footing.withFeetAt(level, at) || !level.getFluidState(at).isEmpty()
                    || pastures.crossed(from, at)) { continue; }
            Path path = who.body().getNavigation().createPath(Set.of(at), 0);
            // The probe asks the live navigation; the stroll itself starts its own route from scratch.
            who.body().getNavigation().stop();
            if (path != null && path.canReach() && path.getEndNode().asBlockPos().equals(at)) { return at; }
        }
        return null;
    }

    void retain(Set<UUID> residents) {
        for (UUID id : List.copyOf(sessions.keySet())) { if (!residents.contains(id)) { cancel(id); } }
        nextTry.keySet().retainAll(residents);
        visiting.keySet().retainAll(residents);
        venueSlots.keySet().retainAll(residents);
    }

    void cancel(UUID id) {
        visiting.remove(id);
        positions.values().removeIf(id::equals);
        Session session = sessions.remove(id);
        if (session == null) { return; }
        session.cancelled = true;
        if (session.pet != null) { pets.remove(session.pet); }
    }

    void clear() {
        sessions.clear(); pets.clear(); positions.clear(); nextTry.clear();
        visiting.clear(); venueSlots.clear();
    }

    private static final class Session {
        final String kind;
        final int duration;
        final double recovery;
        final UUID pet;
        final BlockPos at;
        final long expires;
        final boolean restBreak;
        boolean cancelled;
        Session(String kind, int duration, double recovery, UUID pet, BlockPos at, long expires, boolean restBreak) {
            this.kind = kind; this.duration = duration; this.recovery = recovery; this.pet = pet;
            this.at = at; this.expires = expires; this.restBreak = restBreak;
        }
    }

    private final class Activity implements Node, Workload.Continuous {
        final UUID resident;
        final Session session;
        final NodeSpec spec;
        int elapsed, enjoyed;
        boolean finished;
        Activity(UUID resident, Session session, ServerLevel level) {
            this.resident = resident; this.session = session;
            BlockPos at = session.at;
            spec = NodeSpec.of(UUID.randomUUID(), LivingContent.ID, WorkSite.at(level, at), Stances.at(level, at), this)
                .effort(WorkEffort.NONE).pace(0.75).doing(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", session.kind))
                .gesture(new WorkGesture() {
                    @Override public void perform(LivingEntity body, int tick, BlockPos focus) {
                        if (body instanceof ResidentEntity person) {
                            person.leisureMotion(session.kind);
                            Entity target = target(level);
                            if (target != null) { person.getLookControl().setLookAt(target, 30, 30); }
                            else {
                                double angle = (tick / 80 + person.getId()) * 1.7;
                                person.getLookControl().setLookAt(person.getX() + Math.cos(angle) * 3,
                                    person.getEyeY(), person.getZ() + Math.sin(angle) * 3, 20, 20);
                            }
                        }
                    }
                    @Override public void release(LivingEntity body) {
                        if (body instanceof ResidentEntity person) { person.leisureMotion(""); }
                    }
                }).done();
        }
        Entity target(ServerLevel level) {
            return session.pet == null ? null : level.getEntity(session.pet);
        }
        @Override public NodeSpec spec() { return spec; }
        @Override public boolean holds(ServerLevel level, Worker who) {
            if (session.cancelled || level.getGameTime() > session.expires) { return false; }
            Entity target = target(level);
            if (session.pet != null && (target == null || !target.isAlive())) { return false; }
            if (++elapsed >= session.duration) { return false; }
            double recovery = session.recovery * LivingPresence.traitWeight(level, resident, "alone");
            living.assignMood(resident).enjoyed(session.kind, 1, session.duration,
                recovery * who.effects().value(Stats.LEISURE_RATE), level.getGameTime());
            enjoyed++;
            living.changed();
            return true;
        }
        @Override public Outcome commit(ServerLevel level, Worker who) { return Outcome.done(); }
        @Override public void released(ServerLevel level, Worker who, Ending how) { finish(level); }
        @Override public void ended(ServerLevel level, Ending how) { finish(level); }
        private void finish(ServerLevel level) {
            if (finished) { return; }
            finished = true;
            if (enjoyed >= session.duration / 2) {
                living.assignMood(resident).repetitions.merge(session.kind, 1, Integer::sum);
            }
            if (session.restBreak && enjoyed > 0) {
                living.assignMood(resident).nextBreak = level.getGameTime() + Mood.DAY / 2;
            }
            nextTry.put(resident, level.getGameTime() + 100 + level.random.nextInt(100));
            if (sessions.get(resident) == session) { cancel(resident); }
            living.changed();
        }
    }
}
