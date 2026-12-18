package io.github.izakyl.folkways.core.machine.api;

import io.github.izakyl.folkways.core.parcel.api.Parcel;
import java.util.Collection;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * An adapter for a machine mod or for vanilla mechanisms. It only answers read-only questions: which parcel works its
 * machines can complete in these cells, what their status is and which mechanical indicators they contribute.
 *
 * <p>Every method runs on the server thread. A provider must not place or break blocks, move items, draw consumables
 * or spawn drops; the facility output (M21) settles every product.
 */
public interface WorkProvider {

    /** Stable id naming this provider in rules and diagnostics. */
    ResourceLocation id();

    /** Works this provider's machines in {@code cells} can complete on {@code parcel}. */
    default Set<MachineWork> works(ServerLevel level, Collection<BlockPos> cells, Parcel parcel) {
        return Set.of();
    }

    /** The read-only machine status of the parts in {@code cells}. */
    default MachineStatus status(ServerLevel level, Collection<BlockPos> cells) {
        return MachineStatus.empty();
    }

    /** The mechanical indicators the parts in {@code cells} contribute. */
    default MachineIndicators indicators(ServerLevel level, Collection<BlockPos> cells) {
        return MachineIndicators.ZERO;
    }
}
