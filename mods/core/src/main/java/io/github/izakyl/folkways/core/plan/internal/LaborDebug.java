package io.github.izakyl.folkways.core.plan.internal;

import java.util.Map;

/** Debug-only rate limiter for labor planning diagnostics: at most one line per key per game second. */
final class LaborDebug {

    private LaborDebug() {
    }

    /** Whether a line for `key` may be written at `gameTime`, recording the game second it was written in. */
    static boolean admit(Map<String, Long> lastSecond, String key, long gameTime) {
        long second = Math.floorDiv(gameTime, 20L);
        Long logged = lastSecond.get(key);
        if (logged != null && logged == second) {
            return false;
        }
        if (lastSecond.size() > 256) {
            lastSecond.values().removeIf(at -> at < second);
        }
        lastSecond.put(key, second);
        return true;
    }
}
