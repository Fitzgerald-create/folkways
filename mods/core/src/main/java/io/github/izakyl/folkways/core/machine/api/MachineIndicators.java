package io.github.izakyl.folkways.core.machine.api;

import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The machine indicators a facility reports for its building profile: power, transmission, actuators and work area.
 * Adapters weigh their parts, so vanilla base mechanisms count less than a full machine system.
 */
public record MachineIndicators(double power, double transmission, double actuators, double workArea) {

    public static final String METRIC_POWER = "machine_power";
    public static final String METRIC_TRANSMISSION = "machine_transmission";
    public static final String METRIC_ACTUATORS = "machine_actuators";
    public static final String METRIC_WORK_AREA = "machine_work_area";

    public static final MachineIndicators ZERO = new MachineIndicators(0.0D, 0.0D, 0.0D, 0.0D);

    public MachineIndicators {
        if (!Double.isFinite(power) || power < 0.0D) {
            throw new IllegalArgumentException("machine power indicator must be finite and not negative: " + power);
        }
        if (!Double.isFinite(transmission) || transmission < 0.0D) {
            throw new IllegalArgumentException("machine transmission indicator must be finite and not negative: "
                + transmission);
        }
        if (!Double.isFinite(actuators) || actuators < 0.0D) {
            throw new IllegalArgumentException("machine actuator indicator must be finite and not negative: "
                + actuators);
        }
        if (!Double.isFinite(workArea) || workArea < 0.0D) {
            throw new IllegalArgumentException("machine work area indicator must be finite and not negative: "
                + workArea);
        }
    }

    public MachineIndicators plus(MachineIndicators other) {
        return new MachineIndicators(power + other.power, transmission + other.transmission,
            actuators + other.actuators, workArea + other.workArea);
    }

    public Map<String, Double> asMap() {
        Map<String, Double> values = new LinkedHashMap<>();
        values.put(METRIC_POWER, power);
        values.put(METRIC_TRANSMISSION, transmission);
        values.put(METRIC_ACTUATORS, actuators);
        values.put(METRIC_WORK_AREA, workArea);
        return values;
    }

    /** The building metrics snapshot these indicators produce, ready for a mine style profile. */
    public BuildingMetrics toMetrics(int samples) {
        return BuildingMetrics.builder()
            .metric(METRIC_POWER, power, samples)
            .metric(METRIC_TRANSMISSION, transmission, samples)
            .metric(METRIC_ACTUATORS, actuators, samples)
            .metric(METRIC_WORK_AREA, workArea, samples)
            .build();
    }
}
