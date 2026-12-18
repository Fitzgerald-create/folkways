package io.github.izakyl.folkways.core.machine.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The read-only answer to what a facility's machines can do and how they are doing: the works they can complete,
 * power and capacity, consumables and maintenance. Reading it never changes the world, an inventory or a machine.
 */
public record MachineStatus(Set<MachineWork> capabilities, double power, double powerCapacity,
                            List<Consumable> consumables, List<Maintenance> maintenance) {

    public MachineStatus {
        Objects.requireNonNull(capabilities, "capabilities");
        capabilities = Collections.unmodifiableSet(new LinkedHashSet<>(capabilities));
        if (!Double.isFinite(power) || power < 0.0D) {
            throw new IllegalArgumentException("machine power must be finite and not negative: " + power);
        }
        if (!Double.isFinite(powerCapacity) || powerCapacity < 0.0D) {
            throw new IllegalArgumentException("machine power capacity must be finite and not negative: "
                + powerCapacity);
        }
        Objects.requireNonNull(consumables, "consumables");
        consumables = List.copyOf(consumables);
        Objects.requireNonNull(maintenance, "maintenance");
        maintenance = List.copyOf(maintenance);
    }

    public static MachineStatus empty() {
        return new MachineStatus(Set.of(), 0.0D, 0.0D, List.of(), List.of());
    }

    public boolean powered() {
        return power > 0.0D;
    }

    public boolean maintenanceDue() {
        return maintenance.stream().anyMatch(Maintenance::due);
    }

    /** Adds another machine status: works union, power and capacity sum, consumables and maintenance join. */
    public MachineStatus plus(MachineStatus other) {
        Objects.requireNonNull(other, "other");
        Set<MachineWork> works = new LinkedHashSet<>(capabilities);
        works.addAll(other.capabilities);
        List<Consumable> held = new ArrayList<>(consumables);
        held.addAll(other.consumables);
        List<Maintenance> upkeep = new ArrayList<>(maintenance);
        upkeep.addAll(other.maintenance);
        return new MachineStatus(works, power + other.power, powerCapacity + other.powerCapacity, held, upkeep);
    }

    /** Adds capabilities reported by a work query to the status. */
    public MachineStatus withCapabilities(Collection<MachineWork> next) {
        Objects.requireNonNull(next, "next");
        Set<MachineWork> works = new LinkedHashSet<>(capabilities);
        works.addAll(next);
        return new MachineStatus(works, power, powerCapacity, consumables, maintenance);
    }
}
