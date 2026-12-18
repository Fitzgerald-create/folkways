package io.github.izakyl.folkways.core.processing.api;

import java.util.List;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * One in-flight processing run, persisted with its recipe, output template, progress and input source stores. The
 * output stack keeps components through its saved template so an identity job preserves variant items.
 */
public record ProcessingRun(ResourceLocation work, ResourceLocation recipe, ResourceLocation outputItem,
        int outputCount, CompoundTag template, boolean premiumInputs, double premiumChanceAdd, int progressTicks,
        int timeTicks, long lastTick, List<BlockPos> sources) {

    public ProcessingRun {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(recipe, "recipe");
        Objects.requireNonNull(outputItem, "outputItem");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(sources, "sources");
        template = template.copy();
        sources = List.copyOf(sources);
        if (outputCount < 1 || outputCount > ProcessingRecipe.MAX_COUNT) {
            throw new IllegalArgumentException("processing run output count is out of range");
        }
        if (!Double.isFinite(premiumChanceAdd) || premiumChanceAdd < 0.0D || premiumChanceAdd > 1.0D) {
            throw new IllegalArgumentException("processing run premium chance add is out of range");
        }
        if (progressTicks < 0) {
            throw new IllegalArgumentException("processing run progress must not be negative");
        }
        if (timeTicks < 1) {
            throw new IllegalArgumentException("processing run time must be positive");
        }
    }

    public ProcessingRun withProgress(int progress, long now) {
        return new ProcessingRun(work, recipe, outputItem, outputCount, template, premiumInputs, premiumChanceAdd,
            progress, timeTicks, now, sources);
    }
}
