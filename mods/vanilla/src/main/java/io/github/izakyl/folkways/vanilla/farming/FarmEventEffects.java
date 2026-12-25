package io.github.izakyl.folkways.vanilla.farming;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The farm events' active bonuses as the farm presence publishes them: the day's temporary mood, scenery, main
 * output, premium chance and work-time reduction, plus the permanent scenery and output of one-time milestones.
 * Effect consumers (mood, output settlement, premium chance, work ticks and the unified SCENERY source) read here,
 * so an event never has to register a trait, a chain or a card row of the trait kind. A facility with no published
 * events (or an unknown id) reads zero everywhere.
 */
public final class FarmEventEffects {

    /** The active bonuses of one farm: mood points, scenery points, output factor, premium chance, work reduction. */
    public record Active(double mood, double scenery, double output, double premium, double workReduction) {

        public static final Active NONE = new Active(0.0D, 0.0D, 0.0D, 0.0D, 0.0D);

        public Active {
            mood = finite(mood);
            scenery = finite(scenery);
            output = finite(output);
            premium = finite(premium);
            workReduction = finite(workReduction);
        }

        private static double finite(double value) {
            return Double.isFinite(value) ? value : 0.0D;
        }
    }

    private static final Map<UUID, Active> ACTIVE = new ConcurrentHashMap<>();

    private FarmEventEffects() {
    }

    public static void publish(UUID facility, Active active) {
        if (facility == null) {
            return;
        }
        if (active == null || active.equals(Active.NONE)) {
            ACTIVE.remove(facility);
        } else {
            ACTIVE.put(facility, active);
        }
    }

    public static void remove(UUID facility) {
        if (facility != null) {
            ACTIVE.remove(facility);
        }
    }

    public static void retain(Collection<UUID> present) {
        ACTIVE.keySet().retainAll(present);
    }

    public static void clear() {
        ACTIVE.clear();
    }

    public static Active get(UUID facility) {
        if (facility == null) {
            return Active.NONE;
        }
        Active found = ACTIVE.get(facility);
        return found == null ? Active.NONE : found;
    }

    public static double mood(UUID facility) {
        return get(facility).mood();
    }

    public static double scenery(UUID facility) {
        return get(facility).scenery();
    }

    public static double output(UUID facility) {
        return get(facility).output();
    }

    public static double premium(UUID facility) {
        return get(facility).premium();
    }

    public static double workReduction(UUID facility) {
        return get(facility).workReduction();
    }
}
