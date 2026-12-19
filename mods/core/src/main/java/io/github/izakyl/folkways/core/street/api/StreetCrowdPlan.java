package io.github.izakyl.folkways.core.street.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The derived crowd plan of one road in one dimension: per-segment density, target walkers and its factors. */
public record StreetCrowdPlan(UUID owner, Optional<UUID> district, String label, ResourceKey<Level> dimension,
        BlockPos site, String tier, double width, boolean resolvable, String unresolvedReason,
        StreetCrowdPolicy policy, double length, List<SegmentPlan> segments) {

    public record SegmentPlan(int index, Vec3 start, Vec3 end, double length, double density, int target,
            double scenery, double footfall, double environment, double widthFactor, double policyFactor) {
    }

    public StreetCrowdPlan {
        district = district == null ? Optional.empty() : district;
        segments = List.copyOf(segments);
    }
}
