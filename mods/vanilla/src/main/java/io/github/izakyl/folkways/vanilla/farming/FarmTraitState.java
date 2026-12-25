package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;

/**
 * The colony's persisted farm-trait state, kept under the farm's {@code traits} keep: the day counters behind
 * time-based traits (the growing streak, the warm greenhouse steady streak and its 48 game-hour buffer, a subarea's
 * age) and the daily limits for extra seeds and the first-harvest deposit. It is aligned with the farm's current
 * subareas on every sweep; a vanished subarea drops its record and is counted afresh when drawn again.
 */
final class FarmTraitState {

    static final int FORMAT = 1;
    /** The warm greenhouse buffer after its condition lapses: 48 game hours of game time. */
    static final long WARM_HOLD_TICKS = 48000L;
    /** The consecutive satisfied days that earn the warm greenhouse buffer. */
    static final int WARM_STEADY_DAYS = 15;

    private static final String TAG_FORMAT = "format";
    private static final String TAG_AREA = "area";
    private static final String TAG_SUBAREAS = "subareas";
    private static final String TAG_GROW_DAY = "grow_day";
    private static final String TAG_GROW_STREAK = "grow_streak";
    private static final String TAG_FIRST_DAY = "first_day";
    private static final String TAG_FIRST_DONE = "first_done";
    private static final String TAG_ID = "id";
    private static final String TAG_CREATED_DAY = "created_day";
    private static final String TAG_WARM_STREAK = "warm_streak";
    private static final String TAG_WARM_EARNED = "warm_earned";
    private static final String TAG_WARM_HOLD = "warm_hold";
    private static final String TAG_SEED_DAY = "seed_day";
    private static final String TAG_SEED_COUNT = "seed_count";
    private static final String TAG_SHED_DAY = "shed_day";
    private static final String TAG_SHED_COUNT = "shed_count";

    static final class Area {
        long growDay;
        int growStreak;
        long firstDay = -1L;
        boolean firstDone;
    }

    static final class Subarea {
        final String id;
        long createdDay;
        int warmStreak;
        boolean warmEarned;
        long warmHold;
        long firstDay = -1L;
        boolean firstDone;
        long seedDay = -1L;
        int seedCount;
        long shedDay = -1L;
        int shedCount;

        Subarea(String id) {
            this.id = id;
        }
    }

    private final Area area = new Area();
    private final Map<String, Subarea> subareas = new LinkedHashMap<>();
    private boolean changed;

    FarmTraitState() {
    }

    static FarmTraitState load(CompoundTag tag) {
        FarmTraitState loaded = new FarmTraitState();
        Reader reader = Reader.of(tag);
        int format = reader.integer(TAG_FORMAT).orElseThrow(
            () -> new IllegalArgumentException("farm trait state has no format"));
        if (format != FORMAT) {
            throw new IllegalArgumentException("unsupported farm trait state format " + format);
        }
        reader.child(TAG_AREA).ifPresent(area -> {
            loaded.area.growDay = area.longValue(TAG_GROW_DAY).orElse(0L);
            loaded.area.growStreak = area.integer(TAG_GROW_STREAK).orElse(0);
            loaded.area.firstDay = area.longValue(TAG_FIRST_DAY).orElse(-1L);
            loaded.area.firstDone = area.flag(TAG_FIRST_DONE).orElse(false);
        });
        for (Reader entry : reader.children(TAG_SUBAREAS)) {
            String id = entry.string(TAG_ID).orElseThrow(
                () -> new IllegalArgumentException("a farm trait subarea has no id"));
            Subarea subarea = new Subarea(id);
            subarea.createdDay = entry.longValue(TAG_CREATED_DAY).orElse(0L);
            subarea.warmStreak = entry.integer(TAG_WARM_STREAK).orElse(0);
            subarea.warmEarned = entry.flag(TAG_WARM_EARNED).orElse(false);
            subarea.warmHold = entry.longValue(TAG_WARM_HOLD).orElse(0L);
            subarea.firstDay = entry.longValue(TAG_FIRST_DAY).orElse(-1L);
            subarea.firstDone = entry.flag(TAG_FIRST_DONE).orElse(false);
            subarea.seedDay = entry.longValue(TAG_SEED_DAY).orElse(-1L);
            subarea.seedCount = entry.integer(TAG_SEED_COUNT).orElse(0);
            subarea.shedDay = entry.longValue(TAG_SHED_DAY).orElse(-1L);
            subarea.shedCount = entry.integer(TAG_SHED_COUNT).orElse(0);
            loaded.subareas.put(id, subarea);
        }
        loaded.changed = false;
        return loaded;
    }

    CompoundTag save() {
        Writer writer = Writer.of();
        writer.integer(TAG_FORMAT, FORMAT);
        Writer areaWriter = writer.child(TAG_AREA);
        areaWriter.longValue(TAG_GROW_DAY, area.growDay);
        areaWriter.integer(TAG_GROW_STREAK, area.growStreak);
        areaWriter.longValue(TAG_FIRST_DAY, area.firstDay);
        areaWriter.flag(TAG_FIRST_DONE, area.firstDone);
        writer.children(TAG_SUBAREAS, subareas.values(), subarea -> {
            Writer item = Writer.of();
            item.string(TAG_ID, subarea.id);
            item.longValue(TAG_CREATED_DAY, subarea.createdDay);
            item.integer(TAG_WARM_STREAK, subarea.warmStreak);
            item.flag(TAG_WARM_EARNED, subarea.warmEarned);
            item.longValue(TAG_WARM_HOLD, subarea.warmHold);
            item.longValue(TAG_FIRST_DAY, subarea.firstDay);
            item.flag(TAG_FIRST_DONE, subarea.firstDone);
            item.longValue(TAG_SEED_DAY, subarea.seedDay);
            item.integer(TAG_SEED_COUNT, subarea.seedCount);
            item.longValue(TAG_SHED_DAY, subarea.shedDay);
            item.integer(TAG_SHED_COUNT, subarea.shedCount);
            return item.tag();
        });
        return writer.tag();
    }

