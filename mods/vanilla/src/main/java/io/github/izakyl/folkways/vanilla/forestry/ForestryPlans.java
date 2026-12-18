package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * The colony's forestry state: the one-time legacy sapling-farm migration record and the felled sites waiting for
 * renewal. No tree ages, survival rates or trunk diameters are kept here or anywhere else.
 */
final class ForestryPlans {

    static final int FORMAT = 4;
    private static final String TAG_FORMAT = "format";
    private static final String TAG_MIGRATION = "migration";
    private static final String TAG_DONE = "done";
    private static final String TAG_NOTIFIED = "notified";
    private static final String TAG_AT = "at";
    private static final String TAG_ZONES = "zones";
    private static final String TAG_ZONE = "zone";
    private static final String TAG_DIMENSION = "dimension";
    private static final String TAG_SPECIES = "species";
    private static final String TAG_CELLS = "cells";
    private static final String TAG_PARCELS = "parcels";
    private static final String TAG_FELLED = "felled";
    private static final String TAG_CELL = "cell";
    private static final String TAG_STAND_PLANS = "stand_plans";
    private static final String TAG_PLAN = "plan";
    private static final String TAG_EXCLUSIONS = "exclusions";
    private static final String TAG_RETAINED = "retained";
    private static final String TAG_SELECTED = "selected";
    private static final String TAG_CONFIGURED = "configured_plans";

    record Migrated(UUID zone, ResourceLocation dimension, ResourceLocation species, int cells, int parcels) {
    }

    private record FelledKey(UUID zone, BlockPos cell) {
    }

    private boolean migrationDone;
    private boolean notified;
    private long migratedAt = Long.MIN_VALUE;
    private final Map<UUID, Migrated> migrated = new LinkedHashMap<>();
    private final Set<FelledKey> felled = new LinkedHashSet<>();
    private final Map<UUID, StandPlan> standPlans = new LinkedHashMap<>();
    private final Map<UUID, Set<BlockPos>> exclusions = new LinkedHashMap<>();
    private final Map<UUID, Set<BlockPos>> retained = new LinkedHashMap<>();
    private final Map<UUID, Set<BlockPos>> selected = new LinkedHashMap<>();
    private final Set<UUID> configuredPlans = new LinkedHashSet<>();
    private boolean changed;

    ForestryPlans() {
    }

    static ForestryPlans load(CompoundTag tag) {
        ForestryPlans loaded = new ForestryPlans();
        Reader reader = Reader.of(tag);
        int format = reader.integer(TAG_FORMAT).orElseThrow(
            () -> new IllegalArgumentException("forestry plan store has no format"));
        if (format != FORMAT) {
            throw new IllegalArgumentException("unsupported forestry plan store format " + format);
        }
        reader.child(TAG_MIGRATION).ifPresent(migration -> {
            loaded.migrationDone = migration.flag(TAG_DONE).orElse(false);
            loaded.notified = migration.flag(TAG_NOTIFIED).orElse(false);
            loaded.migratedAt = migration.longValue(TAG_AT).orElse(Long.MIN_VALUE);
            for (Reader entry : migration.children(TAG_ZONES)) {
                UUID zone = entry.uuid(TAG_ZONE).orElseThrow(
                    () -> new IllegalArgumentException("a migrated forestry zone has no zone id"));
                ResourceLocation dimension = entry.id(TAG_DIMENSION).orElseThrow(
                    () -> new IllegalArgumentException("a migrated forestry zone has no dimension"));
                ResourceLocation species = entry.id(TAG_SPECIES).orElseThrow(
                    () -> new IllegalArgumentException("a migrated forestry zone has no species"));
                loaded.migrated.put(zone, new Migrated(zone, dimension, species,
                    entry.integer(TAG_CELLS).orElse(0), entry.integer(TAG_PARCELS).orElse(0)));
            }
        });
        for (Reader entry : reader.children(TAG_FELLED)) {
            UUID zone = entry.uuid(TAG_ZONE).orElseThrow(
                () -> new IllegalArgumentException("a felled site has no zone"));
            BlockPos cell = entry.blockPos(TAG_CELL).orElseThrow(
                () -> new IllegalArgumentException("a felled site has no cell"));
            loaded.felled.add(new FelledKey(zone, cell.immutable()));
        }
        for (Reader entry : reader.children(TAG_STAND_PLANS)) {
            UUID zone = entry.uuid(TAG_ZONE).orElseThrow(
                () -> new IllegalArgumentException("a stand plan has no zone"));
            CompoundTag plan = entry.blob(TAG_PLAN).orElseThrow(
                () -> new IllegalArgumentException("a stand plan has no plan data"));
            loaded.standPlans.put(zone, StandPlan.load(plan));
        }
        loadMarkers(reader, TAG_EXCLUSIONS, loaded.exclusions);
        loadMarkers(reader, TAG_RETAINED, loaded.retained);
        loadMarkers(reader, TAG_SELECTED, loaded.selected);
        for (Reader entry : reader.children(TAG_CONFIGURED)) {
            entry.uuid(TAG_ZONE).ifPresent(loaded.configuredPlans::add);
        }
        loaded.changed = false;
        return loaded;
    }

