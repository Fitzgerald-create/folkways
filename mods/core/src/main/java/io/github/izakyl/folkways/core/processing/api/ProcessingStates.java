package io.github.izakyl.folkways.core.processing.api;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * Persisted processing state for one facility's zones: each work's active run, completed count, last delivered output
 * and remembered output storage positions. Format 1 is the only format; future formats load as empty state.
 */
public final class ProcessingStates {

    public static final int FORMAT = 1;

    public record Entry(Optional<ProcessingRun> active, int completed, Map<ResourceLocation, Integer> lastOutput,
            Set<BlockPos> sinks) {

        public Entry {
            Objects.requireNonNull(active, "active");
            if (completed < 0) {
                completed = 0;
            }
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
        }

        public static Entry empty() {
            return new Entry(Optional.empty(), 0, Map.of(), Set.of());
        }
    }

    private final Map<UUID, Map<ResourceLocation, Entry>> zones = new LinkedHashMap<>();
    private boolean changed;

    public Entry of(UUID zone, ResourceLocation work) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(work, "work");
        Map<ResourceLocation, Entry> works = zones.get(zone);
        return works == null ? Entry.empty() : works.getOrDefault(work, Entry.empty());
    }

    public void set(UUID zone, ResourceLocation work, Entry entry) {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(entry, "entry");
        Map<ResourceLocation, Entry> works = zones.computeIfAbsent(zone, key -> new LinkedHashMap<>());
        Entry previous = works.get(work);
        if (entry.equals(previous)) {
            return;
        }
        if (entry.equals(Entry.empty())) {
            works.remove(work);
            if (works.isEmpty()) {
                zones.remove(zone);
            }
        } else {
            works.put(work, entry);
        }
        changed = true;
    }

    public void retain(Collection<UUID> present) {
        Objects.requireNonNull(present, "present");
        if (zones.keySet().removeIf(zone -> !present.contains(zone))) {
            changed = true;
        }
    }

    public boolean changed() {
        return changed;
    }

    public void clearChanged() {
        changed = false;
    }

    public CompoundTag save() {
        List<UUID> orderedZones = new ArrayList<>(zones.keySet());
        orderedZones.sort(Comparator.comparing(UUID::toString));
        List<CompoundTag> zoneTags = new ArrayList<>(orderedZones.size());
        for (UUID zone : orderedZones) {
            Map<ResourceLocation, Entry> works = zones.get(zone);
            List<ResourceLocation> orderedWorks = new ArrayList<>(works.keySet());
            orderedWorks.sort(Comparator.comparing(ResourceLocation::toString));
            List<CompoundTag> workTags = new ArrayList<>(orderedWorks.size());
            for (ResourceLocation work : orderedWorks) {
                workTags.add(saveEntry(work, works.get(work)));
            }
            zoneTags.add(Writer.of().uuid("zone", zone).children("works", workTags, tag -> tag).tag());
        }
        return Writer.of().integer("format", FORMAT).children("zones", zoneTags, tag -> tag).tag();
    }

    private static CompoundTag saveEntry(ResourceLocation work, Entry entry) {
        Writer writer = Writer.of().id("work", work).integer("completed", entry.completed());
        entry.active().ifPresent(run -> writer.blob("active", saveRun(run)));
        List<Map.Entry<ResourceLocation, Integer>> output = new ArrayList<>(entry.lastOutput().entrySet());
        output.sort(Comparator.comparing((Map.Entry<ResourceLocation, Integer> entryItem) ->
            entryItem.getKey().toString()));
        writer.children("last_output", output,
            item -> Writer.of().id("item", item.getKey()).integer("count", item.getValue()).tag());
        List<BlockPos> sinks = new ArrayList<>(entry.sinks());
        sinks.sort(Comparator.comparingInt((BlockPos pos) -> pos.getY())
            .thenComparingInt(pos -> pos.getX()).thenComparingInt(pos -> pos.getZ()));
        writer.children("sinks", sinks, pos -> Writer.of().blockPos("pos", pos).tag());
        return writer.tag();
    }

    private static CompoundTag saveRun(ProcessingRun run) {
        Writer writer = Writer.of().id("work", run.work()).id("recipe", run.recipe())
            .id("output_item", run.outputItem()).integer("output_count", run.outputCount())
            .blob("template", run.template()).flag("premium_inputs", run.premiumInputs())
            .doubleValue("premium_add", run.premiumChanceAdd())
            .integer("progress", run.progressTicks()).integer("time", run.timeTicks())
            .longValue("last_tick", run.lastTick());
        writer.children("sources", run.sources(), pos -> Writer.of().blockPos("pos", pos).tag());
        return writer.tag();
    }

    public static ProcessingStates load(CompoundTag tag) {
        ProcessingStates loaded = new ProcessingStates();
        if (tag == null) {
            return loaded;
        }
        Reader root = Reader.of(tag);
        if (root.integer("format").orElse(FORMAT) > FORMAT) {
            return loaded;
        }
        for (Reader zone : root.children("zones")) {
            Optional<UUID> zoneId = zone.uuid("zone");
            if (zoneId.isEmpty()) {
                continue;
            }
            Map<ResourceLocation, Entry> works = new LinkedHashMap<>();
            for (Reader work : zone.children("works")) {
                Optional<ResourceLocation> workId = work.id("work");
                if (workId.isEmpty()) {
                    continue;
                }
                Optional<ProcessingRun> active = work.blob("active").flatMap(ProcessingStates::loadRun);
                Map<ResourceLocation, Integer> output = new LinkedHashMap<>();
                for (Reader item : work.children("last_output")) {
                    Optional<ResourceLocation> itemId = item.id("item");
                    int count = item.integer("count").orElse(0);
                    if (itemId.isPresent() && count > 0) {
                        output.put(itemId.get(), count);
                    }
                }
                Set<BlockPos> sinks = new LinkedHashSet<>();
                for (Reader sink : work.children("sinks")) {
                    sink.blockPos("pos").ifPresent(pos -> sinks.add(pos.immutable()));
                }
                works.put(workId.get(), new Entry(active, Math.max(0, work.integer("completed").orElse(0)),
                    output, sinks));
            }
            if (!works.isEmpty()) {
                loaded.zones.put(zoneId.get(), works);
            }
        }
        loaded.changed = false;
        return loaded;
    }

    private static Optional<ProcessingRun> loadRun(CompoundTag tag) {
        Reader reader = Reader.of(tag);
        Optional<ResourceLocation> work = reader.id("work");
        Optional<ResourceLocation> recipe = reader.id("recipe");
        Optional<ResourceLocation> outputItem = reader.id("output_item");
        Optional<CompoundTag> template = reader.blob("template");
        if (work.isEmpty() || recipe.isEmpty() || outputItem.isEmpty() || template.isEmpty()) {
            return Optional.empty();
        }
        List<BlockPos> sources = new ArrayList<>();
        for (Reader source : reader.children("sources")) {
            source.blockPos("pos").ifPresent(pos -> sources.add(pos.immutable()));
        }
        try {
            return Optional.of(new ProcessingRun(work.get(), recipe.get(), outputItem.get(),
                reader.integer("output_count").orElse(1), template.get(),
                reader.flag("premium_inputs").orElse(false),
                reader.doubleValue("premium_add").orElse(0.0D),
                Math.max(0, reader.integer("progress").orElse(0)),
                Math.max(1, reader.integer("time").orElse(1)),
                reader.longValue("last_tick").orElse(0L), sources));
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
    }
}
