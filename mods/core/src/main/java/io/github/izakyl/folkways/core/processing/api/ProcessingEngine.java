package io.github.izakyl.folkways.core.processing.api;

import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.output.api.FacilityOutput;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier;
import io.github.izakyl.folkways.core.quality.api.QualityPropagation;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Advances one processing work for one facility zone. The engine is stateless: the caller keeps the active run,
 * completed count, last output and remembered output stores as persistent state. Starting a run consumes its
 * inputs and fuel from the existing storage blocks, waits for the recipe time, then settles one main output stack
 * through M21 and the quality propagation rules and delivers it to the existing storage blocks. No byproducts are
 * produced and no block or item is created.
 */
public final class ProcessingEngine {

    public enum Status {
        NO_STATION,
        NO_STORAGE,
        NO_FUEL,
        WAITING_INPUT,
        WAITING_FUEL,
        WAITING_OUTPUT,
        RUNNING,
        STARTED,
        COMPLETED
    }

    public record Outcome(Optional<ProcessingRun> active, int completed, Map<ResourceLocation, Integer> lastOutput,
            Set<BlockPos> sinks, Status status, List<ItemStack> leftovers, boolean changed) {

        public Outcome {
            Objects.requireNonNull(active, "active");
            Map<ResourceLocation, Integer> output = new LinkedHashMap<>();
            if (lastOutput != null) {
                lastOutput.forEach((item, amount) -> {
                    if (item != null && amount != null && amount > 0) {
                        output.put(item, amount);
                    }
                });
            }
            lastOutput = Collections.unmodifiableMap(output);
            Set<BlockPos> remembered = new LinkedHashSet<>();
            if (sinks != null) {
                for (BlockPos pos : sinks) {
                    if (pos != null) {
                        remembered.add(pos.immutable());
                    }
                }
            }
            sinks = Collections.unmodifiableSet(remembered);
            Objects.requireNonNull(status, "status");
            leftovers = List.copyOf(leftovers == null ? List.of() : leftovers);
        }
    }

    private ProcessingEngine() {
    }

    public static Outcome advance(ServerLevel level, UUID facility, ResourceLocation facilityType, OutputSource source,
            int grade, Set<BlockPos> cells, ProcessingWork work, Optional<ProcessingRun> active, int completed,
            Map<ResourceLocation, Integer> lastOutput, Set<BlockPos> sinks, long now) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(cells, "cells");
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(active, "active");
        if (!facilityType.equals(source.facilityType())) {
            throw new IllegalArgumentException("output source serves " + source.facilityType()
                + " but processing is for " + facilityType);
        }
        Map<ResourceLocation, Integer> previousOutput = lastOutput == null ? Map.of() : lastOutput;
        Set<BlockPos> previousSinks = sinks == null ? Set.of() : sinks;
        Set<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>> stationAndFuelTags = new LinkedHashSet<>();
        stationAndFuelTags.add(work.stationTag());
        work.fuelBlockTag().ifPresent(stationAndFuelTags::add);
        for (ProcessingWork other : ProcessingProfiles.forFacility(facilityType)) {
            stationAndFuelTags.add(other.stationTag());
            other.fuelBlockTag().ifPresent(stationAndFuelTags::add);
        }
        List<ProcessingPort> ports = new ArrayList<>();
        for (ProcessingPort candidate : ProcessingPort.findAll(level, cells)) {
            BlockState state = level.getBlockState(candidate.pos());
            boolean stationOrFuel = false;
            for (net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag : stationAndFuelTags) {
                if (state.is(tag)) {
                    stationOrFuel = true;
                    break;
                }
            }
            if (stationOrFuel) {
                continue;
            }
            ports.add(candidate);
        }
        Set<BlockPos> portPositions = new LinkedHashSet<>();
        for (ProcessingPort port : ports) {
            portPositions.add(port.pos());
        }
        Set<BlockPos> retainedSinks = new LinkedHashSet<>(previousSinks);
        retainedSinks.retainAll(portPositions);
        boolean sinksChanged = !retainedSinks.equals(previousSinks);