    private static void loadMarkers(Reader reader, String key, Map<UUID, Set<BlockPos>> into) {
        for (Reader entry : reader.children(key)) {
            UUID zone = entry.uuid(TAG_ZONE).orElseThrow(
                () -> new IllegalArgumentException("a marker set has no zone"));
            Set<BlockPos> cells = new LinkedHashSet<>();
            for (Reader cell : entry.children(TAG_CELLS)) {
                cell.blockPos(TAG_CELL).ifPresent(at -> cells.add(at.immutable()));
            }
            if (!cells.isEmpty()) {
                into.put(zone, cells);
            }
        }
    }

    CompoundTag save() {
        Writer writer = Writer.of();
        writer.integer(TAG_FORMAT, FORMAT);
        Writer migration = writer.child(TAG_MIGRATION);
        migration.flag(TAG_DONE, migrationDone);
        migration.flag(TAG_NOTIFIED, notified);
        if (migratedAt != Long.MIN_VALUE) {
            migration.longValue(TAG_AT, migratedAt);
        }
        migration.children(TAG_ZONES, migrated.values(), entry -> {
            Writer item = Writer.of();
            item.uuid(TAG_ZONE, entry.zone());
            item.id(TAG_DIMENSION, entry.dimension());
            item.id(TAG_SPECIES, entry.species());
            item.integer(TAG_CELLS, entry.cells());
            item.integer(TAG_PARCELS, entry.parcels());
            return item.tag();
        });
        List<CompoundTag> sites = new ArrayList<>();
        for (FelledKey key : felled) {
            Writer item = Writer.of();
            item.uuid(TAG_ZONE, key.zone());
            item.blockPos(TAG_CELL, key.cell());
            sites.add(item.tag());
        }
        writer.children(TAG_FELLED, sites, tag -> tag);
        List<CompoundTag> planTags = new ArrayList<>();
        for (Map.Entry<UUID, StandPlan> entry : standPlans.entrySet()) {
            Writer item = Writer.of();
            item.uuid(TAG_ZONE, entry.getKey());
            item.blob(TAG_PLAN, entry.getValue().save());
            planTags.add(item.tag());
        }
        writer.children(TAG_STAND_PLANS, planTags, tag -> tag);
        saveMarkers(writer, TAG_EXCLUSIONS, exclusions);
        saveMarkers(writer, TAG_RETAINED, retained);
        saveMarkers(writer, TAG_SELECTED, selected);
        List<CompoundTag> configured = new ArrayList<>();
        for (UUID zone : configuredPlans) {
            configured.add(Writer.of().uuid(TAG_ZONE, zone).tag());
        }
        writer.children(TAG_CONFIGURED, configured, tag -> tag);
        return writer.tag();
    }

