package io.github.izakyl.folkways.core.processing.api;

import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * One data-pack processing recipe: what it consumes, optional fuel, how long it takes and its single main output.
 * An absent output item is an identity recipe that keeps the consumed item and only lets settlement adjust its count
 * or quality; an explicit output item turns the recipe into a conversion (for example raw ore into an ingot). A
 * recipe never declares byproducts.
 */
public record ProcessingRecipe(ResourceLocation id, List<Input> inputs, Optional<Fuel> fuel, int timeTicks,
        Optional<Item> outputItem, int outputCount, double premiumChanceAdd, boolean skipPremiumInputs) {

    public static final int MAX_INGREDIENTS = 8;
    public static final int MAX_COUNT = 64;
    public static final int MAX_TIME_TICKS = 1_200_000;

    /** One required input stack kind and amount. */
    public record Input(ItemSpec item, int count) {

        public Input {
            Objects.requireNonNull(item, "item");
            if (count < 1 || count > MAX_COUNT) {
                throw new IllegalArgumentException("processing input count must be between 1 and " + MAX_COUNT);
            }
        }
    }

    /** One optional fuel stack kind and amount consumed together with the inputs. */
    public record Fuel(ItemSpec item, int count) {

        public Fuel {
            Objects.requireNonNull(item, "item");
            if (count < 1 || count > MAX_COUNT) {
                throw new IllegalArgumentException("processing fuel count must be between 1 and " + MAX_COUNT);
            }
        }
    }

    public ProcessingRecipe {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(inputs, "inputs");
        inputs = List.copyOf(inputs);
        if (inputs.isEmpty() || inputs.size() > MAX_INGREDIENTS) {
            throw new IllegalArgumentException("processing recipe needs between 1 and " + MAX_INGREDIENTS + " inputs");
        }
        Objects.requireNonNull(fuel, "fuel");
        if (timeTicks < 1 || timeTicks > MAX_TIME_TICKS) {
            throw new IllegalArgumentException("processing time must be between 1 and " + MAX_TIME_TICKS + " ticks");
        }
        Objects.requireNonNull(outputItem, "outputItem");
        if (outputItem.isPresent()) {
            int stackLimit = Math.max(1, new ItemStack(outputItem.get()).getMaxStackSize());
            if (outputCount < 1 || outputCount > stackLimit) {
                throw new IllegalArgumentException("processing output count must be between 1 and " + stackLimit);
            }
        } else if (inputs.size() != 1 || inputs.get(0).count() != 1 || outputCount != 1) {
            throw new IllegalArgumentException(
                "an identity processing recipe needs one input of count 1 and output count 1");
        }
        if (!Double.isFinite(premiumChanceAdd) || premiumChanceAdd < 0.0D || premiumChanceAdd > 1.0D) {
            throw new IllegalArgumentException("processing premium chance add must be between 0 and 1");
        }
    }

    public static ProcessingRecipe identity(ResourceLocation id, ItemSpec item, int timeTicks) {
        return new ProcessingRecipe(id, List.of(new Input(item, 1)), Optional.empty(), timeTicks,
            Optional.empty(), 1, 0.0D, false);
    }
}
