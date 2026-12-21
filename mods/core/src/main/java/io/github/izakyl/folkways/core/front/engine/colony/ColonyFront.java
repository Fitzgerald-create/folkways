package io.github.izakyl.folkways.core.front.engine.colony;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.ClaimRelease;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelCodec;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.vocation.api.Vocations;
import io.github.izakyl.folkways.core.work.api.ToolPolicy;
import io.github.izakyl.folkways.core.world.api.Realm;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.world.api.WorldSpaces;
import io.github.izakyl.folkways.core.front.api.CoreSettings;
import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.engine.net.ColonyOverviews;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

// What the book draws on a colony: the areas and lines it holds for the plugins that drew them, and the settings
// a player chose for each, and for the colony as a whole. Where they lie is the colony's; the settings are kept here.
public final class ColonyFront implements FrontView {

    public static final ResourceLocation OWNER =
        Fronts.OWNER;
    /** Where the parameters of a colony's holdings and of the colony as a whole are kept. */
    public static final ResourceLocation KEEP = ResourceLocation.fromNamespaceAndPath("folkways_core", "facilities");

    private static final String TAG_HOLDINGS = "holdings";
    private static final String TAG_COLONY = "colony";
    private static final String TAG_PARCELS = "parcels";
    private static final String TAG_OWNER = "owner";
    private static final String TAG_OWNER_ID = "owner_id";
    private static final String TAG_DIMENSION = "dimension";
    private long keptRevision;

    private static final Map<UUID, ColonyFront> HELD = new ConcurrentHashMap<>();

    private volatile ToolPolicy toolRules;

    private record ZoneKey(UUID id, ResourceKey<Level> dimension) {
    }

    private record SubareaKey(SubareaOwner owner, ResourceKey<Level> dimension) {
    }

    private record CachedZone(Claim holding, ColonySettings settings, List<Parcel> parcels,
        Map<Realm, Optional<BlockPos>> origins, Optional<ColonyZone> zone) {
        static CachedZone of(Claim holding, ColonySettings settings, List<Parcel> parcels, ServerLevel level) {
            Map<Realm, Optional<BlockPos>> origins = new LinkedHashMap<>();
            ((Claimed.Area) holding.what()).covered().forEach(at -> origins.computeIfAbsent(at.realm(),
                realm -> WorldSpaces.storage(level, new WorldPos(realm, BlockPos.ZERO))));
            return new CachedZone(holding, settings, List.copyOf(parcels), Map.copyOf(origins),
                ColonyZone.in(holding, level, settings, parcels));
        }

        boolean matches(Claim current, ColonySettings chosen, List<Parcel> stored, ServerLevel level) {
            return holding == current && settings.equals(chosen) && parcels.equals(List.copyOf(stored))
                && origins.entrySet().stream()
                .allMatch(entry -> entry.getValue().equals(
                    WorldSpaces.storage(level, new WorldPos(entry.getKey(), BlockPos.ZERO))));
        }
    }

    private final Map<ZoneKey, CachedZone> zoneCache = new LinkedHashMap<>();
    private final Colony colony;
    private final Map<UUID, ColonySettings> drawn = new LinkedHashMap<>();
    private final Map<ResourceLocation, ColonySettings> settings = new LinkedHashMap<>();
    private final Map<SubareaKey, List<Parcel>> parcels = new LinkedHashMap<>();

    private ColonyFront(Colony colony) {
        this.colony = colony;
        settings.putAll(ColonySchemas.fresh());
    }

    public static ColonyFront of(Colony colony) {
        ColonyFront held = HELD.get(colony.id());
        if (held != null && held.colony == colony && held.keptRevision == colony.keptRevision(KEEP)) {
            return held;
        }
        ColonyFront afresh = read(colony);
        HELD.put(colony.id(), afresh);
        return afresh;
    }

    public static void refresh(Colony colony) {
        ColonyFront front = read(colony);
        front.write();
    }

    public static void forget(UUID colony) {
        HELD.remove(colony);
        ColonyOverviews.forget(colony);
    }

    public static void forgetAll() {
        HELD.clear();
    }

