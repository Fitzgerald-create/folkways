package io.github.izakyl.folkways.core.shell.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.izakyl.folkways.core.quality.api.QualityPropagation;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Carries recipe quality to the result shown in the player's crafting grids (the crafting table and the inventory
 * grid), before the result is stored or sent to the client, so every way of taking the result gets the same stack.
 */
@Mixin(CraftingMenu.class)
abstract class CraftingQualityMixin {

    @WrapOperation(method = "slotChangedCraftingGrid", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack folkways$qualityPropagation(CraftingRecipe recipe, RecipeInput input,
        HolderLookup.Provider registries, Operation<ItemStack> original) {
        ItemStack result = original.call(recipe, input, registries);
        return input instanceof CraftingInput crafting
            ? QualityPropagation.applyCrafting(result, crafting)
            : result;
    }
}
