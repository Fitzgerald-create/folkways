package io.github.izakyl.folkways.vanilla.forestry;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Minimal woodland ambiance without any new blocks or entities: a soft, throttled leaf-and-branch rustle at a
 * managed stand's centre for players nearby. Landmarks themselves stay the existing trees, felled markers,
 * dropped log piles and trail blocks the card reports.
 */
final class ForestryAtmosphere {

    private static final int INTERVAL_TICKS = 100;
    private static final double HEARING = 32.0D;

    private final Map<UUID, Long> lastCue = new HashMap<>();

    void cue(ServerLevel level, UUID zone, BlockPos center, boolean landmarked) {
        if (!landmarked) {
            return;
        }
        long now = level.getGameTime();
        Long last = lastCue.get(zone);
        if (last != null && now - last < INTERVAL_TICKS) {
            return;
        }
        if (!heard(level, center)) {
            return;
        }
        lastCue.put(zone, now);
        level.playSound(null, center, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.AMBIENT, 0.35F, 0.8F);
    }

    private static boolean heard(ServerLevel level, BlockPos center) {
        double reach = HEARING * HEARING;
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(center.getX() + 0.5D, center.getY() + 0.5D, center.getZ() + 0.5D) <= reach) {
                return true;
            }
        }
        return false;
    }

    void retain(Collection<UUID> present) {
        lastCue.keySet().removeIf(zone -> !present.contains(zone));
    }

    void close() {
        lastCue.clear();
    }
}
