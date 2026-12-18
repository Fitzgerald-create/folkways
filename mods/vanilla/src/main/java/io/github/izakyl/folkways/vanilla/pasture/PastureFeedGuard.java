package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.feed.api.FeedIntake;
import io.github.izakyl.folkways.core.feed.api.FeedItemTag;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Restricts automation inserting into a pasture's feed storage to feed-tagged items, keeping human food out. */
public final class PastureFeedGuard {

    private static final Map<ServerLevel, Map<UUID, Set<BlockPos>>> GUARDED =
        Collections.synchronizedMap(new WeakHashMap<>());

    private static final FeedIntake.Gate GATE = new FeedIntake.Gate() {
        @Override
        public boolean guards(ServerLevel level, BlockPos pos) {
            synchronized (GUARDED) {
                Map<UUID, Set<BlockPos>> colonies = GUARDED.get(level);
                if (colonies == null) {
                    return false;
                }
                for (Set<BlockPos> positions : colonies.values()) {
                    if (positions.contains(pos)) {
                        return true;
                    }
                }
                return false;
            }
        }

        @Override
        public boolean admits(ServerLevel level, BlockPos pos, ItemStack stack) {
            return FeedItemTag.isFeed(stack);
        }
    };

    private PastureFeedGuard() {
    }

    public static void install() {
        FeedIntake.install(GATE);
    }

    static void publish(ServerLevel level, UUID colony, Collection<BlockPos> positions) {
        Set<BlockPos> copy = Set.copyOf(positions);
        synchronized (GUARDED) {
            if (copy.isEmpty()) {
                Map<UUID, Set<BlockPos>> colonies = GUARDED.get(level);
                if (colonies != null) {
                    colonies.remove(colony);
                    if (colonies.isEmpty()) {
                        GUARDED.remove(level);
                    }
                }
                return;
            }
            GUARDED.computeIfAbsent(level, ignored -> new HashMap<>()).put(colony, copy);
        }
    }

    static void forget(UUID colony) {
        synchronized (GUARDED) {
            GUARDED.values().removeIf(colonies -> {
                colonies.remove(colony);
                return colonies.isEmpty();
            });
        }
    }
}