        int stations = 0;
        int fuelBlocks = 0;
        Set<BlockPos> inspected = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            if (cell == null) {
                continue;
            }
            inspected.add(cell.immutable());
            inspected.add(cell.above().immutable());
        }
        for (BlockPos pos : inspected) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.is(work.stationTag())) {
                stations++;
            }
            if (work.fuelBlockTag().isPresent() && state.is(work.fuelBlockTag().get())) {
                fuelBlocks++;
            }
        }
        if (stations < work.stationsMin()) {
            return paused(active, completed, previousOutput, retainedSinks, Status.NO_STATION, now, sinksChanged);
        }
        if (work.fuelBlockTag().isPresent() && fuelBlocks < work.fuelBlocksMin()) {
            return paused(active, completed, previousOutput, retainedSinks, Status.NO_FUEL, now, sinksChanged);
        }
        if (ports.size() < work.storesMin()) {
            return paused(active, completed, previousOutput, retainedSinks, Status.NO_STORAGE, now, sinksChanged);
        }

        if (active.isPresent()) {
            ProcessingRun run = active.get();
            long elapsed = Math.max(0L, now - run.lastTick());
            long target = (long) run.progressTicks() + elapsed;
            if (target < run.timeTicks()) {
                int progress = (int) Math.min(run.timeTicks() - 1L, target);
                ProcessingRun updated = run.withProgress(progress, now);
                boolean changed = sinksChanged || progress != run.progressTicks() || run.lastTick() != now;
                return new Outcome(Optional.of(updated), completed, previousOutput, retainedSinks,
                    Status.RUNNING, List.of(), changed);
            }
            return complete(level, facility, facilityType, source, grade, work, run, completed, previousOutput,
                ports, retainedSinks, now);
        }

        List<ProcessingPort> inputPorts = inputPorts(ports, retainedSinks);
        boolean inputsAvailable = false;
        boolean fuelMissing = false;
        boolean outputBlocked = false;
        for (ProcessingRecipe recipe : work.recipes()) {
            Predicate<ItemStack> filter = recipe.skipPremiumInputs()
                ? stack -> !QualityPropagation.premium(stack) : stack -> true;
            if (!inputsAvailable(inputPorts, recipe.inputs(), filter)) {
                continue;
            }
            inputsAvailable = true;
            if (recipe.fuel().isPresent() && !fuelAvailable(inputPorts, recipe.fuel().get())) {
                fuelMissing = true;
                continue;
            }
            ItemStack sample;
            if (recipe.outputItem().isPresent()) {
                sample = new ItemStack(recipe.outputItem().get(), recipe.outputCount());
            } else {
                ItemStack peek = firstMatching(inputPorts, recipe.inputs().get(0).item(), filter);
                if (peek.isEmpty()) {
                    continue;
                }
                sample = peek.copyWithCount(recipe.outputCount());
            }
            if (!canAcceptAny(ports, sample)) {
                outputBlocked = true;
                continue;
            }
            List<ItemStack> extractedInputs = new ArrayList<>();
            List<BlockPos> sources = new ArrayList<>();
            boolean extracted = extractInputs(inputPorts, recipe.inputs(), filter, extractedInputs, sources);
            List<ItemStack> extractedFuel = new ArrayList<>();
            if (extracted && recipe.fuel().isPresent()) {
                extracted = extractOne(inputPorts, recipe.fuel().get().item(), recipe.fuel().get().count(),
                    stack -> true, extractedFuel, sources);
            }
            if (!extracted) {
                List<ItemStack> rollbackLeftovers = new ArrayList<>();
                rollback(inputPorts, extractedInputs, extractedFuel, rollbackLeftovers);
                if (!rollbackLeftovers.isEmpty()) {
                    return new Outcome(Optional.empty(), completed, previousOutput, retainedSinks,
                        Status.WAITING_INPUT, rollbackLeftovers, true);
                }
                continue;
            }
            List<ItemStack> consumedUnits = new ArrayList<>();
            for (ItemStack stack : extractedInputs) {
                for (int unit = 0; unit < stack.getCount(); unit++) {
                    consumedUnits.add(stack.copyWithCount(1));
                }
            }
            boolean premiumInputs = QualityPropagation.propagates(QualityPropagation.DEFAULT_POLICY, consumedUnits);
            ItemStack template;
            if (recipe.outputItem().isPresent()) {
                template = new ItemStack(recipe.outputItem().get(), recipe.outputCount());
            } else {
                ItemStack first = extractedInputs.isEmpty() ? ItemStack.EMPTY : extractedInputs.get(0);
                if (first.isEmpty()) {
                    List<ItemStack> rollbackLeftovers = new ArrayList<>();
                    rollback(inputPorts, extractedInputs, extractedFuel, rollbackLeftovers);
                    if (!rollbackLeftovers.isEmpty()) {
                        return new Outcome(Optional.empty(), completed, previousOutput, retainedSinks,
                            Status.WAITING_INPUT, rollbackLeftovers, true);
                    }
                    continue;
                }
                template = first.copyWithCount(recipe.outputCount());
            }
            ResourceLocation outputItemId = BuiltInRegistries.ITEM.getKey(template.getItem());
            Tag savedTemplate = template.save(level.registryAccess());
            CompoundTag templateTag = savedTemplate instanceof CompoundTag compound ? compound : new CompoundTag();
            List<BlockPos> sourcePositions = new ArrayList<>();
            for (BlockPos pos : sources) {
                if (!sourcePositions.contains(pos)) {
                    sourcePositions.add(pos);
                }
            }
            ProcessingRun run = new ProcessingRun(work.id(), recipe.id(), outputItemId, recipe.outputCount(),
                templateTag, premiumInputs, recipe.premiumChanceAdd(), 0, recipe.timeTicks(), now,
                sourcePositions);
            return new Outcome(Optional.of(run), completed, previousOutput, retainedSinks, Status.STARTED,
                List.of(), true);
        }
        Status status;
        if (outputBlocked) {
            status = Status.WAITING_OUTPUT;
        } else if (inputsAvailable && fuelMissing) {
            status = Status.WAITING_FUEL;
        } else {
            status = Status.WAITING_INPUT;
        }
        return new Outcome(Optional.empty(), completed, previousOutput, retainedSinks, status, List.of(),
            sinksChanged);
    }

    private static Outcome paused(Optional<ProcessingRun> active, int completed,
            Map<ResourceLocation, Integer> lastOutput, Set<BlockPos> sinks, Status status, long now,
            boolean sinksChanged) {
        Optional<ProcessingRun> kept = active;
        boolean activeChanged = false;
        if (kept.isPresent() && kept.get().lastTick() != now) {
            kept = Optional.of(kept.get().withProgress(kept.get().progressTicks(), now));
            activeChanged = true;
        }
        return new Outcome(kept, completed, lastOutput, sinks, status, List.of(), sinksChanged || activeChanged);
    }

    private static Outcome complete(ServerLevel level, UUID facility, ResourceLocation facilityType,
            OutputSource source, int grade, ProcessingWork work, ProcessingRun run, int completed,
            Map<ResourceLocation, Integer> previousOutput, List<ProcessingPort> ports, Set<BlockPos> sinks,
            long now) {
        ItemStack template = ItemStack.parse(level.registryAccess(), run.template()).orElse(ItemStack.EMPTY);
        if (template.isEmpty() || !BuiltInRegistries.ITEM.getKey(template.getItem())
                .equals(run.outputItem())) {
            Item item = BuiltInRegistries.ITEM.getOptional(run.outputItem()).orElse(Items.AIR);
            template = new ItemStack(item, run.outputCount());
        } else {
            template.setCount(run.outputCount());
        }
        if (template.isEmpty()) {
            return new Outcome(Optional.empty(), completed, previousOutput, sinks, Status.WAITING_INPUT,
                List.of(), true);
        }
        WorkContext context = new WorkContext(facility, facilityType, Optional.empty(),
            Optional.of(work.work()), new OutputCycle(completed), Optional.empty(), Optional.empty());
        List<OutputModifier> modifiers = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE,
            context, grade);
        QualityRoll roll;
        if (run.premiumInputs()) {
            roll = QualityRoll.of(1.0D);
        } else {
            double extra = Math.max(0.0D, work.premiumChanceAdd() + run.premiumChanceAdd());
            List<PremiumChanceModifier> premiumModifiers = new ArrayList<>(FacilityEffects.premiumChanceModifiers());
            if (extra > 0.0D) {
                premiumModifiers.add(ignored -> extra);
            }
            roll = QualityRoll.forFacility(context.premiumChanceContext(), grade, premiumModifiers);
        }
        long seed = seed(facility, completed, work.id(), run.recipe());
        List<ItemStack> settled = FacilityOutput.settleProduced(source, context, modifiers, List.of(template),
            roll, RandomSource.create(seed));
        List<ProcessingPort> ordered = deliverOrder(ports, run.sources());
        Map<ResourceLocation, Integer> delivered = new LinkedHashMap<>();
        List<ItemStack> leftovers = new ArrayList<>();
        Set<BlockPos> newSinks = new LinkedHashSet<>(sinks);
        for (ItemStack stack : settled) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            ItemStack remaining = stack.copy();
            List<ProcessingPort> candidates = ordered;
            if (work.classifyOutputs() && !ordered.isEmpty()) {
                candidates = classifyOrder(ordered, run.sources(), itemId);
            }
            for (ProcessingPort port : candidates) {
                if (remaining.isEmpty()) {
                    break;
                }
                if (!port.canAccept(remaining)) {
                    continue;
                }
                int before = remaining.getCount();
                remaining = port.insert(remaining);
                if (remaining.getCount() < before) {
                    newSinks.add(port.pos());
                }
            }
            int moved = stack.getCount() - remaining.getCount();
            if (moved > 0) {
                delivered.merge(itemId, moved, Integer::sum);
            }
            if (!remaining.isEmpty()) {
                leftovers.add(remaining);
            }
        }
        return new Outcome(Optional.empty(), completed + 1, delivered, newSinks, Status.COMPLETED,
            leftovers, true);
    }

    private static long seed(UUID facility, int completed, ResourceLocation work, ResourceLocation recipe) {
        long seed = facility.getMostSignificantBits() * 1_000_003L ^ facility.getLeastSignificantBits();
        seed = seed * 31L + completed;
        seed = seed * 31L + work.hashCode();
        seed = seed * 31L + recipe.hashCode();
        return seed;
    }

    private static List<ProcessingPort> inputPorts(List<ProcessingPort> ports, Set<BlockPos> sinks) {
        List<ProcessingPort> nonSinks = new ArrayList<>();
        for (ProcessingPort port : ports) {
            if (!sinks.contains(port.pos())) {
                nonSinks.add(port);
            }
        }
        return nonSinks.isEmpty() ? ports : List.copyOf(nonSinks);
    }

    private static List<ProcessingPort> deliverOrder(List<ProcessingPort> ports, List<BlockPos> sources) {
        Set<BlockPos> sourceSet = new LinkedHashSet<>(sources);
        List<ProcessingPort> ordered = new ArrayList<>(ports.size());
        for (ProcessingPort port : ports) {
            if (!sourceSet.contains(port.pos())) {
                ordered.add(port);
            }
        }
        for (ProcessingPort port : ports) {
            if (sourceSet.contains(port.pos())) {
                ordered.add(port);
            }
        }
        return ordered;
    }

    private static List<ProcessingPort> classifyOrder(List<ProcessingPort> ordered, List<BlockPos> sources,
            ResourceLocation itemId) {
        Set<BlockPos> sourceSet = new LinkedHashSet<>(sources);
        int nonSource = 0;
        while (nonSource < ordered.size() && !sourceSet.contains(ordered.get(nonSource).pos())) {
            nonSource++;
        }
        if (nonSource < 2) {
            return ordered;
        }
        int start = Math.floorMod(itemId.hashCode(), nonSource);
        List<ProcessingPort> classified = new ArrayList<>(ordered.size());
        classified.addAll(rotate(ordered.subList(0, nonSource), start));
        classified.addAll(ordered.subList(nonSource, ordered.size()));
        return classified;
    }

    private static List<ProcessingPort> rotate(List<ProcessingPort> ports, int start) {
        if (ports.isEmpty() || start == 0) {
            return ports;
        }
        List<ProcessingPort> rotated = new ArrayList<>(ports.size());
        rotated.addAll(ports.subList(start, ports.size()));
        rotated.addAll(ports.subList(0, start));
        return rotated;
    }

    private static boolean inputsAvailable(List<ProcessingPort> ports, List<ProcessingRecipe.Input> inputs,
            Predicate<ItemStack> accept) {
        Map<ItemSpec, Integer> required = new LinkedHashMap<>();
        for (ProcessingRecipe.Input input : inputs) {
            required.merge(input.item(), input.count(), Integer::sum);
        }
        for (Map.Entry<ItemSpec, Integer> entry : required.entrySet()) {
            if (countMatching(ports, entry.getKey(), accept) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    private static boolean fuelAvailable(List<ProcessingPort> ports, ProcessingRecipe.Fuel fuel) {
        return countMatching(ports, fuel.item(), stack -> true) >= fuel.count();
    }

    private static long countMatching(List<ProcessingPort> ports, ItemSpec item, Predicate<ItemStack> accept) {
        long total = 0L;
        for (ProcessingPort port : ports) {
            total += port.count(item, accept);
        }
        return total;
    }

    private static ItemStack firstMatching(List<ProcessingPort> ports, ItemSpec item,
            Predicate<ItemStack> accept) {
        for (ProcessingPort port : ports) {
            Optional<ItemStack> peek = port.peek(item, 1, accept);
            if (peek.isPresent()) {
                return peek.get();
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean canAcceptAny(List<ProcessingPort> ports, ItemStack sample) {
        for (ProcessingPort port : ports) {
            if (port.canAccept(sample)) {
                return true;
            }
        }
        return false;
    }

    private static boolean extractInputs(List<ProcessingPort> ports, List<ProcessingRecipe.Input> inputs,
            Predicate<ItemStack> accept, List<ItemStack> extracted, List<BlockPos> sources) {
        for (ProcessingRecipe.Input input : inputs) {
            if (!extractOne(ports, input.item(), input.count(), accept, extracted, sources)) {
                return false;
            }
        }
        return true;
    }

    private static boolean extractOne(List<ProcessingPort> ports, ItemSpec item, int count,
            Predicate<ItemStack> accept, List<ItemStack> extracted, List<BlockPos> sources) {
        int remaining = count;
        for (ProcessingPort port : ports) {
            if (remaining <= 0) {
                break;
            }
            List<ItemStack> taken = port.extract(item, remaining, accept);
            for (ItemStack stack : taken) {
                if (stack.isEmpty()) {
                    continue;
                }
                extracted.add(stack);
                sources.add(port.pos());
                remaining -= stack.getCount();
            }
        }
        return remaining <= 0;
    }

    private static void rollback(List<ProcessingPort> ports, List<ItemStack> inputs, List<ItemStack> fuel,
            List<ItemStack> leftovers) {
        for (List<ItemStack> group : List.of(inputs, fuel)) {
            for (ItemStack stack : group) {
                ItemStack remaining = stack.copy();
                for (ProcessingPort port : ports) {
                    if (remaining.isEmpty()) {
                        break;
                    }
                    remaining = port.insert(remaining);
                }
                if (!remaining.isEmpty()) {
                    leftovers.add(remaining);
                }
            }
        }
    }
}
