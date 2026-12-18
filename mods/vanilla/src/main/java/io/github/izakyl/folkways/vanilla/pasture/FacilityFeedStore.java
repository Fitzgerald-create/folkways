package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.facility.api.Ports;
import io.github.izakyl.folkways.core.facility.api.control.ItemPort;
import io.github.izakyl.folkways.core.facility.api.control.Port;
import io.github.izakyl.folkways.core.facility.api.control.ResourceKind;
import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedDraw;
import io.github.izakyl.folkways.core.feed.api.FeedItemTag;
import io.github.izakyl.folkways.core.feed.api.FeedQuality;
import io.github.izakyl.folkways.core.feed.api.FeedStore;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.inventory.api.port.StoreAccess;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Feed held and delivered through the storage blocks that already stand inside a pasture zone (chests, barrels,
 * vaults and other item-capable stores). No feed block or container is created by this module.
 */
final class FacilityFeedStore implements FeedStore {

    private static final int STANDARD_FEED_STACK = 64;

    /** One unique store and every cell inside the zone that reaches it (both halves of a double chest, etc.). */
    private record Found(Port<ItemStack> port, List<BlockPos> positions) {
    }

    /**
     * A live reading of the facility's feed storage: recognized stores/blocks, feed matching the diet, premium
     * share, non-feed goods kept apart, structural feed capacity, free feed room and how many days the stored feed
     * covers the pen's daily facility delivery requirement ({@code -1} when grazing already covers the day).
     */
    record StorageSummary(int stores, int blocks, long stored, long premium, long other, long capacity, long room,
                          int days) {

        StorageSummary {
            if (stores < 0 || blocks < 0 || stored < 0L || premium < 0L || other < 0L || capacity < 0L || room < 0L
                    || days < -1) {
                throw new IllegalArgumentException("feed storage summary values are out of range");
            }
        }
    }

    private final ServerLevel level;
    private final ZoneView zone;

    FacilityFeedStore(ServerLevel level, ZoneView zone) {
        this.level = level;
        this.zone = zone;
    }

    @Override
    public long count(DietProfile diet) {
        long total = 0;
        for (Found found : storage()) {
            Port<ItemStack> port = found.port();
            if (!port.operations().contains(Port.Operation.TAKE)) {
                continue;
            }
            for (ItemStack stack : port.contents(level)) {
                if (diet.accepts(stack)) {
                    total += stack.getCount();
                }
            }
        }
        return total;
    }

    @Override
    public long take(DietProfile diet, long wanted) {
        return draw(diet, wanted).total();
    }

    @Override
    public FeedDraw draw(DietProfile diet, long wanted) {
        long remaining = Math.max(0L, wanted);
        long total = 0L;
        long premium = 0L;
        for (Found found : storage()) {
            if (remaining <= 0L) {
                break;
            }
            Port<ItemStack> port = found.port();
            if (!port.operations().contains(Port.Operation.TAKE)) {
                continue;
            }
            for (ItemStack stack : port.contents(level)) {
                if (remaining <= 0L) {
                    break;
                }
                if (!diet.accepts(stack)) {
                    continue;
                }
                int want = (int) Math.min(Integer.MAX_VALUE, Math.min(remaining, stack.getCount()));
                ItemStack moved = port.draw(level, null, stack.copyWithCount(want), false);
                if (moved == null || moved.isEmpty()) {
                    continue;
                }
                long count = moved.getCount();
                total += count;
                remaining -= count;
                if (FeedQuality.of(stack) == FeedQuality.PREMIUM) {
                    premium += count;
                }
            }
        }
        return total <= 0L ? FeedDraw.EMPTY : new FeedDraw(total, premium);
    }

    /** Live stock, capacity and days of feed held in the zone's existing storage blocks. */
    StorageSummary summary(DietProfile diet, int dailyRequired) {
        List<Found> found = storage();
        Set<BlockPos> blocks = new LinkedHashSet<>();
        long stored = 0L;
        long premium = 0L;
        long other = 0L;
        long capacity = 0L;
        long room = 0L;
        for (Found entry : found) {
            blocks.addAll(entry.positions());
            Port<ItemStack> port = entry.port();
            for (ItemStack stack : port.contents(level)) {
                if (diet.accepts(stack)) {
                    long count = stack.getCount();
                    stored += count;
                    if (FeedQuality.of(stack) == FeedQuality.PREMIUM) {
                        premium += count;
                    }
                } else {
                    other += stack.getCount();
                }
            }
            if (port.operations().contains(Port.Operation.PUT) && !entry.positions().isEmpty()) {
                long[] sizes = sizes(entry.positions().getFirst(), diet);
                capacity += sizes[0];
                room += sizes[1];
            }
        }
        int days = dailyRequired <= 0 ? -1
            : (int) Math.min(Integer.MAX_VALUE, stored / Math.max(1L, dailyRequired));
        return new StorageSummary(found.size(), blocks.size(), stored, premium, other, capacity, room, days);
    }

