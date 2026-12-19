package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Marks;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.build.district.SurfaceRoads;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.world.api.Realm;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The street graph the crowd layer derives from what already exists: built road facilities keep the marked route
 * they were laid along, and street districts keep their surface street network. Nothing here is a second road
 * generator or pipeline; it only reads W37 route geometry, the roads' own marks and the district atlas streets, and
 * caches the derivation against the kept-bag revisions it read.
 */
public final class StreetGraph {

    /** Where a street came from: a single built road, or a district's painted roads and street network. */
    public enum Source {
        ROAD, DISTRICT
    }

    /** One walkable stretch of a street centreline, cut to the configured segment length. */
    public record Segment(int index, Vec3 start, Vec3 end, double length) {
    }

    /** One derived street: its owner (the facility id whose card changes its policy), geometry and coverage. */
    public record Street(UUID owner, ResourceKey<Level> dimension, Source source, String label, String tier,
            double width, boolean resolvable, String unresolvedReason, BlockPos site, List<Segment> segments,
            Set<BlockPos> cover) {

        public Street {
            segments = List.copyOf(segments);
            cover = Set.copyOf(cover);
        }
    }

    private record Signature(long buildings, long districts, long settings) {
    }

    private record Cached(Signature signature, List<Street> streets) {
    }

    private record OwnerKey(UUID owner, ResourceKey<Level> dimension) {
    }

    private static final ResourceLocation BUILDINGS_STORE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "buildings");
    private static final Map<Colony, Cached> CACHE = new WeakHashMap<>();

    private StreetGraph() {
    }

    public static synchronized List<Street> of(Colony colony) {
        return of(colony, StreetCrowdSettings.current());
    }

    /** Builds the graph for explicit settings; only the active settings reuse the cache. */
    public static synchronized List<Street> of(Colony colony, StreetCrowdSettings settings) {
        if (!settings.equals(StreetCrowdSettings.current())) {
            return build(colony, settings);
        }
        Signature signature = new Signature(colony.keptRevision(BUILDINGS_STORE), Districts.revision(colony),
            StreetCrowdSettings.revision());
        Cached cached = CACHE.get(colony);
        if (cached != null && cached.signature().equals(signature)) {
            return cached.streets();
        }
        List<Street> streets = build(colony, settings);
        CACHE.put(colony, new Cached(signature, streets));
        return streets;
    }

    public static synchronized void forget() {
        CACHE.clear();
    }

    private static List<Street> build(Colony colony, StreetCrowdSettings settings) {
        Map<OwnerKey, Builder> builders = new LinkedHashMap<>();
        for (Building building : Buildings.all(colony)) {
            if (!isRoad(building)) {
                continue;
            }
            ResourceKey<Level> dimension = dimensionOf(building.anchor());
            if (dimension == null) {
                continue;
            }
            UUID district = districtOwner(building);
            UUID owner = district == null ? building.id() : district;
            Source source = district == null ? Source.ROAD : Source.DISTRICT;
            OwnerKey key = new OwnerKey(owner, dimension);
            Builder builder = builders.computeIfAbsent(key, ignored -> new Builder(owner, dimension, source,
                building.name(), building.anchor().cell()));
            if (builder.site == null) {
                builder.site = building.anchor().cell();
            }
            if (builder.label.isEmpty()) {
                builder.label = building.name();
            }
            builder.width = Math.max(builder.width, widthOf(building));
            String tier = tierOf(building);
            if (builder.tier.isEmpty()) {
                builder.tier = tier;
            }
            builder.cover.addAll(markCover(building.marks()));
            if (building.route().isPresent()) {
                List<Vec3> sample = RouteGeometry.sample(building.route().get().points(),
                    building.route().get().radii());
                List<Segment> segments = cut(sample, settings.segmentLength());
                if (segments.isEmpty()) {
                    builder.unresolved("no_geometry");
                } else {
                    builder.segments.addAll(segments);
                    builder.cover.addAll(sampleCover(sample));
                }
            } else {
                builder.unresolved("no_route");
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
            OwnerKey key = new OwnerKey(district.id(), dimension);
            Builder builder = builders.computeIfAbsent(key, ignored -> new Builder(district.id(), dimension,
                Source.DISTRICT, district.kind().toString(), null));
            builder.label = district.kind().toString();
            builder.source = Source.DISTRICT;
            if (builder.site == null) {
                builder.site = network.keySet().stream().min(BlockPos::compareTo).orElse(null);
            }
            builder.cover.addAll(streetCover(network));
            for (List<BlockPos> chain : chains(network)) {
                List<Vec3> sample = new ArrayList<>(chain.size());
                for (BlockPos node : chain) {
                    sample.add(new Vec3(node.getX() + 0.5D, node.getY() + 0.1D, node.getZ() + 0.5D));
                }
                builder.segments.addAll(cut(sample, settings.segmentLength()));
                builder.cover.addAll(sampleCover(sample));
            }
        }
        List<Street> streets = new ArrayList<>(builders.size());
        for (Builder builder : builders.values()) {
            streets.add(builder.toStreet());
        }
        streets.sort(Comparator.comparing((Street street) -> street.dimension().location().toString())
            .thenComparing(street -> street.owner().toString()));
        return List.copyOf(streets);
    }

    private static boolean isRoad(Building building) {
        String source = building.source();
        if (!source.startsWith("pattern:")) {
            return false;
        }
        String path = patternPath(source).toLowerCase(Locale.ROOT);
        if (!path.contains("road") && !path.contains("street") && !path.contains("bridge")) {
            return false;
        }
        return !building.marks().cells().getOrDefault("part:surface", List.of()).isEmpty();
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

    private static Set<BlockPos> markCover(Marks marks) {
        Set<BlockPos> cover = new HashSet<>();
        cover.addAll(marks.cells().getOrDefault("part:surface", List.of()));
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
    static List<List<BlockPos>> chains(Map<BlockPos, SurfaceRoads.Street> streets) {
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
        final UUID owner;
        final ResourceKey<Level> dimension;
        Source source;
        String label;
        String tier = "";
        double width = 1.0D;
        BlockPos site;
        final List<Segment> segments = new ArrayList<>();
        final Set<BlockPos> cover = new HashSet<>();
        String unresolvedReason = "";

        Builder(UUID owner, ResourceKey<Level> dimension, Source source, String label, BlockPos site) {
            this.owner = owner;
            this.dimension = dimension;
            this.source = source;
            this.label = label == null ? "" : label;
            this.site = site;
        }

        void unresolved(String reason) {
            if (unresolvedReason.isEmpty()) {
                unresolvedReason = reason;
            }
        }

        Street toStreet() {
            boolean resolvable = !segments.isEmpty();
            List<Segment> indexed = new ArrayList<>(segments.size());
            for (int at = 0; at < segments.size(); at++) {
                Segment segment = segments.get(at);
                indexed.add(new Segment(at, segment.start(), segment.end(), segment.length()));
            }
            String reason = resolvable ? "" : (unresolvedReason.isEmpty() ? "no_geometry" : unresolvedReason);
            BlockPos at = site == null ? BlockPos.ZERO : site;
            return new Street(owner, dimension, source, label, tier, width, resolvable, reason, at,
                indexed, cover);
        }
    }
}
