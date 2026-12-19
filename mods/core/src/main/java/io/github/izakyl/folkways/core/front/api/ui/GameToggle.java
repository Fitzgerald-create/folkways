package io.github.izakyl.folkways.core.front.api.ui;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;

/** A game-wide switch shown on the game settings page and shared by everyone in the world. */
public record GameToggle(ResourceLocation id, String labelKey, Optional<String> tooltipKey,
        BooleanSupplier read, Consumer<Boolean> write) {
    public GameToggle {
        tooltipKey = tooltipKey == null ? Optional.empty() : tooltipKey;
    }
}
