package io.github.izakyl.folkways.core.output.api;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityId;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.quality.api.QualityTally;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The settled units of one cycle. Every unit is kept separately with its item, whether it came from a high-tier
 * entry and its quality slot; grouped entries and stacks are views over that list, so a quality roll or splitting
 * stacks for delivery never changes the total.
 */
public record OutputBatch(WorkContext context, List<Unit> units) {

    public record Unit(Item item, boolean highTier, Optional<QualityId> quality) {

        public Unit {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(quality, "quality");
        }

        public Unit(Item item, boolean highTier) {
            this(item, highTier, Optional.empty());
        }
    }

    /** A run of matching units as one row of the batch. */
    public record Entry(Item item, boolean highTier, int count, Optional<QualityId> quality) {

        public Entry {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(quality, "quality");
            if (count < 1) {
                throw new IllegalArgumentException("output batch entry count must be positive");
            }
        }
    }

    private record Key(Item item, boolean highTier, Optional<QualityId> quality) {
    }

    private record StackKey(Item item, Optional<QualityId> quality) {
    }

    public OutputBatch {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(units, "units");
        units = List.copyOf(units);
    }

    public boolean isEmpty() {
        return units.isEmpty();
    }

    public int totalUnits() {
        return units.size();
    }

    /** Units grouped by item, tier and quality in first-seen order. */
    public List<Entry> entries() {
        Map<Key, Integer> tally = new LinkedHashMap<>();
        for (Unit unit : units) {
            tally.merge(new Key(unit.item(), unit.highTier(), unit.quality()), 1, Integer::sum);
        }
        List<Entry> entries = new ArrayList<>(tally.size());
        tally.forEach((key, count) -> entries.add(new Entry(key.item(), key.highTier(), count, key.quality())));
        return List.copyOf(entries);
    }

    /** Runs this batch through the quality hook; each unit's slot takes the quality the roll returns. */
    public OutputBatch roll(PremiumRoll roll, RandomSource random) {
        Objects.requireNonNull(roll, "roll");
        Objects.requireNonNull(random, "random");
        List<Unit> rolled = new ArrayList<>(units.size());
        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            Optional<QualityId> quality = roll.quality(index, unit, random);
            if (quality == null) {
                throw new IllegalStateException("premium roll returned no quality answer");
            }
            rolled.add(new Unit(unit.item(), unit.highTier(), quality));
        }
        return new OutputBatch(context, rolled);
    }

    /** Runs this batch through the per-unit quality roll; shorthand for {@code roll(PremiumRoll.of(roll), random)}. */
    public OutputBatch roll(QualityRoll roll, RandomSource random) {
        Objects.requireNonNull(roll, "roll");
        Objects.requireNonNull(random, "random");
        return roll(PremiumRoll.of(roll), random);
    }

    /** Counts ordinary and premium units in this batch; the counts add up to the batch total. */
    public QualityTally qualityTally() {
        int premium = 0;
        for (Unit unit : units) {
            if (unit.quality().isPresent()) {
                premium++;
            }
        }
        return new QualityTally(units.size() - premium, premium);
    }

    /** Stacks for delivery, grouped by item and quality and split to the item's stack size. */
    public List<ItemStack> stacks() {
        Map<StackKey, Integer> tally = new LinkedHashMap<>();
        for (Unit unit : units) {
            tally.merge(new StackKey(unit.item(), unit.quality()), 1, Integer::sum);
        }
        List<ItemStack> stacks = new ArrayList<>();
        tally.forEach((key, count) -> {
            int limit = Math.max(1, new ItemStack(key.item()).getMaxStackSize());
            int left = count;
            while (left > 0) {
                int amount = Math.min(limit, left);
                ItemStack stack = new ItemStack(key.item(), amount);
                key.quality().ifPresent(quality -> QualityApi.set(stack, quality));
                stacks.add(stack);
                left -= amount;
            }
        });
        return List.copyOf(stacks);
    }
}
