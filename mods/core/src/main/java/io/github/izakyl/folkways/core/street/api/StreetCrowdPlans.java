package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.build.RoadGrades;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Derives each street's crowd density and walker targets from the street graph on demand, caching per colony and
 * dimension against the revisions of everything it read (buildings, districts, policies, settings and the scenery
 * layer). Nothing here runs per tick or on load; a cached plan is only rebuilt after one of those inputs changed.
 * The along-road scenery, footfall, environment and grade readings come from {@link RoadEnvironment}.
 */
public final class StreetCrowdPlans {

    /** The street plans of one dimension, and whether the configured segment budget cut them short. */
    public record Computed(List<StreetCrowdPlan> plans, boolean truncated) {
        public Computed {
            plans = List.copyOf(plans);
        }
    }

    private record Signature(long buildings, long districts, long policies, long settings, long scenery,
            long roadGrades, long roadHierarchy, int environment, long adjacent) {
    }

    private record Entry(Signature signature, Computed computed) {
    }

    private static final ResourceLocation BUILDINGS_STORE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "buildings");
    private static final Map<Colony, Map<ResourceKey<Level>, Entry>> CACHE = new WeakHashMap<>();

    private StreetCrowdPlans() {
    }

    public static synchronized Computed current(Colony colony, ServerLevel level) {
        StreetCrowdSettings settings = StreetCrowdSettings.current();
        // Day, night and rain change the environment factor the plan bakes into its segments; with the switch off
        // the factor is a constant one, so the default configuration keeps its cache across time and weather.
        int environment = settings.environmentEnabled()
            ? (level.isDay() ? 1 : 0) | (level.isRaining() ? 2 : 0) : 0;
        Signature signature = new Signature(colony.keptRevision(BUILDINGS_STORE), Districts.revision(colony),
            colony.keptRevision(StreetCrowdPolicies.ID), settings.revision(), FacilityMetricField.revision(FacilityMetric.SCENERY),
            colony.keptRevision(RoadGrades.ID), RoadGrades.revision(), environment,
            StreetAdjacentBonuses.revision());
        Map<ResourceKey<Level>, Entry> byDimension = CACHE.computeIfAbsent(colony, ignored -> new HashMap<>());
        Entry cached = byDimension.get(level.dimension());
        if (cached != null && cached.signature().equals(signature)) {
            return cached.computed();
        }
        Computed computed = compute(level, colony, settings, Roads.of(colony, settings.segmentLength()),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings());
        byDimension.put(level.dimension(), new Entry(signature, computed));
        return computed;
    }

    /** Uncached derivation for the given settings and sources; meant for tests and diagnostics. */
    public static Computed plan(ServerLevel level, Colony colony, StreetCrowdSettings settings,
            StreetScenerySource scenery, FootfallSource footfall) {
        return compute(level, colony, settings, Roads.of(colony, settings.segmentLength()), scenery, footfall);
    }

    /**
     * One segment's crowd density: the clamped density multiplied by one plus an adjacent facility's crowd bonus,
     * held to the 0-1 range. A zero or negative bonus leaves the density unchanged.
     */
    public static double crowdDensity(double density, double crowdBonus) {
        double clamped = Math.max(0.0D, Math.min(1.0D, density));
        if (!Double.isFinite(clamped) || !Double.isFinite(crowdBonus) || crowdBonus <= 0.0D) {
            return clamped;
        }
        return Math.max(0.0D, Math.min(1.0D, clamped * (1.0D + crowdBonus)));
    }

    public static synchronized void forget() {
        CACHE.clear();
        Roads.forget();
        RoadGrades.forget();
        StreetCrowdPolicies.forget();
        FacilityInfluences.forgetAll();
    }

    private static Computed compute(ServerLevel level, Colony colony, StreetCrowdSettings settings,
            List<Roads.Road> graph, StreetScenerySource scenery, FootfallSource footfall) {
        int budget = settings.maxSegments();
        boolean truncated = false;
        List<StreetCrowdPlan> plans = new ArrayList<>();
        for (Roads.Road street : graph) {
            if (!street.dimension().equals(level.dimension())) {
                continue;
            }
            StreetCrowdPolicy policy = StreetCrowdPolicies.of(colony, street.id());
            double widthFactor = settings.densityFactor(street.width(), street.tier());
            double policyFactor = switch (policy) {
                case NORMAL -> 1.0D;
                case REDUCED -> settings.reducedRatio();
                case NONE -> 0.0D;
            };
            double gradeFactor = RoadEnvironment.gradeFactor(street.grade());
            double effectiveBase = settings.baseDensity() * widthFactor * gradeFactor;
            List<StreetCrowdPlan.SegmentPlan> segmentPlans = new ArrayList<>();
            double totalLength = 0.0D;
            for (Roads.Segment segment : street.segments()) {
                if (segmentPlans.size() >= budget) {
                    truncated = true;
                    break;
                }
                double sceneryValue = 0.0D;
                double footfallValue = 0.0D;
                if (effectiveBase > 0.0D && policyFactor > 0.0D) {
                    if (settings.sceneryWeight() > 0.0D) {
                        sceneryValue = RoadEnvironment.scenery(level, colony, segment, settings, scenery);
                    }
                    if (settings.footfallEnabled() && settings.footfallWeight() > 0.0D) {
                        footfallValue = RoadEnvironment.footfall(level, colony, segment, settings, footfall);
                    }
                }
                double environment = RoadEnvironment.environment(level, segment, settings);
                double raw = effectiveBase
                    * (1.0D + settings.sceneryWeight() * sceneryValue + settings.footfallWeight() * footfallValue);
                double clamped = Math.max(settings.minDensity(), Math.min(settings.maxDensity(), raw));
                double density = crowdDensity(clamped * environment * policyFactor,
                    StreetAdjacentBonuses.at(level, colony, segment.start(), segment.end()).crowd());
                int target = (int) Math.round(density * segment.length() / 16.0D);
                segmentPlans.add(new StreetCrowdPlan.SegmentPlan(segmentPlans.size(), segment.start(),
                    segment.end(), segment.length(), density, target, sceneryValue, footfallValue, environment,
                    widthFactor, policyFactor));
                totalLength += segment.length();
            }
            plans.add(new StreetCrowdPlan(street.id(), street.district(), street.label(), street.dimension(),
                street.site(), street.tier(), street.width(), street.resolvable(), street.unresolvedReason(),
                policy, totalLength, segmentPlans));
        }
        return new Computed(plans, truncated);
    }
}
