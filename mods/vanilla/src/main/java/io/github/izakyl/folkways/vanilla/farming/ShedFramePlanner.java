package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.build.Blueprint;
import io.github.izakyl.folkways.core.build.BlueprintBlock;
import io.github.izakyl.folkways.core.build.BlueprintVolume;
import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Plans the wooden frame of a farm shed on a rectangular subarea: oak log posts on the perimeter every
 * {@code post_spacing} cells (corners always included), {@code post_height} logs high, and a roof one layer above
 * them of oak planks around the edge with glass inside. The ground block of each column is its top subarea cell;
 * all columns must share that height. {@code roof_height} is the clear height above the ground, so the roof layer
 * sits at ground y + 1 + roof_height and the default 5 gives five air blocks under a roof resting on five-high
 * posts. No heat source or water is ever placed. Everything is planned without changing the world; any planned
 * block that is not air, an uneven floor or invalid parameters block the whole plan.
 */
public final class ShedFramePlanner {

    public static final ResourceLocation STRUCTURE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "shed_frame");

    private static final int DEFAULT_POST_HEIGHT = 5;
    private static final int DEFAULT_POST_SPACING = 5;
    private static final int DEFAULT_ROOF_HEIGHT = 5;

    private ShedFramePlanner() {
    }

    public static SubareaBuilds.Draft plan(ServerLevel level, Parcel subarea, SubareaKindConfig state,
            String orderName) {
        return build(level, subarea, state, orderName, true);
    }

    /** Plans the same frame shape without reading the world, so an old structure never blocks a rebuild. */
    public static SubareaBuilds.Draft shape(ServerLevel level, Parcel subarea, SubareaKindConfig state,
            String orderName) {
        return build(level, subarea, state, orderName, false);
    }

    private static SubareaBuilds.Draft build(ServerLevel level, Parcel subarea, SubareaKindConfig state,
            String orderName, boolean strict) {
        if (level == null || subarea == null || state == null || orderName == null) {
            return SubareaBuilds.Draft.refused("invalid_arguments");
        }
        Map<String, String> parameters = state.build().map(SubareaKindConfig.Build::parameters).orElse(Map.of());
        int postHeight = parameter(parameters, "post_height", DEFAULT_POST_HEIGHT);
        int spacing = parameter(parameters, "post_spacing", DEFAULT_POST_SPACING);
        int roofHeight = parameter(parameters, "roof_height", DEFAULT_ROOF_HEIGHT);
        if (postHeight <= 0 || spacing <= 0 || roofHeight <= 0 || postHeight > roofHeight) {
            return SubareaBuilds.Draft.refused("invalid_build_parameters");
        }
        Map<Long, Integer> ground = new LinkedHashMap<>();
        for (SubareaCell cell : subarea.subareaCells()) {
            BlockPos at = cell.block();
            long column = BlockPos.asLong(at.getX(), 0, at.getZ());
            ground.merge(column, at.getY(), Math::max);
        }
        if (ground.isEmpty()) {
            return SubareaBuilds.Draft.refused("invalid_arguments");
        }
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        Integer groundY = null;
        for (Map.Entry<Long, Integer> entry : ground.entrySet()) {
            BlockPos column = BlockPos.of(entry.getKey());
            minX = Math.min(minX, column.getX());
            maxX = Math.max(maxX, column.getX());
            minZ = Math.min(minZ, column.getZ());
            maxZ = Math.max(maxZ, column.getZ());
            if (groundY == null) {
                groundY = entry.getValue();
            } else if (!groundY.equals(entry.getValue())) {
                return SubareaBuilds.Draft.refused("uneven_ground");
            }
        }
        long width = (long) maxX - minX + 1L;
        long depth = (long) maxZ - minZ + 1L;
        if (width <= 0 || depth <= 0 || width * depth != ground.size()) {
            return SubareaBuilds.Draft.refused("not_rectangle");
        }
        List<BlueprintBlock> blocks = new ArrayList<>();
        int roofOffset = 1 + roofHeight;
        for (Map.Entry<Long, Integer> entry : ground.entrySet()) {
            BlockPos column = BlockPos.of(entry.getKey());
            int x = column.getX();
            int z = column.getZ();
            boolean alongX = x == minX || x == maxX;
            boolean alongZ = z == minZ || z == maxZ;
            boolean perimeter = alongX || alongZ;
            boolean post = (alongX && ((z - minZ) % spacing == 0 || z == maxZ))
                || (alongZ && ((x - minX) % spacing == 0 || x == maxX));
            BlockPos offset = new BlockPos(x - minX, 0, z - minZ);
            if (post) {
                for (int rise = 1; rise <= postHeight; rise++) {
                    blocks.add(new BlueprintBlock(offset.above(rise), Blocks.OAK_LOG.defaultBlockState()));
                }
            }
            BlockState roof = perimeter ? Blocks.OAK_PLANKS.defaultBlockState()
                : Blocks.GLASS.defaultBlockState();
            blocks.add(new BlueprintBlock(offset.above(roofOffset), roof));
        }
        BlockPos anchorPos = new BlockPos(minX, groundY, minZ);
        if (strict) {
            for (BlueprintBlock block : blocks) {
                BlockPos world = anchorPos.offset(block.offset());
                if (!level.hasChunkAt(world)) {
                    return SubareaBuilds.Draft.refused("not_loaded");
                }
                if (!level.getBlockState(world).isAir()) {
                    return SubareaBuilds.Draft.refused("structure_blocked");
                }
            }
        }
        Optional<BlueprintVolume> volume = BlueprintVolume.around(
            blocks.stream().map(BlueprintBlock::offset).toList());
        if (volume.isEmpty()) {
            return SubareaBuilds.Draft.refused("not_filed");
        }
        Blueprint blueprint = new Blueprint(UUID.randomUUID(), orderName, blocks, List.of(), List.of(),
            volume.get(), level.getGameTime(), true);
        return SubareaBuilds.Draft.ready(blueprint, WorldPos.of(level, anchorPos));
    }

    private static int parameter(Map<String, String> parameters, String key, int fallback) {
        String given = parameters.get(key);
        if (given == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(given.trim());
        } catch (RuntimeException invalid) {
            return -1;
        }
    }
}
