package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.facility.api.Ports;
import io.github.izakyl.folkways.core.facility.api.control.ItemPort;
import io.github.izakyl.folkways.core.facility.api.control.Port;
import io.github.izakyl.folkways.core.facility.api.control.ResourceKind;
import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedItemTag;
import io.github.izakyl.folkways.core.feed.api.FeedStore;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.inventory.api.port.StoreAccess;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * Feed held and delivered through the storage blocks that already stand inside a pasture zone (chests, barrels,
 * vaults and other item-capable stores). No feed block or container is created by this module.
 */
final class FacilityFeedStore implements FeedStore {

    private final ServerLevel level;
    private final ZoneView zone;

    FacilityFeedStore(ServerLevel level, ZoneView zone) {
        this.level = level;
        this.zone = zone;
    }

    @Override
    public long count(DietProfile diet) {
        long total = 0;
        for (Port<ItemStack> port : ports(level, zone)) {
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
        long remaining = Math.max(0, wanted);
        long taken = 0;
        for (Port<ItemStack> port : ports(level, zone)) {
            if (remaining <= 0) {
                break;
            }
            if (!port.operations().contains(Port.Operation.TAKE)) {
                continue;
            }
            for (ItemStack stack : port.contents(level)) {
                if (remaining <= 0) {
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
                taken += moved.getCount();
                remaining -= moved.getCount();
            }
        }
        return taken;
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
        if (offered == null || offered.isEmpty()) {
            return 0;
        }
        long moved = 0;
        for (Port<ItemStack> port : ports(level, zone)) {
            if (offered.isEmpty()) {
                break;
            }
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

    private static List<Port<ItemStack>> ports(ServerLevel level, ZoneView zone) {
        Map<Object, Port<ItemStack>> unique = new LinkedHashMap<>();
        for (BlockPos cell : zone.cells()) {
            WorldPos at = zone.at(cell);
            if (!at.in(level)) {
                continue;
            }
            BlockPos pos = at.block(level);
            if (!level.isLoaded(pos)) {
                continue;
            }
            WorldPos home = WorldPos.of(level, pos);
            Optional<ItemPort> direct = StoreAccess.at(level, pos);
            if (direct.isPresent() && StoreAccess.usability(level, direct.get()).usable()) {
                unique.putIfAbsent(direct.get().identity().key(), direct.get());
                continue;
            }
            // Existing storage blocks the colony store policy refuses (such as Create's item vault) still count
            // when they expose an item port; only fall back for those refused or for blocks without a native slot port.
            if (direct.isPresent() && direct.get().unavailable(level).isEmpty()) {
                continue;
            }
            if (StoreAccess.observation(home).isPresent()) {
                continue;
            }
            for (Port<ItemStack> port : Ports.of(level, home, ResourceKind.ITEM)) {
                if (!port.valid(level) || !port.transforms().isEmpty()) {
                    continue;
                }
                if (port.operations().isEmpty()) {
                    continue;
                }
                unique.putIfAbsent(port.identity().key(), port);
            }
        }
        return List.copyOf(unique.values());
    }

}
