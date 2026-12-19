package io.github.izakyl.folkways.core.social.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** One preset line of a text pool; its weight is data declared by the pool registry. */
public record SocialTextEntry(String key, double weight) {

    public SocialTextEntry {
        Objects.requireNonNull(key, "key");
        if (key.isBlank()) {
            throw new IllegalArgumentException("social text entry needs a key");
        }
        if (!Double.isFinite(weight) || weight <= 0.0D) {
            throw new IllegalArgumentException("social text weight must be a positive finite number: " + weight);
        }
    }

    public ResourceLocation id() {
        return SocialTextKey.locator(key);
    }
}
