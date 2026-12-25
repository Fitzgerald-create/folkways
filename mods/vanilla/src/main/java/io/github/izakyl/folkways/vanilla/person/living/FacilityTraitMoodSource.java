package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.vanilla.farming.FarmEventEffects;
import io.github.izakyl.folkways.vanilla.farming.FarmPresence;
import io.github.izakyl.folkways.vanilla.farming.FarmTraitEffects;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/**
 * The farm traits' worker mood source: a resident whose active work is a farm job at a farm facility gains the
 * merged worker-mood points of that farm and of the subarea they are standing in. An area trait reaches every farm
 * worker; a subarea trait only reaches those working inside that subarea, and a worker outside every subarea reads
 * the area's share alone.
 */
final class FacilityTraitMoodSource {

    static final String WORKER_MOOD_REASON = "worker_mood";

    private FacilityTraitMoodSource() {
    }

    /** The worker mood points for a resident in this level; 0 when they are not working a farm. */
    static int amount(ServerLevel level, Colony colony, ResidentEntity person) {
        Optional<Body.WorkIdentity> work = person.activeWork();
        if (work.isEmpty() || !work.get().trade().equals(FarmingContent.trade().id())) {
            return 0;
        }
        Optional<UUID> facility = work.get().facility();
        if (facility.isEmpty() || FacilityEffects.evaluation(facility.get(), FarmingContent.PLOT).isEmpty()) {
            return 0;
        }
        Optional<String> parcel = FarmPresence.parcelAt(level, colony, facility.get(), person.blockPosition());
        return amountFor(facility.get(), parcel);
    }

    /** The merged worker mood points of a farm and an optional subarea of it. */
    static int amountFor(UUID facility, Optional<String> parcelId) {
        FacilityEffectLedger ledger = FarmTraitEffects.ledger(facility, FarmingContent.PLOT, Optional.empty(),
            parcelId, Optional.empty());
        double mood = ledger.applied(FacilityEffectKeys.WORKER_MOOD) + FarmEventEffects.mood(facility);
        return Math.max(0, (int) Math.round(Math.min(FolkwaysConfig.workerMoodCap(), mood)));
    }
}