    private static void saveMarkers(Writer writer, String key, Map<UUID, Set<BlockPos>> markers) {
        List<CompoundTag> entries = new ArrayList<>();
        for (Map.Entry<UUID, Set<BlockPos>> entry : markers.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            Writer item = Writer.of();
            item.uuid(TAG_ZONE, entry.getKey());
            List<CompoundTag> cells = new ArrayList<>();
            for (BlockPos cell : entry.getValue()) {
                Writer cellTag = Writer.of();
                cellTag.blockPos(TAG_CELL, cell);
                cells.add(cellTag.tag());
            }
            item.children(TAG_CELLS, cells, tag -> tag);
            entries.add(item.tag());
        }
        writer.children(key, entries, tag -> tag);
    }

    boolean changed() {
        return changed;
    }

    void clearChanged() {
        changed = false;
    }

    boolean migrationDone() {
        return migrationDone;
    }

    boolean notified() {
        return notified;
    }

    int migrationCount() {
        return migrated.size();
    }

    Collection<Migrated> migrated() {
        return List.copyOf(migrated.values());
    }

    boolean migratedZone(UUID zone) {
        return migrated.containsKey(zone);
    }

    Optional<Migrated> migrationOf(UUID zone) {
        return Optional.ofNullable(migrated.get(zone));
    }

    void markMigrationDone(long at, List<Migrated> entries) {
        if (!migrationDone || migratedAt != at || !migrated.keySet().equals(
                entries.stream().map(Migrated::zone).collect(java.util.stream.Collectors.toSet()))) {
            changed = true;
        }
        migrationDone = true;
        migratedAt = at;
        migrated.clear();
        for (Migrated entry : entries) {
            migrated.put(entry.zone(), entry);
        }
        if (entries.isEmpty()) {
            notified = true;
        }
    }

    void markNotified() {
        if (!notified) {
            notified = true;
            changed = true;
        }
    }

    Set<BlockPos> felled(UUID zone) {
        Set<BlockPos> sites = new LinkedHashSet<>();
        for (FelledKey key : felled) {
            if (key.zone().equals(zone)) {
                sites.add(key.cell());
            }
        }
        return sites;
    }

    boolean isFelled(UUID zone, BlockPos cell) {
        return felled.contains(new FelledKey(zone, cell));
    }

    void markFelled(UUID zone, BlockPos cell) {
        if (felled.add(new FelledKey(zone, cell.immutable()))) {
            changed = true;
        }
    }

    void clearFelled(UUID zone, BlockPos cell) {
        if (felled.remove(new FelledKey(zone, cell.immutable()))) {
            changed = true;
        }
    }

    StandPlan plan(UUID zone) {
        return standPlans.get(zone);
    }

    Set<UUID> zonesWithPlans() {
        return Set.copyOf(standPlans.keySet());
    }

    void setPlan(UUID zone, StandPlan plan) {
        StandPlan previous = standPlans.put(zone, plan);
        if (!plan.equals(previous)) {
            changed = true;
        }
    }

    /** Whether the player or a seeded intensity change configured a management plan for this zone. */
    boolean isConfigured(UUID zone) {
        return configuredPlans.contains(zone);
    }

    void markConfigured(UUID zone) {
        if (configuredPlans.add(zone)) {
            changed = true;
        }
    }

    Set<BlockPos> excluded(UUID zone) {
        Set<BlockPos> cells = exclusions.get(zone);
        return cells == null ? Set.of() : Set.copyOf(cells);
    }

    Set<BlockPos> retained(UUID zone) {
        Set<BlockPos> cells = retained.get(zone);
        return cells == null ? Set.of() : Set.copyOf(cells);
    }

    boolean isExcluded(UUID zone, BlockPos cell) {
        Set<BlockPos> cells = exclusions.get(zone);
        return cells != null && cells.contains(cell);
    }

    boolean isRetained(UUID zone, BlockPos cell) {
        Set<BlockPos> cells = retained.get(zone);
        return cells != null && cells.contains(cell);
    }

    void setExcluded(UUID zone, BlockPos cell, boolean excluded) {
        setMarker(exclusions, zone, cell, excluded);
    }

