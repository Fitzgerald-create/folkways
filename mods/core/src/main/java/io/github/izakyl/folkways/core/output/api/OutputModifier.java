package io.github.izakyl.folkways.core.output.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * One change to a settlement's numbers: entry count, entry weight or the high-tier chance. A source names what gave
 * it and a scope limits which contexts and entries it reaches. Matching adds are summed, multipliers multiplied in
 * and caps lower the result, which is then held to the floor and the target's ceiling.
 */
public record OutputModifier(ResourceLocation source, Target target, Operation operation, double value, Scope scope) {

    public enum Target {
        COUNT,
        WEIGHT,
        HIGH_TIER_CHANCE
    }

    public enum Operation {
        ADD,
        MULTIPLY,
        CAP
    }

    /** Which settlements and entries a modifier reaches; an absent field matches everything of that kind. */
    public record Scope(Optional<ResourceLocation> facilityType, Optional<ResourceLocation> area,
            Optional<ResourceLocation> work, Optional<Item> item) {

        public static final Scope ALL =
            new Scope(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        public Scope {
            Objects.requireNonNull(facilityType, "facilityType");
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(work, "work");
            Objects.requireNonNull(item, "item");
        }

        public static Scope facility(ResourceLocation facilityType) {
            return new Scope(Optional.of(Objects.requireNonNull(facilityType, "facilityType")),
                Optional.empty(), Optional.empty(), Optional.empty());
        }

        public static Scope area(ResourceLocation area) {
            return new Scope(Optional.empty(), Optional.of(Objects.requireNonNull(area, "area")),
                Optional.empty(), Optional.empty());
        }

        public static Scope work(ResourceLocation work) {
            return new Scope(Optional.empty(), Optional.empty(),
                Optional.of(Objects.requireNonNull(work, "work")), Optional.empty());
        }

        public static Scope item(Item item) {
            return new Scope(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(Objects.requireNonNull(item, "item")));
        }

        public boolean covers(WorkContext context) {
            return covers(context, null);
        }

        public boolean covers(WorkContext context, OutputProfile.Entry entry) {
            Objects.requireNonNull(context, "context");
            return facilityType.map(type -> type.equals(context.facilityType())).orElse(true)
                && area.map(id -> context.area().filter(id::equals).isPresent()).orElse(true)
                && work.map(id -> context.work().filter(id::equals).isPresent()).orElse(true)
                && item.map(wanted -> entry != null && wanted.equals(entry.item())).orElse(true);
        }
    }

    public OutputModifier {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(operation, "operation");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("output modifier value must be finite");
        }
        if (operation != Operation.ADD && value < 0.0D) {
            throw new IllegalArgumentException("output modifier " + operation + " must not be negative");
        }
        scope = scope == null ? Scope.ALL : scope;
    }

    public static OutputModifier add(ResourceLocation source, Target target, double value, Scope scope) {
        return new OutputModifier(source, target, Operation.ADD, value, scope);
    }

    public static OutputModifier multiply(ResourceLocation source, Target target, double value, Scope scope) {
        return new OutputModifier(source, target, Operation.MULTIPLY, value, scope);
    }

    public static OutputModifier cap(ResourceLocation source, Target target, double value, Scope scope) {
        return new OutputModifier(source, target, Operation.CAP, value, scope);
    }

    /**
     * Adjusts a base value with every matching modifier: adds are summed, multipliers multiplied in, then caps
     * lower the ceiling. The result stays between {@code floor} and {@code ceiling}.
     */
    public static double apply(Target target, double base, List<OutputModifier> modifiers, WorkContext context,
            OutputProfile.Entry entry, double floor, double ceiling) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(modifiers, "modifiers");
        Objects.requireNonNull(context, "context");
        if (ceiling < floor) {
            throw new IllegalArgumentException("ceiling " + ceiling + " is below floor " + floor);
        }
        double added = 0.0D;
        double factor = 1.0D;
        double limit = ceiling;
        for (OutputModifier modifier : modifiers) {
            if (modifier.target() != target || !modifier.scope().covers(context, entry)) {
                continue;
            }
            switch (modifier.operation()) {
                case ADD -> added += modifier.value();
                case MULTIPLY -> factor *= modifier.value();
                case CAP -> limit = Math.min(limit, modifier.value());
            }
        }
        double adjusted = (base + added) * factor;
        return Math.max(floor, Math.min(limit, adjusted));
    }
}
