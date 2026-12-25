package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelCropPlans;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The farming module's side of {@link ParcelCropPlans}: its crop catalogue is every crop it can sow with its
 * approximate days to maturity, and a parcel's plan is read from and written to the colony's farming presence, so
 * the same store and rotation progress drive the residents' planting and harvesting.
 */
final class FarmCropPlans implements ParcelCropPlans.Host {

    static final FarmCropPlans INSTANCE = new FarmCropPlans();

    private FarmCropPlans() {
    }

    @Override
    public List<ResourceLocation> crops(ServerLevel level) {
        return Crop.sowable();
    }

    @Override
    public Map<ResourceLocation, Integer> maturityDays(ServerLevel level) {
        Map<ResourceLocation, Integer> days = new LinkedHashMap<>();
        for (ResourceLocation crop : Crop.sowable()) {
            days.put(crop, Crop.maturityDays(crop));
        }
        return Collections.unmodifiableMap(days);
    }

    @Override
    public Optional<ParcelCropPlans.Status> status(Colony colony, ZoneView zone, Parcel parcel) {
        return presence(colony).flatMap(state -> state.planStatus(zone, parcel));
    }

    @Override
    public boolean set(Colony colony, ZoneView zone, Parcel parcel, CropPlan plan) {
        FarmPresence state = presence(colony).orElse(null);
        if (state == null) {
            return false;
        }
        state.setPlan(zone.id(), parcel.id(), plan);
        return true;
    }

    private static Optional<FarmPresence> presence(Colony colony) {
        return colony.service(FarmingContent.ID, FarmPresence.class);
    }
}