    /** Every cell inside the zone that yielded a recognized, usable item storage block. */
    Set<BlockPos> storagePositions() {
        Set<BlockPos> positions = new LinkedHashSet<>();
        for (Found entry : storage()) {
            positions.addAll(entry.positions());
        }
        return positions;
    }

    /** Moves held animal feed from the player's hands into the zone's existing storage blocks. */
    static long depositFromPlayer(ServerLevel level, ZoneView zone, ServerPlayer player) {
        long moved = 0;
        for (InteractionHand hand : List.of(InteractionHand.MAIN_HAND, InteractionHand.OFF_HAND)) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.isEmpty() || !FeedItemTag.isFeed(stack)) {
                continue;
            }
            long put = deposit(level, zone, stack);
            if (put > 0) {
                player.setItemInHand(hand, stack.isEmpty() ? ItemStack.EMPTY : stack);
                moved += put;
            }
        }
        return moved;
    }

    /** Moves as much of one matching stack as the zone's existing storage blocks will take. */
    static long deposit(ServerLevel level, ZoneView zone, ItemStack offered) {
        if (offered == null || offered.isEmpty() || !FeedItemTag.isFeed(offered)) {
            return 0;
        }
        long moved = 0;
        for (Found found : new FacilityFeedStore(level, zone).storage()) {
            if (offered.isEmpty()) {
                break;
            }
            Port<ItemStack> port = found.port();
            if (port.operations().contains(Port.Operation.PUT)) {
                moved += put(level, port, offered);
            }
        }
        return moved;
    }

    private static long put(ServerLevel level, Port<ItemStack> port, ItemStack offered) {
        long moved = 0;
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

    private List<Found> storage() {
        Map<Object, Found> unique = new LinkedHashMap<>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (BlockPos cell : zone.cells()) {
            WorldPos at = zone.at(cell);
            if (!at.in(level)) {
                continue;
            }
            BlockPos pos = at.block(level);
            if (!level.isLoaded(pos) || !seen.add(pos)) {
                continue;
            }
            WorldPos home = WorldPos.of(level, pos);
            for (Port<ItemStack> port : resolve(pos, home)) {
                if (!port.valid(level) || port.operations().isEmpty()) {
                    continue;
                }
                Object key = port.identity().key();
                Found existing = unique.get(key);
                if (existing == null) {
                    List<BlockPos> positions = new ArrayList<>();
                    positions.add(pos);
                    unique.put(key, new Found(port, positions));
                } else if (!existing.positions().contains(pos)) {
                    existing.positions().add(pos);
                }
            }
        }
        return List.copyOf(unique.values());
    }

    private List<Port<ItemStack>> resolve(BlockPos pos, WorldPos home) {
        Optional<ItemPort> direct = StoreAccess.at(level, pos);
        if (direct.isPresent() && StoreAccess.usability(level, direct.get()).usable()) {
            return List.of(direct.get());
        }
        // Existing storage blocks the colony store policy refuses (such as Create's item vault) still count
        // when they expose an item port; only fall back for those refused or for blocks without a native slot port.
        if (direct.isPresent() && direct.get().unavailable(level).isEmpty()) {
            return List.of();
        }
        if (StoreAccess.observation(home).isPresent()) {
            return List.of();
        }
        List<Port<ItemStack>> found = new ArrayList<>();
        for (Port<ItemStack> port : Ports.of(level, home, ResourceKind.ITEM)) {
            if (!port.valid(level) || !port.transforms().isEmpty() || port.operations().isEmpty()) {
                continue;
            }
            found.add(port);
        }
        return found;
    }

    /** Structural feed capacity and currently free feed room of one stored container, in feed units. */
    private long[] sizes(BlockPos pos, DietProfile diet) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (handler == null) {
            return new long[] {0L, 0L};
        }
        long capacity = 0L;
        long room = 0L;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            int limit = Math.max(0, Math.min(handler.getSlotLimit(slot), STANDARD_FEED_STACK));
            capacity += limit;
            if (limit <= 0) {
                continue;
            }
            ItemStack existing = handler.getStackInSlot(slot);
            if (existing.isEmpty()) {
                room += limit;
            } else if (diet.accepts(existing)) {
                int stackCap = Math.max(0, Math.min(limit, existing.getMaxStackSize()));
                room += Math.max(0, stackCap - existing.getCount());
            }
        }
        return new long[] {capacity, room};
    }
}
