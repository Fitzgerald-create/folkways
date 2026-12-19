package io.github.izakyl.folkways.core.front.engine.colony;

import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.core.front.engine.Enrollments;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.world.api.WorldSpaces;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Applies a finished node edit to a saved path: replaces the claim's points and corner radii, and marks any road
 * already standing from the old line for rebuilding. It never lays a block itself: a road is only relaid when its
 * order is taken up again.
 */
public final class PathEdits {

    /** What became of an edit: whether it was taken, and how many standing roads now wait to be rebuilt. */
    public record Result(boolean applied, int roadsMarked) {

        public static final Result REFUSED = new Result(false, 0);
    }

    private PathEdits() {
    }

    public static Result apply(ServerLevel level, Colony colony, UUID pathId, List<BlockPos> points,
            List<Double> radii) {
        Optional<Claim> found = colony.claim(pathId);
        if (found.isEmpty() || !(found.get().what() instanceof Claimed.Line line)) {
            return Result.REFUSED;
        }
        Claim claim = found.get();
        Optional<Delegation> declared = Enrollments.delegation(claim.owner());
        if (declared.isEmpty() || !(declared.get().shape() instanceof Shape.Path shape)
                || declared.get().disabledReason().isPresent()) {
            return Result.REFUSED;
        }
        if (points.size() < 2 || points.size() > shape.maxPoints()) {
            return Result.REFUSED;
        }
        List<WorldPos> addressed = new ArrayList<>(points.size());
        for (BlockPos point : points) {
            WorldPos where = WorldPos.of(level, point);
            if (!where.in(level.dimension())) {
                return Result.REFUSED;
            }
            addressed.add(where);
        }
        List<Double> normalized = RouteGeometry.normalizeRadii(points.size(), radii);
        Claimed.Line next = new Claimed.Line(addressed, normalized);
        if (next.equals(line)) {
            return new Result(true, 0);
        }
        List<BlockPos> oldPoints = line.points().stream()
            .map(point -> WorldSpaces.storage(level, point).orElse(null))
            .filter(Objects::nonNull)
            .toList();
        List<Double> oldRadii = oldPoints.size() == line.points().size() ? line.radii() : List.of();
        colony.putLine(pathId, claim.owner(), next);
        int marked = BuildPresence.markPathChanged(colony, level, oldPoints, oldRadii);
        return new Result(true, marked);
    }
}
