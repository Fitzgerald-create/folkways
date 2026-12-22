package io.github.izakyl.folkways.core.testing;

import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import io.github.izakyl.folkways.core.schedule.api.ScheduleGate;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.vanilla.person.living.FacilityMetricMoodSettings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;

/**
 * The state a whole batch shares: the process-wide settings a test may move, the day clocks a fixture holds, and
 * the world's own day-clock rule. A batch runs its tests side by side in one world, so a test that moves any of
 * these and does not put it back is read by its neighbours as though they had been changed on purpose.
 *
 * <p>The baseline is taken on the first server tick, before any test body runs, and every batch is asked at its
 * end what differs from it. See {@code SharedStateGuard}.
 */
public final class SharedState {

    private static Snapshot baseline;

    private SharedState() {
    }

    /** Whether the baseline is still to be taken. */
    public static boolean unbegun() {
        return baseline == null;
    }

    /** Takes what the state was before any test ran. */
    public static void begin(MinecraftServer server) {
        baseline = Snapshot.of(server);
    }

    /** Every difference from the baseline, in words; empty when nothing was left behind. */
    public static List<String> leftBehind(MinecraftServer server) {
        if (baseline == null) {
            return List.of("no baseline was taken before the tests ran, so nothing could be compared");
        }
        return baseline.differences(Snapshot.of(server));
    }

    private record Snapshot(LifePreset preset, StreetCrowdSettings crowd, FacilityMetricSettings metric,
            Map<FacilityMetric, FacilityMetricMoodSettings> mood, Map<ResourceKey<Level>, Boolean> daylight,
            Set<UUID> heldClocks) {

        static Snapshot of(MinecraftServer server) {
            Map<ResourceKey<Level>, Boolean> rules = new LinkedHashMap<>();
            for (Level level : server.getAllLevels()) {
                rules.put(level.dimension(), level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT));
            }
            return new Snapshot(LifePreset.current(), StreetCrowdSettings.current(),
                FacilityMetricSettings.current(), FacilityMetricMoodSettings.current(), rules,
                ScheduleGate.forcedColonies());
        }

        List<String> differences(Snapshot now) {
            List<String> found = new ArrayList<>();
            if (preset != now.preset) {
                found.add("LifePreset.current() is " + now.preset + ", and was " + preset);
            }
            if (!crowd.equals(now.crowd)) {
                found.add("StreetCrowdSettings.current() is " + now.crowd + ", and was " + crowd);
            }
            if (!metric.equals(now.metric)) {
                found.add("FacilityMetricSettings.current() is " + now.metric + ", and was " + metric);
            }
            if (!mood.equals(now.mood)) {
                found.add("FacilityMetricMoodSettings.current() is " + now.mood + ", and was " + mood);
            }
            now.daylight.forEach((dimension, rule) -> {
                Boolean was = daylight.get(dimension);
                if (!rule.equals(was)) {
                    found.add("the doDaylightCycle rule of " + dimension.location() + " is " + rule
                        + ", and was " + was);
                }
            });
            if (!now.heldClocks.isEmpty()) {
                found.add("a day clock is still held for these colonies: " + now.heldClocks);
            }
            return found;
        }
    }
}
