package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.CropPlanEffects;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The configured crop-plan effects as the farm presence publishes them: which planting mode each parcel of each
 * farm zone follows now. A parcel without a published mode, or a zone not sampled, reads zero; the numbers
 * themselves always come from {@link FolkwaysConfig#cropPlan()}, so a config change takes effect on the next
 * settlement or sowing without touching any stored plan.
 */
final class FarmCropPlanEffects {

    private static final Map<UUID, Map<String, CropPlan.Kind>> BY_FACILITY = new ConcurrentHashMap<>();

    private FarmCropPlanEffects() {
    }

    static void publish(UUID facility, Map<String, CropPlan.Kind> byParcel) {
        if (facility == null) {
            return;
        }
        BY_FACILITY.put(facility, Map.copyOf(byParcel));
    }

    static void retain(Collection<UUID> present) {
        BY_FACILITY.keySet().retainAll(present);
    }

    static void remove(UUID facility) {
        if (facility != null) {
            BY_FACILITY.remove(facility);
        }
    }

    static void clear() {
        BY_FACILITY.clear();
    }

    /** The planting mode one parcel of a farm zone follows now, when it has one published. */
    static Optional<CropPlan.Kind> kind(UUID facility, Optional<String> parcelId) {
        if (facility == null || parcelId == null || parcelId.isEmpty()) {
            return Optional.empty();
        }
        Map<String, CropPlan.Kind> kinds = BY_FACILITY.get(facility);
        return kinds == null ? Optional.empty() : Optional.ofNullable(kinds.get(parcelId.get()));
    }

    static double growth(CropPlan.Kind kind) {
        return kind == null ? 0.0D : effect(kind).growthSpeed();
    }

    static double scenery(CropPlan.Kind kind) {
        return kind == null ? 0.0D : effect(kind).scenery();
    }

    static double premium(UUID facility, Optional<String> parcelId) {
        return kind(facility, parcelId).map(FarmCropPlanEffects::premium).orElse(0.0D);
    }

    static double premium(CropPlan.Kind kind) {
        return kind == null ? 0.0D : effect(kind).premiumChance();
    }

    static double output(UUID facility, Optional<String> parcelId) {
        return kind(facility, parcelId).map(FarmCropPlanEffects::output).orElse(0.0D);
    }

    static double output(CropPlan.Kind kind) {
        return kind == null ? 0.0D : effect(kind).output();
    }

    private static CropPlanEffects.Effect effect(CropPlan.Kind kind) {
        return FolkwaysConfig.cropPlan().kind(kind);
    }
}
