package io.github.izakyl.folkways.vanilla.processing;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.processing.api.ProcessingEngine;
import io.github.izakyl.folkways.core.processing.api.ProcessingProfiles;
import io.github.izakyl.folkways.core.processing.api.ProcessingRun;
import io.github.izakyl.folkways.core.processing.api.ProcessingStates;
import io.github.izakyl.folkways.core.processing.api.ProcessingWork;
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
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Binds the core processing engine to one facility's colony presence: keeps the persisted processing state, runs
 * every processing work serving the facility type for each zone, drops output that no storage could take at the
 * zone center, and renders one card line per work. No block, block entity, container or item is created here.
 */
public final class FacilityProcessing {

    private static final String TAG_PROCESSING = "processing";

    public record WorkSummary(ResourceLocation work, ResourceLocation activity, String nameKey,
            ProcessingEngine.Status status, int completed, int progress, int timeTicks,
            Optional<ResourceLocation> activeRecipe, int activeCount, Map<ResourceLocation, Integer> lastOutput) {

        public WorkSummary {
            Objects.requireNonNull(work, "work");
            Objects.requireNonNull(activity, "activity");
            Objects.requireNonNull(nameKey, "nameKey");
            Objects.requireNonNull(status, "status");
            activeRecipe = activeRecipe == null ? Optional.empty() : activeRecipe;
            Map<ResourceLocation, Integer> output = new LinkedHashMap<>();
            if (lastOutput != null) {
                lastOutput.forEach((item, amount) -> {
                    if (item != null && amount != null && amount > 0) {
                        output.put(item, amount);
                    }
                });
            }
            lastOutput = Collections.unmodifiableMap(output);
        }
    }

    private final ResourceLocation facilityType;
    private final ProcessingStates states;
    private final Map<UUID, Map<ResourceLocation, WorkSummary>> summaries = new LinkedHashMap<>();