    public long stocked(MinecraftServer server, ItemSpec what) {
        return ColonyStocks.available(colony, server, what);
    }

    public List<ColonyZone> zonesIn(ServerLevel level) {
        List<ColonyZone> found = new ArrayList<>();
        zoneCache.keySet().removeIf(key -> colony.claim(key.id()).isEmpty());
        for (Claim holding : colony.claims()) {
            if (holding.what() instanceof Claimed.Area) {
                zoneIn(holding, level).ifPresent(found::add);
            }
        }
        return List.copyOf(found);
    }

    // Every zone, each in the level its first cell lies in.
    public List<ColonyZone> zones() {
        List<ColonyZone> found = new ArrayList<>();
        for (Claim holding : colony.claims()) {
            resolved(holding).ifPresent(found::add);
        }
        return List.copyOf(found);
    }

    public Optional<ColonyZone> zone(UUID zone) {
        return colony.claim(zone).flatMap(this::resolved);
    }

    private Optional<ColonyZone> resolved(Claim holding) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !(holding.what() instanceof Claimed.Area)) {
            return Optional.empty();
        }
        return ((Claimed.Area) holding.what()).covered().iterator().next().level(server)
            .flatMap(level -> zoneIn(holding, level));
    }

    // Storage coordinates change when the holding or its frame changes, not on every colony tick.
    private Optional<ColonyZone> zoneIn(Claim holding, ServerLevel level) {
        ColonySettings chosen = settingsOf(holding);
        ZoneKey cacheKey = new ZoneKey(holding.id(), level.dimension());
        SubareaKey key = new SubareaKey(SubareaOwner.heldZone(holding.id()), level.dimension());
        List<Parcel> stored = parcels.getOrDefault(key, List.of());
        CachedZone cached = zoneCache.get(cacheKey);
        if (cached == null || !cached.matches(holding, chosen, stored, level)) {
            cached = CachedZone.of(holding, chosen, stored, level);
            zoneCache.put(cacheKey, cached);
        }
        return cached.zone();
    }

    /** The parcels of a zone, resolved in the level its first cell lies in. */
    public Optional<ZoneParts> parts(UUID zoneId) {
        return zone(zoneId).map(ColonyZone::parts);
    }

    /** The parcels of a zone in one level. */
    public Optional<ZoneParts> parts(ServerLevel level, UUID zoneId) {
        return colony.claim(zoneId)
            .filter(holding -> holding.what() instanceof Claimed.Area)
            .flatMap(holding -> zoneIn(holding, level))
            .map(ColonyZone::parts);
    }

    /** Adds a parcel to a zone; overlapping cells, cells outside the zone and unknown roles are refused. */
    public Optional<ZoneParts> addParcel(ServerLevel level, UUID zoneId, Parcel parcel) {
        return editParcels(level, zoneId, parts -> parts.createParcel(parcel));
    }

    public Optional<ZoneParts> replaceParcel(ServerLevel level, UUID zoneId, Parcel parcel) {
        return editParcels(level, zoneId, parts -> parts.replaceParcel(parcel));
    }

    /** Removes a parcel; the cells it covered return to the zone's implicit default parcel. */
    public Optional<ZoneParts> removeParcel(ServerLevel level, UUID zoneId, String parcelId) {
        return editParcels(level, zoneId, parts -> parts.removeParcel(parcelId));
    }

    private Optional<ZoneParts> editParcels(ServerLevel level, UUID zoneId, java.util.function.UnaryOperator<ZoneParts> edit) {
        Optional<ColonyZone> zone = colony.claim(zoneId)
            .filter(holding -> holding.what() instanceof Claimed.Area)
            .flatMap(holding -> zoneIn(holding, level));
        if (zone.isEmpty()) {
            return Optional.empty();
        }
        ZoneParts next = edit.apply(zone.get().parts());
        SubareaKey key = new SubareaKey(SubareaOwner.heldZone(zoneId), level.dimension());
        if (next.explicitParcels().isEmpty()) {
            parcels.remove(key);
        } else {
            parcels.put(key, next.explicitParcels());
        }
        zoneCache.remove(new ZoneKey(zoneId, level.dimension()));
        write();
        return colony.claim(zoneId).flatMap(holding -> zoneIn(holding, level)).map(ColonyZone::parts);
    }

    /** The explicit subareas stored for an owner (a held zone or a district) in one level. */
    public List<Parcel> subareas(ServerLevel level, SubareaOwner owner) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(owner, "owner");
        return parcels.getOrDefault(new SubareaKey(owner, level.dimension()), List.of());
    }

    /** Replaces the explicit subareas of any owner; the same store backs held zones and zone-less districts. */
    public void setSubareas(ServerLevel level, SubareaOwner owner, List<Parcel> explicit) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(owner, "owner");
        SubareaKey key = new SubareaKey(owner, level.dimension());
        if (explicit == null || explicit.isEmpty()) {
            parcels.remove(key);
        } else {
            parcels.put(key, List.copyOf(explicit));
        }
        if (owner.heldZone()) {
            zoneCache.remove(new ZoneKey(owner.id(), level.dimension()));
        }
        write();
    }

    /** Drops every stored subarea of an owner id across held-zone and district ownership, in every level. */
    public void clearSubareas(UUID id) {
        if (id == null) {
            return;
        }
        boolean removed = parcels.keySet().removeIf(key -> key.owner().id().equals(id));
        removed |= zoneCache.keySet().removeIf(key -> key.id().equals(id));
        if (removed) {
            write();
        }
    }

    public Optional<ColonyZone> addZone(ServerLevel level, ResourceLocation delegation, Set<BlockPos> cells,
            ColonySettings chosen) {
        Set<WorldPos> covered = new LinkedHashSet<>(cells.size());
        cells.forEach(cell -> covered.add(WorldPos.of(level, cell)));
        ColonySettings settled = ColonySchemas.conformDelegation(delegation, chosen);
        return colony.hold(delegation, new Claimed.Area(covered)).flatMap(holding -> {
            drawn.put(holding.id(), settled);
            write();
            return ColonyZone.in(holding, level, settled);
        });
    }

    public void putZone(ServerLevel level, UUID id, ResourceLocation delegation, Set<BlockPos> cells,
            ColonySettings chosen) {
        Set<WorldPos> covered = new LinkedHashSet<>(cells.size());
        cells.forEach(cell -> covered.add(WorldPos.of(level, cell)));
        colony.putArea(id, delegation, new Claimed.Area(covered));
        drawn.put(id, ColonySchemas.conformDelegation(delegation, chosen));
        SubareaKey key = new SubareaKey(SubareaOwner.heldZone(id), level.dimension());
        List<Parcel> stored = parcels.get(key);
        if (stored != null) {
            Set<BlockPos> kept = colony.claim(id)
                .map(holding -> ColonyZone.storageCells(holding, level)).orElseGet(Set::of);
            List<Parcel> clipped = new ArrayList<>();
            for (Parcel parcel : stored) {
                parcel.clipTo(kept).ifPresent(clipped::add);
            }
            if (clipped.isEmpty()) {
                parcels.remove(key);
            } else {
                parcels.put(key, List.copyOf(clipped));
            }
        }
        write();
    }

    public List<ColonyPath> paths() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return List.of();
        }
        List<ColonyPath> found = new ArrayList<>();
        for (Claim holding : colony.claims()) {
            if (holding.what() instanceof Claimed.Line) {
                ColonyPath.of(holding, server, settingsOf(holding)).ifPresent(found::add);
            }
        }
        return List.copyOf(found);
    }

    public Optional<ColonyPath> path(UUID id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return colony.claim(id).flatMap(holding -> ColonyPath.of(holding, server, settingsOf(holding)));
    }

    public Optional<ColonyPath> addPath(ServerLevel level, ResourceLocation delegation, List<BlockPos> points,
            ColonySettings chosen) {
        return addPath(level, delegation, points, List.of(), chosen);
    }

    public Optional<ColonyPath> addPath(ServerLevel level, ResourceLocation delegation, List<BlockPos> points,
            List<Double> radii, ColonySettings chosen) {
        List<WorldPos> line = new ArrayList<>(points.size());
        points.forEach(point -> line.add(WorldPos.of(level, point)));
        ColonySettings settled = ColonySchemas.conformDelegation(delegation, chosen);
        return colony.hold(delegation, new Claimed.Line(line, radii)).flatMap(holding -> {
            drawn.put(holding.id(), settled);
            write();
            return ColonyPath.of(holding, level.getServer(), settled);
        });
    }

    // Replaces the settings drawn on a zone or a path.
    public boolean setDrawn(UUID id, ColonySettings chosen) {
        Optional<Claim> holding = colony.claim(id);
        if (holding.isEmpty()) {
            return false;
        }
        ColonySettings settled = ColonySchemas.conformDelegation(holding.get().owner(), chosen);
        if (settled.equals(settingsOf(holding.get()))) {
            return false;
        }
        drawn.put(id, settled);
        write();
        return true;
    }

    // Lets go a zone or a path the book drew.
    public boolean erase(UUID id) {
        Optional<Claim> holding = colony.claim(id)
            .filter(held -> held.what() instanceof Claimed.Area || held.what() instanceof Claimed.Line);
        if (holding.isEmpty()) {
            return false;
        }
        colony.release(id, ClaimRelease.LET_GO);
        drawn.remove(id);
        parcels.keySet().removeIf(key -> key.owner().id().equals(id));
        write();
        return true;
    }

    /** The settings chosen for any holding the book drew or pointed at: a zone, a path, a block or a point. */
    public Optional<ColonySettings> drawn(UUID id) {
        return colony.claim(id).map(this::settingsOf);
    }

    private ColonySettings settingsOf(Claim holding) {
        ColonySettings chosen = drawn.get(holding.id());
        return chosen != null ? chosen : ColonySettings.byDefault(ColonySchemas.ofDelegation(holding.owner()));
    }

    public ColonySettings settings(ResourceLocation scope) {
        ColonySettings held = settings.get(scope);
        return held == null ? ColonySettings.empty() : held;
    }

    public boolean setSetting(ResourceLocation scope, String key, ColonySettings.Value value) {
        ColonySettings held = settings.get(scope);
        if (held == null) {
            return false;
        }
        ColonySettings.Value standing = held.conformedTo(ColonySchemas.of(scope)).valueOf(key).orElse(null);
        if (standing == null || standing.getClass() != value.getClass()) {
            return false;
        }
        ColonySettings next = ColonySchemas.conform(scope, held.with(key, value));
        if (next.equals(held)) {
            return false;
        }
        settings.put(scope, next);
        toolRules = null;
        write();
        return true;
    }

    public static void toolsReloaded() {
        HELD.values().forEach(front -> front.toolRules = null);
    }

    public ToolPolicy toolRules() {
        if (toolRules == null) {
            Map<ResourceLocation, Set<Item>> allowed = new LinkedHashMap<>();
            for (var vocation : Vocations.all()) {
                ColonySettings effective = settings(vocation.id()).conformedTo(
                    new Schema(List.of(CoreSettings.tool(vocation))));
                allowed.put(vocation.id(), effective.items("tool")
                    .map(Goods::members).orElse(Set.of()));
            }
            toolRules = new ToolPolicy(allowed);
        }
        return toolRules;
    }

    private void write() {
        toolRules = null;
        drawn.keySet().removeIf(id -> colony.claim(id).isEmpty());
        parcels.keySet().removeIf(key -> key.owner().heldZone()
            && colony.claim(key.owner().id()).filter(held -> held.what() instanceof Claimed.Area).isEmpty());
        colony.keep(KEEP, save());
        keptRevision = colony.keptRevision(KEEP);
        ColonyOverviews.forget(colony.id());
        HELD.put(colony.id(), this);
    }

    private CompoundTag save() {
        Writer writer = Writer.of();
        Writer byHolding = writer.child(TAG_HOLDINGS);
        drawn.forEach((id, held) -> byHolding.blob(id.toString(),
            io.github.izakyl.folkways.core.facility.api.control.Value.saveAll(held.parameters())));
        Writer scopes = writer.child(TAG_COLONY);
        settings.forEach((scope, held) -> scopes.blob(scope.toString(),
            io.github.izakyl.folkways.core.facility.api.control.Value.saveAll(held.parameters())));
        List<CompoundTag> parcelEntries = new ArrayList<>();
        parcels.forEach((key, held) -> {
            if (held.isEmpty()) {
                return;
            }
            Writer entry = Writer.of();
            entry.string(TAG_OWNER, key.owner().kind().tag());
            entry.uuid(TAG_OWNER_ID, key.owner().id());
            entry.id(TAG_DIMENSION, key.dimension().location());
            entry.children(TAG_PARCELS, held, ParcelCodec::encode);
            parcelEntries.add(entry.tag());
        });
        writer.children(TAG_PARCELS, parcelEntries, tag -> tag);
        return writer.tag();
    }

    private static ColonyFront read(Colony colony) {
        ColonyFront front = new ColonyFront(colony);
        front.keptRevision = colony.keptRevision(KEEP);
        Reader reader = Reader.of(colony.kept(KEEP));
        if (reader.keys().isEmpty()) {
            return front;
        }
        CompoundTag kept = colony.kept(KEEP);
        Reader byHolding = reader.child(TAG_HOLDINGS).orElseThrow();
        for (String key : byHolding.keys()) {
            UUID id = UUID.fromString(key);
            Optional<Claim> holding = colony.claim(id);
            if (holding.isEmpty()) {
                // Claims can be released outside the front while its last saved drawing still names them.
                continue;
            }
            ResourceLocation delegation = holding.get().owner();
            ColonySettings loaded = ColonySettings.ofParameters(io.github.izakyl.folkways.core.facility.api.control.Value
                .loadAll(parameters(kept.getCompound(TAG_HOLDINGS), key)));
            front.drawn.put(id, ColonySchemas.conformDelegation(delegation, loaded));
        }
        Map<ResourceLocation, ColonySettings> loaded = new LinkedHashMap<>();
        Reader scopes = reader.child(TAG_COLONY).orElseThrow();
        for (String key : scopes.keys()) {
            ResourceLocation scope = ResourceLocation.parse(key);
            loaded.put(scope, ColonySettings.ofParameters(io.github.izakyl.folkways.core.facility.api.control.Value
                .loadAll(parameters(kept.getCompound(TAG_COLONY), key))));
        }
        loaded.forEach((scope, held) -> front.settings.put(scope, ColonySchemas.conform(scope, held)));
        for (Reader entry : reader.children(TAG_PARCELS)) {
            String ownerKind = entry.string(TAG_OWNER).orElseThrow(
                () -> new IllegalArgumentException("malformed parcel entry: missing owner"));
            UUID ownerId = entry.uuid(TAG_OWNER_ID).orElseThrow(
                () -> new IllegalArgumentException("malformed parcel entry: missing owner id"));
            SubareaOwner.Kind kind;
            try {
                kind = SubareaOwner.Kind.parse(ownerKind);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("malformed parcel entry: unknown owner " + ownerKind);
            }
            SubareaOwner owner = new SubareaOwner(kind, ownerId);
            ResourceLocation dimension = entry.id(TAG_DIMENSION).orElseThrow(
                () -> new IllegalArgumentException("malformed parcel entry: missing dimension"));
            SubareaKey key = new SubareaKey(owner, ResourceKey.create(Registries.DIMENSION, dimension));
            List<Parcel> decoded = new ArrayList<>();
            for (Reader part : entry.children(TAG_PARCELS)) {
                decoded.add(ParcelCodec.decode(part));
            }
            if (!decoded.isEmpty() && front.parcels.putIfAbsent(key, List.copyOf(decoded)) != null) {
                throw new IllegalArgumentException("duplicate parcels for owner " + ownerId);
            }
        }
        front.parcels.keySet().removeIf(key -> key.owner().heldZone()
            && colony.claim(key.owner().id()).filter(held -> held.what() instanceof Claimed.Area).isEmpty());
        return front;
    }

    // A malformed entry rejects the whole keep rather than quietly becoming defaults.
    private static CompoundTag parameters(CompoundTag scopes, String key) {
        if (!(scopes.get(key) instanceof CompoundTag held)) {
            throw new IllegalArgumentException("malformed facility parameters for " + key);
        }
        return held;
    }
}
