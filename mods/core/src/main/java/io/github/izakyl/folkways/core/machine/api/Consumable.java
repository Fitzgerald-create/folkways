package io.github.izakyl.folkways.core.machine.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** One consumable a machine holds, read without drawing from it: its kind, current amount and capacity. */
public record Consumable(ResourceLocation id, double amount, double capacity) {

    public Consumable {
        Objects.requireNonNull(id, "id");
        if (!Double.isFinite(amount) || amount < 0.0D) {
            throw new IllegalArgumentException("a consumable amount must be finite and not negative: " + amount);
        }
        if (!Double.isFinite(capacity) || capacity < 0.0D) {
            throw new IllegalArgumentException("a consumable capacity must be finite and not negative: " + capacity);
        }
    }

    public boolean empty() {
        return amount <= 0.0D;
    }

    /** The filled share of the capacity, or zero when nothing can be held. */
    public double fraction() {
        return capacity <= 0.0D ? 0.0D : Math.min(1.0D, amount / capacity);
    }

    public String translationKey() {
        return "folkways.machine.consumable." + id.getNamespace() + "." + id.getPath();
    }
}
