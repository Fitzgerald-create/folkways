package io.github.izakyl.folkways.core.build.district;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelCropPlans;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The district side of a parcel's crop plan: resolves the held zone of a district, the parcel a subarea id names
 * (an explicit subarea or the implicit default parcel) and its module's {@link ParcelCropPlans.Host}, then reads,
 * stores or clears the plan. The plan itself, its rotation cycles and the crops it accepts all belong to the host;
 * nothing is stored here and an unplanned parcel keeps exactly the plan its role and settings give.
 */
public final class SubareaPlans {

    /** What storing or clearing a plan did: whether it was taken, and why it was refused when it was not. */
    public record Outcome(boolean applied, String reason) {

        public static Outcome ok() {
            return new Outcome(true, "");
        }

        public static Outcome refused(String reason) {
            return new Outcome(false, reason == null || reason.isBlank() ? "refused" : reason);
        }
    }

    private SubareaPlans() {
    }

    /**
     * The plan a parcel follows now, as the tool's menu and the district card read it; empty when the district holds
     * no zone, the parcel is unknown or its module has no crop plans.
     */
    public static Optional<JsonObject> view(ServerLevel level, Colony colony, District district, String parcelId) {
        if (level == null || colony == null || district == null || parcelId == null || parcelId.isBlank()) {
            return Optional.empty();
        }
        ColonyZone zone = zoneOf(colony, district);
        if (zone == null) {
            return Optional.empty();
        }
        ParcelCropPlans.Host host = ParcelCropPlans.host(zone.delegation()).orElse(null);
        if (host == null) {
            return Optional.empty();
        }
        Parcel parcel = zone.parts().parcel(parcelId).orElse(null);
        if (parcel == null) {
            return Optional.empty();
        }
        Optional<ParcelCropPlans.Status> status;
        try {
            status = host.status(colony, zone, parcel);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
        return status.map(found -> written(parcelId, found));
    }

    /** The crops a district's host accepts for its plans, in catalogue order; empty when it has none. */
    public static List<ResourceLocation> crops(ServerLevel level, Colony colony, District district) {
        if (level == null || colony == null || district == null) {
            return List.of();
        }
        ColonyZone zone = zoneOf(colony, district);
        if (zone == null) {
            return List.of();
        }
        return ParcelCropPlans.host(zone.delegation())
            .map(host -> host.crops(level))
            .orElse(List.of());
    }

    /**
     * Stores one parcel's crop plan. Every crop must be one the host accepts (a rotation may also name
     * {@link CropPlan#FALLOW_CROP} to rest for a step); the plan's kind, crop count, group and period are already
     * checked by {@link CropPlan}. A parcel that is not the host's to plan, a missing parcel or a module without crop
     * plans is refused without writing anything.
     */
    public static Outcome apply(ServerLevel level, Colony colony, District district, String parcelId, CropPlan plan) {
        if (level == null || colony == null || district == null || parcelId == null || parcelId.isBlank()
                || plan == null) {
            return Outcome.refused("invalid_arguments");
        }
        ColonyZone zone = zoneOf(colony, district);
        if (zone == null) {
            return Outcome.refused("plan_unavailable");
        }
        ParcelCropPlans.Host host = ParcelCropPlans.host(zone.delegation()).orElse(null);
        if (host == null) {
            return Outcome.refused("plan_unavailable");
        }
        Parcel parcel = zone.parts().parcel(parcelId).orElse(null);
        if (parcel == null) {
            return Outcome.refused("unknown_subarea");
        }
        Optional<ParcelCropPlans.Status> current;
        try {
            current = host.status(colony, zone, parcel);
        } catch (RuntimeException unavailable) {
            return Outcome.refused("plan_unavailable");
        }
        if (current.isEmpty()) {
            return Outcome.refused("not_planable");
        }
        List<ResourceLocation> accepted = host.crops(level);
        for (ResourceLocation crop : plan.crops()) {
            if (CropPlan.FALLOW_CROP.equals(crop)) {
                if (plan.kind() != CropPlan.Kind.ROTATION) {
                    return Outcome.refused("invalid_crop");
                }
            } else if (!accepted.contains(crop)) {
                return Outcome.refused("unknown_crop");
            }
        }
        try {
            if (!host.set(colony, zone, parcel, plan)) {
                return Outcome.refused("plan_unavailable");
            }
        } catch (RuntimeException unavailable) {
            return Outcome.refused("plan_unavailable");
        }
        return Outcome.ok();
    }

    /** Clears a parcel's stored plan so it follows its role and settings again. */
    public static Outcome clear(ServerLevel level, Colony colony, District district, String parcelId) {
        if (level == null || colony == null || district == null || parcelId == null || parcelId.isBlank()) {
            return Outcome.refused("invalid_arguments");
        }
        ColonyZone zone = zoneOf(colony, district);
        if (zone == null) {
            return Outcome.refused("plan_unavailable");
        }
        ParcelCropPlans.Host host = ParcelCropPlans.host(zone.delegation()).orElse(null);
        if (host == null) {
            return Outcome.refused("plan_unavailable");
        }
        Parcel parcel = zone.parts().parcel(parcelId).orElse(null);
        if (parcel == null) {
            return Outcome.refused("unknown_subarea");
        }
        try {
            if (host.status(colony, zone, parcel).isEmpty()) {
                return Outcome.refused("not_planable");
            }
            if (!host.clear(colony, zone, parcel)) {
                return Outcome.refused("plan_unavailable");
            }
        } catch (RuntimeException unavailable) {
            return Outcome.refused("plan_unavailable");
        }
        return Outcome.ok();
    }

    private static ColonyZone zoneOf(Colony colony, District district) {
        try {
            return ColonyFront.of(colony).zone(district.id()).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** One plan as the tool reads it: its parcel, plan fields, and the rotation state and crop growing now. */
    private static JsonObject written(String parcelId, ParcelCropPlans.Status status) {
        CropPlan plan = status.plan();
        JsonObject entry = new JsonObject();
        entry.addProperty("parcel", parcelId);
        entry.addProperty("stored", status.stored());
        entry.addProperty("kind", plan.kind().name());
        JsonArray crops = new JsonArray();
        for (ResourceLocation crop : plan.crops()) {
            crops.add(crop.toString());
        }
        entry.add("crops", crops);
        entry.addProperty("group", plan.rotationGroup());
        entry.addProperty("trigger", plan.trigger().name());
        entry.addProperty("period", plan.period());
        entry.addProperty("cycle", status.cycle());
        entry.addProperty("progress", status.progress());
        entry.addProperty("offset", status.offset());
        status.growing().ifPresent(crop -> entry.addProperty("growing", crop.toString()));
        entry.addProperty("resting", status.resting());
        entry.addProperty("prefer_premium", plan.preferPremium());
        entry.addProperty("kind_name",
            "folkways.district.plan.kind." + plan.kind().name().toLowerCase(java.util.Locale.ROOT));
        io.github.izakyl.folkways.core.parcel.api.CropPlanEffects.Effect effects =
            FolkwaysConfig.cropPlan().kind(plan.kind());
        JsonObject configured = new JsonObject();
        configured.addProperty("growth_speed", effects.growthSpeed());
        configured.addProperty("scenery", effects.scenery());
        configured.addProperty("premium_chance", effects.premiumChance());
        configured.addProperty("output", effects.output());
        entry.add("effects", configured);
        return entry;
    }
}
