package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;

/** Counts the animals of a pasture zone's pen parcels for its card. */
final class PenCensus {

    record Counts(int young, int adults, int capacity, boolean nursery) {
    }

    private PenCensus() {
    }

    static Counts of(ServerLevel level, ZoneView zone) {
        int young = 0;
        int adults = 0;
        int capacity = 0;
        boolean nursery = false;
        for (Parcel parcel : PastureTargeting.penParcels(zone)) {
            nursery |= ParcelRoles.isNurseryPen(parcel);
            capacity += count(parcel);
            ResourceLocation species = species(parcel);
            if (species == null) {
                continue;
            }
            for (Animal beast : level.getEntitiesOfClass(Animal.class, PastureTargeting.bounds(level, zone, parcel),
                    animal -> animal.isAlive() && !animal.isRemoved())) {
                if (beast.getTags().contains(PastureContent.CLAIMED)) {
                    continue;
                }
                if (!PastureTargeting.speciesOf(beast).equals(species)) {
                    continue;
                }
                if (!PastureTargeting.contains(level, zone, parcel, WalkRoutes.feet(beast))) {
                    continue;
                }
                if (beast.isBaby()) {
                    young++;
                } else {
                    adults++;
                }
            }
        }
        return new Counts(young, adults, capacity, nursery);
    }

    private static int count(Parcel parcel) {
        try {
            return parcel.settings().count(PastureContent.TARGET.key());
        } catch (RuntimeException missing) {
            return 0;
        }
    }

    private static ResourceLocation species(Parcel parcel) {
        try {
            return parcel.settings().choice(PastureContent.ANIMAL.key());
        } catch (RuntimeException missing) {
            return null;
        }
    }
}
