package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricValue;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The one facility influence query around roads. A road is both a target and a source, on the same read layers
 * everything else already uses:
 * <ul>
 *   <li><b>Road as target</b>: the nearby SCENERY metric sources ({@link FacilityMetricField}, read the same way
 *   as {@link StreetScenerySource#shared()}) and the nearby completed buildings counted by
 *   {@link FootfallSource#nearbyBuildings()} enter its crowd formula;</li>
 *   <li><b>Road as source</b>: its marked or built surface enters the unified road judgement
 *   ({@link Districts#roads(Colony, ServerLevel)}), which the existing accessibility checks ({@code FieldFence},
 *   {@code DistrictApproach}, {@code DistrictGrowth}) consult, so a nearby facility whose access edge faces this
 *   road is reported as receiving its accessibility.</li>
 * </ul>
 * Results are derived on demand and cached against the revisions of the records they read (buildings, districts,
 * road marks, scenery and street crowd settings); nothing runs per tick or on load.
 */
public final class FacilityInfluences {

    public enum Mechanism {
        SCENERY,
        FOOTFALL,
        ACCESS
    }

    /** One influence link: which facility, through which existing judgement, with what strength and where. */
    public record Influence(UUID other, ResourceLocation kind, Mechanism mechanism, double strength, BlockPos at) {
        public Influence {
            Objects.requireNonNull(other, "other");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(mechanism, "mechanism");
            Objects.requireNonNull(at, "at");
            if (!Double.isFinite(strength) || strength < 0.0D) {
                throw new IllegalArgumentException("influence strength must be finite and non-negative");
            }
            at = at.immutable();
        }
    }

    /** Everything one facility receives from and gives to other facilities. */
    public record Report(UUID facility, ResourceLocation kind, List<Influence> incoming,
            List<Influence> outgoing) {
        public Report {
            Objects.requireNonNull(facility, "facility");
            Objects.requireNonNull(kind, "kind");
            incoming = List.copyOf(incoming);
            outgoing = List.copyOf(outgoing);
        }

        public List<Influence> incoming(Mechanism mechanism) {
            return incoming.stream().filter(influence -> influence.mechanism() == mechanism).toList();
        }

        public List<Influence> outgoing(Mechanism mechanism) {
            return outgoing.stream().filter(influence -> influence.mechanism() == mechanism).toList();
        }

        public Optional<Influence> incomingFrom(UUID other, Mechanism mechanism) {
            return incoming.stream().filter(influence -> influence.other().equals(other)
                && influence.mechanism() == mechanism).findFirst();
        }

        public Optional<Influence> outgoingTo(UUID other, Mechanism mechanism) {
            return outgoing.stream().filter(influence -> influence.other().equals(other)
                && influence.mechanism() == mechanism).findFirst();
        }
    }

    private record Key(UUID facility, ResourceKey<Level> dimension) {
    }

    private record Signature(long buildings, long districts, long roadMarks, long scenery, long settings) {
    }

    private record Cached(Signature signature, Report report) {
    }

    private static final ResourceLocation BUILDINGS_STORE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "buildings");
    private static final Map<Colony, Map<Key, Cached>> CACHE = new WeakHashMap<>();

    private FacilityInfluences() {
    }

    /** The influences of one facility in the level it stands in. */
    public static Report of(ServerLevel level, Colony colony, UUID facilityId) {
        if (level == null || colony == null || facilityId == null) {
            return new Report(facilityId == null ? new UUID(0, 0) : facilityId, BuildContent.ID, List.of(), List.of());
        }
        Key key = new Key(facilityId, level.dimension());
        Signature signature = new Signature(colony.keptRevision(BUILDINGS_STORE), Districts.revision(colony),
            colony.keptRevision(RoadMarks.ID), FacilityMetricField.revision(FacilityMetric.SCENERY),
            StreetCrowdSettings.revision());
        synchronized (FacilityInfluences.class) {
            Map<Key, Cached> kept = CACHE.computeIfAbsent(colony, ignored -> new HashMap<>());
            Cached cached = kept.get(key);
            if (cached != null && cached.signature().equals(signature)) {
                return cached.report();
            }
            Report report = derive(level, colony, facilityId);
            kept.put(key, new Cached(signature, report));
            return report;
        }
    }

    /** The influences of one road, when it is a road of the colony in this level. */
    public static Optional<Report> ofRoad(ServerLevel level, Colony colony, UUID roadId) {
        if (level == null || colony == null || roadId == null) {
            return Optional.empty();
        }
        return Roads.find(colony, roadId).map(road -> of(level, colony, roadId));
    }

    public static synchronized void forget(Colony colony) {
        if (colony != null) {
            CACHE.remove(colony);
        }
    }

    public static synchronized void forgetAll() {
        CACHE.clear();
    }

    private static Report derive(ServerLevel level, Colony colony, UUID facilityId) {
        Optional<Roads.Road> road = Roads.find(colony, facilityId);
        Operating operating = Operations.find(colony, facilityId).orElse(null);
        ResourceLocation kind = operating != null ? operating.kind()
            : road.isPresent() ? BuildContent.ID : BuildContent.ID;
        List<Influence> incoming = new ArrayList<>();
        List<Influence> outgoing = new ArrayList<>();
        if (road.isPresent() && road.get().dimension().equals(level.dimension())) {
            Roads.Road target = road.get();
            incoming.addAll(roadScenery(level, colony, target));
            incoming.addAll(roadFootfall(level, colony, target));
            outgoing.addAll(roadAccessOutgoing(level, colony, target));
        } else if (operating != null) {
            incoming.addAll(facilityScenery(level, colony, operating));
            incoming.addAll(facilityAccessIncoming(level, colony, operating));
        }
        return new Report(facilityId, kind, merged(incoming), merged(outgoing));
    }

    // ------------------------------------------------------------------------------------------- road as target

    /** Scenery sources at the road's centreline, read through the same local scenery layer as its crowd plan. */
    private static List<Influence> roadScenery(ServerLevel level, Colony colony, Roads.Road road) {
        StreetCrowdSettings settings = StreetCrowdSettings.current();
        Set<BlockPos> samples = new LinkedHashSet<>();
        int perSegment = Math.max(1, settings.scenerySamples());
        for (Roads.Segment segment : road.segments()) {
            for (int at = 0; at < perSegment && samples.size() < 512; at++) {
                double t = (at + 0.5D) / perSegment;
                Vec3 point = segment.start().lerp(segment.end(), t);
                samples.add(BlockPos.containing(point.x, point.y, point.z));
            }
        }
        if (samples.isEmpty()) {
            samples.add(road.site());
        }
        Map<UUID, Influence> found = new HashMap<>();
        for (BlockPos sample : samples) {
            FacilityMetricValue value = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(), sample);
            for (FacilityMetricValue.Contribution contribution : value.contributions()) {
                UUID source = facilityOf(contribution.source().id());
                if (source == null || source.equals(road.id()) || contribution.effective() <= 0.0D) {
                    continue;
                }
                ResourceLocation sourceKind = Operations.find(colony, source)
                    .map(Operating::kind).orElse(contribution.source().family());
                Influence influence = new Influence(source, sourceKind, Mechanism.SCENERY,
                    contribution.effective(), contribution.source().anchor());
                found.merge(source, influence, FacilityInfluences::stronger);
            }
        }
        return new ArrayList<>(found.values());
    }

    /** Completed buildings near the road's segments, with the same radius test as the footfall source. */
    private static List<Influence> roadFootfall(ServerLevel level, Colony colony, Roads.Road road) {
        StreetCrowdSettings settings = StreetCrowdSettings.current();
        if (!settings.footfallEnabled()) {
            return List.of();
        }
        double radius = settings.footfallRadius();
        double radiusSqr = radius * radius;
        Set<BlockPos> samples = new LinkedHashSet<>();
        for (Roads.Segment segment : road.segments()) {
            Vec3 middle = segment.start().add(segment.end()).scale(0.5D);
            samples.add(BlockPos.containing(middle.x, middle.y, middle.z));
            if (samples.size() >= 512) {
                break;
            }
        }
        if (samples.isEmpty()) {
            samples.add(road.site());
        }
        double cap = settings.footfallCap();
        double strength = Double.isFinite(cap) && cap > 0.0D ? Math.min(1.0D, 1.0D / cap) : 1.0D;
        Map<UUID, Influence> found = new HashMap<>();
        for (Building building : Buildings.all(colony)) {
            if (!building.anchor().in(level)) {
                continue;
            }
            BlockPos anchor = building.anchor().block(level);
            boolean near = false;
            for (BlockPos sample : samples) {
                if (radius <= 0.0D ? anchor.equals(sample) : anchor.distSqr(sample) <= radiusSqr) {
                    near = true;
                    break;
                }
            }
            if (!near || building.id().equals(road.id())) {
                continue;
            }
            ResourceLocation buildingKind = Operations.find(colony, building.id())
                .map(Operating::kind).orElse(BuildContent.ID);
            Influence influence = new Influence(building.id(), buildingKind, Mechanism.FOOTFALL, strength, anchor);
            found.merge(building.id(), influence, FacilityInfluences::stronger);
        }
        return new ArrayList<>(found.values());
    }

    // ------------------------------------------------------------------------------------------- road as source

    /**
     * Facilities whose access edge faces this road. The road's own columns are checked against the unified road
     * judgement ({@link Districts#roads(Colony, ServerLevel)}), so the same cells the existing gate, approach and
     * lot checks read are what the road gives access to.
     */
    private static List<Influence> roadAccessOutgoing(ServerLevel level, Colony colony, Roads.Road road) {
        Set<Cell> own = columns(road);
        if (own.isEmpty()) {
            return List.of();
        }
        Set<Cell> judged = Districts.roads(colony, level);
        own.retainAll(judged);
        if (own.isEmpty()) {
            return List.of();
        }
        List<Influence> found = new ArrayList<>();
        for (Operating operating : Operations.all(colony)) {
            if (operating.id().equals(road.id()) || Roads.find(colony, operating.id()).isPresent()) {
                continue;
            }
            if (facesRoad(level, operating, own)) {
                found.add(new Influence(operating.id(), operating.kind(), Mechanism.ACCESS, 1.0D,
                    safeSite(level, operating)));
            }
        }
        return found;
    }

    // ------------------------------------------------------------------------------------- facility as target/source

    private static List<Influence> facilityScenery(ServerLevel level, Colony colony, Operating operating) {
        if (!operating.facility().site().in(level)) {
            return List.of();
        }
        BlockPos site = operating.facility().site().cell();
        FacilityMetricValue value = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(), site);
        Map<UUID, Influence> found = new HashMap<>();
        for (FacilityMetricValue.Contribution contribution : value.contributions()) {
            UUID source = facilityOf(contribution.source().id());
            if (source == null || source.equals(operating.id()) || contribution.effective() <= 0.0D) {
                continue;
            }
            ResourceLocation sourceKind = Operations.find(colony, source)
                .map(Operating::kind).orElse(contribution.source().family());
            Influence influence = new Influence(source, sourceKind, Mechanism.SCENERY,
                contribution.effective(), contribution.source().anchor());
            found.merge(source, influence, FacilityInfluences::stronger);
        }
        return new ArrayList<>(found.values());
    }

    private static List<Influence> facilityAccessIncoming(ServerLevel level, Colony colony, Operating operating) {
        List<Influence> found = new ArrayList<>();
        for (Roads.Road road : Roads.of(colony)) {
            if (!road.dimension().equals(level.dimension())) {
                continue;
            }
            Set<Cell> own = columns(road);
            if (own.isEmpty() || !facesRoad(level, operating, own)) {
                continue;
            }
            found.add(new Influence(road.id(), BuildContent.ID, Mechanism.ACCESS, 1.0D, road.site()));
        }
        return found;
    }

    // -------------------------------------------------------------------------------------------------- helpers

    /** Whether any road column touches the facility's access edge: its site, or the boundary of a district. */
    private static boolean facesRoad(ServerLevel level, Operating operating, Set<Cell> roadColumns) {
        if (roadColumns.isEmpty()) {
            return false;
        }
        if (operating instanceof DistrictFacilities.DistrictFacility districtFacility) {
            District district = districtFacility.district();
            if (!district.dimension().equals(level.dimension().location())) {
                return false;
            }
            Set<Cell> ground = new HashSet<>();
            for (SurfaceCell cell : district.cells()) {
                if (cell.floor()) {
                    ground.add(new Cell(cell.x(), cell.z()));
                }
            }
            for (Cell road : roadColumns) {
                if (ground.contains(road)) {
                    return true;
                }
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (ground.contains(new Cell(road.x() + side.getStepX(), road.z() + side.getStepZ()))) {
                        return true;
                    }
                }
            }
            return false;
        }
        WorldPos site = operating.facility().site();
        if (!site.in(level)) {
            return false;
        }
        BlockPos at = site.cell();
        Cell own = new Cell(at.getX(), at.getZ());
        if (roadColumns.contains(own)) {
            return true;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (roadColumns.contains(new Cell(own.x() + side.getStepX(), own.z() + side.getStepZ()))) {
                return true;
            }
        }
        return false;
    }

    private static BlockPos safeSite(ServerLevel level, Operating operating) {
        try {
            WorldPos site = operating.facility().site();
            return site.cell();
        } catch (RuntimeException unreadable) {
            return BlockPos.ZERO;
        }
    }

    private static Set<Cell> columns(Roads.Road road) {
        Set<Cell> columns = new HashSet<>();
        for (BlockPos at : road.surface()) {
            columns.add(new Cell(at.getX(), at.getZ()));
        }
        return columns;
    }

    private static UUID facilityOf(ResourceLocation source) {
        String path = source.getPath();
        int slash = path.lastIndexOf('/');
        if (slash < 0 || slash + 1 >= path.length()) {
            return null;
        }
        try {
            return UUID.fromString(path.substring(slash + 1));
        } catch (IllegalArgumentException notAFacility) {
            return null;
        }
    }

    private static Influence stronger(Influence first, Influence second) {
        return second.strength() > first.strength() ? second : first;
    }

    private static List<Influence> merged(List<Influence> influences) {
        Map<String, Influence> unique = new LinkedHashMap<>();
        influences.stream().sorted(Comparator.comparing((Influence influence) -> influence.mechanism().ordinal())
            .thenComparing(influence -> influence.other().toString())).forEach(influence -> {
                String key = influence.mechanism().name() + ":" + influence.other();
                unique.merge(key, influence, FacilityInfluences::stronger);
            });
        return List.copyOf(unique.values());
    }
}
