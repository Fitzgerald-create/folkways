package io.github.izakyl.folkways.core.build;

import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Already confirmed drawings from other colony work, with no reusable blueprint to keep afterwards. */
public final class BuildOrders {

    private BuildOrders() {
    }

    public static boolean fileOnce(Colony colony, ServerLevel level, Blueprint blueprint, WorldPos anchor) {
        return colony.service(BuildContent.ID, BuildPresence.class)
            .map(presence -> presence.fileOnce(level, blueprint, anchor.block(level)).isPresent())
            .orElse(false);
    }

    static boolean demolish(Colony colony, ServerLevel level, Set<BlockPos> cells, UUID district) {
        if (cells.isEmpty()) {
            return true;
        }
        BlockPos origin = cells.stream().reduce(BlockPos::min).orElseThrow();
        List<BlueprintBlock> blocks = cells.stream()
            .map(at -> new BlueprintBlock(at.subtract(origin), Blocks.AIR.defaultBlockState())).toList();
        return BlueprintVolume.around(blocks.stream().map(BlueprintBlock::offset).toList()).map(volume -> {
            Blueprint blueprint = new Blueprint(UUID.randomUUID(), "District demolition", blocks, List.of(),
                List.of(), volume, level.getGameTime(), true);
            return colony.service(BuildContent.ID, BuildPresence.class)
                .map(presence -> presence.fileOnce(level, blueprint, origin, "demolition:" + district)
                    .map(order -> {
                        presence.expectDemolition(order.id(), cells.stream().collect(java.util.stream.Collectors.toMap(
                            at -> at, level::getBlockState)));
                        return true;
                    }).orElse(false))
                .orElse(false);
        }).orElse(false);
    }

    public static List<Set<BlockPos>> excavations(Colony colony, ServerLevel level) {
        return colony.service(BuildContent.ID, BuildPresence.class)
            .map(presence -> presence.excavations(level)).orElse(List.of());
    }

    /** Whether an order filed for a drawing of that name is still out, anchored inside the box. */
    public static boolean openWithin(Colony colony, ServerLevel level, String name, BoundingBox box) {
        return colony.service(BuildContent.ID, BuildPresence.class)
            .map(presence -> presence.openWithin(level, name, box)).orElse(false);
    }

    /** Files a subarea's structure order under its source and after whatever must finish first. */
    public static Optional<UUID> fileSubarea(Colony colony, ServerLevel level, Blueprint blueprint, WorldPos anchor,
            String source, Set<UUID> after) {
        return colony.service(BuildContent.ID, BuildPresence.class)
            .flatMap(presence -> presence.fileOnce(level, blueprint, anchor.block(level), source, after))
            .map(BlueprintBuildOrder::id);
    }

    /** Files a subarea's demolition order and remembers which still-matching blocks may be taken down. */
    public static Optional<UUID> fileSubareaDemolition(Colony colony, ServerLevel level, Blueprint blueprint,
            WorldPos anchor, String source, Map<BlockPos, BlockState> matching) {
        return colony.service(BuildContent.ID, BuildPresence.class).flatMap(presence ->
            presence.fileOnce(level, blueprint, anchor.block(level), source, Set.of()).map(order -> {
                presence.expectDemolition(order.id(), matching);
                return order.id();
            }));
    }

    /** How many orders still fit on the book: cancelled orders awaiting cleanup count as standing. */
    public static int freeOrders(Colony colony) {
        return colony.service(BuildContent.ID, BuildPresence.class).map(BuildPresence::freeOrders).orElse(0);
    }

    /** Takes back an order filed earlier in the same state change, without a cancelled cleanup pass. */
    public static void discardOrder(Colony colony, UUID order) {
        if (order != null) {
            colony.service(BuildContent.ID, BuildPresence.class).ifPresent(presence -> presence.discard(order));
        }
    }

    /** One snapshot of every open order anchored in the level, for the under-construction check. */
    public static List<SubareaBuilds.OpenOrder> openOrders(Colony colony, ServerLevel level) {
        return colony.service(BuildContent.ID, BuildPresence.class)
            .map(presence -> presence.openOrders(level)).orElse(List.of());
    }

    /** Open subarea orders of one district: how many, and the cells placed so far and in total. */
    public static int[] subareaProgress(Colony colony, ServerLevel level, UUID district) {
        return colony.service(BuildContent.ID, BuildPresence.class)
            .map(presence -> presence.subareaProgress(level, district)).orElse(new int[3]);
    }
}
