package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The states a subarea may be given and the one way one is written. The candidates come from the parent facility's
 * own configuration, or from its category's when the facility declares none; nothing is named here. Setting a state
 * writes it into the unified subarea and then asks the state's structure for its orders; a subarea whose orders are
 * still out is under construction and cannot be given another state.
 */
public final class SubareaStates {

    /** What setting a state did: whether it was written, why it was refused, and whether orders were filed. */
    public record Outcome(boolean applied, String reason, boolean filed) {

        static Outcome refused(String reason) {
            return new Outcome(false, reason, false);
        }
    }

    private SubareaStates() {
    }

    /** The states the subareas of this district may take, as its parent facility's configuration offers them. */
    public static List<SubareaKindConfig> candidates(District district) {
        return SubareaKindConfigs.candidates(DistrictContents.content(district.kind()).facilityKind(),
            DistrictContents.category(district.kind()).id());
    }

    /** Whether an order of this subarea's state is still out, which keeps its state from being changed. */
    public static boolean underConstruction(ServerLevel level, Colony colony, District district, Parcel subarea) {
        return SubareaBuilds.open(level, colony, district, subarea);
    }

    /** Why a state cannot be set on this subarea now, or nothing when it can. */
    public static Optional<String> refused(ServerLevel level, Colony colony, District district, Parcel subarea,
            SubareaKindConfig state) {
        if (underConstruction(level, colony, district, subarea)) {
            return Optional.of("under_construction");
        }
        int area = Subareas.area(subarea);
        SubareaKindConfig.AreaRule rule = state.areaRule();
        if (rule.needsSplit(area)) {
            return Optional.of("area_needs_split");
        }
        if (!rule.allows(area)) {
            return Optional.of(area < rule.minCells() ? "area_too_small" : "area_too_large");
        }
        return Optional.empty();
    }

    /**
     * Writes a state into an explicit subarea and files what its structure asks for. A subarea that is under
     * construction, a state no data pack declares and ground the state's rule does not take are all refused whole,
     * so nothing is ever half written.
     */
    public static Outcome apply(ServerLevel level, Colony colony, District district, String subareaId,
            ResourceLocation state) {
        if (subareaId == null || subareaId.isBlank() || state == null) {
            return Outcome.refused("invalid_arguments");
        }
        Optional<Parcel> held = Subareas.explicit(level, colony, district, subareaId);
        if (held.isEmpty()) {
            return Outcome.refused("unknown_subarea");
        }
        Parcel subarea = held.get();
        SubareaKindConfig config = SubareaKindConfigs.of(state).orElse(null);
        if (config == null) {
            return Outcome.refused("unknown_state");
        }
        if (subarea.kind().filter(state::equals).isPresent()) {
            return Outcome.refused("same_state");
        }
        Optional<String> refused = refused(level, colony, district, subarea, config);
        if (refused.isPresent()) {
            return Outcome.refused(refused.get());
        }
        ResourceLocation role = config.role().orElse(subarea.role());
        ParcelSettings settings = subarea.settings();
        for (Map.Entry<String, io.github.izakyl.folkways.core.facility.api.control.Value> entry
                : config.settings().entrySet()) {
            settings = settings.with(entry.getKey(), entry.getValue());
        }
        Parcel next = new Parcel(subarea.id(), role, subarea.subareaCells(),
            settings.conformedTo(ParcelRoles.require(role).schema()), subarea.name(), subarea.parentParcel(),
            Optional.of(state), subarea.owner());
        Subareas.Outcome written = Subareas.restate(level, colony, district, next);
        if (!written.applied()) {
            return Outcome.refused(written.reason());
        }
        return new Outcome(true, "", SubareaBuilds.file(level, colony, district, next, config));
    }
}
