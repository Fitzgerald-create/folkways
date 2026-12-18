package io.github.izakyl.folkways.core.machine.api;

import io.github.izakyl.folkways.core.parcel.api.Parcel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The M15 service: providers register once with stable ids, and facilities query machine works, status and mechanical
 * indicators over their cells. Queries are read-only; they never produce items, change blocks or alter work speeds.
 *
 * <p>Server thread only.
 */
public final class Machines {

    private static final Map<ResourceLocation, WorkProvider> PROVIDERS = new LinkedHashMap<>();

    private Machines() {
    }

    public static synchronized void register(WorkProvider provider) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(provider.id(), "provider id");
        if (PROVIDERS.putIfAbsent(provider.id(), provider) != null) {
            throw new IllegalStateException(provider.id() + " already provides machine work");
        }
    }

    public static synchronized void unregister(ResourceLocation id) {
        PROVIDERS.remove(Objects.requireNonNull(id, "id"));
    }

    public static synchronized List<WorkProvider> providers() {
        return List.copyOf(PROVIDERS.values());
    }

    public static MachineIndicators indicators(ServerLevel level, Collection<BlockPos> cells) {
        List<BlockPos> scanned = loaded(level, cells);
        MachineIndicators total = MachineIndicators.ZERO;
        for (WorkProvider provider : enabledProviders()) {
            total = total.plus(provider.indicators(level, scanned));
        }
        return total;
    }

    public static Set<MachineWork> works(ServerLevel level, Collection<BlockPos> cells, Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        List<BlockPos> scanned = loaded(level, cells);
        Set<MachineWork> found = new LinkedHashSet<>();
        for (WorkProvider provider : enabledProviders()) {
            found.addAll(provider.works(level, scanned, parcel));
        }
        return Collections.unmodifiableSet(found);
    }

    public static boolean canPerform(ServerLevel level, Collection<BlockPos> cells, Parcel parcel,
            MachineWork work) {
        Objects.requireNonNull(work, "work");
        return works(level, cells, parcel).contains(work);
    }

    public static MachineStatus status(ServerLevel level, Collection<BlockPos> cells, Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        List<BlockPos> scanned = loaded(level, cells);
        MachineStatus total = MachineStatus.empty();
        for (WorkProvider provider : enabledProviders()) {
            total = total.plus(provider.status(level, scanned));
        }
        return total.withCapabilities(works(level, scanned, parcel));
    }

    private static List<WorkProvider> enabledProviders() {
        List<WorkProvider> enabled = new ArrayList<>();
        synchronized (Machines.class) {
            for (WorkProvider provider : PROVIDERS.values()) {
                if (MachineRules.enabled(provider.id())) {
                    enabled.add(provider);
                }
            }
        }
        return enabled;
    }

    private static List<BlockPos> loaded(ServerLevel level, Collection<BlockPos> cells) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(cells, "cells");
        Set<BlockPos> unique = new LinkedHashSet<>();
        for (BlockPos pos : cells) {
            if (pos != null && level.isLoaded(pos)) {
                unique.add(pos.immutable());
            }
        }
        return List.copyOf(unique);
    }
}
