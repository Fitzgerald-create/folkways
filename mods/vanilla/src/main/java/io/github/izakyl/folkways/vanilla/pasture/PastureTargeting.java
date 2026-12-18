package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.handling.api.AnimalHandlings;
import io.github.izakyl.folkways.core.handling.api.HandlingRefusal;
import io.github.izakyl.folkways.core.handling.api.PenCheck;
import io.github.izakyl.folkways.core.handling.api.PenFacts;
import io.github.izakyl.folkways.core.handling.api.PenFunction;
import io.github.izakyl.folkways.core.handling.api.PenRef;
import io.github.izakyl.folkways.core.handling.api.PenRequirement;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.world.api.WorldSpaces;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;

/** Reads pens as parcel references and answers the function, species, capacity and reach facts for them. */
final class PastureTargeting {

    static final int HEADROOM = 4;

    record Choice(PenRef pen, HandlingRefusal refusal) {

        boolean found() {
            return pen != null;
        }
    }

    private PastureTargeting() {
    }

    static List<ZoneView> pastureZones(FrontView front, ServerLevel level) {
        List<ZoneView> zones = new ArrayList<>();
        for (ZoneView zone : front.zonesIn(level)) {
            if (zone.delegation().equals(PastureContent.PASTURE)) {
                zones.add(zone);
            }
        }
        return zones;
    }

    static Optional<ZoneView> zone(FrontView front, ServerLevel level, UUID id) {
        return front.zonesIn(level).stream().filter(zone -> zone.id().equals(id)).map(ZoneView.class::cast).findFirst();
    }

    static List<Parcel> penParcels(ZoneView zone) {
        return zone.parts().byRole(ParcelRoles.PEN);
    }

    static PenFunction function(Parcel parcel) {
        return ParcelRoles.isNurseryPen(parcel) ? PenFunction.NURSERY : PenFunction.ORDINARY;
    }

    static Optional<PenRef> penFor(ZoneView zone, PenFunction function) {
        for (Parcel parcel : penParcels(zone)) {
            if (function(parcel) == function) {
                return Optional.of(PenRef.of(zone, parcel));
            }
        }
        return Optional.empty();
    }

    static Optional<PenRef> penHolding(ServerLevel level, ZoneView zone, Entity animal) {
        if (animal == null) {
            return Optional.empty();
        }
        BlockPos feet = WalkRoutes.feet(animal);
        for (Parcel parcel : penParcels(zone)) {
            if (contains(level, zone, parcel, feet)) {
                return Optional.of(PenRef.of(zone, parcel));
            }
        }
        return Optional.empty();
    }

    static Optional<PenRef> nursingPenHolding(FrontView front, ServerLevel level, Entity animal) {
        for (ZoneView zone : pastureZones(front, level)) {
            for (Parcel parcel : penParcels(zone)) {
                if (ParcelRoles.isNurseryPen(parcel) && contains(level, zone, parcel, WalkRoutes.feet(animal))) {
                    return Optional.of(PenRef.of(zone, parcel));
                }
            }
        }
        return Optional.empty();
    }

    static boolean contains(ServerLevel level, ZoneView zone, Parcel parcel, BlockPos feet) {
        for (BlockPos cell : parcel.cells()) {
            Optional<BlockPos> storage = WorldSpaces.storage(level, zone.at(cell));
            if (storage.isEmpty()) {
                continue;
            }
            BlockPos ground = storage.get();
            if (ground.getX() == feet.getX() && ground.getZ() == feet.getZ()
                    && feet.getY() >= ground.getY() + 1 && feet.getY() <= ground.getY() + HEADROOM) {
                return true;
            }
        }
        return false;
    }

    static boolean inside(FrontView front, ServerLevel level, PenRef pen, Entity animal) {
        if (animal == null) {
            return false;
        }
        Optional<ZoneView> zone = zone(front, level, pen.zone());
        if (zone.isEmpty()) {
            return false;
        }
        Optional<Parcel> parcel = pen.parcel(zone.get());
        return parcel.isPresent() && contains(level, zone.get(), parcel.get(), WalkRoutes.feet(animal));
    }

    /** Walkable feet cells inside a pen parcel: what a route to the pen ends on. */
    static Set<BlockPos> feetCells(ServerLevel level, ZoneView zone, Parcel parcel) {
        Set<BlockPos> goals = new LinkedHashSet<>();
        for (BlockPos cell : parcel.cells()) {
            Optional<BlockPos> storage = WorldSpaces.storage(level, zone.at(cell));
            if (storage.isEmpty()) {
                continue;
            }
            BlockPos ground = storage.get();
            for (int up = 0; up <= 2; up++) {
                BlockPos candidate = ground.above(up);
                if (level.isLoaded(candidate) && Enclosure.standable(level, candidate)) {
                    goals.add(candidate.immutable());
                }
            }
        }
        return goals;
    }

