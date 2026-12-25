package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityTags;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The separate-seed path (wheat, beetroot, melon, pumpkin and the rest): the crop's own seed item is not its product.
 * In the field the seed drops are explicitly kept out of the premium roll while the products settle through the usual
 * roll; sowing a premium seed plants nothing special and there is no floor here. Inside an experimental shed the
 * output is only premium-marked seed items, with no product grown and no floor.
 */
final class SeparateSeedPremium {

    private SeparateSeedPremium() {
    }

    /**
     * Field settlement for a separate-seed crop: the usual facility premium roll applies to the products, with this
     * crop's separate seeds excluded from eligibility so no premium-marked seed drops from the field.
     */
    static List<ItemStack> settleField(ServerLevel level, FarmNode.Chore chore, Crop crop, ResourceLocation work,
            List<ItemStack> produced) {
        Predicate<Item> eligible = item -> item.getDefaultInstance().is(QualityTags.PREMIUM_ELIGIBLE)
            && !isSeparateSeed(crop, item);
        Optional<String> role = chore.hasParcel() ? Optional.of(chore.parcelRole()) : Optional.empty();
        Optional<String> parcel = chore.hasParcel() ? Optional.of(chore.parcelId()) : Optional.empty();
        return FacilityOutputs.settleWithEligibility(level, FacilityOutputs.FARM, chore.facility(), chore.job().cell(),
            work, role, parcel, produced, eligible);
    }

    /** Whether an item is one of this crop's separate seeds: a seed item carrying no food component. */
    static boolean isSeparateSeed(Crop crop, Item item) {
        boolean seed = item == crop.seed()
            || crop.behavior().map(behavior -> behavior.seeds().contains(item)).orElse(false);
        return seed && !item.getDefaultInstance().has(DataComponents.FOOD);
    }

    /** Shed output for a separate-seed crop: premium-marked seed items only, one piece per granted portion. */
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

    /** Whether a stack carries the premium quality mark. Used by tests and the shed tags. */
    static boolean isPremium(ItemStack stack) {
        return QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
    }
}
