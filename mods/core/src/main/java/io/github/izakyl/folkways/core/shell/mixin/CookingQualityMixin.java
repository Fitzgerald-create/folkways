package io.github.izakyl.folkways.core.shell.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.izakyl.folkways.core.quality.api.QualityPropagation;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Carries recipe quality from the one consumed ingredient to every cooking result: the furnace, smoker and
 * campfire all assemble their result through this method, so the output stack itself carries the quality (and
 * hoppers, result slots and the recipe check all see the same stack).
 */
@Mixin(AbstractCookingRecipe.class)
abstract class CookingQualityMixin {

    @WrapMethod(method = "assemble(Lnet/minecraft/world/item/crafting/SingleRecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;")
    private ItemStack folkways$qualityPropagation(SingleRecipeInput input, HolderLookup.Provider registries,
        Operation<ItemStack> original) {
        ItemStack result = original.call(input, registries);
        return QualityPropagation.applyCooking(result, input);
    }
}