    static ResourceLocation speciesOf(Entity animal) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(animal.getType());
    }

    static PenRequirement requirement(Entity animal, PenFunction function) {
        return PenRequirement.of(speciesOf(animal), function);
    }

    static PenFacts facts(ServerLevel level, FrontView front, Entity mover) {
        return new PenFacts() {

            @Override
            public PenFunction function(PenRef pen) {
                return parcel(pen).map(PastureTargeting::function).orElse(PenFunction.ORDINARY);
            }

            @Override
            public Set<ResourceLocation> species(PenRef pen) {
                Optional<Parcel> parcel = parcel(pen);
                if (parcel.isEmpty()) {
                    return Set.of();
                }
                try {
                    return Set.of(parcel.get().settings().choice(PastureContent.ANIMAL.key()));
                } catch (RuntimeException missing) {
                    return Set.of();
                }
            }

            @Override
            public int capacity(PenRef pen) {
                return parcel(pen).map(found -> {
                    try {
                        return found.settings().count(PastureContent.TARGET.key());
                    } catch (RuntimeException missing) {
                        return 0;
                    }
                }).orElse(0);
            }

            @Override
            public int occupancy(PenRef pen) {
                Optional<ZoneView> zone = zone(front, level, pen.zone());
                Optional<Parcel> parcel = zone.flatMap(pen::parcel);
                if (zone.isEmpty() || parcel.isEmpty()) {
                    return 0;
                }
                Set<ResourceLocation> allowed = species(pen);
                if (allowed.isEmpty()) {
                    return 0;
                }
                ServerLevel server = level;
                int count = 0;
                for (Animal beast : server.getEntitiesOfClass(Animal.class,
                        bounds(level, zone.get(), parcel.get()), Animal::isAlive)) {
                    if (!allowed.contains(speciesOf(beast))) {
                        continue;
                    }
                    if (!contains(level, zone.get(), parcel.get(), WalkRoutes.feet(beast))) {
                        continue;
                    }
                    count++;
                }
                if (mover instanceof Animal beast && beast.isAlive()
                        && contains(level, zone.get(), parcel.get(), WalkRoutes.feet(beast))) {
                    count = Math.max(0, count - 1);
                }
                return count;
            }

            @Override
            public boolean reachable(PenRef pen) {
                if (mover == null) {
                    return false;
                }
                Optional<ZoneView> zone = zone(front, level, pen.zone());
                Optional<Parcel> parcel = zone.flatMap(pen::parcel);
                if (parcel.isEmpty()) {
                    return false;
                }
                Set<BlockPos> goals = feetCells(level, zone.get(), parcel.get());
                if (goals.isEmpty()) {
                    return false;
                }
                boolean passes = AnimalHandlings.of(mover).passesDoor(mover);
                return WalkRoutes.find(level, WalkRoutes.feet(mover), goals, passes).isPresent();
            }

            private Optional<Parcel> parcel(PenRef pen) {
                return zone(front, level, pen.zone()).flatMap(pen::parcel);
            }
        };
    }

    static net.minecraft.world.phys.AABB bounds(ServerLevel level, ZoneView zone, Parcel parcel) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : parcel.cells()) {
            Optional<BlockPos> storage = WorldSpaces.storage(level, zone.at(cell));
            if (storage.isEmpty()) {
                continue;
            }
            BlockPos at = storage.get();
            minX = Math.min(minX, at.getX());
            maxX = Math.max(maxX, at.getX());
            minY = Math.min(minY, at.getY());
            maxY = Math.max(maxY, at.getY());
            minZ = Math.min(minZ, at.getZ());
            maxZ = Math.max(maxZ, at.getZ());
        }
        if (minX == Integer.MAX_VALUE) {
            return new net.minecraft.world.phys.AABB(0, 0, 0, 0, 0, 0);
        }
        return new net.minecraft.world.phys.AABB(minX, minY + 1, minZ, maxX + 1, maxY + 1 + HEADROOM, maxZ + 1);
    }

    static PenCheck check(ServerLevel level, FrontView front, Entity mover, PenRef target, PenRequirement requirement) {
        Optional<ZoneView> zone = zone(front, level, target.zone());
        if (zone.isEmpty() || !target.isPen() || target.parcel(zone.get()).isEmpty()) {
            return new PenCheck.Refused(HandlingRefusal.NOT_A_PEN);
        }
        return PenCheck.check(target, requirement, facts(level, front, mover));
    }

    /** Picks an accepted pen, preferring the given zone, or the strongest refusal when none accepts. */
    static Choice findTarget(ServerLevel level, FrontView front, Entity animal, PenRequirement requirement,
            UUID preferredZone) {
        List<ZoneView> zones = new ArrayList<>(pastureZones(front, level));
        zones.sort(Comparator.comparingInt(zone -> zone.id().equals(preferredZone) ? 0 : 1));
        HandlingRefusal best = null;
        boolean anyPen = false;
        for (ZoneView zone : zones) {
            for (Parcel parcel : penParcels(zone)) {
                if (function(parcel) != requirement.function()) {
                    continue;
                }
                anyPen = true;
                PenRef ref = PenRef.of(zone, parcel);
                PenCheck result = check(level, front, animal, ref, requirement);
                if (result instanceof PenCheck.Accepted) {
                    return new Choice(ref, null);
                }
                best = stronger(best, ((PenCheck.Refused) result).why());
            }
        }
        if (!anyPen) {
            return new Choice(null, HandlingRefusal.WRONG_PEN_FUNCTION);
        }
        return new Choice(null, best);
    }

    private static HandlingRefusal stronger(HandlingRefusal held, HandlingRefusal next) {
        if (held == null) {
            return next;
        }
        return rank(next) > rank(held) ? next : held;
    }

    private static int rank(HandlingRefusal why) {
        return switch (why) {
            case UNREACHABLE -> 5;
            case SPECIES_NOT_ALLOWED -> 4;
            case PEN_FULL -> 3;
            case WRONG_PEN_FUNCTION -> 2;
            default -> 1;
        };
    }
}
