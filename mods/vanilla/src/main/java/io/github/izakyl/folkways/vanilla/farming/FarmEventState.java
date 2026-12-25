package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/**
 * The colony's persisted farm-event state, kept under the farm's {@code events} keep. It holds, per farm zone, the
 * first-harvest day, the one-time events already earned, each repeatable event's last trigger day, the day's
 * harvest progress, the day's temporary bonuses (mood, scenery, output, premium chance, work reduction), the
 * permanent bonuses of one-time events, the next day's queued effects and the pending celebration day. It is
 * independent of the trait store, so events never enter the trait chains or the trait panel row cap.
 */
final class FarmEventState {

    static final int FORMAT = 1;

    private static final String TAG_FORMAT = "format";
    private static final String TAG_ZONES = "zones";
    private static final String TAG_ZONE = "zone";
    private static final String TAG_FIRST_HARVEST = "first_harvest_day";
    private static final String TAG_DONE = "done";
    private static final String TAG_LAST_TRIGGERS = "last_triggers";
    private static final String TAG_EVENT = "event";
    private static final String TAG_DAY = "day";
    private static final String TAG_HARVEST_DAY = "harvest_day";
    private static final String TAG_HARVESTED = "harvested_cells";
    private static final String TAG_DAY_CROPS = "day_crop_cells";
    private static final String TAG_EFFECT_DAY = "effect_day";
    private static final String TAG_MOOD = "mood_today";
    private static final String TAG_SCENERY = "scenery_today";
    private static final String TAG_OUTPUT = "output_today";
    private static final String TAG_PREMIUM = "premium_today";
    private static final String TAG_WORK = "work_today";
    private static final String TAG_PERM_SCENERY = "permanent_scenery";
    private static final String TAG_PERM_OUTPUT = "permanent_output";
    private static final String TAG_NEXT_DAY = "next_day";
    private static final String TAG_NEXT_MOOD = "next_mood";
    private static final String TAG_NEXT_OUTPUT = "next_output";
    private static final String TAG_NEXT_WORK = "next_work";
    private static final String TAG_NEXT_BONEMEAL = "next_bonemeal";
    private static final String TAG_PENDING_C21 = "pending_c21_day";

    static final class Zone {
        final UUID id;
        long firstHarvestDay = -1L;
        final Set<String> done = new LinkedHashSet<>();
        final Map<String, Long> lastTriggerDay = new LinkedHashMap<>();
        long harvestDay = -1L;
        int harvestedCells;
        int dayCropCells;
        long effectDay = -1L;
        double moodToday;
        double sceneryToday;
        double outputToday;
        double premiumToday;
        double workToday;
        double permanentScenery;
        double permanentOutput;
        long nextDay = -1L;
        double nextMood;
        double nextOutput;
        double nextWork;
        int nextBonemeal;
        long pendingC21Day = -1L;
        boolean dirty;

        Zone(UUID id) {
            this.id = id;
        }

        void touch() {
            dirty = true;
        }

        /**
         * Starts a new game day when the day differs from the last settled one: clears the day's temporary bonuses
         * and harvest counters, applies any queued next-day bonuses and reports that the day rolled over.
         */
        boolean beginDay(long today) {
            if (effectDay == today) {
                return false;
            }
            effectDay = today;
            moodToday = 0.0D;
            sceneryToday = 0.0D;
            outputToday = 0.0D;
            premiumToday = 0.0D;
            workToday = 0.0D;
            harvestDay = today;
            harvestedCells = 0;
            dayCropCells = 0;
            if (nextDay >= 0L && today >= nextDay) {
                moodToday += nextMood;
                outputToday += nextOutput;
                workToday += nextWork;
                nextMood = 0.0D;
                nextOutput = 0.0D;
                nextWork = 0.0D;
                nextDay = -1L;
            }
            touch();
            return true;
        }

        void trigger(String eventId, long today) {
            lastTriggerDay.put(eventId, today);
            touch();
        }

        boolean triggeredToday(String eventId, long today) {
            Long last = lastTriggerDay.get(eventId);
            return last != null && last == today;
        }
    }

    private final Map<UUID, Zone> zones = new LinkedHashMap<>();

    FarmEventState() {
    }

