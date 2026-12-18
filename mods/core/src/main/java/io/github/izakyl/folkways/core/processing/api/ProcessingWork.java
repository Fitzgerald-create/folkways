package io.github.izakyl.folkways.core.processing.api;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * One data-pack processing node attached to a facility type: the station and fuel blocks it needs, the storage
 * blocks it works from and into, the premium-chance add it applies and its ordered recipes. A node never creates a
 * block, block entity or item; it reuses the existing stations and storage blocks found in the facility's cells.
 */
public record ProcessingWork(ResourceLocation id, ResourceLocation facility, ResourceLocation work, String name,
        TagKey<Block> stationTag, Optional<TagKey<Block>> fuelBlockTag, int stationsMin, int fuelBlocksMin,
        int storesMin, double premiumChanceAdd, boolean classifyOutputs, List<ProcessingRecipe> recipes) {

    public static final int MAX_RECIPES = 128;

    public ProcessingWork {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(stationTag, "stationTag");
        Objects.requireNonNull(fuelBlockTag, "fuelBlockTag");
        Objects.requireNonNull(recipes, "recipes");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("processing work name must not be blank");
        }
        if (stationsMin < 0) {
            throw new IllegalArgumentException("processing stations_min must not be negative");
        }
        if (fuelBlocksMin < 0) {
            throw new IllegalArgumentException("processing fuel_blocks_min must not be negative");
        }
        if (fuelBlocksMin > 0 && fuelBlockTag.isEmpty()) {
            throw new IllegalArgumentException("processing fuel_blocks_min needs a fuel_block_tag");
        }
        if (storesMin < 1) {
            throw new IllegalArgumentException("processing stores_min must be at least 1");
        }
        if (!Double.isFinite(premiumChanceAdd) || premiumChanceAdd < 0.0D || premiumChanceAdd > 1.0D) {
            throw new IllegalArgumentException("processing premium chance add must be between 0 and 1");
        }
        recipes = List.copyOf(recipes);
        if (recipes.isEmpty() || recipes.size() > MAX_RECIPES) {
            throw new IllegalArgumentException("processing work needs between 1 and " + MAX_RECIPES + " recipes");
        }
        Set<ResourceLocation> seen = new HashSet<>();
        for (ProcessingRecipe recipe : recipes) {
            Objects.requireNonNull(recipe, "recipe");
            if (!seen.add(recipe.id())) {
                throw new IllegalArgumentException("duplicate processing recipe id " + recipe.id());
            }
        }
    }
}
