package io.github.izakyl.folkways.core.build;

import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictPlan;
import io.github.izakyl.folkways.core.build.district.DistrictStrands;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.build.district.SurfaceRoads;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.world.api.Realm;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The one road register of a colony. Every road a colony has is read here from the same records everything else
 * reads: built road facilities (whether hand drawn or grown from a district) keep the route they were laid along
 * and the surface marks they wrote, and a district's surface street network keeps its atlas streets. A right-of-way
 * or gentle ground district's roads are registered one by one under their building id, exactly as hand-drawn roads
 * are; a district with a mounted surface street network folds its roads and network geometry into one entry under a
 * stable id derived from the district id. Nothing here generates or builds anything; it derives and caches the view
 * against the kept-bag revisions and the segment length it read.
 */
public final class Roads {

    /** One walkable stretch of a road centreline, cut to the configured segment length. */
    public record Segment(int index, Vec3 start, Vec3 end, double length) {
    }

    /**
     * One road: its id (a building id for a single built road, a stable district-derived id for a surface street
     * network), the district it belongs to if any, its display name and district kind, the crowd tuning fields and
     * its geometry, coverage and surface cells.
     */
    public record Road(UUID id, Optional<UUID> district, boolean network, boolean marked,
            ResourceKey<Level> dimension, String label, Optional<ResourceLocation> districtKind, String tier,
            String grade, double width, boolean resolvable, String unresolvedReason, BlockPos site,
            List<Segment> segments, Set<BlockPos> cover, Set<BlockPos> surface) {

        public Road {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(district, "district");
            Objects.requireNonNull(dimension, "dimension");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(districtKind, "districtKind");
            Objects.requireNonNull(tier, "tier");
            Objects.requireNonNull(grade, "grade");
            Objects.requireNonNull(unresolvedReason, "unresolvedReason");
            Objects.requireNonNull(site, "site");
            segments = List.copyOf(segments);
            cover = Set.copyOf(cover);
            surface = Set.copyOf(surface);
        }
    }

    private record Signature(long buildings, long districts, long roadMarks, long roadGrades, long roadHierarchy,
            int segmentLength) {
    }

    private record Cached(Signature signature, List<Road> roads) {
    }

    private record Key(UUID id, ResourceKey<Level> dimension) {
    }

