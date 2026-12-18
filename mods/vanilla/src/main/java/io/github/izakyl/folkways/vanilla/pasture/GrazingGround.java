package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.feed.api.FeedTags;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Reads the grazeable cells of a pasture zone's grazing parcels from the block tag alone. */
final class GrazingGround {

    private GrazingGround() {
    }

    /**
     * Counts the cells of the zone's grazing parcels whose block is in {@code #folkways_vanilla:grazeable}. It
     * reads world blocks, so it is called once when a game day settles, never every tick or every sweep.
     */
    static int grazeableCells(ServerLevel level, ZoneView zone) {
        int count = 0;
        List<Parcel> parcels = zone.parts().byRole(ParcelRoles.GRAZING);
        for (Parcel parcel : parcels) {
            for (BlockPos cell : parcel.cells()) {
                WorldPos at = zone.at(cell);
                if (!at.in(level)) {
                    continue;
                }
                BlockPos pos = at.block(level);
                if (level.isLoaded(pos) && level.getBlockState(pos).is(FeedTags.GRAZEABLE)) {
                    count++;
                }
            }
        }
        return count;
    }
}
