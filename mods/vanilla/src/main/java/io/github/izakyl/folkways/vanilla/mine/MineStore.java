package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.facility.api.control.ItemPort;
import io.github.izakyl.folkways.core.facility.api.control.Port;
import io.github.izakyl.folkways.core.inventory.api.port.StoreAccess;
import io.github.izakyl.folkways.core.item.api.Containers;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * The existing storage blocks inside a mine zone (chests, barrels, vaults and other item-capable blocks) that a
 * cycle deposits into. No storage block or container is created by the mine.
 */
final class MineStore {

    private static final Comparator<BlockPos> CELL_ORDER =
        Comparator.comparingInt((BlockPos cell) -> cell.getY())
            .thenComparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getZ);

    private MineStore() {
    }

    /** Every cell inside the given zone footprint (and the space just above it) holding an item store. */
    static List<BlockPos> positions(ServerLevel level, Set<BlockPos> cells) {
        Set<BlockPos> found = new LinkedHashSet<>();
        List<BlockPos> ordered = new ArrayList<>(cells);
        ordered.sort(CELL_ORDER);
        for (BlockPos cell : ordered) {
            addIfStore(level, cell, found);
            addIfStore(level, cell.above(), found);
        }
        return List.copyOf(found);
    }

    private static void addIfStore(ServerLevel level, BlockPos pos, Set<BlockPos> found) {
        if (!level.isLoaded(pos)) {
            return;
        }
        Optional<ItemPort> port = StoreAccess.at(level, pos);
        boolean store = port.isPresent() && StoreAccess.usability(level, port.get()).usable()
            && port.get().operations().contains(Port.Operation.PUT);
        if (!store) {
            store = Containers.at(level, pos).isPresent();
        }
        if (store) {
            found.add(pos.immutable());
        }
    }

    /** Moves as much of the offered stack as the given stores accept into them; shrinks the offered stack. */
    static long deposit(ServerLevel level, List<BlockPos> containers, ItemStack offered) {
        if (offered == null || offered.isEmpty() || containers == null || containers.isEmpty()) {
            return 0L;
        }
        long moved = 0L;
        for (BlockPos pos : containers) {
            if (offered.isEmpty()) {
                break;
            }
            if (!level.isLoaded(pos)) {
                continue;
            }
            Optional<ItemPort> direct = StoreAccess.at(level, pos);
            if (direct.isPresent() && StoreAccess.usability(level, direct.get()).usable()
                    && direct.get().operations().contains(Port.Operation.PUT)) {
                moved += put(level, direct.get(), offered);
            }
            if (offered.isEmpty()) {
                break;
            }
            Optional<Container> container = Containers.at(level, pos);
            if (container.isPresent()) {
                int before = offered.getCount();
                ItemStack left = Containers.insert(container.get(), offered);
                int accepted = before - left.getCount();
                if (accepted > 0) {
                    offered.shrink(accepted);
                    moved += accepted;
                }
            }
        }
        return moved;
    }

    private static long put(ServerLevel level, ItemPort port, ItemStack offered) {
        long moved = 0L;
        while (!offered.isEmpty()) {
            int before = offered.getCount();
            int chunk = before;
            while (chunk > 0) {
                ItemStack attempt = offered.copyWithCount(chunk);
                ItemStack accepted = port.deposit(level, null, attempt, false);
                if (accepted != null && !accepted.isEmpty()) {
                    offered.shrink(accepted.getCount());
                    moved += accepted.getCount();
                    break;
                }
                if (chunk == 1) {
                    chunk = 0;
                    break;
                }
                chunk /= 2;
            }
            if (offered.getCount() == before) {
                break;
            }
        }
        return moved;
    }
}