    public FacilityProcessing(Colony colony, ResourceLocation keepId, ResourceLocation facilityType) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(keepId, "keepId");
        this.facilityType = Objects.requireNonNull(facilityType, "facilityType");
        Reader kept = Reader.of(colony.kept(keepId));
        this.states = kept.blob(TAG_PROCESSING).map(ProcessingStates::load)
            .orElseGet(ProcessingStates::new);
    }

    /** Advances every processing work serving the facility for one zone. */
    public void advance(ServerLevel level, UUID zone, Set<BlockPos> cells, int grade, OutputSource source) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(cells, "cells");
        Objects.requireNonNull(source, "source");
        List<ProcessingWork> works = ProcessingProfiles.forFacility(facilityType);
        if (works.isEmpty()) {
            summaries.remove(zone);
            return;
        }
        Set<BlockPos> zoneSinks = new LinkedHashSet<>();
        for (ProcessingWork work : works) {
            zoneSinks.addAll(states.of(zone, work.id()).sinks());
        }
        long now = level.getGameTime();
        Map<ResourceLocation, WorkSummary> zoneSummaries = new LinkedHashMap<>();
        for (ProcessingWork work : works) {
            ProcessingStates.Entry entry = states.of(zone, work.id());
            ProcessingEngine.Outcome outcome = ProcessingEngine.advance(level, zone, facilityType, source, grade,
                cells, work, entry.active(), entry.completed(), entry.lastOutput(), zoneSinks, now);
            if (outcome.changed() || !outcome.sinks().equals(entry.sinks())) {
                states.set(zone, work.id(), new ProcessingStates.Entry(outcome.active(), outcome.completed(),
                    outcome.lastOutput(), outcome.sinks()));
            }
            zoneSinks.clear();
            zoneSinks.addAll(outcome.sinks());
            if (!outcome.leftovers().isEmpty()) {
                drop(level, cells, outcome.leftovers());
            }
            int progress = outcome.active().map(ProcessingRun::progressTicks).orElse(0);
            int time = outcome.active().map(ProcessingRun::timeTicks).orElse(0);
            Optional<ResourceLocation> activeRecipe = outcome.active().map(ProcessingRun::recipe);
            int activeCount = outcome.active().map(ProcessingRun::outputCount).orElse(0);
            zoneSummaries.put(work.id(), new WorkSummary(work.id(), work.work(), work.name(), outcome.status(),
                outcome.completed(), progress, time, activeRecipe, activeCount, outcome.lastOutput()));
        }
        for (ProcessingWork work : works) {
            ProcessingStates.Entry entry = states.of(zone, work.id());
            if (!entry.sinks().equals(zoneSinks)) {
                states.set(zone, work.id(), new ProcessingStates.Entry(entry.active(), entry.completed(),
                    entry.lastOutput(), zoneSinks));
            }
        }
        summaries.put(zone, Collections.unmodifiableMap(new LinkedHashMap<>(zoneSummaries)));
    }

    /** Drops state and summaries for zones that are no longer present. */
    public void retain(Set<UUID> present) {
        Objects.requireNonNull(present, "present");
        states.retain(present);
        summaries.keySet().removeIf(zone -> !present.contains(zone));
    }

    public Optional<WorkSummary> summary(UUID zone, ResourceLocation work) {
        Map<ResourceLocation, WorkSummary> found = summaries.get(zone);
        return found == null ? Optional.empty() : Optional.ofNullable(found.get(work));
    }

    public Map<ResourceLocation, WorkSummary> summaries(UUID zone) {
        return summaries.getOrDefault(zone, Map.of());
    }

    /** Card lines for all processing works of the zone, ordered by work id. */
    public List<Line> lines(UUID zone) {
        Map<ResourceLocation, WorkSummary> found = summaries.get(zone);
        if (found == null || found.isEmpty()) {
            return List.of();
        }
        List<WorkSummary> ordered = new ArrayList<>(found.values());
        ordered.sort((left, right) -> left.work().toString().compareTo(right.work().toString()));
        List<Line> lines = new ArrayList<>(ordered.size());
        for (WorkSummary summary : ordered) {
            lines.add(Line.text(line(summary)));
        }
        return List.copyOf(lines);
    }

    private static Component line(WorkSummary summary) {
        Component name = Component.translatable(summary.nameKey());
        return switch (summary.status()) {
            case RUNNING -> Component.translatable("folkways.processing.card.running", name,
                summary.progress(), summary.timeTicks());
            case STARTED -> Component.translatable("folkways.processing.card.started", name);
            case COMPLETED -> Component.translatable("folkways.processing.card.completed", name,
                summary.completed());
            case WAITING_FUEL -> Component.translatable("folkways.processing.card.waiting_fuel", name);
            case WAITING_OUTPUT -> Component.translatable("folkways.processing.card.waiting_output", name);
            case NO_STATION -> Component.translatable("folkways.processing.card.no_station", name);
            case NO_STORAGE -> Component.translatable("folkways.processing.card.no_storage", name);
            case NO_FUEL -> Component.translatable("folkways.processing.card.no_fuel", name);
            case WAITING_INPUT -> Component.translatable("folkways.processing.card.waiting_input", name);
        };
    }

    public boolean changed() {
        return states.changed();
    }

    public void clearChanged() {
        states.clearChanged();
    }

    public net.minecraft.nbt.CompoundTag save() {
        return states.save();
    }

    private static void drop(ServerLevel level, Set<BlockPos> cells, List<ItemStack> leftovers) {
        if (leftovers.isEmpty()) {
            return;
        }
        Vec3 center = center(cells);
        for (ItemStack stack : leftovers) {
            if (stack.isEmpty()) {
                continue;
            }
            ItemEntity item = new ItemEntity(level, center.x, center.y, center.z, stack);
            item.setDefaultPickUpDelay();
            level.addFreshEntity(item);
        }
    }

    private static Vec3 center(Set<BlockPos> cells) {
        if (cells.isEmpty()) {
            return Vec3.ZERO;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        return new Vec3((minX + maxX + 1) / 2.0D, (minY + maxY + 1) / 2.0D, (minZ + maxZ + 1) / 2.0D);
    }
}
