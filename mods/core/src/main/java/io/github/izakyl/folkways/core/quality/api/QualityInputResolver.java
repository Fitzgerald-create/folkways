package io.github.izakyl.folkways.core.quality.api;

import java.util.Optional;
import net.minecraft.world.item.ItemStack;

/**
 * Extension point for third-party processors that know which of their recipe inputs are food ingredients. A
 * resolver only answers for the stacks it owns: returning empty leaves the decision to later resolvers and then
 * the built-in ingredient tag. Returning true marks the stack as an eligible ingredient; returning false
 * explicitly excludes it even if a tag would accept it.
 */
@FunctionalInterface
public interface QualityInputResolver {

    /**
     * Decides whether the stack is an ingredient quality can be read from, or empty when this resolver does not
     * recognize it. The stack is only read, never changed.
     */
    Optional<Boolean> eligibleIngredient(ItemStack stack);
}
