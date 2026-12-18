package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * One forestry work item inside a zone: its plan species, site, cells, canopy, parcel scope and the existing
 * storage blocks of its facility that hauls may deposit into.
 */
record ForestryJob(UUID zone, ResourceLocation species, WorldPos ground, List<BlockPos> cells,
        List<BlockPos> canopy, Stances footings, BlockPos storage, BlockPos key, String parcelRole,
        String parcelId, List<BlockPos> containers) {

    ForestryJob {
        cells = List.copyOf(cells);
        canopy = List.copyOf(canopy);
        containers = containers == null ? List.of() : List.copyOf(containers);
        parcelRole = parcelRole == null ? "" : parcelRole;
        parcelId = parcelId == null ? "" : parcelId;
    }

    ForestryJob(UUID zone, ResourceLocation species, WorldPos ground, List<BlockPos> cells,
            List<BlockPos> canopy, Stances footings, BlockPos storage, BlockPos key, String parcelRole,
            String parcelId) {
        this(zone, species, ground, cells, canopy, footings, storage, key, parcelRole, parcelId, List.of());
    }

    BlockPos cell() {
        return storage;
    }

    boolean hasParcel() {
        return !parcelRole.isEmpty() && !parcelId.isEmpty();
    }

    List<BlockPos> stores() {
        return containers;
    }
}
