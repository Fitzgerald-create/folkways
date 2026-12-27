package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import net.minecraft.core.BlockPos;

// The canopy is what comes away with the cells: the leaves of a felled tree.
// The storage cell belongs to the plot; the key distinguishes separate ripe leaves on the same tree.
// The parcel role and id name the subarea whose plan the work belongs to; the plan's mode drives its effects and
// its premium-first flag orders which seed stacks sowing takes first.
record Job(WorldPos ground, List<BlockPos> cells, List<BlockPos> canopy, Stances footings, BlockPos storage,
        BlockPos key, String parcelRole, String parcelId, CropPlan.Kind planKind, boolean preferPremium) {

    Job {
        cells = List.copyOf(cells);
        canopy = List.copyOf(canopy);
        parcelRole = parcelRole == null ? "" : parcelRole;
        parcelId = parcelId == null ? "" : parcelId;
    }

    Job(WorldPos ground, List<BlockPos> cells, List<BlockPos> canopy, Stances footings, BlockPos storage,
            BlockPos key) {
        this(ground, cells, canopy, footings, storage, key, "", "", null, false);
    }

    Job(WorldPos ground, List<BlockPos> cells, List<BlockPos> canopy, Stances footings, BlockPos storage) {
        this(ground, cells, canopy, footings, storage, storage, "", "", null, false);
    }

    Job(WorldPos ground, List<BlockPos> cells, Stances footings, BlockPos storage) {
        this(ground, cells, List.of(), footings, storage, storage, "", "", null, false);
    }

    Job withParcel(String role, String id) {
        return new Job(ground, cells, canopy, footings, storage, key, role, id, planKind, preferPremium);
    }

    Job withParcel(String role, String id, CropPlan.Kind kind, boolean prefer) {
        return new Job(ground, cells, canopy, footings, storage, key, role, id, kind, prefer);
    }

    Job withFootings(Stances narrowed) {
        return new Job(ground, cells, canopy, narrowed, storage, key, parcelRole, parcelId, planKind, preferPremium);
    }

    boolean hasParcel() {
        return !parcelRole.isEmpty() && !parcelId.isEmpty();
    }

    BlockPos cell() {
        return storage;
    }
}
