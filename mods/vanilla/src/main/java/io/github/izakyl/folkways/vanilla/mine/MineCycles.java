package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** The persisted per-zone production state: next cycle time, completed cycles and the most recent output. */
final class MineCycles {

    static final int FORMAT = 1;

    record Cycle(long nextAt, int count, long lastAt, int lastUnits, Map<ResourceLocation, Integer> lastOutput) {

        Cycle {
            Map<ResourceLocation, Integer> ordered = new LinkedHashMap<>();
            if (lastOutput != null) {
                lastOutput.forEach((item, amount) -> {
                    if (item != null && amount != null && amount > 0) {
                        ordered.put(item, amount);
                    }
                });
            }
            lastOutput = Collections.unmodifiableMap(ordered);
        }

        static Cycle empty() {
            return new Cycle(0L, 0, -1L, 0, Map.of());
        }
    }

    private final Map<UUID, Cycle> cycles = new LinkedHashMap<>();
    private boolean changed;

    Cycle of(UUID zone) {
        return cycles.getOrDefault(zone, Cycle.empty());
    }

    void set(UUID zone, Cycle cycle) {
        cycles.put(zone, cycle);
        changed = true;
    }

    void retain(Collection<UUID> present) {
        if (cycles.keySet().removeIf(zone -> !present.contains(zone))) {
            changed = true;
        }
    }

    boolean changed() {
        return changed;
    }

    void clearChanged() {
        changed = false;
    }

    CompoundTag save() {
        ListTag zones = new ListTag();
        cycles.forEach((zone, cycle) -> {
            ListTag output = new ListTag();
            cycle.lastOutput().forEach((item, amount) -> output.add(Writer.of()
                .id("item", item).integer("count", amount).tag()));
            zones.add(Writer.of().uuid("zone", zone).longValue("next", cycle.nextAt())
                .integer("cycles", cycle.count()).longValue("last_at", cycle.lastAt())
                .integer("last_units", cycle.lastUnits()).blob("last_output", tagOf(output)).tag());
        });
        return Writer.of().integer("format", FORMAT).blob("zones", tagOf(zones)).tag();
    }

    private static CompoundTag tagOf(ListTag zones) {
        CompoundTag wrapper = new CompoundTag();
        wrapper.put("list", zones);
        return wrapper;
    }

    static MineCycles load(CompoundTag tag) {
        MineCycles loaded = new MineCycles();
        if (tag == null) {
            return loaded;
        }
        Reader root = Reader.of(tag);
        if (root.integer("format").orElse(FORMAT) > FORMAT) {
            return loaded;
        }
        Optional<CompoundTag> zonesTag = root.blob("zones");
        if (zonesTag.isEmpty()) {
            return loaded;
        }
        ListTag zones = zonesTag.get().getList("list", Tag.TAG_COMPOUND);
        for (int index = 0; index < zones.size(); index++) {
            Reader entry = Reader.of(zones.getCompound(index));
            Optional<UUID> zone = entry.uuid("zone");
            if (zone.isEmpty()) {
                continue;
            }
            Map<ResourceLocation, Integer> output = new LinkedHashMap<>();
            entry.blob("last_output").ifPresent(blob -> {
                ListTag items = blob.getList("list", Tag.TAG_COMPOUND);
                for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
                    Reader item = Reader.of(items.getCompound(itemIndex));
                    Optional<ResourceLocation> id = item.id("item");
                    int count = item.integer("count").orElse(0);
                    if (id.isPresent() && count > 0) {
                        output.put(id.get(), count);
                    }
                }
            });
            loaded.cycles.put(zone.get(), new Cycle(entry.longValue("next").orElse(0L),
                Math.max(0, entry.integer("cycles").orElse(0)), entry.longValue("last_at").orElse(-1L),
                Math.max(0, entry.integer("last_units").orElse(0)), output));
        }
        loaded.changed = false;
        return loaded;
    }
}
