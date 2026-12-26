package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The event hints on the farm card: one line per unlocked event, saying whether it is active today, already earned
 * for good, or still building up. These are event notices, never trait rows: they carry the
 * {@code folkways.farm.card.event_*} keys, are appended after the trait rows and do not count against the panel's
 * trait row cap.
 */
final class FarmEventLines {

    private FarmEventLines() {
    }

    /**
     * What the lamp-night event reads right now: the lamps and fences counted inside the territory, the crops
     * receiving enough light at this moment, and the time of day the event waits for.
     */
    record Probe(int lamps, int fences, int litCrops, long timeOfDay, int nightAt) {
    }

    static List<Line> lines(int grade, FarmEventConfig.Settings config, FarmEventState.Zone state, long today) {
        return lines(grade, config, state, today, null);
    }

    static List<Line> lines(int grade, FarmEventConfig.Settings config, FarmEventState.Zone state, long today,
            Probe probe) {
        List<Line> lines = new ArrayList<>();
        for (String id : FarmEventConfig.EVENT_IDS) {
            if (!config.unlocked(grade, id)) {
                continue;
            }
            Component name = Component.translatable("folkways.farm.event." + id);
            boolean done = state != null && state.done.contains(id);
            if (done) {
                lines.add(Line.text(Component.translatable("folkways.farm.card.event_done", name)));
                continue;
            }
            if (state != null && state.triggeredToday(id, today)) {
                lines.add(Line.text(Component.translatable("folkways.farm.card.event_active", name,
                    Component.translatable("folkways.farm.event.today_effect"))));
                continue;
            }
            lines.add(Line.text(Component.translatable("folkways.farm.card.event_progress", name,
                detail(id, config, state, today, probe))));
            if (id.equals("C-20")) {
                lines.add(Line.text(Component.translatable("folkways.farm.card.event_hint_c20")));
            }
        }
        return lines;
    }

    private static Component detail(String id, FarmEventConfig.Settings config, FarmEventState.Zone state,
            long today, Probe probe) {
        FarmEventConfig.EventParams p = config.params(id);
        if (id.equals("C-01")) {
            if (state == null || state.dayCropCells <= 0) {
                return Component.translatable("folkways.farm.event.waiting");
            }
            int percent = (int) Math.round(100.0D * state.harvestedCells / state.dayCropCells);
            return Component.translatable("folkways.farm.event.percent", percent);
        }
        if (id.equals("C-09")) {
            if (state == null || state.firstHarvestDay < 0L) {
                return Component.translatable("folkways.farm.event.waiting");
            }
            long left = Math.max(0L, p.integer("days", 30) - (today - state.firstHarvestDay));
            return Component.translatable("folkways.farm.event.days_left", left);
        }
        if (id.equals("C-15")) {
            return Component.translatable("folkways.farm.event.next_in", nextIn(today, p.integer("period_days", 3)));
        }
        if (id.equals("C-16")) {
            return Component.translatable("folkways.farm.event.next_in",
                nextIn(today, p.integer("period_days", 14)));
        }
        if (id.equals("C-19")) {
            return Component.translatable("folkways.farm.event.next_in", nextIn(today, p.integer("period_days", 5)));
        }
        if (id.equals("C-22")) {
            return Component.translatable("folkways.farm.event.next_in", nextIn(today, p.integer("period_days", 7)));
        }
        if (id.equals("C-20") && probe != null) {
            return lampNight(p, probe);
        }
        return Component.translatable("folkways.farm.event.ready");
    }

    /**
     * The lamp-night progress: how many lamps, fences and night-lit crops the territory holds now against what the
     * event asks, and how many lamps or lit crops are still missing. It names the territory so a player knows why
     * a lamp standing just outside it is not counted.
     */
    private static Component lampNight(FarmEventConfig.EventParams p, Probe probe) {
        int lampTarget = p.integer("min_lamps", 4);
        int litTarget = p.integer("min_lit_crops", 4);
        MutableComponent text = Component.translatable("folkways.farm.event.c20_progress",
            probe.lamps(), lampTarget, probe.fences(), probe.litCrops(), litTarget);
        int lampMissing = Math.max(0, lampTarget - probe.lamps());
        if (lampMissing > 0) {
            text.append(Component.translatable("folkways.farm.event.c20_missing_lamps", lampMissing));
        }
        int litMissing = Math.max(0, litTarget - probe.litCrops());
        if (litMissing > 0) {
            text.append(Component.translatable("folkways.farm.event.c20_missing_lit", litMissing));
        }
        if (lampMissing == 0 && litMissing == 0 && probe.timeOfDay() < probe.nightAt()) {
            text.append(Component.translatable("folkways.farm.event.c20_wait_night"));
        }
        return text;
    }

    private static long nextIn(long today, int period) {
        int safe = Math.max(1, period);
        long remainder = Math.floorMod(today, safe);
        return remainder == 0L ? 0L : safe - remainder;
    }
}
