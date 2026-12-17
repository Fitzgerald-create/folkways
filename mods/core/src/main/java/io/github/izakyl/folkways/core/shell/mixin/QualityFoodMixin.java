package io.github.izakyl.folkways.core.shell.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.izakyl.folkways.core.quality.api.QualityFoodBonus;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Settles a quality's direct-eating bonus once, where the game itself applies food to a player, using the
 * food values the stack resolves to at that moment. The server keeps the result; clients are synced by the game.
 */
@Mixin(Player.class)
abstract class QualityFoodMixin {

    @WrapMethod(method = "eat(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/food/FoodProperties;)Lnet/minecraft/world/item/ItemStack;")
    private ItemStack folkways$qualityFoodBonus(Level level, ItemStack stack, FoodProperties food,
        Operation<ItemStack> original) {
        if (level.isClientSide) {
            return original.call(level, stack, food);
        }
        return original.call(level, stack, QualityFoodBonus.adjust(stack, food));
    }
}
