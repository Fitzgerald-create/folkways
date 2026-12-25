package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * The event hints on the farm card: one line per unlocked event, saying whether it is active today, already earned
 * for good, or still building up. These are event notices, never trait rows: they carry the
 * {@code folkways.farm.card.event_*} keys, are appended after the trait rows and do not count against the panel's
 * trait row cap.
 */
final class FarmEventLines {

    private FarmEventLines() {
    }

    static List<Line> lines(int grade, FarmEventConfig.Settings config, FarmEventState.Zone state, long today) {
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
                detail(id, config, state, today))));
        }
        return lines;
    }

    private static Component detail(String id, FarmEventConfig.Settings config, FarmEventState.Zone state,
            long today) {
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
        return Component.translatable("folkways.farm.event.ready");
    }

    private static long nextIn(long today, int period) {
        int safe = Math.max(1, period);
        long remainder = Math.floorMod(today, safe);
        return remainder == 0L ? 0L : safe - remainder;
    }
}
