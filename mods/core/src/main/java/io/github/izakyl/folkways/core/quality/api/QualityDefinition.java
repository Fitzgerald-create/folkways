package io.github.izakyl.folkways.core.quality.api;

import com.mojang.serialization.Codec;
import java.util.Objects;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;

/**
 * What one quality means: its display name, the food bonus it grants and whether it backs the pen guarantee.
 * Definitions are registered beside the built-in ones, so more qualities can arrive without changing items.
 */
public record QualityDefinition(QualityId id, Component name, Food food, Feed feed, Component tooltip) {

    public QualityDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(food, "food");
        Objects.requireNonNull(feed, "feed");
        Objects.requireNonNull(tooltip, "tooltip");
    }

    /** How a quality scales the hunger and saturation a food restores, and how that result is rounded. */
    public record Food(double hungerMultiplier, double saturationMultiplier, Rounding rounding) {

        public Food {
            if (!(hungerMultiplier > 0) || !Double.isFinite(hungerMultiplier)) {
                throw new IllegalArgumentException("hunger multiplier must be positive: " + hungerMultiplier);
            }
            if (!(saturationMultiplier > 0) || !Double.isFinite(saturationMultiplier)) {
                throw new IllegalArgumentException("saturation multiplier must be positive: " + saturationMultiplier);
            }
            Objects.requireNonNull(rounding, "rounding");
        }
    }

    /** How a quality behaves as feed for a pen's animals. */
    public record Feed(boolean guaranteesAnimalProduct) {
    }

    /** How a scaled food value is turned back into the whole numbers the player sees. */
    public enum Rounding implements StringRepresentable {
        CEIL("ceil");

        public static final Codec<Rounding> CODEC = StringRepresentable.fromEnum(Rounding::values);

        private final String name;

        Rounding(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}
