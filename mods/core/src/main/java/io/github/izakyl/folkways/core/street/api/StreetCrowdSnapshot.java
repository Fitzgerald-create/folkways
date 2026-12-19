package io.github.izakyl.folkways.core.street.api;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The wire form of the crowd plan for one colony and dimension: only what the client needs to draw walkers on the
 * streets without any server entity or world write. Bounded so a packet can never carry unbounded collections.
 */
public record StreetCrowdSnapshot(UUID colony, ResourceKey<Level> dimension, boolean truncated, int maxWalkers,
        double renderDistance, List<Street> streets) {

    public static final int MOST_STREETS = 1024;
    public static final int MOST_SEGMENTS = 4096;
    public static final int MOST_WALKERS = 4096;

    public record Street(UUID owner, boolean resolvable, StreetCrowdPolicy policy, double width, double length,
            List<Segment> segments) {
        public Street {
            segments = List.copyOf(segments);
        }
    }

    public record Segment(Vec3 start, Vec3 end, double density, int target) {
    }

    public StreetCrowdSnapshot {
        streets = List.copyOf(streets);
    }

    public static StreetCrowdSnapshot of(UUID colony, ResourceKey<Level> dimension,
            StreetCrowdPlans.Computed computed, StreetCrowdSettings settings) {
        boolean truncated = computed.truncated();
        int maxSegments = Math.min(MOST_SEGMENTS, Math.max(1, settings.maxSegments()));
        List<Street> streets = new ArrayList<>();
        int segmentsLeft = maxSegments;
        for (StreetCrowdPlan plan : computed.plans()) {
            if (!plan.dimension().equals(dimension)) {
                continue;
            }
            if (streets.size() >= MOST_STREETS) {
                truncated = true;
                break;
            }
            List<Segment> segments = new ArrayList<>();
            for (StreetCrowdPlan.SegmentPlan segment : plan.segments()) {
                if (segmentsLeft <= 0) {
                    truncated = true;
                    break;
                }
                segments.add(new Segment(segment.start(), segment.end(), segment.density(), segment.target()));
                segmentsLeft--;
            }
            streets.add(new Street(plan.owner(), plan.resolvable(), plan.policy(), plan.width(), plan.length(),
                segments));
        }
        double renderDistance = Math.max(0.0D, settings.renderDistance());
        int maxWalkers = Math.max(0, Math.min(MOST_WALKERS, settings.maxWalkers()));
        return new StreetCrowdSnapshot(colony, dimension, truncated, maxWalkers, renderDistance, streets);
    }
}
