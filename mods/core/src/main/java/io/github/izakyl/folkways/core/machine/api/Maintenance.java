package io.github.izakyl.folkways.core.machine.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** One maintenance reading a machine reports: its kind, current condition against its maximum and whether it is due. */
public record Maintenance(ResourceLocation id, double condition, double maximum, boolean due) {

    public Maintenance {
        Objects.requireNonNull(id, "id");
        if (!Double.isFinite(condition) || condition < 0.0D) {
            throw new IllegalArgumentException("a maintenance condition must be finite and not negative: " + condition);
        }
        if (!Double.isFinite(maximum) || maximum < 0.0D) {
            throw new IllegalArgumentException("a maintenance maximum must be finite and not negative: " + maximum);
        }
    }

    /** The remaining share of the condition, or zero when nothing is tracked. */
    public double fraction() {
        return maximum <= 0.0D ? 0.0D : Math.min(1.0D, condition / maximum);
    }

    public String translationKey() {
        return "folkways.machine.maintenance." + id.getNamespace() + "." + id.getPath();
    }
}
