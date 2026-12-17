package io.github.izakyl.folkways.core.front.engine.colony;

import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.world.api.WorldSpaces;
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
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

// The part of a held area that lies in one level, where that level stores it, with the settings drawn on it.
public final class ColonyZone implements ZoneView {

    private final UUID id;
    private final ResourceLocation delegation;
    private final ResourceKey<Level> dimension;
    private final Map<BlockPos, WorldPos> addresses;
    private final ColonySettings settings;
    private final ZoneParts parts;

    private ColonyZone(UUID id, ResourceLocation delegation, ResourceKey<Level> dimension,
            Map<BlockPos, WorldPos> addresses, ColonySettings settings, ZoneParts parts) {
        this.id = Objects.requireNonNull(id, "id");
        this.delegation = Objects.requireNonNull(delegation, "delegation");
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        if (addresses.isEmpty()) {
            throw new IllegalArgumentException("a zone covering no cells is not a zone");
        }
        this.addresses = Collections.unmodifiableMap(new LinkedHashMap<>(addresses));
        this.settings = Objects.requireNonNull(settings, "settings");
        this.parts = Objects.requireNonNull(parts, "parts");
    }

    public static Optional<ColonyZone> in(Claim holding, ServerLevel level, ColonySettings settings) {
        return in(holding, level, settings, List.of());
    }

    public static Optional<ColonyZone> in(Claim holding, ServerLevel level, ColonySettings settings,
            List<Parcel> parcels) {
        Map<BlockPos, WorldPos> here = storageAddresses(holding, level);
        if (here.isEmpty()) {
            return Optional.empty();
        }
        ParcelSettings defaults = ParcelSettings.ofParameters(settings.parameters());
        ZoneParts parts = ZoneParts.of(holding.id(), holding.owner(), here.keySet(), defaults,
            ParcelRoles.defaultRole(holding.owner()), parcels);
        return Optional.of(new ColonyZone(holding.id(), holding.owner(), level.dimension(), here, settings, parts));
    }

    private static Map<BlockPos, WorldPos> storageAddresses(Claim holding, ServerLevel level) {
        Map<BlockPos, WorldPos> here = new LinkedHashMap<>();
        if (holding.what() instanceof Claimed.Area area) {
            for (WorldPos cell : area.covered()) {
                WorldSpaces.storage(level, cell).ifPresent(stored -> here.put(stored.immutable(), cell));
            }
        }
        return here;
    }

    /** The cells a held area covers in this level, in the coordinates parcels are saved in. */
    public static Set<BlockPos> storageCells(Claim holding, ServerLevel level) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(storageAddresses(holding, level).keySet()));
    }

    public UUID id() {
        return id;
    }

    @Override
    public ResourceLocation delegation() {
        return delegation;
    }

    public ResourceKey<Level> dimension() {
        return dimension;
    }

    @Override
    public Set<BlockPos> cells() {
        return addresses.keySet();
    }

    @Override
    public ColonySettings settings() {
        return settings;
    }

    @Override
    public ParcelSettings parcelSettings() {
        return parts.defaultSettings();
    }

    @Override
    public ZoneParts parts() {
        return parts;
    }

    public WorldPos at(BlockPos cell) {
        return addresses.getOrDefault(cell, WorldPos.of(dimension, cell));
    }
}
