package io.github.izakyl.folkways.core.feed.api;

import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Guard for automated item insertion into facility feed storage. Automation that resolves a block's item handler
 * capability receives a guarded view when the position belongs to a facility's feed storage, so only feed items pass.
 */
public final class FeedIntake {

    /** Decides which storage positions are guarded and which items they accept from automation. */
    public interface Gate {

        boolean guards(ServerLevel level, BlockPos pos);

        boolean admits(ServerLevel level, BlockPos pos, ItemStack stack);
    }

    private static final Gate OPEN = new Gate() {
        @Override
        public boolean guards(ServerLevel level, BlockPos pos) {
            return false;
        }

        @Override
        public boolean admits(ServerLevel level, BlockPos pos, ItemStack stack) {
            return true;
        }
    };

    private static volatile Gate gate = OPEN;

    private FeedIntake() {
    }

    public static void install(Gate installed) {
        Objects.requireNonNull(installed, "installed");
        gate = installed;
    }

    public static boolean guards(ServerLevel level, BlockPos pos) {
        return gate.guards(level, pos);
    }

    public static boolean admits(ServerLevel level, BlockPos pos, ItemStack stack) {
        return gate.admits(level, pos, stack);
    }

    /** Wraps an item handler when the position is facility feed storage; returns the handler unchanged otherwise. */
    public static IItemHandler guard(ServerLevel level, BlockPos pos, IItemHandler handler) {
        Objects.requireNonNull(handler, "handler");
        return gate.guards(level, pos) ? new Guarded(level, pos, handler) : handler;
    }

    private static final class Guarded implements IItemHandler {

        private final ServerLevel level;
        private final BlockPos pos;
        private final IItemHandler inner;

        Guarded(ServerLevel level, BlockPos pos, IItemHandler inner) {
            this.level = level;
            this.pos = pos;
            this.inner = inner;
        }

        @Override
        public int getSlots() {
            return inner.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return inner.getStackInSlot(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || !gate.admits(level, pos, stack)) {
                return stack;
            }
            return inner.insertItem(slot, stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return inner.extractItem(slot, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return inner.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return !stack.isEmpty() && gate.admits(level, pos, stack) && inner.isItemValid(slot, stack);
        }
    }
}
