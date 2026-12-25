package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.street.api.RoadEnvironment;
import io.github.izakyl.folkways.core.street.api.StreetAdjacentBonus;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The farm traits' road bonus: a road segment whose sampled points come within reach of a farm zone receives that
 * farm's area trait bonuses — its road scenery points added to the segment's reading and its road crowd factor
 * multiplying the segment's crowd density. Totals stay within the configured road ceilings; a segment near no farm
 * is unchanged.
 */
public final class FarmStreetBonus implements StreetAdjacentBonus {

    public static final FarmStreetBonus INSTANCE = new FarmStreetBonus();

    /** How far, horizontally, a road segment may run from a farm zone and still count as adjacent. */
    private static final double ADJACENT_RADIUS = 8.0D;
    private static final int SAMPLES = 3;

    private FarmStreetBonus() {
    }

    @Override
    public Bonus at(ServerLevel level, Colony colony, Vec3 start, Vec3 end) {
        List<BlockPos> samples = RoadEnvironment.scenerySamples(start, end, SAMPLES);
        double scenery = 0.0D;
        double crowd = 0.0D;
        for (ZoneView view : Fronts.of(colony).zonesIn(level)) {
            if (!view.delegation().equals(FarmingContent.PLOT) || !near(view.cells(), samples)) {
                continue;
            }
            FacilityEffectLedger ledger = FarmTraitEffects.ledgerAtFacility(view.id(), FarmingContent.PLOT);
            scenery += ledger.applied(FacilityEffectKeys.ROAD_SCENERY);
            crowd += ledger.applied(FacilityEffectKeys.ROAD_CROWD);
        }
        double sceneryCap = Math.max(0.0D, FolkwaysConfig.roadSceneryCap());
        double crowdCap = Math.max(0.0D, FolkwaysConfig.roadCrowdCap());
        return new Bonus(Math.min(scenery, sceneryCap), Math.min(crowd, crowdCap));
    }

    private static boolean near(Set<BlockPos> cells, List<BlockPos> samples) {
        if (cells.isEmpty() || samples.isEmpty()) {
            return false;
        }
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            minX = Math.min(minX, cell.getX());
            maxX = Math.max(maxX, cell.getX());
            minZ = Math.min(minZ, cell.getZ());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        double reach = ADJACENT_RADIUS * ADJACENT_RADIUS;
        for (BlockPos sample : samples) {
            double dx = sample.getX() < minX ? minX - sample.getX() : sample.getX() > maxX ? sample.getX() - maxX : 0.0D;
            double dz = sample.getZ() < minZ ? minZ - sample.getZ() : sample.getZ() > maxZ ? sample.getZ() - maxZ : 0.0D;
            if (dx * dx + dz * dz <= reach) {
                return true;
            }
        }
        return false;
    }
}
