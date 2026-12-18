package io.github.izakyl.folkways.core.processing.api;

import io.github.izakyl.folkways.core.facility.api.control.ItemPort;
import io.github.izakyl.folkways.core.facility.api.control.Port;
import io.github.izakyl.folkways.core.facility.api.control.Pull;
import io.github.izakyl.folkways.core.facility.api.control.TransferResult;
import io.github.izakyl.folkways.core.inventory.api.port.StoreAccess;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * The storage-side port used by processing works. It reads and writes existing storage blocks inside a facility's
 * cells: vanilla containers through {@link Containers}, and other stores through their {@link ItemPort} when no
 * container is exposed. It never registers a block, block entity, container or item. A double chest is addressed by
 * its anchor position so both halves count once.
 */
public final class ProcessingPort {

    private static final Predicate<ItemStack> ANY = stack -> true;
    private static final Comparator<BlockPos> CELL_ORDER =
        Comparator.comparingInt((BlockPos pos) -> pos.getY())
            .thenComparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getZ);

    private final ServerLevel level;
    private final BlockPos pos;
    private final Container container;
    private final ItemPort port;

    private ProcessingPort(ServerLevel level, BlockPos pos, Container container, ItemPort port) {
        this.level = level;
        this.pos = pos;
        this.container = container;
        this.port = port;
    }

    /** Resolves the existing storage block at the given position and its chest anchor. */
    public static Optional<ProcessingPort> at(ServerLevel level, BlockPos pos) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        if (!level.isLoaded(pos)) {
            return Optional.empty();
        }
        BlockPos anchor = Containers.anchor(level, pos).immutable();
        Optional<ItemPort> direct = StoreAccess.at(level, anchor);
        ItemPort usable = null;
        if (direct.isPresent()) {
            if (!StoreAccess.usability(level, direct.get()).usable()) {
                return Optional.empty();
            }
            usable = direct.get();
        }
        Optional<Container> container = Containers.at(level, anchor);
        if (container.isPresent() && Containers.known(container.get())) {
            return Optional.of(new ProcessingPort(level, anchor, container.get(), usable));
        }
        if (usable != null && !usable.operations().isEmpty()) {
            return Optional.of(new ProcessingPort(level, anchor, null, usable));
        }
        return Optional.empty();
    }

    /** Every storage block position in the zone cells and the space above them, deduplicated and Y/X/Z ordered. */
    public static List<BlockPos> positions(ServerLevel level, Set<BlockPos> cells) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(cells, "cells");
        Set<BlockPos> found = new LinkedHashSet<>();
        List<BlockPos> ordered = new ArrayList<>(cells);
        ordered.sort(CELL_ORDER);
        for (BlockPos cell : ordered) {
            addIfStore(level, cell, found);
            addIfStore(level, cell.above(), found);
        }
        List<BlockPos> result = new ArrayList<>(found);
        result.sort(CELL_ORDER);
        return List.copyOf(result);
    }

    /** Every storage port inside the zone cells and the space above them, in stable position order. */
    public static List<ProcessingPort> findAll(ServerLevel level, Set<BlockPos> cells) {
        List<ProcessingPort> ports = new ArrayList<>();
        for (BlockPos pos : positions(level, cells)) {
            at(level, pos).ifPresent(ports::add);
        }
        return List.copyOf(ports);
    }

    private static void addIfStore(ServerLevel level, BlockPos pos, Set<BlockPos> found) {
        at(level, pos).filter(ProcessingPort::canPut).ifPresent(store -> found.add(store.pos()));
    }

    public BlockPos pos() {
        return pos;
    }

    public boolean canTake() {
        return container != null || port != null && port.operations().contains(Port.Operation.TAKE);
    }

    public boolean canPut() {
        return container != null || port != null && port.operations().contains(Port.Operation.PUT);
    }

    public long count(ItemSpec item) {
        return count(item, ANY);
    }

    public long count(ItemSpec item, Predicate<ItemStack> accept) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(accept, "accept");
        if (container != null) {
            long total = 0L;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (Goods.matches(stack, item) && accept.test(stack)) {
                    total += stack.getCount();
                }
            }
            return total;
        }
        if (port != null && canTake()) {
            long total = 0L;
            for (ItemStack stack : port.contents(level)) {
                if (Goods.matches(stack, item) && accept.test(stack)) {
                    total += stack.getCount();
                }
            }
            return total;
        }
        return 0L;
    }

    public Optional<ItemStack> peek(ItemSpec item, int max) {
        return peek(item, max, ANY);
    }

    public Optional<ItemStack> peek(ItemSpec item, int max, Predicate<ItemStack> accept) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(accept, "accept");
        if (max < 1) {
            return Optional.empty();
        }
        if (container != null) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (Goods.matches(stack, item) && accept.test(stack)) {
                    return Optional.of(stack.copyWithCount(Math.min(max, stack.getCount())));
                }
            }
            return Optional.empty();
        }
        if (port != null && canTake()) {
            for (ItemStack stack : port.contents(level)) {
                if (Goods.matches(stack, item) && accept.test(stack)) {
                    return Optional.of(stack.copyWithCount(Math.min(max, stack.getCount())));
                }
            }
        }
        return Optional.empty();
    }

    public List<ItemStack> extract(ItemSpec item, int max) {
        return extract(item, max, ANY);
    }

    public List<ItemStack> extract(ItemSpec item, int max, Predicate<ItemStack> accept) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(accept, "accept");
        if (max < 1 || !canTake()) {
            return List.of();
        }
        if (container != null) {
            List<ItemStack> taken = new ArrayList<>();
            int remaining = max;
            for (int slot = 0; slot < container.getContainerSize() && remaining > 0; slot++) {
                ItemStack stack = container.getItem(slot);
                if (!Goods.matches(stack, item) || !accept.test(stack)) {
                    continue;
                }
                ItemStack moved = container.removeItem(slot, Math.min(remaining, stack.getCount()));
                if (!moved.isEmpty()) {
                    taken.add(moved);
                    remaining -= moved.getCount();
                }
            }
            if (!taken.isEmpty()) {
                container.setChanged();
            }
            return List.copyOf(taken);
        }
        if (port == null) {
            return List.of();
        }
        List<ItemStack> taken = new ArrayList<>();
        if (accept == ANY) {
            TransferResult result = port.take(level, List.of(new Pull.Matching(item, max)), Optional.empty(), false);
            if (result instanceof TransferResult.Done done) {
                for (ItemStack moved : done.moved()) {
                    if (!moved.isEmpty()) {
                        taken.add(moved);
                    }
                }
            }
            return List.copyOf(taken);
        }
        int remaining = max;
        for (ItemStack stack : port.contents(level)) {
            if (remaining <= 0) {
                break;
            }
            if (!Goods.matches(stack, item) || !accept.test(stack)) {
                continue;
            }
            int wanted = Math.min(remaining, stack.getCount());
            while (wanted > 0) {
                ItemStack attempt = stack.copyWithCount(wanted);
                TransferResult result = port.take(level, List.of(new Pull.Exact(attempt)), Optional.empty(), false);
                if (result instanceof TransferResult.Done done && !done.moved().isEmpty()) {
                    for (ItemStack moved : done.moved()) {
                        if (!moved.isEmpty()) {
                            taken.add(moved);
                            remaining -= moved.getCount();
                        }
                    }
                    break;
                }
                if (wanted == 1) {
                    wanted = 0;
                } else {
                    wanted /= 2;
                }
            }
        }
        return List.copyOf(taken);
    }

    /** Offers a stack and returns the part that could not be inserted; the offered stack is not modified. */
    public ItemStack insert(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (!canPut()) {
            return stack.copy();
        }
        if (container != null) {
            return Containers.insert(container, stack.copy());
        }
        ItemStack remaining = stack.copy();
        while (!remaining.isEmpty()) {
            int before = remaining.getCount();
            boolean moved = false;
            int chunk = before;
            while (chunk > 0) {
                ItemStack attempt = remaining.copyWithCount(chunk);
                ItemStack accepted = port.deposit(level, null, attempt, false);
                if (accepted != null && !accepted.isEmpty()) {
                    remaining.shrink(accepted.getCount());
                    moved = true;
                    break;
                }
                if (chunk == 1) {
                    chunk = 0;
                } else {
                    chunk /= 2;
                }
            }
            if (!moved || remaining.getCount() == before) {
                break;
            }
        }
        return remaining;
    }

    /** Whether the storage can take at least one unit of the stack right now, without changing it. */
    public boolean canAccept(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        if (stack.isEmpty() || !canPut()) {
            return false;
        }
        if (container != null) {
            ItemStack one = stack.copyWithCount(1);
            int limit = Math.min(stack.getMaxStackSize(), container.getMaxStackSize());
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack there = container.getItem(slot);
                if (there.isEmpty()) {
                    if (Containers.accepts(container, slot, one)) {
                        return true;
                    }
                } else if (ItemStack.isSameItemSameComponents(there, one)
                        && there.getCount() < limit && Containers.accepts(container, slot, one)) {
                    return true;
                }
            }
            return false;
        }
        ItemStack accepted = port.deposit(level, null, stack.copyWithCount(1), true);
        return accepted != null && !accepted.isEmpty();
    }
}
