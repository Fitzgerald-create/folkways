package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/**
 * Chooses which seed stack a sowing consumes when a crop plan asks for premium crops first. The two crop shapes are
 * kept apart: crops whose harvested product is their seed (potatoes, carrots) spend a premium-marked product stack
 * as the seed, while crops whose seed is its own item (wheat, beetroot and the like) spend a premium-marked seed
 * stack. Only the plan's switch and the supplied goods are shared; each shape has its own identification and its
 * own choice, and each falls back to an ordinary stack when no premium-marked one is offered.
 */
final class PremiumSowing {

    private PremiumSowing() {
    }

    /**
     * Whether a crop's harvested product is the seed itself. Such crops are marked the same way the harvest already
     * tells produce from separate propagation seeds: the seed item carries the food component.
     */
    static boolean produceIsSeed(Crop crop) {
        return crop.seed().getDefaultInstance().has(DataComponents.FOOD);
    }

    /** The seed stack to sow now: premium-marked first when asked, ordinary otherwise. */
    static ItemStack choose(Crop crop, List<ItemStack> supplied, boolean preferPremium) {
        if (!preferPremium) {
            return firstOrdinary(crop, supplied);
        }
        return produceIsSeed(crop) ? chooseProduceSeed(crop, supplied) : chooseSeparateSeed(crop, supplied);
    }

    /**
     * Product-is-seed crops (potatoes, carrots): the stack consumed is a product stack standing as the seed; a
     * premium-marked product stack is taken before an ordinary one, and the ordinary one when none is premium.
     */
    private static ItemStack chooseProduceSeed(Crop crop, List<ItemStack> supplied) {
        ItemStack ordinary = ItemStack.EMPTY;
        for (ItemStack stack : supplied) {
            if (stack.isEmpty() || !stack.is(crop.seed())) {
                continue;
            }
            if (premiumMarked(stack)) {
                return stack;
            }
            if (ordinary.isEmpty()) {
                ordinary = stack;
            }
        }
        return ordinary;
    }

    /**
     * Separate-seed crops (wheat, beetroot and the like): the stack consumed is the crop's own seed item; a
     * premium-marked seed stack is taken before an ordinary one, and the ordinary one when none is premium.
     */
    private static ItemStack chooseSeparateSeed(Crop crop, List<ItemStack> supplied) {
        ItemStack ordinary = ItemStack.EMPTY;
        for (ItemStack stack : supplied) {
            if (stack.isEmpty() || !Goods.matches(stack, crop.seedSpec())) {
                continue;
            }
            if (premiumMarked(stack)) {
                return stack;
            }
            if (ordinary.isEmpty()) {
                ordinary = stack;
            }
        }
        return ordinary;
    }

    private static ItemStack firstOrdinary(Crop crop, List<ItemStack> supplied) {
        for (ItemStack stack : supplied) {
            if (!stack.isEmpty() && Goods.matches(stack, crop.seedSpec())) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * The order in which harvested stacks are tried for replanting: with premium-first on, premium-marked stacks
     * come before ordinary ones, matched by the crop's own shape (a premium product for product-is-seed crops, a
     * premium seed item for separate-seed crops). Every other stack keeps its relative order.
     */
    static List<ItemStack> replantOrder(Crop crop, List<ItemStack> taken, boolean preferPremium) {
        if (!preferPremium) {
            return taken;
        }
        boolean product = produceIsSeed(crop);
        List<ItemStack> premium = new ArrayList<>();
        List<ItemStack> ordinary = new ArrayList<>();
        for (ItemStack stack : taken) {
            boolean seedStack = !stack.isEmpty()
                && (product ? stack.is(crop.seed()) : Goods.matches(stack, crop.seedSpec()));
            if (seedStack && premiumMarked(stack)) {
                premium.add(stack);
            } else {
                ordinary.add(stack);
            }
        }
        premium.addAll(ordinary);
        return premium;
    }

    /** Whether the stack carries the built-in premium quality mark. */
    private static boolean premiumMarked(ItemStack stack) {
        return QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
    }
}
