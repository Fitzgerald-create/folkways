package io.github.izakyl.folkways.core.machine.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * Tuning read from data packs for one machine provider: whether it takes part, its automation switch, how far an
 * actuator's work area reaches and how heavily each part kind counts. No value here changes a resident's or a
 * machine's speed.
 */
public record MachineRule(ResourceLocation provider, boolean enabled, boolean automation, int workAreaReach,
                          double powerWeight, double transmissionWeight, double actuatorWeight,
                          double workAreaWeight) {

    public static final int MAX_WORK_AREA_REACH = 16;

    public MachineRule {
        Objects.requireNonNull(provider, "provider");
        if (workAreaReach < 0 || workAreaReach > MAX_WORK_AREA_REACH) {
            throw new IllegalArgumentException("work_area_reach must be between 0 and " + MAX_WORK_AREA_REACH
                + ": " + workAreaReach);
        }
        checkWeight("power", powerWeight);
        checkWeight("transmission", transmissionWeight);
        checkWeight("actuators", actuatorWeight);
        checkWeight("work_area", workAreaWeight);
    }

    public static MachineRule defaults(ResourceLocation provider) {
        return new MachineRule(provider, true, false, 1, 1.0D, 1.0D, 1.0D, 1.0D);
    }

    private static void checkWeight(String what, double weight) {
        if (!Double.isFinite(weight) || weight < 0.0D) {
            throw new IllegalArgumentException(what + " weight must be finite and not negative: " + weight);
        }
    }
}
