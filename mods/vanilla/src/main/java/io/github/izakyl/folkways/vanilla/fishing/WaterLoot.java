package io.github.izakyl.folkways.vanilla.fishing;

import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Fishing cast loot: fish are the fishery's main output (drawn from the M21 output table) while local discoveries
 * are an ordinary extra catch that bypasses the facility's main-output effects and quality roll.
 */
final class WaterLoot {
    // Loot conditions see the actual water origin, dimension, biome and fishing rod.
    static final ResourceKey<LootTable> DISCOVERIES = ResourceKey.create(Registries.LOOT_TABLE,
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "gameplay/fishing_discoveries"));

    static boolean fish(ItemStack stack) { return stack.is(ItemTags.FISHES); }

    static List<ItemStack> discoveries(ServerLevel level, LootParams params) {
        return level.getServer().reloadableRegistries().getLootTable(DISCOVERIES).getRandomItems(params);
    }
}