    void setRetained(UUID zone, BlockPos cell, boolean retained) {
        setMarker(this.retained, zone, cell, retained);
    }

    private void setMarker(Map<UUID, Set<BlockPos>> markers, UUID zone, BlockPos cell, boolean present) {
        if (present) {
            if (markers.computeIfAbsent(zone, ignored -> new LinkedHashSet<>()).add(cell.immutable())) {
                changed = true;
            }
        } else {
            Set<BlockPos> cells = markers.get(zone);
            if (cells != null && cells.remove(cell.immutable())) {
                changed = true;
                if (cells.isEmpty()) {
                    markers.remove(zone);
                }
            }
        }
    }

    /** Clips exclusion and retention markers of known zones to the zone cells they still cover. */
    void retainMarkers(Map<UUID, Set<BlockPos>> present) {
        boolean removed = false;
        for (Map.Entry<UUID, Set<BlockPos>> entry : new ArrayList<>(exclusions.entrySet())) {
            Set<BlockPos> kept = present.get(entry.getKey());
            if (kept == null) {
                continue;
            }
            if (entry.getValue().removeIf(cell -> !kept.contains(cell))) {
                removed = true;
                if (entry.getValue().isEmpty()) {
                    exclusions.remove(entry.getKey());
                }
            }
        }
        for (Map.Entry<UUID, Set<BlockPos>> entry : new ArrayList<>(retained.entrySet())) {
            Set<BlockPos> kept = present.get(entry.getKey());
            if (kept == null) {
                continue;
            }
            if (entry.getValue().removeIf(cell -> !kept.contains(cell))) {
                removed = true;
                if (entry.getValue().isEmpty()) {
                    retained.remove(entry.getKey());
                }
            }
        }
        if (removed) {
            changed = true;
        }
    }


    Set<BlockPos> selected(UUID zone) {
        Set<BlockPos> cells = selected.get(zone);
        return cells == null ? Set.of() : Set.copyOf(cells);
    }

    boolean isSelected(UUID zone, BlockPos cell) {
        Set<BlockPos> cells = selected.get(zone);
        return cells != null && cells.contains(cell);
    }

    void setSelected(UUID zone, BlockPos cell, boolean present) {
        setMarker(selected, zone, cell, present);
    }

    void clearSelected(UUID zone, BlockPos cell) {
        setMarker(selected, zone, cell, false);
    }

    /** Replaces the marked selection of a zone with the given set, keeping only cells present. */
    void replaceSelected(UUID zone, Set<BlockPos> cells, Set<BlockPos> present) {
        Set<BlockPos> kept = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            if (present.contains(cell)) {
                kept.add(cell.immutable());
            }
        }
        Set<BlockPos> existing = selected.get(zone);
        if (kept.isEmpty()) {
            if (existing != null && selected.remove(zone) != null) {
                changed = true;
            }
            return;
        }
        if (existing == null || !existing.equals(kept)) {
            selected.put(zone, kept);
            changed = true;
        }
    }

    /** Drops selection markers of known zones to the zone cells they still cover. */
    void retainSelected(Map<UUID, Set<BlockPos>> present) {
        boolean removed = false;
        for (Map.Entry<UUID, Set<BlockPos>> entry : new ArrayList<>(selected.entrySet())) {
            Set<BlockPos> kept = present.get(entry.getKey());
            if (kept == null) {
                if (selected.remove(entry.getKey()) != null) {
                    removed = true;
                }
                continue;
            }
            if (entry.getValue().removeIf(cell -> !kept.contains(cell))) {
                removed = true;
                if (entry.getValue().isEmpty()) {
                    selected.remove(entry.getKey());
                }
            }
        }
        if (removed) {
            changed = true;
        }
    }

    /** Drops markers for zones that no longer exist or cells that left the zone. */
    void retainFelled(Map<UUID, Set<BlockPos>> present) {
        boolean removed = felled.removeIf(key -> !present.getOrDefault(key.zone(), Set.of())
            .contains(key.cell()));
        if (removed) {
            changed = true;
        }
    }
}
