package io.github.izakyl.folkways.core.output.api;

import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityId;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * The read and settlement service for facility main output: resolves a source's profile, settles one cycle with its
 * modifiers and deterministic random source, and hands the settled batch into a container. Nothing touches the
 * world until {@link #deliver} is called.
 */
public final class FacilityOutput {

    /** How many units reached the container, and the stacks it could not take. */
    public record Delivery(int units, List<ItemStack> leftovers) {

        public Delivery {
            if (units < 0) {
                throw new IllegalArgumentException("delivered units must not be negative");
            }
            leftovers = List.copyOf(Objects.requireNonNull(leftovers, "leftovers"));
        }

        public boolean complete() {
            return leftovers.isEmpty();
        }
    }

    private FacilityOutput() {
    }

    /** Settles the source's profile for this context, or empty when the source has no main output now. */
    public static Optional<OutputBatch> settle(OutputSource source, WorkContext context,
            List<OutputModifier> modifiers, RandomSource random) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(modifiers, "modifiers");
        Objects.requireNonNull(random, "random");
        if (!source.facilityType().equals(context.facilityType())) {
            throw new IllegalArgumentException("output source serves " + source.facilityType()
                + " but the context is for " + context.facilityType());
        }
        return source.profile(context)
            .map(id -> settle(OutputProfiles.required(id), context, modifiers, random));
    }

    /**
     * Settles one cycle of the profile: entry weights and the high-tier chance are adjusted first, then each roll
     * draws its entry and count in a fixed order (high-tier roll, weighted pick, count), and count modifiers adjust
     * the drawn count. The batch has no quality yet; apply a {@link PremiumRoll} before delivery.
     */
    public static OutputBatch settle(OutputProfile profile, WorkContext context,
            List<OutputModifier> modifiers, RandomSource random) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(modifiers, "modifiers");
        Objects.requireNonNull(random, "random");
        List<OutputProfile.Entry> ordinary = new ArrayList<>();
        List<OutputProfile.Entry> highTier = new ArrayList<>();
        List<Double> ordinaryWeights = new ArrayList<>();
        List<Double> highTierWeights = new ArrayList<>();
        for (OutputProfile.Entry entry : profile.entries()) {
            double weight = OutputModifier.apply(OutputModifier.Target.WEIGHT, entry.weight(), modifiers, context,
                entry, 0.0D, Double.MAX_VALUE);
            if (!(weight > 0.0D)) {
                continue;
            }
            if (entry.highTier()) {
                highTier.add(entry);
                highTierWeights.add(weight);
            } else {
                ordinary.add(entry);
                ordinaryWeights.add(weight);
            }
        }
        double chance = OutputModifier.apply(OutputModifier.Target.HIGH_TIER_CHANCE, profile.highTierChance(),
            modifiers, context, null, 0.0D, 1.0D);
        List<OutputBatch.Unit> units = new ArrayList<>();
        for (int roll = 0; roll < profile.rolls(); roll++) {
            boolean wantsHighTier = random.nextDouble() < chance;
            List<OutputProfile.Entry> pool = wantsHighTier ? highTier : ordinary;
            List<Double> weights = wantsHighTier ? highTierWeights : ordinaryWeights;
            if (pool.isEmpty()) {
                pool = wantsHighTier ? ordinary : highTier;
                weights = wantsHighTier ? ordinaryWeights : highTierWeights;
            }
            OutputProfile.Entry chosen = pick(pool, weights, random);
            if (chosen == null) {
                continue;
            }
            int drawn = random.nextIntBetweenInclusive(chosen.minCount(), chosen.maxCount());
            double adjusted = OutputModifier.apply(OutputModifier.Target.COUNT, drawn, modifiers, context, chosen,
                0.0D, OutputProfile.MAX_COUNT);
            int count = (int) Math.round(adjusted);
            for (int unit = 0; unit < count; unit++) {
                units.add(new OutputBatch.Unit(chosen.item(), chosen.highTier()));
            }
        }
        return new OutputBatch(context, units);
    }

    /**
     * Settles main output that a facility's own native work already produced as item stacks (a harvest, an animal
     * product, a catch). Each produced stack is one materialized entry: count modifiers adjust its count, then every
     * unit is rolled separately through the quality roll, and the settled units come back as stacks split by quality
     * and stack size. Components on a produced stack are copied onto its settled pieces, so variant items keep them.
     * Weight and high-tier chance modifiers do not apply to materialized stacks. With no modifiers, a 0% roll returns
     * the same entries, counts and components.
     */
    public static List<ItemStack> settleProduced(OutputSource source, WorkContext context,
            List<OutputModifier> modifiers, List<ItemStack> produced, QualityRoll roll, RandomSource random) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(modifiers, "modifiers");
        Objects.requireNonNull(produced, "produced");
        Objects.requireNonNull(roll, "roll");
        Objects.requireNonNull(random, "random");
        if (!source.facilityType().equals(context.facilityType())) {
            throw new IllegalArgumentException("output source serves " + source.facilityType()
                + " but the context is for " + context.facilityType());
        }
        List<Piece> pieces = new ArrayList<>(produced.size());
        List<OutputBatch.Unit> units = new ArrayList<>();
        for (ItemStack stack : produced) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            OutputProfile.Entry entry = new OutputProfile.Entry(stack.getItem(), 1, stack.getCount(),
                stack.getCount(), false);
            double adjusted = OutputModifier.apply(OutputModifier.Target.COUNT, stack.getCount(), modifiers,
                context, entry, 0.0D, OutputProfile.MAX_COUNT);
            int count = (int) Math.round(adjusted);
            if (count <= 0) {
                continue;
            }
            pieces.add(new Piece(stack, units.size(), count));
            for (int unit = 0; unit < count; unit++) {
                units.add(new OutputBatch.Unit(stack.getItem(), false));
            }
        }
        OutputBatch rolled = new OutputBatch(context, units).roll(roll, random);
        List<ItemStack> settled = new ArrayList<>();
        for (Piece piece : pieces) {
            Map<Optional<QualityId>, Integer> tally = new LinkedHashMap<>();
            for (int index = piece.start(); index < piece.start() + piece.count(); index++) {
                tally.merge(rolled.units().get(index).quality(), 1, Integer::sum);
            }
            int limit = Math.max(1, piece.template().getMaxStackSize());
            tally.forEach((quality, count) -> {
                int left = count;
                while (left > 0) {
                    int amount = Math.min(limit, left);
                    ItemStack stack = piece.template().copyWithCount(amount);
                    if (quality.isPresent()) {
                        QualityApi.set(stack, quality.get());
                    } else {
                        QualityApi.clear(stack);
                    }
                    settled.add(stack);
                    left -= amount;
                }
            });
        }
        return List.copyOf(settled);
    }

    // One produced stack and the stretch of settled units it became; the template keeps its components.
    private record Piece(ItemStack template, int start, int count) {
    }

    private static OutputProfile.Entry pick(List<OutputProfile.Entry> pool, List<Double> weights,
            RandomSource random) {
        if (pool.isEmpty()) {
            return null;
        }
        double total = 0.0D;
        for (double weight : weights) {
            total += weight;
        }
        if (!(total > 0.0D)) {
            return null;
        }
        double pick = random.nextDouble() * total;
        OutputProfile.Entry chosen = pool.get(pool.size() - 1);
        for (int index = 0; index < pool.size(); index++) {
            pick -= weights.get(index);
            if (pick < 0.0D) {
                chosen = pool.get(index);
                break;
            }
        }
        return chosen;
    }

    /** Hands the batch's stacks into the container at the given position, reporting what it could not place. */
    public static Delivery deliver(ServerLevel level, BlockPos at, OutputBatch batch) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(batch, "batch");
        Optional<Container> container = Containers.at(level, at);
        if (container.isEmpty()) {
            return new Delivery(0, batch.stacks());
        }
        return deliver(container.get(), batch);
    }

    /** Hands the batch's stacks into the container, reporting what it could not place. */
    public static Delivery deliver(Container into, OutputBatch batch) {
        Objects.requireNonNull(into, "into");
        Objects.requireNonNull(batch, "batch");
        List<ItemStack> leftovers = new ArrayList<>();
        int delivered = 0;
        for (ItemStack stack : batch.stacks()) {
            int offered = stack.getCount();
            ItemStack left = Containers.insert(into, stack);
            delivered += offered - left.getCount();
            if (!left.isEmpty()) {
                leftovers.add(left);
            }
        }
        return new Delivery(delivered, leftovers);
    }
}