    static FarmEventState load(CompoundTag tag) {
        FarmEventState loaded = new FarmEventState();
        Reader reader = Reader.of(tag);
        int format = reader.integer(TAG_FORMAT).orElseThrow(
            () -> new IllegalArgumentException("farm event state has no format"));
        if (format != FORMAT) {
            throw new IllegalArgumentException("unsupported farm event state format " + format);
        }
        for (Reader entry : reader.children(TAG_ZONES)) {
            UUID id = entry.uuid(TAG_ZONE).orElseThrow(
                () -> new IllegalArgumentException("a farm event zone has no id"));
            Zone zone = loaded.zone(id, 0L);
            zone.firstHarvestDay = entry.longValue(TAG_FIRST_HARVEST).orElse(-1L);
            entry.string(TAG_DONE).filter(text -> !text.isBlank()).ifPresent(text -> {
                for (String done : text.split(",")) {
                    zone.done.add(done);
                }
            });
            for (Reader trigger : entry.children(TAG_LAST_TRIGGERS)) {
                String eventId = trigger.string(TAG_EVENT).orElse(null);
                if (eventId != null) {
                    zone.lastTriggerDay.put(eventId, trigger.longValue(TAG_DAY).orElse(-1L));
                }
            }
            zone.harvestDay = entry.longValue(TAG_HARVEST_DAY).orElse(-1L);
            zone.harvestedCells = entry.integer(TAG_HARVESTED).orElse(0);
            zone.dayCropCells = entry.integer(TAG_DAY_CROPS).orElse(0);
            zone.effectDay = entry.longValue(TAG_EFFECT_DAY).orElse(-1L);
            zone.moodToday = entry.doubleValue(TAG_MOOD).orElse(0.0D);
            zone.sceneryToday = entry.doubleValue(TAG_SCENERY).orElse(0.0D);
            zone.outputToday = entry.doubleValue(TAG_OUTPUT).orElse(0.0D);
            zone.premiumToday = entry.doubleValue(TAG_PREMIUM).orElse(0.0D);
            zone.workToday = entry.doubleValue(TAG_WORK).orElse(0.0D);
            zone.permanentScenery = entry.doubleValue(TAG_PERM_SCENERY).orElse(0.0D);
            zone.permanentOutput = entry.doubleValue(TAG_PERM_OUTPUT).orElse(0.0D);
            zone.nextDay = entry.longValue(TAG_NEXT_DAY).orElse(-1L);
            zone.nextMood = entry.doubleValue(TAG_NEXT_MOOD).orElse(0.0D);
            zone.nextOutput = entry.doubleValue(TAG_NEXT_OUTPUT).orElse(0.0D);
            zone.nextWork = entry.doubleValue(TAG_NEXT_WORK).orElse(0.0D);
            zone.nextBonemeal = entry.integer(TAG_NEXT_BONEMEAL).orElse(0);
            zone.pendingC21Day = entry.longValue(TAG_PENDING_C21).orElse(-1L);
            zone.dirty = false;
        }
        return loaded;
    }

    CompoundTag save() {
        Writer writer = Writer.of();
        writer.integer(TAG_FORMAT, FORMAT);
        writer.children(TAG_ZONES, zones.values(), zone -> {
            Writer item = Writer.of();
            item.uuid(TAG_ZONE, zone.id);
            item.longValue(TAG_FIRST_HARVEST, zone.firstHarvestDay);
            item.string(TAG_DONE, String.join(",", zone.done));
            item.children(TAG_LAST_TRIGGERS, zone.lastTriggerDay.entrySet(), entry -> {
                Writer trigger = Writer.of();
                trigger.string(TAG_EVENT, entry.getKey());
                trigger.longValue(TAG_DAY, entry.getValue());
                return trigger.tag();
            });
            item.longValue(TAG_HARVEST_DAY, zone.harvestDay);
            item.integer(TAG_HARVESTED, zone.harvestedCells);
            item.integer(TAG_DAY_CROPS, zone.dayCropCells);
            item.longValue(TAG_EFFECT_DAY, zone.effectDay);
            item.doubleValue(TAG_MOOD, zone.moodToday);
            item.doubleValue(TAG_SCENERY, zone.sceneryToday);
            item.doubleValue(TAG_OUTPUT, zone.outputToday);
            item.doubleValue(TAG_PREMIUM, zone.premiumToday);
            item.doubleValue(TAG_WORK, zone.workToday);
            item.doubleValue(TAG_PERM_SCENERY, zone.permanentScenery);
            item.doubleValue(TAG_PERM_OUTPUT, zone.permanentOutput);
            item.longValue(TAG_NEXT_DAY, zone.nextDay);
            item.doubleValue(TAG_NEXT_MOOD, zone.nextMood);
            item.doubleValue(TAG_NEXT_OUTPUT, zone.nextOutput);
            item.doubleValue(TAG_NEXT_WORK, zone.nextWork);
            item.integer(TAG_NEXT_BONEMEAL, zone.nextBonemeal);
            item.longValue(TAG_PENDING_C21, zone.pendingC21Day);
            return item.tag();
        });
        return writer.tag();
    }

    Zone zone(UUID id) {
        Zone zone = zones.get(id);
        if (zone == null) {
            zone = new Zone(id);
            zone.dirty = true;
            zones.put(id, zone);
        }
        return zone;
    }

    Zone zone(UUID id, long today) {
        return zone(id);
    }

    Zone get(UUID id) {
        return zones.get(id);
    }

    boolean changed() {
        for (Zone zone : zones.values()) {
            if (zone.dirty) {
                return true;
            }
        }
        return false;
    }

    void clearChanged() {
        for (Zone zone : zones.values()) {
            zone.dirty = false;
        }
    }

    void retain(Set<UUID> present) {
        zones.keySet().removeIf(id -> !present.contains(id));
    }
}
