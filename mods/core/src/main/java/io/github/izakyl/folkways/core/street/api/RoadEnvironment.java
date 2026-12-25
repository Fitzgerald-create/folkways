package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.RoadGrades;
import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricValue;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * The shared road environment read: sampled SCENERY, footfall, the day/night/weather environment factor and the
 * main/branch grade factor along a road. {@link StreetCrowdPlans} reads its crowd density through here and
 * {@link FacilityInfluences} reads the same samples for a road's influence report, so both read the same metric
 * points, the same nearby completed buildings and the same coefficients. Nothing here writes state or caches.
 */
public final class RoadEnvironment {

    /** The most roadside samples one influence report reads, as before. */
    public static final int MAX_SAMPLES = 512;

    private RoadEnvironment() {
    }

    /** The local SCENERY metric reading at one point. */
    public static FacilityMetricValue scenery(ServerLevel level, BlockPos at) {
        return FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(), at);
    }

    /** The evenly spaced half-step sample points of one segment, read at {@code samples} points (at least one). */
    public static List<BlockPos> scenerySamples(Vec3 from, Vec3 to, int samples) {
        int count = Math.max(1, samples);
        List<BlockPos> points = new ArrayList<>(count);
        for (int at = 0; at < count; at++) {
            double t = (at + 0.5D) / count;
            Vec3 point = from.lerp(to, t);
            points.add(BlockPos.containing(point.x, point.y, point.z));
        }
        return points;
    }

    /** The deduplicated SCENERY sample points along a whole road, bounded by {@link #MAX_SAMPLES}. */
    public static Set<BlockPos> scenerySamples(Roads.Road road, StreetCrowdSettings settings) {
        int perSegment = Math.max(1, settings.scenerySamples());
        Set<BlockPos> samples = new LinkedHashSet<>();
        for (Roads.Segment segment : road.segments()) {
            for (BlockPos point : scenerySamples(segment.start(), segment.end(), perSegment)) {
                if (samples.size() >= MAX_SAMPLES) {
                    break;
                }
                samples.add(point);
            }
        }
        if (samples.isEmpty()) {
            samples.add(road.site());
        }
        return samples;
    }

    /** The average normalized SCENERY reading over one segment's sample points. */
    public static double sceneryValue(ServerLevel level, Vec3 from, Vec3 to, int samples) {
        List<BlockPos> points = scenerySamples(from, to, samples);
        double total = 0.0D;
        for (BlockPos point : points) {
            total += scenery(level, point).value();
        }
        return total / points.size();
    }

    /** One segment's clamped 0-1 scenery reading through the given source (the shared source by default). */
    public static double scenery(ServerLevel level, Roads.Segment segment, StreetCrowdSettings settings,
            StreetScenerySource source) {
        return clamp01(source.value(level, segment.start(), segment.end(), settings.scenerySamples()));
    }

    /**
     * One segment's scenery reading for a colony: the sampled 0-1 reading plus any adjacent facility trait bonus
     * ({@link StreetAdjacentBonuses}), held to the 0-1 range.
     */
    public static double scenery(ServerLevel level, Colony colony, Roads.Segment segment,
            StreetCrowdSettings settings, StreetScenerySource source) {
        double reading = scenery(level, segment, settings, source);
        return clamp01(reading + StreetAdjacentBonuses.at(level, colony, segment.start(), segment.end()).scenery());
    }

    /** The middle block of one segment, used as its footfall sample point. */
    public static BlockPos segmentMidpoint(Roads.Segment segment) {
        Vec3 middle = segment.start().add(segment.end()).scale(0.5D);
        return BlockPos.containing(middle.x, middle.y, middle.z);
    }

    /** The deduplicated midpoint sample points along a whole road, bounded by {@link #MAX_SAMPLES}. */
    public static List<BlockPos> footfallSamples(Roads.Road road) {
        Set<BlockPos> samples = new LinkedHashSet<>();
        for (Roads.Segment segment : road.segments()) {
            samples.add(segmentMidpoint(segment));
            if (samples.size() >= MAX_SAMPLES) {
                break;
            }
        }
        if (samples.isEmpty()) {
            samples.add(road.site());
        }
        return List.copyOf(samples);
    }

    /** Completed buildings in this level within the configured footfall radius of any sample point. */
    public static List<Building> footfallBuildings(ServerLevel level, Colony colony, Collection<BlockPos> samples,
            StreetCrowdSettings settings) {
        if (!settings.footfallEnabled() || samples.isEmpty()) {
            return List.of();
        }
        double radius = settings.footfallRadius();
        double radiusSqr = radius * radius;
        List<Building> found = new ArrayList<>();
        for (Building building : Buildings.all(colony)) {
            if (!building.anchor().in(level) || SubareaBuilds.isSubareaBuilding(building.source())) {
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
            if (near) {
                found.add(building);
            }
        }
        return found;
    }

    /** Completed buildings near a whole road, sampled at its segment midpoints with the same radius test. */
    public static List<Building> roadFootfallBuildings(ServerLevel level, Colony colony, Roads.Road road,
            StreetCrowdSettings settings) {
        if (!settings.footfallEnabled()) {
            return List.of();
        }
        return footfallBuildings(level, colony, footfallSamples(road), settings);
    }

    /** The normalized 0-1 footfall reading at one point from the completed buildings near it. */
    public static double footfallValue(ServerLevel level, Colony colony, BlockPos at, StreetCrowdSettings settings) {
        if (!settings.footfallEnabled()) {
            return 0.0D;
        }
        int count = footfallBuildings(level, colony, List.of(at), settings).size();
        return Math.min(1.0D, count / settings.footfallCap());
    }

    /** One segment's clamped 0-1 footfall reading through the given source (the shared source by default). */
    public static double footfall(ServerLevel level, Colony colony, Roads.Segment segment,
            StreetCrowdSettings settings, FootfallSource source) {
        return clamp01(source.value(level, colony, segmentMidpoint(segment), settings));
    }

    /** The per-building footfall strength the influence report uses for one nearby completed building. */
    public static double footfallStrength(StreetCrowdSettings settings) {
        double cap = settings.footfallCap();
        return Double.isFinite(cap) && cap > 0.0D ? Math.min(1.0D, 1.0D / cap) : 1.0D;
    }

    /** The environment factor of one road segment: day/night, and rain or snow when enabled. */
    public static double environment(ServerLevel level, Roads.Segment segment, StreetCrowdSettings settings) {
        if (!settings.environmentEnabled()) {
            return 1.0D;
        }
        double ratio = level.isDay() ? settings.dayRatio() : settings.nightRatio();
        if (level.isRaining()) {
            boolean snow = level.getBiome(segmentMidpoint(segment)).value().getBaseTemperature() < 0.15F;
            ratio *= snow ? settings.snowRatio() : settings.rainRatio();
        }
        return Math.max(0.0D, ratio);
    }

    /** The main/branch road density coefficient for a road's grade token. */
    public static double gradeFactor(String grade) {
        RoadGrades.Grade parsed = RoadGrades.Grade.parse(grade).orElse(RoadGrades.Grade.BRANCH);
        return 1.0D + RoadGrades.current().mainDensityBonus() * (parsed == RoadGrades.Grade.MAIN ? 1.0D : 0.0D);
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value)) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }
}
