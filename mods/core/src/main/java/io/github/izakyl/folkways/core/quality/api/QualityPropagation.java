package io.github.izakyl.folkways.core.quality.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.SingleRecipeInput;

/**
 * Resolves whether a recipe carries the premium quality from the ingredients it actually consumes to its output.
 * Matching and consumption stay with the game; this only reads the stacks that are consumed and the output that
 * was assembled, and never changes ingredients, recipes or amounts.
 */
public final class QualityPropagation {

    /** The policy every vanilla crafting and cooking station uses. */
    public static final QualityPolicy DEFAULT_POLICY = QualityPolicy.ALL_ELIGIBLE;

    private QualityPropagation() {
    }

    /** True when an item is allowed to carry a quality as an output. */
    public static boolean eligibleOutput(ItemStack output) {
        Objects.requireNonNull(output, "output");
        return !output.isEmpty()
            && (output.is(QualityTags.PREMIUM_ELIGIBLE) || output.is(QualityTags.PREMIUM_FOOD)
                || output.is(QualityTags.PREMIUM_FEED));
    }

    /**
     * True when an input item is one of the ingredients quality is read from. Third-party resolvers answer
     * first; without an answer the built-in ingredient tag decides.
     */
    public static boolean eligibleIngredient(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        return QualityInputResolvers.eligibleIngredient(stack);
    }

    /** True when a stack carries the built-in premium quality. */
    public static boolean premium(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        return QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
    }

    /**
     * The policy actually used for one recipe: a per-recipe policy asks for an explicit recipe policy, and without
     * one (or with another per-recipe value) it behaves as {@link QualityPolicy#NONE}.
     */
    public static QualityPolicy effective(QualityPolicy policy, Optional<QualityPolicy> recipePolicy) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(recipePolicy, "recipePolicy");
        if (policy != QualityPolicy.PER_RECIPE) {
            return policy;
        }
        return recipePolicy.filter(override -> override != QualityPolicy.PER_RECIPE).orElse(QualityPolicy.NONE);
    }

    /**
     * Decides from the counts of consumed input stacks. Total counts every consumed non-empty stack; eligible
     * counts those whose item is tagged as a premium ingredient; premium counts how many of the eligible stacks (or
     * of all stacks, for the all-inputs policies) carry premium.
     */
    public static boolean propagates(QualityPolicy policy, int totalInputs, int eligibleInputs,
            int premiumEligible, int premiumAll) {
        Objects.requireNonNull(policy, "policy");
        if (totalInputs < 0 || eligibleInputs < 0 || premiumEligible < 0 || premiumAll < 0
            || eligibleInputs > totalInputs || premiumEligible > eligibleInputs || premiumAll > totalInputs) {
            throw new IllegalArgumentException("invalid input counts: total=" + totalInputs + ", eligible="
                + eligibleInputs + ", premiumEligible=" + premiumEligible + ", premiumAll=" + premiumAll);
        }
        return switch (policy) {
            case ALL_ELIGIBLE -> eligibleInputs > 0 && premiumEligible == eligibleInputs;
            case ALL -> totalInputs > 0 && premiumAll == totalInputs;
            case MAJORITY -> eligibleInputs > 0 && premiumEligible * 2 > eligibleInputs;
            case ANY -> eligibleInputs > 0 && premiumEligible > 0;
            case PER_RECIPE, NONE -> false;
        };
    }

    /** Decides from the consumed stacks using the given policy and optional per-recipe policy. */
    public static boolean propagates(QualityPolicy policy, List<ItemStack> consumedInputs,
            Optional<QualityPolicy> recipePolicy) {
        Objects.requireNonNull(consumedInputs, "consumedInputs");
        QualityPolicy effective = effective(policy, recipePolicy);
        int total = 0;
        int eligible = 0;
        int premiumEligible = 0;
        int premiumAll = 0;
        for (ItemStack stack : consumedInputs) {
            Objects.requireNonNull(stack, "consumed input");
            if (stack.isEmpty()) {
                continue;
            }
            total++;
            boolean premium = premium(stack);
            if (premium) {
                premiumAll++;
            }
            if (eligibleIngredient(stack)) {
                eligible++;
                if (premium) {
                    premiumEligible++;
                }
            }
        }
        return propagates(effective, total, eligible, premiumEligible, premiumAll);
    }

    /** Decides from the consumed stacks using the given policy and no per-recipe policy. */
    public static boolean propagates(QualityPolicy policy, List<ItemStack> consumedInputs) {
        return propagates(policy, consumedInputs, Optional.empty());
    }

    /**
     * Applies quality propagation to a freshly assembled output stack and returns that same stack. An output that
     * is not eligible, or whose consumed inputs do not satisfy the policy, is left untouched.
     */
    public static ItemStack apply(ItemStack output, QualityPolicy policy, List<ItemStack> consumedInputs,
            Optional<QualityPolicy> recipePolicy) {
        Objects.requireNonNull(output, "output");
        if (!eligibleOutput(output)) {
            return output;
        }
        if (!propagates(policy, consumedInputs, recipePolicy)) {
            return output;
        }
        QualityApi.set(output, QualityDefinitions.PREMIUM_ID);
        return output;
    }

    /** Applies the default policy to an assembled output stack. */
    public static ItemStack apply(ItemStack output, QualityPolicy policy, List<ItemStack> consumedInputs) {
        return apply(output, policy, consumedInputs, Optional.empty());
    }

    /** Applies the default policy to an assembled output stack. */
    public static ItemStack apply(ItemStack output, List<ItemStack> consumedInputs) {
        return apply(output, DEFAULT_POLICY, consumedInputs);
    }

    /** The stacks a crafting grid consumes: every non-empty slot is consumed one unit by the matched recipe. */
    public static List<ItemStack> consumedCraftingInputs(CraftingInput input) {
        Objects.requireNonNull(input, "input");
        List<ItemStack> consumed = new ArrayList<>();
        for (ItemStack stack : input.items()) {
            if (!stack.isEmpty()) {
                consumed.add(stack);
            }
        }
        return List.copyOf(consumed);
    }

    /** Applies the default policy to a crafting recipe's assembled result from its grid input. */
    public static ItemStack applyCrafting(ItemStack output, CraftingInput input) {
        return apply(output, DEFAULT_POLICY, consumedCraftingInputs(input));
    }

    /** Applies a policy to a crafting recipe's assembled result from its grid input. */
    public static ItemStack applyCrafting(ItemStack output, CraftingInput input, QualityPolicy policy,
            Optional<QualityPolicy> recipePolicy) {
        return apply(output, policy, consumedCraftingInputs(input), recipePolicy);
    }

    /** Applies the default policy to a cooking recipe's assembled result from its single consumed input. */
    public static ItemStack applyCooking(ItemStack output, SingleRecipeInput input) {
        Objects.requireNonNull(input, "input");
        return apply(output, DEFAULT_POLICY, List.of(input.item()));
    }

    /** Applies a policy to a cooking recipe's assembled result from its single consumed input. */
    public static ItemStack applyCooking(ItemStack output, SingleRecipeInput input, QualityPolicy policy,
            Optional<QualityPolicy> recipePolicy) {
        Objects.requireNonNull(input, "input");
        return apply(output, policy, List.of(input.item()), recipePolicy);
    }
}
