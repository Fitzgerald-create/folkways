package io.github.izakyl.folkways.core.output.api;

import java.util.List;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * A facility's main output table. Each cycle makes {@code rolls} weighted draws: a draw yields a high-tier entry
 * when the high-tier chance succeeds, otherwise an ordinary entry, and the chosen entry gives a count inside its
 * range. Only listed entries are ever produced, so a settlement has no byproducts.
 */
public record OutputProfile(ResourceLocation id, int rolls, double highTierChance, List<Entry> entries) {

    public static final int MAX_ROLLS = 64;
    public static final int MAX_ENTRIES = 64;
    public static final int MAX_COUNT = 65_536;

    public record Entry(Item item, int weight, int minCount, int maxCount, boolean highTier) {

        public Entry {
            Objects.requireNonNull(item, "item");
            if (weight < 1) {
                throw new IllegalArgumentException("output entry weight must be positive: " + weight);
            }
            if (minCount < 0 || maxCount < minCount || maxCount > MAX_COUNT) {
                throw new IllegalArgumentException(
                    "output entry count must satisfy 0 <= min <= max <= " + MAX_COUNT);
            }
        }

        public Entry(Item item, int weight, int count, boolean highTier) {
            this(item, weight, count, count, highTier);
        }
    }

    public OutputProfile {
        Objects.requireNonNull(id, "id");
        if (rolls < 1 || rolls > MAX_ROLLS) {
            throw new IllegalArgumentException("output profile rolls must be between 1 and " + MAX_ROLLS);
        }
        if (!(highTierChance >= 0.0D && highTierChance <= 1.0D)) {
            throw new IllegalArgumentException("high-tier chance must be between 0 and 1: " + highTierChance);
        }
        Objects.requireNonNull(entries, "entries");
        if (entries.isEmpty() || entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("output profile needs between 1 and " + MAX_ENTRIES + " entries");
        }
        entries = List.copyOf(entries);
    }
}
