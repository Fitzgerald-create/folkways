package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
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

    static final int FORMAT = 1;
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

    record Migrated(UUID zone, ResourceLocation dimension, ResourceLocation species, int cells, int parcels) {
    }

    private record FelledKey(UUID zone, BlockPos cell) {
    }

    private boolean migrationDone;
    private boolean notified;
    private long migratedAt = Long.MIN_VALUE;
    private final Map<UUID, Migrated> migrated = new LinkedHashMap<>();
    private final Set<FelledKey> felled = new LinkedHashSet<>();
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
        loaded.changed = false;
        return loaded;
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
        return writer.tag();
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

    /** Drops markers for zones that no longer exist or cells that left the zone. */
    void retainFelled(Map<UUID, Set<BlockPos>> present) {
        boolean removed = felled.removeIf(key -> !present.getOrDefault(key.zone(), Set.of())
            .contains(key.cell()));
        if (removed) {
            changed = true;
        }
    }
}