    private static final int DEFAULT_SEGMENT_LENGTH = 16;
    private static final ResourceLocation BUILDINGS_STORE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "buildings");
    private static final Map<Colony, Cached> CACHE = new WeakHashMap<>();

    private Roads() {
    }

    /** All roads of the colony at the default segment length. */
    public static synchronized List<Road> of(Colony colony) {
        return of(colony, DEFAULT_SEGMENT_LENGTH);
    }

    /** All roads of the colony, cut to the given segment length; cached against what it read. */
    public static synchronized List<Road> of(Colony colony, int segmentLength) {
        int cut = Math.max(1, segmentLength);
        Signature signature = new Signature(colony.keptRevision(BUILDINGS_STORE), Districts.revision(colony),
            colony.keptRevision(RoadMarks.ID), colony.keptRevision(RoadGrades.ID), RoadGrades.revision(), cut);
        Cached cached = CACHE.get(colony);
        if (cached != null && cached.signature().equals(signature)) {
            return cached.roads();
        }
        List<Road> roads = build(colony, cut);
        CACHE.put(colony, new Cached(signature, roads));
        return roads;
    }

    public static synchronized void forget() {
        CACHE.clear();
    }

    public static Optional<Road> find(Colony colony, UUID id) {
        if (colony == null || id == null) {
            return Optional.empty();
        }
        return of(colony).stream().filter(road -> road.id().equals(id)).findFirst();
    }

    public static List<Road> in(Colony colony, ResourceKey<Level> dimension) {
        return of(colony).stream().filter(road -> road.dimension().equals(dimension)).toList();
    }

    /** The columns every built road of the colony covers with its surface in the given dimension. */
    public static Set<DistrictPlan.Cell> cells(Colony colony, ResourceKey<Level> dimension) {
        Set<DistrictPlan.Cell> cells = new HashSet<>();
        for (Road road : in(colony, dimension)) {
            cells.addAll(columns(road));
        }
        return cells;
    }

    /** The horizontal columns one road's surface covers. */
    public static Set<DistrictPlan.Cell> columns(Road road) {
        Set<DistrictPlan.Cell> columns = new HashSet<>();
        for (BlockPos at : road.surface()) {
            columns.add(new DistrictPlan.Cell(at.getX(), at.getZ()));
        }
        return columns;
    }

    /** The four horizontal neighbours of one column. */
    public static List<DistrictPlan.Cell> neighbours(DistrictPlan.Cell cell) {
        List<DistrictPlan.Cell> neighbours = new ArrayList<>(4);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            neighbours.add(new DistrictPlan.Cell(cell.x() + side.getStepX(), cell.z() + side.getStepZ()));
        }
        return neighbours;
    }

    /** Whether a cell is a road column or touches one of its four horizontal neighbours. */
    public static boolean touches(Set<DistrictPlan.Cell> roadColumns, DistrictPlan.Cell cell) {
        if (roadColumns.contains(cell)) {
            return true;
        }
        for (DistrictPlan.Cell near : neighbours(cell)) {
            if (roadColumns.contains(near)) {
                return true;
            }
        }
        return false;
    }

    /** Whether any of the cells is a road column or touches one. */
    public static boolean touchesAny(Set<DistrictPlan.Cell> roadColumns, Collection<DistrictPlan.Cell> cells) {
        for (DistrictPlan.Cell cell : cells) {
            if (touches(roadColumns, cell)) {
                return true;
            }
        }
        return false;
    }

    /** The nearest accepted cell to a centre, nearest first and then natural order. */
    public static Optional<DistrictPlan.Cell> nearest(Collection<DistrictPlan.Cell> cells, DistrictPlan.Cell centre,
            Predicate<DistrictPlan.Cell> accept) {
        return cells.stream().filter(accept).min(Comparator.comparingInt(centre::distance)
            .thenComparing(Comparator.naturalOrder()));
    }

    /** The stable id under which a district's mounted surface street network is registered. */
    public static UUID networkId(UUID district) {
        return UUID.nameUUIDFromBytes(("folkways_core:street_network:" + district).getBytes(StandardCharsets.UTF_8));
    }

    private static List<Road> build(Colony colony, int segmentLength) {
        Map<UUID, District> byId = new HashMap<>();
        for (District district : Districts.all(colony)) {
            byId.put(district.id(), district);
        }
        Map<Key, Builder> builders = new LinkedHashMap<>();
        for (Building building : Buildings.all(colony)) {
            List<String> surfaceParts = surfaceParts(building);
            if (surfaceParts.isEmpty()) {
                continue;
            }
            ResourceKey<Level> dimension = dimensionOf(building.anchor());
            if (dimension == null) {
                continue;
            }
            UUID districtId = districtOwner(building);
            District district = districtId == null ? null : byId.get(districtId);
            boolean network = district != null && district.atlas() != null
                && !district.atlas().roads().streets().isEmpty();
            UUID id = network ? networkId(district.id()) : building.id();
            Optional<UUID> owner = network ? Optional.of(district.id()) : Optional.ofNullable(districtId);
            Optional<ResourceLocation> kind = district == null ? Optional.empty() : Optional.of(district.kind());
            Key key = new Key(id, dimension);
            Builder builder = builders.get(key);
            if (builder == null) {
                builder = new Builder(id, owner, network, false, dimension, network ? "" : building.name(), kind,
                    building.anchor().cell());
                builders.put(key, builder);
            }
            if (builder.site == null) {
                builder.site = building.anchor().cell();
            }
            if (builder.label.isEmpty()) {
                builder.label = building.name();
            }
            if (builder.districtKind.isEmpty() && kind.isPresent()) {
                builder.districtKind = kind;
            }
            builder.width = Math.max(builder.width, widthOf(building));
            String tier = tierOf(building);
            if (builder.tier.isEmpty()) {
                builder.tier = tier;
            }
            Set<BlockPos> surface = surfaceOf(building, surfaceParts);
            builder.cover.addAll(markCover(building.marks(), surfaceParts));
            builder.surface.addAll(surface);
            if (building.route().isPresent()) {
                List<Vec3> sample = RouteGeometry.sample(building.route().get().points(),
                    building.route().get().radii());
                List<Segment> segments = cut(sample, segmentLength);
                if (segments.isEmpty()) {
                    builder.unresolved("no_geometry");
                } else {
                    builder.segments.addAll(segments);
                    builder.cover.addAll(sampleCover(sample));
                }
            } else if (!network) {
                // A district road whose building kept no route still wrote its surface columns: derive its
                // centreline from those, on demand, so the street crowd sees a district road laid as printed
                // pieces. A hand-drawn legacy road outside any district keeps its no_route verdict.
                if (districtId != null) {
                    derivedSegments(builder, surface, segmentLength);
                }
                if (builder.segments.isEmpty()) {
                    builder.unresolved("no_route");
                }
            }
        }
        List<District> districts = new ArrayList<>(Districts.all(colony));
        districts.sort(Comparator.comparing(district -> district.id().toString()));
        for (District district : districts) {
            SurfaceRoads streets = district.atlas() == null ? SurfaceRoads.EMPTY : district.atlas().roads();
            Map<BlockPos, SurfaceRoads.Street> network = streets.streets();
            if (network.isEmpty()) {
                continue;
            }
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, district.dimension());
            UUID id = networkId(district.id());
            Key key = new Key(id, dimension);
            Builder builder = builders.computeIfAbsent(key, ignored -> new Builder(id, Optional.of(district.id()),
                true, false, dimension, "", Optional.of(district.kind()), null));
            if (builder.site == null) {
                builder.site = network.keySet().stream().min(BlockPos::compareTo).orElse(null);
            }
            builder.cover.addAll(streetCover(network));
            builder.surface.addAll(network.keySet());
            for (List<BlockPos> chain : chains(network)) {
                List<Vec3> sample = new ArrayList<>(chain.size());
                for (BlockPos node : chain) {
                    sample.add(new Vec3(node.getX() + 0.5D, node.getY() + 0.1D, node.getZ() + 0.5D));
                }
                builder.segments.addAll(cut(sample, segmentLength));
                builder.cover.addAll(sampleCover(sample));
            }
        }
        for (RoadMarks.MarkedRoad marked : RoadMarks.all(colony)) {
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, marked.dimension());
            UUID id = marked.id();
            Key key = new Key(id, dimension);
            Builder builder = new Builder(id, Optional.empty(), false, true, dimension, "", Optional.empty(), null);
            List<RoadMarks.Point> points = marked.cells().stream()
                .sorted(Comparator.comparingInt(RoadMarks.Point::x).thenComparingInt(RoadMarks.Point::z))
                .toList();
            for (RoadMarks.Point point : points) {
                BlockPos block = new BlockPos(point.x(), point.y(), point.z());
                if (builder.site == null) {
                    builder.site = block;
                }
                builder.surface.add(block);
                builder.cover.add(block);
                builder.cover.add(block.above());
                builder.cover.add(block.below());
            }
            builder.tier = "marked";
            builder.label = "";
            manualSegments(builder, points, segmentLength);
            builders.put(key, builder);
        }
        List<Road> roads = new ArrayList<>(builders.size());
        for (Builder builder : builders.values()) {
            double length = builder.segments.stream().mapToDouble(Segment::length).sum();
            builder.grade = RoadGrades.of(colony, builder.id, builder.width, length).token();
            roads.add(builder.toRoad());
        }
        roads.sort(Comparator.comparing((Road road) -> road.dimension().location().toString())
            .thenComparing(road -> road.id().toString()));
        return List.copyOf(roads);
    }

    /**
     * The mark part names a road style writes its walkable surface into. Every shipped road, bridge, dock and
     * mounted-road style has its own named part; styles unknown to this table fall back to the legacy rule (a path
     * whose name mentions road, street or bridge and whose surface part is not empty).
     */
    private static final Map<String, List<String>> SURFACE_PARTS = Map.ofEntries(
        Map.entry("road", List.of("surface")),
        Map.entry("arch_bridge", List.of("deck")),
        Map.entry("stone_arch_bridge", List.of("deck")),
        Map.entry("district_road", List.of("paving")),
        Map.entry("district_mount_road", List.of("deck")),
        Map.entry("district_suspension_bridge", List.of("deck")),
        Map.entry("district_wall_walkway", List.of("deck")),
        Map.entry("district_switchback_stair", List.of("deck")),
        Map.entry("district_cliff_transition", List.of("deck")),
        Map.entry("district_ceiling_transition", List.of("deck")),
        Map.entry("dock", List.of("deck", "landing")));

    /** The surface parts a building's pattern writes, empty when the building is not a road. */
    private static List<String> surfaceParts(Building building) {
        String source = building.source();
        if (!source.startsWith("pattern:")) {
            return List.of();
        }
        String path = patternPath(source).toLowerCase(Locale.ROOT);
        List<String> mapped = SURFACE_PARTS.get(path);
        if (mapped != null) {
            return surfaceOf(building, mapped).isEmpty() ? List.of() : mapped;
        }
        if (!path.contains("road") && !path.contains("street") && !path.contains("bridge")) {
            return List.of();
        }
        return building.marks().cells().getOrDefault("part:surface", List.of()).isEmpty()
            ? List.of() : List.of("surface");
    }

    private static Set<BlockPos> surfaceOf(Building building, List<String> parts) {
        Set<BlockPos> surface = new HashSet<>();
        for (String part : parts) {
            surface.addAll(building.marks().cells().getOrDefault("part:" + part, List.of()));
        }
        return surface;
    }

    private static String patternPath(String source) {
        String id = source.substring("pattern:".length());
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    private static String tierOf(Building building) {
        String path = patternPath(building.source());
        int slash = path.lastIndexOf('/');
        return slash >= 0 && slash + 1 < path.length() ? path.substring(slash + 1) : path;
    }

    private static double widthOf(Building building) {
        if (building.settings().contains("width")) {
            double width = building.settings().getDouble("width");
            if (Double.isFinite(width) && width > 0.0D) {
                return width;
            }
        }
        return 1.0D;
    }

    private static UUID districtOwner(Building building) {
        String raw = building.settings().getString("district:id");
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static ResourceKey<Level> dimensionOf(WorldPos pos) {
        return switch (pos.realm()) {
            case Realm.Dimension dimension -> dimension.id();
            case Realm.Frame ignored -> null;
        };
    }

    private static Set<BlockPos> markCover(Marks marks, List<String> parts) {
        Set<BlockPos> cover = new HashSet<>();
        for (String part : parts) {
            cover.addAll(marks.cells().getOrDefault("part:" + part, List.of()));
        }
        cover.addAll(marks.cells().getOrDefault("part:edge", List.of()));
        return cover;
    }

    private static Set<BlockPos> sampleCover(List<Vec3> sample) {
        Set<BlockPos> cover = new HashSet<>();
        for (Vec3 point : sample) {
            BlockPos block = BlockPos.containing(point.x, point.y, point.z);
            cover.add(block);
            cover.add(block.below());
            cover.add(block.above());
        }
        return cover;
    }

    private static Set<BlockPos> streetCover(Map<BlockPos, SurfaceRoads.Street> network) {
        Set<BlockPos> cover = new HashSet<>(network.keySet());
        for (Map.Entry<BlockPos, SurfaceRoads.Street> entry : network.entrySet()) {
            SurfaceRoads.Street street = entry.getValue();
            if (street.anchor() != null) {
                cover.add(street.anchor().block());
            }
            if (street.parent() != null) {
                cover.add(street.parent());
            }
            for (SurfaceCell support : street.supports()) {
                cover.add(support.block());
            }
        }
        return cover;
    }

    /**
     * Splits the parent-to-child streets into single-child chains. A branch ends a chain; the child starting each
     * branch is picked up in the second pass, so every edge is walked once.
     */
    /**
     * Derives a road's centreline from its written surface columns when no route was kept: the surface strip is
     * thinned to its centre line exactly as a painted road band is (the same {@link DistrictStrands} corners the
     * printing pass would have kept), sampled at the highest surface height of each corner. Nothing is stored; the
     * result feeds the same segment and cover lists a kept route would.
     */
    private static void derivedSegments(Builder builder, Set<BlockPos> surface, int segmentLength) {
        Map<DistrictPlan.Cell, Integer> heights = new LinkedHashMap<>();
        for (BlockPos at : surface) {
            heights.merge(new DistrictPlan.Cell(at.getX(), at.getZ()), at.getY(), Math::max);
        }
        for (DistrictStrands.Strand strand : DistrictStrands.of(new TreeSet<>(heights.keySet()))) {
            List<DistrictPlan.Cell> turns = strand.points();
            List<Vec3> sample = new ArrayList<>(Math.max(2, turns.size()));
            if (turns.size() == 1) {
                DistrictPlan.Cell only = turns.getFirst();
                double y = heights.get(only) + 0.1D;
                sample.add(new Vec3(only.x() + 0.25D, y, only.z() + 0.5D));
                sample.add(new Vec3(only.x() + 0.75D, y, only.z() + 0.5D));
            } else {
                for (DistrictPlan.Cell turn : turns) {
                    sample.add(new Vec3(turn.x() + 0.5D, heights.get(turn) + 0.1D, turn.z() + 0.5D));
                }
            }
            if (sample.size() < 2) {
                continue;
            }
            builder.segments.addAll(cut(sample, segmentLength));
            builder.cover.addAll(sampleCover(sample));
        }
    }

    /**
     * Cuts a manual road mark into centreline segments: the marked columns are walked as four-neighbour chains,
     * roots and leftovers starting their own chain, and a single isolated column gets a short segment so the road
     * stays resolvable for the crowd plan.
     */
    private static void manualSegments(Builder builder, List<RoadMarks.Point> points, int segmentLength) {
        Map<DistrictPlan.Cell, Integer> heights = new LinkedHashMap<>();
        for (RoadMarks.Point point : points) {
            heights.put(new DistrictPlan.Cell(point.x(), point.z()), point.y());
        }
        Set<DistrictPlan.Cell> cells = new TreeSet<>(heights.keySet());
        Map<DistrictPlan.Cell, List<DistrictPlan.Cell>> neighbours = new HashMap<>();
        for (DistrictPlan.Cell cell : cells) {
            List<DistrictPlan.Cell> near = new ArrayList<>();
            for (int[] step : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                DistrictPlan.Cell next = new DistrictPlan.Cell(cell.x() + step[0], cell.z() + step[1]);
                if (heights.containsKey(next)) {
                    near.add(next);
                }
            }
            near.sort(Comparator.naturalOrder());
            neighbours.put(cell, near);
        }
        Set<DistrictPlan.Cell> visited = new HashSet<>();
        List<List<DistrictPlan.Cell>> chains = new ArrayList<>();
        for (DistrictPlan.Cell root : cells) {
            if (neighbours.get(root).size() <= 1 && !visited.contains(root)) {
                walkManual(root, neighbours, visited, chains);
            }
        }
        for (DistrictPlan.Cell root : cells) {
            if (!visited.contains(root)) {
                walkManual(root, neighbours, visited, chains);
            }
        }
        for (List<DistrictPlan.Cell> chain : chains) {
            List<Vec3> sample = new ArrayList<>(chain.size());
            if (chain.size() == 1) {
                DistrictPlan.Cell only = chain.getFirst();
                double y = heights.get(only) + 0.1D;
                sample.add(new Vec3(only.x() + 0.25D, y, only.z() + 0.5D));
                sample.add(new Vec3(only.x() + 0.75D, y, only.z() + 0.5D));
            } else {
                for (DistrictPlan.Cell cell : chain) {
                    sample.add(new Vec3(cell.x() + 0.5D, heights.get(cell) + 0.1D, cell.z() + 0.5D));
                }
            }
            builder.segments.addAll(cut(sample, segmentLength));
            builder.cover.addAll(sampleCover(sample));
        }
    }

    private static void walkManual(DistrictPlan.Cell start, Map<DistrictPlan.Cell, List<DistrictPlan.Cell>> neighbours,
            Set<DistrictPlan.Cell> visited, List<List<DistrictPlan.Cell>> chains) {
        List<DistrictPlan.Cell> chain = new ArrayList<>();
        DistrictPlan.Cell at = start;
        while (at != null && visited.add(at)) {
            chain.add(at);
            List<DistrictPlan.Cell> next = neighbours.getOrDefault(at, List.of()).stream()
                .filter(cell -> !visited.contains(cell)).toList();
            at = next.size() == 1 ? next.getFirst() : null;
        }
        if (!chain.isEmpty()) {
            chains.add(List.copyOf(chain));
        }
    }

    private static List<List<BlockPos>> chains(Map<BlockPos, SurfaceRoads.Street> streets) {
        Map<BlockPos, List<BlockPos>> children = new HashMap<>();
        Set<BlockPos> roots = new TreeSet<>(BlockPos::compareTo);
        for (Map.Entry<BlockPos, SurfaceRoads.Street> entry : streets.entrySet()) {
            BlockPos at = entry.getKey();
            BlockPos parent = entry.getValue().parent();
            if (parent == null || parent.equals(at) || !streets.containsKey(parent)) {
                roots.add(at);
            } else {
                children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(at);
            }
        }
        children.values().forEach(list -> list.sort(BlockPos::compareTo));
        Set<BlockPos> visited = new HashSet<>();
        List<List<BlockPos>> chains = new ArrayList<>();
        for (BlockPos root : roots) {
            walk(root, streets, children, visited, chains);
        }
        for (BlockPos at : new TreeSet<>(streets.keySet())) {
            if (!visited.contains(at)) {
                walk(at, streets, children, visited, chains);
            }
        }
        return chains;
    }

    private static void walk(BlockPos start, Map<BlockPos, SurfaceRoads.Street> streets,
            Map<BlockPos, List<BlockPos>> children, Set<BlockPos> visited, List<List<BlockPos>> chains) {
        List<BlockPos> chain = new ArrayList<>();
        BlockPos at = start;
        while (at != null && streets.containsKey(at) && visited.add(at)) {
            chain.add(at);
            List<BlockPos> next = children.getOrDefault(at, List.of()).stream()
                .filter(child -> !visited.contains(child)).toList();
            at = next.size() == 1 ? next.getFirst() : null;
        }
        if (chain.size() >= 2) {
            chains.add(List.copyOf(chain));
        }
    }

    static List<Segment> cut(List<Vec3> points, int maxLength) {
        List<Segment> segments = new ArrayList<>();
        for (int at = 0; at + 1 < points.size(); at++) {
            Vec3 start = points.get(at);
            Vec3 end = points.get(at + 1);
            double length = start.distanceTo(end);
            if (length < 1.0E-6D) {
                continue;
            }
            int pieces = Math.max(1, (int) Math.ceil(length / Math.max(1, maxLength)));
            Vec3 previous = start;
            for (int piece = 1; piece <= pieces; piece++) {
                Vec3 next = piece == pieces ? end : start.lerp(end, (double) piece / pieces);
                double pieceLength = previous.distanceTo(next);
                if (pieceLength >= 1.0E-6D) {
                    segments.add(new Segment(segments.size(), previous, next, pieceLength));
                    previous = next;
                }
            }
        }
        if (segments.size() > 2048) {
            return List.copyOf(segments.subList(0, 2048));
        }
        return List.copyOf(segments);
    }

    private static final class Builder {
        final UUID id;
        final Optional<UUID> district;
        final boolean network;
        final boolean marked;
        final ResourceKey<Level> dimension;
        String label;
        Optional<ResourceLocation> districtKind;
        String tier = "";
        String grade = "branch";
        double width = 1.0D;
        BlockPos site;
        final List<Segment> segments = new ArrayList<>();
        final Set<BlockPos> cover = new HashSet<>();
        final Set<BlockPos> surface = new HashSet<>();
        String unresolvedReason = "";

        Builder(UUID id, Optional<UUID> district, boolean network, boolean marked,
                ResourceKey<Level> dimension, String label, Optional<ResourceLocation> districtKind, BlockPos site) {
            this.id = id;
            this.district = district;
            this.network = network;
            this.marked = marked;
            this.dimension = dimension;
            this.label = label == null ? "" : label;
            this.districtKind = districtKind == null ? Optional.empty() : districtKind;
            this.site = site;
        }

        void unresolved(String reason) {
            if (unresolvedReason.isEmpty()) {
                unresolvedReason = reason;
            }
        }

        Road toRoad() {
            boolean resolvable = !segments.isEmpty();
            List<Segment> indexed = new ArrayList<>(segments.size());
            for (int at = 0; at < segments.size(); at++) {
                Segment segment = segments.get(at);
                indexed.add(new Segment(at, segment.start(), segment.end(), segment.length()));
            }
            String reason = resolvable ? "" : (unresolvedReason.isEmpty() ? "no_geometry" : unresolvedReason);
            BlockPos at = site == null ? BlockPos.ZERO : site;
            return new Road(id, district, network, marked, dimension, label, districtKind, tier, grade, width,
                resolvable, reason, at, indexed, cover, surface);
        }
    }
}
