package io.github.izakyl.folkways.vanilla.cookery.testing;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import java.util.List;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Quality helpers shared by the Cookery GameTests. */
public final class QualityStacks {

    private QualityStacks() {
    }

    public static ItemStack premium(ItemStack stack) {
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        return stack;
    }

    public static boolean isPremium(ItemStack stack) {
        return QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
    }

    public static long count(SimpleContainer pack, Item item, boolean premium) {
        long total = 0;
        for (int slot = 0; slot < pack.getContainerSize(); slot++) {
            ItemStack stack = pack.getItem(slot);
            if (stack.is(item) && isPremium(stack) == premium) {
                total += stack.getCount();
            }
        }
        return total;
    }

    public static long count(List<ItemStack> stacks, Item item, boolean premium) {
        long total = 0;
        for (ItemStack stack : stacks) {
            if (stack.is(item) && isPremium(stack) == premium) {
                total += stack.getCount();
            }
        }
        return total;
    }
}
