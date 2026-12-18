package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** One forestry work item inside a zone: its plan species, site, cells, canopy and parcel scope. */
record ForestryJob(UUID zone, ResourceLocation species, WorldPos ground, List<BlockPos> cells,
        List<BlockPos> canopy, Stances footings, BlockPos storage, BlockPos key, String parcelRole,
        String parcelId) {

    ForestryJob {
        cells = List.copyOf(cells);
        canopy = List.copyOf(canopy);
        parcelRole = parcelRole == null ? "" : parcelRole;
        parcelId = parcelId == null ? "" : parcelId;
    }

    BlockPos cell() {
        return storage;
    }

    boolean hasParcel() {
        return !parcelRole.isEmpty() && !parcelId.isEmpty();
    }
}