    boolean changed() {
        return changed;
    }

    void clearChanged() {
        changed = false;
    }

    /** Drops the records of subareas that no longer exist; a redrawn subarea starts counting afresh. */
    void retain(Set<String> present) {
        if (subareas.keySet().removeIf(id -> !present.contains(id))) {
            changed = true;
        }
    }

    /** Records a subarea the first time it is seen, created today, and keeps existing records intact. */
    void ensureSubarea(String id, long today) {
        if (subareas.containsKey(id)) {
            return;
        }
        Subarea subarea = new Subarea(id);
        subarea.createdDay = today;
        subareas.put(id, subarea);
        changed = true;
    }

    /** How many whole game days this subarea has existed since it was first recorded. */
    int ageDays(String id, long today) {
        Subarea subarea = subareas.get(id);
        if (subarea == null) {
            return 0;
        }
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, today - subarea.createdDay));
    }

    /** The warm greenhouse reading: satisfied now, or earned and still inside the 48 game-hour buffer. */
    boolean warmSteady(String id, long now, boolean warmNow) {
        if (warmNow) {
            return true;
        }
        Subarea subarea = subareas.get(id);
        return subarea != null && subarea.warmEarned && now <= subarea.warmHold;
    }

    /**
     * Once-a-day settlement. Advances only when the game day is past the last settled day, so repeated sweeps on
     * one day change nothing. A satisfied warm greenhouse extends its buffer and its streak; breaking the streak
     * clears the earned buffer once it has expired.
     */
    void settleDay(long today, long now, boolean growingEnough, Map<String, Boolean> warmBySubarea) {
        if (today <= area.growDay) {
            return;
        }
        area.growDay = today;
        area.growStreak = growingEnough ? area.growStreak + 1 : 0;
        for (Subarea subarea : subareas.values()) {
            boolean warm = warmBySubarea.getOrDefault(subarea.id, false);
            if (warm) {
                subarea.warmStreak++;
                subarea.warmHold = now + WARM_HOLD_TICKS;
                if (subarea.warmStreak >= WARM_STEADY_DAYS) {
                    subarea.warmEarned = true;
                }
            } else {
                subarea.warmStreak = 0;
                if (subarea.warmEarned && now > subarea.warmHold) {
                    subarea.warmEarned = false;
                }
            }
        }
        changed = true;
    }

    int growStreak() {
        return area.growStreak;
    }

    /** Takes the area-wide first-harvest deposit once per game day; true when this call earned it. */
    boolean takeAreaFirst(long today) {
        if (area.firstDay == today && area.firstDone) {
            return false;
        }
        area.firstDay = today;
        area.firstDone = true;
        changed = true;
        return true;
    }

    /** Takes one subarea's first-harvest deposit once per game day; true when this call earned it. */
    boolean takeSubareaFirst(String id, long today) {
        Subarea subarea = subareas.get(id);
        if (subarea == null) {
            return false;
        }
        if (subarea.firstDay == today && subarea.firstDone) {
            return false;
        }
        subarea.firstDay = today;
        subarea.firstDone = true;
        changed = true;
        return true;
    }

    /**
     * Grants up to {@code wanted} extra seed portions for one subarea today, never more than {@code dailyCap} in the
     * same game day. Returns the portions granted.
     */
    int takeSeeds(String id, long today, int wanted, int dailyCap) {
        Subarea subarea = subareas.get(id);
        if (subarea == null || wanted <= 0 || dailyCap <= 0) {
            return 0;
        }
        if (subarea.seedDay != today) {
            subarea.seedDay = today;
            subarea.seedCount = 0;
        }
        int granted = Math.min(wanted, Math.max(0, dailyCap - subarea.seedCount));
        if (granted <= 0) {
            return 0;
        }
        subarea.seedCount += granted;
        changed = true;
        return granted;
    }

    /** How many premium seed portions a subarea's shed has yielded today, read without changing the state. */
    int shedUsed(String id, long today) {
        Subarea subarea = subareas.get(id);
        if (subarea == null || subarea.shedDay != today) {
            return 0;
        }
        return Math.max(0, subarea.shedCount);
    }

    /**
     * Grants up to {@code wanted} premium seed portions from a subarea's shed today, never more than
     * {@code dailyCap} in the same game day and resetting when the day turns. Returns the portions granted.
     */
    int takeShedSeeds(String id, long today, int wanted, int dailyCap) {
        Subarea subarea = subareas.get(id);
        if (subarea == null || wanted <= 0 || dailyCap <= 0) {
            return 0;
        }
        if (subarea.shedDay != today) {
            subarea.shedDay = today;
            subarea.shedCount = 0;
        }
        int granted = Math.min(wanted, Math.max(0, dailyCap - subarea.shedCount));
        if (granted <= 0) {
            return 0;
        }
        subarea.shedCount += granted;
        changed = true;
        return granted;
    }
}
