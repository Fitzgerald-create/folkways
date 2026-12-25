package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * The product-is-seed path (carrots, potatoes, sweet berries): the harvested product is the seed itself. In the field
 * none of a harvest's product enters the premium roll; a harvest sown from a premium-marked product earns the floor
 * instead, setting exactly one premium piece and keeping one ordinary whenever the batch holds two or more. Inside an
 * experimental shed the output is only premium-marked product, built without the roll or the floor.
 */
final class ProduceSeedPremium {

    private ProduceSeedPremium() {
    }

    /** Field settlement for a product-is-seed crop: count modifiers apply but nothing enters the premium roll. */
    static List<ItemStack> settleField(ServerLevel level, FarmNode.Chore chore, Crop crop, ResourceLocation work,
            List<ItemStack> produced) {
        Optional<String> role = chore.hasParcel() ? Optional.of(chore.parcelRole()) : Optional.empty();
        Optional<String> parcel = chore.hasParcel() ? Optional.of(chore.parcelId()) : Optional.empty();
        return FacilityOutputs.settleWithEligibility(level, FacilityOutputs.FARM, chore.facility(), chore.job().cell(),
            work, role, parcel, produced, item -> false);
    }

    /**
     * The floor for a premium-sown product-is-seed batch: with a total of two or more pieces, one piece is made
     * premium when none is, and one premium piece is made ordinary when every piece is premium. A batch of one or zero
     * is left as it stands; 0 != P != N is already satisfied. Quantity is preserved by splitting stacks by component.
     */
    static List<ItemStack> applyFloor(Crop crop, List<ItemStack> settled) {
        int total = 0;
        int premium = 0;
        for (ItemStack stack : settled) {
            if (stack.isEmpty() || !stack.is(crop.seed())) {
                continue;
            }
            total += stack.getCount();
            if (isPremium(stack)) {
                premium += stack.getCount();
            }
        }
        if (total <= 1 || (premium > 0 && premium < total)) {
            return settled;
        }
        boolean setPremium = premium == 0;
        List<ItemStack> out = new ArrayList<>(settled.size() + 1);
        boolean adjusted = false;
        for (ItemStack stack : settled) {
            if (adjusted || stack.isEmpty() || !stack.is(crop.seed()) || isPremium(stack) == setPremium) {
                out.add(stack);
                continue;
            }
            adjusted = true;
            ItemStack one = stack.copyWithCount(1);
            if (setPremium) {
                QualityApi.set(one, QualityDefinitions.PREMIUM_ID);
            } else {
                QualityApi.clear(one);
            }
            if (stack.getCount() > 1) {
                out.add(stack.copyWithCount(stack.getCount() - 1));
            }
            out.add(one);
        }
        return List.copyOf(out);
    }

    /** Shed output for a product-is-seed crop: premium-marked product only, one piece per granted portion. */
    static List<ItemStack> shedOutput(Crop crop, int portions) {
        List<ItemStack> out = new ArrayList<>();
        int limit = Math.max(1, new ItemStack(crop.seed()).getMaxStackSize());
        int left = Math.max(0, portions);
        while (left > 0) {
            int count = Math.min(left, limit);
            ItemStack stack = new ItemStack(crop.seed(), count);
            QualityApi.declarePremiumOutput(stack);
            out.add(stack);
            left -= count;
        }
        return List.copyOf(out);
    }

    private static boolean isPremium(ItemStack stack) {
        return QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
    }
}
