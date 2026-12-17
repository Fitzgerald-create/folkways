package io.github.izakyl.folkways.vanilla.cookery;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityPropagation;
import io.github.izakyl.folkways.core.shell.cookery.quality.CookeryQuality;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * Carries quality from the inputs a Cookery station actually consumed to the stacks it delivers. Callers invoke
 * this once on each freshly delivered output list, after native validation succeeds and before clearing the
 * batch, so a station stack is declared at most once and never copied.
 */
public final class KitchenQuality {

    private KitchenQuality() {
    }

    /** True when an output stack may carry quality under Core tags or the Cookery adapter's output rules. */
    public static boolean eligibleOutput(ItemStack output) {
        return QualityPropagation.eligibleOutput(output) || CookeryQuality.eligibleOutput(output);
    }

    /** Whether the consumed stacks satisfy the default all_eligible policy. */
    public static boolean propagates(List<ItemStack> consumedInputs) {
        return QualityPropagation.propagates(QualityPropagation.DEFAULT_POLICY, consumedInputs);
    }

    /**
     * Declares premium quality on each eligible delivered stack when the consumed inputs propagate it. Already
     * premium stacks and ordinary non-food outputs are left untouched.
     */
    public static void propagate(List<ItemStack> outputs, List<ItemStack> consumedInputs) {
        if (outputs.isEmpty() || !propagates(consumedInputs)) {
            return;
        }
        for (ItemStack output : outputs) {
            if (!output.isEmpty() && eligibleOutput(output) && !QualityPropagation.premium(output)) {
                QualityApi.declareOutput(output, QualityDefinitions.PREMIUM_ID);
            }
        }
    }
}
