package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The one doorway to the crop plans a module keeps for its parcels: which crops a module may plant, what plan a
 * parcel follows now (stored or derived from its role and settings) with its rotation progress, and how a player's
 * chosen plan is stored or cleared. The module that owns the delegation registers its host; nothing is persisted here.
 */
public final class ParcelCropPlans {

    /**
     * One parcel's plan as its host tells it: the plan itself, whether it was stored or derived, and, for a rotation
     * member, the cycle, progress and the offset the parcel takes among its group's members.
     */
    public record Status(CropPlan plan, boolean stored, int cycle, int progress, int offset) {

        public Status {
            Objects.requireNonNull(plan, "plan");
        }

        /** The crop this parcel grows now, or empty when it rests (a fallow plan or a resting rotation step). */
        public Optional<ResourceLocation> growing() {
            if (plan.kind() == CropPlan.Kind.FALLOW) {
                return Optional.empty();
            }
            if (plan.kind() == CropPlan.Kind.ROTATION) {
                return plan.rotationCrop(cycle, offset);
            }
            return plan.crops().isEmpty() ? Optional.empty() : Optional.of(plan.crops().getFirst());
        }

        /** Whether this parcel grows nothing now: a fallow plan, or a rotation stopped on its fallow step. */
        public boolean resting() {
            return plan.kind() == CropPlan.Kind.FALLOW || growing().isEmpty();
        }
    }

    /** A module's crop plans: the crops it accepts, what a parcel follows now, and how a chosen plan is written. */
    public interface Host {

        /** The crops a plan of this host may name, as item or block ids; a rotation may also rest on {@link CropPlan#FALLOW_CROP}. */
        List<ResourceLocation> crops(ServerLevel level);

        /** The plan a parcel follows now, or empty when the parcel is not this host's to plan. */
        Optional<Status> status(Colony colony, ZoneView zone, Parcel parcel);

        /** Stores a plan for one parcel; false when this host cannot take it now. */
        boolean set(Colony colony, ZoneView zone, Parcel parcel, CropPlan plan);

        /** Clears a parcel's stored plan so it falls back to what its role and settings give; false when not taken. */
        boolean clear(Colony colony, ZoneView zone, Parcel parcel);
    }

    private static final Map<ResourceLocation, Host> HOSTS = new ConcurrentHashMap<>();

    private ParcelCropPlans() {
    }

    /** Registers (or replaces) the host of one delegation; registering the same delegation again is harmless. */
    public static void register(ResourceLocation delegation, Host host) {
        Objects.requireNonNull(delegation, "delegation");
        Objects.requireNonNull(host, "host");
        HOSTS.put(delegation, host);
    }

    public static void unregister(ResourceLocation delegation) {
        if (delegation != null) {
            HOSTS.remove(delegation);
        }
    }

    public static Optional<Host> host(ResourceLocation delegation) {
        return delegation == null ? Optional.empty() : Optional.ofNullable(HOSTS.get(delegation));
    }
}
