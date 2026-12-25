package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * The farm traits' moisture hook: a natural moisture drop on farmland inside a farm subarea is skipped with the
 * chance of that subarea's merged moisture-decay reduction, so a reduction of 0.5 halves the loss.
 */
public final class FarmSoilMoisture {

    private FarmSoilMoisture() {
    }

    /** Whether one natural moisture drop on this farmland block is skipped. */
    public static boolean skipDecay(ServerLevel level, BlockPos pos) {
        return skipDecay(level, pos, level.getRandom().nextDouble());
    }

    static boolean skipDecay(ServerLevel level, BlockPos pos, double roll) {
        Optional<FarmPresence.Site> site = FarmPresence.siteAt(level, pos);
        if (site.isEmpty()) {
            return false;
        }
        FacilityEffectLedger ledger = FarmTraitEffects.ledger(site.get().facility(), FarmingContent.PLOT,
            Optional.of(site.get().role()), Optional.of(site.get().parcelId()), Optional.empty());
        return skipped(ledger.applied(FacilityEffectKeys.MOISTURE_DECAY_REDUCTION), roll);
    }

    /** Whether a drop is skipped at this reduction and roll; the reduction is held to its configured ceiling. */
    public static boolean skipped(double reduction, double roll) {
        double cap = Math.clamp(FolkwaysConfig.moistureDecayCap(), 0.0D, 1.0D);
        double value = Math.clamp(reduction, 0.0D, cap);
        return value > 0.0D && roll < value;
    }
}
