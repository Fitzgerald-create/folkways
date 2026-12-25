package io.github.izakyl.folkways.vanilla.output;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;

/**
 * The last game day on which a facility settled a non-empty main output. Farm events that check whether a farm and
 * its neighbouring facilities both produced on the same day read here; a facility that has not produced today (or
 * ever) reads as not producing. Memory only: it is derived from this session's settlements, never stored.
 */
public final class FacilityProductionDays {

    private static final Map<UUID, Long> LAST_DAY = new ConcurrentHashMap<>();

    private FacilityProductionDays() {
    }

    public static void touch(ServerLevel level, UUID facility) {
        if (level == null || facility == null) {
            return;
        }
        LAST_DAY.put(facility, level.getDayTime() / 24000L);
    }

    public static boolean producedToday(ServerLevel level, UUID facility, long today) {
        if (level == null || facility == null) {
            return false;
        }
        Long day = LAST_DAY.get(facility);
        return day != null && day == today;
    }

    public static void clear() {
        LAST_DAY.clear();
    }
}
