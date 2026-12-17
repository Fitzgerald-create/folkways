package io.github.izakyl.folkways.core.quality.api;

import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * The hunger and saturation a stack with a quality restores when eaten directly, scaled from the stack's
 * final effective food values. Eating and the tooltip read this same calculation, so what the tooltip
 * shows is what the player gets.
 */
public final class QualityFoodBonus {

    // Food saturation is a float; 2.4f * 1.25 lands a hair above 3. Treat values that close to a whole
    // number as that whole number instead of charging an extra point for float noise.
    private static final double WHOLE_TOLERANCE = 1e-6;

    private QualityFoodBonus() {
    }

    /** The final values the stack restores, or empty when it is ordinary or not food. */
    public static Optional<Restored> of(ItemStack stack, @Nullable LivingEntity eater) {
        Objects.requireNonNull(stack, "stack");
        Optional<QualityDefinition> definition = QualityApi.get(stack);
        if (definition.isEmpty()) {
            return Optional.empty();
        }
        FoodProperties food = stack.getFoodProperties(eater);
        if (food == null) {
            return Optional.empty();
        }
        return Optional.of(of(food, definition.get().food()));
    }

    /** Scales the given food values the way a quality says, without touching the eating behaviour. */
    public static Restored of(FoodProperties food, QualityDefinition.Food quality) {
        Objects.requireNonNull(food, "food");
        Objects.requireNonNull(quality, "quality");
        return new Restored(
            (int) rounded(food.nutrition() * quality.hungerMultiplier(), quality.rounding()),
            (float) rounded(food.saturation() * quality.saturationMultiplier(), quality.rounding()));
    }

    /**
     * The food properties to settle when this stack is eaten. Only the restored hunger and saturation are
     * scaled; always-edible, eat time, container return and effects stay exactly as the stack defines them.
     */
    public static FoodProperties adjust(ItemStack stack, FoodProperties food) {
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(food, "food");
        Optional<QualityDefinition> definition = QualityApi.get(stack);
        return definition.map(value -> adjust(food, value.food())).orElse(food);
    }

    public static FoodProperties adjust(FoodProperties food, QualityDefinition.Food quality) {
        Restored restored = of(food, quality);
        if (restored.nutrition() == food.nutrition() && restored.saturation() == food.saturation()) {
            return food;
        }
        return new FoodProperties(restored.nutrition(), restored.saturation(), food.canAlwaysEat(),
            food.eatSeconds(), food.usingConvertsTo(), food.effects());
    }

    private static double rounded(double scaled, QualityDefinition.Rounding rounding) {
        return switch (rounding) {
            case CEIL -> ceil(scaled);
        };
    }

    private static double ceil(double scaled) {
        double whole = Math.rint(scaled);
        double tolerance = WHOLE_TOLERANCE * Math.max(1.0, Math.abs(scaled));
        return Math.abs(scaled - whole) <= tolerance ? whole : Math.ceil(scaled);
    }

    /** Whole numbers the player sees: the hunger and saturation restored by eating the stack. */
    public record Restored(int nutrition, float saturation) {
    }
}
