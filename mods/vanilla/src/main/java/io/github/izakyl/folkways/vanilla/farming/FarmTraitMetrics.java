package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Scans the new area and subarea farm metrics that drive the trait chains: enclosure, roofs, walkways, edges,
 * natural greenery and water, paths that link subareas and reach a road, hay stacks, decorated interiors and
 * platforms. Every scan runs on the same watch beat as the rest of the farm measurement; nothing here ticks on its
 * own. Subarea scans read only the subarea's own columns and its boundary band, never another subarea's interior.
 */
final class FarmTraitMetrics {

    private static final Direction[] SIDES = {
        Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST
    };

    private FarmTraitMetrics() {
    }

    /** The block-level scan of one subarea before the persisted trait readings are attached. */
    static final class SubareaScan {
        final Parcel parcel;
        final boolean warm;
        final int coveredCrops;
        final int ownWorkstations;
        final int ownContainers;
        final int ownSigns;
        private final Map<String, BuildingMetrics.Sample> values;

        SubareaScan(Parcel parcel, boolean warm, int coveredCrops, int ownWorkstations, int ownContainers,
                int ownSigns, Map<String, BuildingMetrics.Sample> values) {
            this.parcel = parcel;
            this.warm = warm;
            this.coveredCrops = coveredCrops;
            this.ownWorkstations = ownWorkstations;
            this.ownContainers = ownContainers;
            this.ownSigns = ownSigns;
            this.values = values;
        }

        /** One scanned subarea metric reading, or zero when this scan does not carry it. */
        double value(String name) {
            BuildingMetrics.Sample sample = values.get(name);
            return sample == null ? 0.0D : sample.value();
        }

        /** The complete subarea metrics, adding the persisted readings this scan cannot know by itself. */
        BuildingMetrics metrics(int ageDays, boolean warmSteady) {
            Map<String, BuildingMetrics.Sample> all = new LinkedHashMap<>(values);
            all.put("subarea_age_days", new BuildingMetrics.Sample(ageDays, 1));
            all.put("warm_steady", new BuildingMetrics.Sample(warmSteady ? 1 : 0, 1));
            return build(all);
        }
    }

    static BuildingMetrics build(Map<String, BuildingMetrics.Sample> values) {
        BuildingMetrics.Builder builder = BuildingMetrics.builder();
        for (Map.Entry<String, BuildingMetrics.Sample> entry : values.entrySet()) {
            BuildingMetrics.Sample sample = entry.getValue();
            builder.metric(entry.getKey(), sample.value(), sample.samples());
        }
        return builder.build();
    }

    private static void put(Map<String, BuildingMetrics.Sample> values, String name, double value, int samples) {
        values.put(name, new BuildingMetrics.Sample(value, Math.max(0, samples)));
    }

    // ----------------------------------------------------------------------------------- subarea measurements

    /**
     * Scans one subarea: only its own columns and the boundary band around it. The warm flag is the four warm
     * greenhouse conditions read from those same metrics.
     */
    static SubareaScan subarea(ServerLevel level, Parcel parcel, int irrigationReach, int lightMin,
            int coverHeight) {
        Map<String, BuildingMetrics.Sample> values = new LinkedHashMap<>();
        Set<BlockPos> grounds = new LinkedHashSet<>();
        for (BlockPos cell : parcel.cells()) {
            grounds.add(cell.immutable());
        }
        int subareaCells = grounds.size();
        boolean shed = parcel.kind().filter(FarmShed.KIND::equals).isPresent();
        if (grounds.isEmpty()) {
            put(values, "subarea_cells", 0, 1);
            put(values, "own_workstations", 0, 1);
            put(values, "own_containers", 0, 1);
            put(values, "shed_subarea", shed ? 1 : 0, 1);
            return new SubareaScan(parcel, false, 0, 0, 0, 0, values);
        }
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos ground : grounds) {
            minY = Math.min(minY, ground.getY());
            maxY = Math.max(maxY, ground.getY());
            minX = Math.min(minX, ground.getX());
            maxX = Math.max(maxX, ground.getX());
            minZ = Math.min(minZ, ground.getZ());
            maxZ = Math.max(maxZ, ground.getZ());
        }
        int scanned = 0;
        int cropCells = 0;
        int coveredCrops = 0;
        int growingCells = 0;
        int openGround = 0;
        int pathCells = 0;
        int irrigated = 0;
        int lit = 0;
        int minLight = Integer.MAX_VALUE;
        Set<BlockPos> cropGrounds = new HashSet<>();
        Set<BlockPos> ownGrounds = new HashSet<>();
        for (BlockPos ground : grounds) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            BlockPos base = ground.above();
            if (!level.isLoaded(base)) {
                continue;
            }
            scanned++;
            ownGrounds.add(ground);
            BlockState groundState = level.getBlockState(ground);
            if (FarmStyles.isPath(groundState)) {
                pathCells++;
            }
            BlockState baseState = level.getBlockState(base);
            if (FarmStyles.kindOf(baseState).isPresent()) {
                cropCells++;
                cropGrounds.add(ground);
                if (FarmStyles.canopy(level, base, coverHeight)) {
                    coveredCrops++;
                }
                if (FarmStyles.growing(baseState)) {
                    growingCells++;
                }
                if (FarmStyles.nearWater(level, ground, irrigationReach)) {
                    irrigated++;
                }
                int brightness = Math.max(level.getBrightness(LightLayer.BLOCK, base),
                    level.getBrightness(LightLayer.SKY, base));
                if (brightness >= lightMin) {
                    lit++;
                }
                minLight = Math.min(minLight, brightness);
            } else if (baseState.isAir() && !water(groundState)) {
                openGround++;
            }
        }
        // Own columns: heat, water, workstations, containers and signage inside the subarea.
        Set<BlockPos> heatPositions = new LinkedHashSet<>();
        Set<Long> waterColumns = new HashSet<>();
        Set<BlockPos> ownWorkstations = new HashSet<>();
        Set<BlockPos> ownContainers = new HashSet<>();
        Set<BlockPos> ownSigns = new HashSet<>();
        for (BlockPos ground : grounds) {
            int gx = ground.getX();
            int gz = ground.getZ();
            for (int y = ground.getY() - 1; y <= ground.getY() + 3; y++) {
                BlockPos at = new BlockPos(gx, y, gz);
                if (!level.isLoaded(at)) {
                    continue;
                }
                BlockState state = level.getBlockState(at);
                if (FarmStyles.isHeat(state)) {
                    heatPositions.add(at);
                }
                if (water(state)) {
                    waterColumns.add(columnKey(gx, gz));
                }
                if (y >= ground.getY() && y <= ground.getY() + 2) {
                    if (FarmStyles.isWorkstation(state)) {
                        ownWorkstations.add(at);
                    }
                    if (FarmStyles.isContainer(state)) {
                        ownContainers.add(at);
                    }
                    if (FarmStyles.isSignOrLamp(state)) {
                        ownSigns.add(at);
                    }
                }
            }
        }
        int heatCount = heatPositions.size();
        int heatSpan = heatSpan(heatPositions);
        int waterCount = waterColumns.size();

        // Roofs over crops: translucent share and the narrowest clear height above the crops.
        int translucent = 0;
        int minClear = Integer.MAX_VALUE;
        boolean anyCropRoofless = false;
        for (BlockPos ground : cropGrounds) {
            BlockPos base = ground.above();
            int top = base.getY();
            for (int y = base.getY() + 1; y <= base.getY() + 16; y++) {
                BlockPos at = new BlockPos(base.getX(), y, base.getZ());
                if (!level.isLoaded(at) || !FarmStyles.crop(level.getBlockState(at))) {
                    break;
                }
                top = y;
            }
            int limit = Math.min(level.getMaxBuildHeight() - 1, top + Math.max(coverHeight, 16));
            int roofY = -1;
            for (int y = top + 1; y <= limit; y++) {
                BlockPos at = new BlockPos(base.getX(), y, base.getZ());
                if (!level.isLoaded(at)) {
                    break;
                }
                BlockState state = level.getBlockState(at);
                if (state.isAir() || state.is(net.minecraft.world.level.block.Blocks.BARRIER)) {
                    continue;
                }
                if (!state.getCollisionShape(level, at).isEmpty()) {
                    roofY = y;
                    if (translucent(state)) {
                        translucent++;
                    }
                    break;
                }
            }
            if (roofY < 0) {
                anyCropRoofless = true;
            } else {
                minClear = Math.min(minClear, roofY - top - 1);
            }
        }
        int roofClearHeight = cropCells == 0 || anyCropRoofless || minClear == Integer.MAX_VALUE ? 0 : minClear;

        // Boundary band: enclosure, entry, edging, covered walkways, edge flowers, edge stations, threshing floor.
        int totalEdges = 0;
        int enclosedEdges = 0;
        boolean hasEntry = false;
        int[] sideEdges = new int[4];
        int[] sideEdged = new int[4];
        Set<BlockPos> coveredWalk = new HashSet<>();
        Set<BlockPos> floorCells = new HashSet<>();
        Set<ResourceLocation> edgeFlowerKinds = new LinkedHashSet<>();
        Set<BlockPos> edgeFlowerCells = new HashSet<>();
        Set<BlockPos> ringTwo = new LinkedHashSet<>();
        Set<BlockPos> ringFour = new LinkedHashSet<>();
        Set<BlockPos> boundaryGrounds = new HashSet<>();
        Set<BlockPos> allFlowerCells = new HashSet<>();
        for (BlockPos ground : grounds) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            BlockPos base = ground.above();
            if (flower(level.getBlockState(ground)) || flower(level.getBlockState(base))) {
                allFlowerCells.add(ground);
            }
        }
        for (BlockPos ground : grounds) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            boolean border = false;
            for (int i = 0; i < SIDES.length; i++) {
                Direction side = SIDES[i];
                BlockPos outside = ground.relative(side);
                if (grounds.contains(outside)) {
                    continue;
                }
                border = true;
                totalEdges++;
                BlockPos outsideBase = outside.above();
                BlockState outerBase = level.isLoaded(outsideBase) ? level.getBlockState(outsideBase) : null;
                BlockState outerGround = level.isLoaded(outside) ? level.getBlockState(outside) : null;
                if (enclosing(outerBase) || enclosing(outerGround)) {
                    enclosedEdges++;
                    if (entry(outerBase) || entry(outerGround)) {
                        hasEntry = true;
                    }
                }
                sideEdges[i]++;
                if (edging(outerBase) || edging(outerGround)) {
                    sideEdged[i]++;
                }
                // Walkway: the cell outside the border stands on solid ground and is roofed above.
                if (!grounds.contains(outside) && level.isLoaded(outside) && level.isLoaded(outsideBase)) {
                    if (solid(level, outside) && open(level, outsideBase) && roofed(level, outside)) {
                        coveredWalk.add(outside.immutable());
                    }
                    if (hardFloor(level.getBlockState(outside)) || hardFloor(level.getBlockState(outsideBase))) {
                        floorCells.add(outside.immutable());
                    }
                }
                if (flower(level.getBlockState(outsideBase)) || flower(level.getBlockState(outside))) {
                    edgeFlowerCells.add(outside.immutable());
                    edgeFlowerKinds.add(flowerKind(level, outside, outsideBase));
                }
            }
            if (border) {
                boundaryGrounds.add(ground);
            }
        }
        // Edge flowers on the subarea's own boundary cells count too; corner cells are boundary cells.
        for (BlockPos ground : boundaryGrounds) {
            BlockPos base = ground.above();
            if (flower(level.getBlockState(ground)) || flower(level.getBlockState(base))) {
                edgeFlowerCells.add(ground);
                edgeFlowerKinds.add(flowerKind(level, ground, base));
            }
        }
        // Ring within 2 and 4 cells for nearby stations, containers and decorations.
        for (BlockPos ground : grounds) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos at = ground.offset(dx, 0, dz);
                    if (grounds.contains(at)) {
                        continue;
                    }
                    if (Math.abs(dx) <= 2 && Math.abs(dz) <= 2) {
                        ringTwo.add(at);
                    }
                    ringFour.add(at);
                }
            }
        }
        int edgeWorkstations = 0;
        int edgeContainers = 0;
        Set<BlockPos> seenStations = new HashSet<>();
        Set<BlockPos> seenContainers = new HashSet<>();
        for (BlockPos at : ringTwo) {
            if (!level.isLoaded(at)) {
                continue;
            }
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos pos = at.offset(0, dy, 0);
                BlockState state = level.getBlockState(pos);
                if (FarmStyles.isWorkstation(state) && seenStations.add(pos.immutable())) {
                    edgeWorkstations++;
                }
                if (FarmStyles.isContainer(state) && seenContainers.add(pos.immutable())) {
                    edgeContainers++;
                }
            }
        }

        // Tall trellis: a fence, chain, ladder or scaffold structure more than two blocks high touching a crop.
        int tallTrellis = 0;
        for (BlockPos ground : grounds) {
            if (!level.isLoaded(ground)) {
                continue;
            }
            int run = 0;
            for (int dy = 1; dy <= 8; dy++) {
                BlockPos at = ground.offset(0, dy, 0);
                if (!level.isLoaded(at) || !trellis(level.getBlockState(at))) {
                    break;
                }
                run++;
            }
            if (run < 3) {
                continue;
            }
            boolean touchesCrop = false;
            for (int dx = -1; dx <= 1 && !touchesCrop; dx++) {
                for (int dz = -1; dz <= 1 && !touchesCrop; dz++) {
                    if ((dx != 0 || dz != 0) && cropGrounds.contains(ground.offset(dx, 0, dz))) {
                        touchesCrop = true;
                    }
                }
            }
            if (touchesCrop) {
                tallTrellis++;
            }
        }

        // Nearby tall obstacles outside the boundary within four cells.
        int tallObstacles = nearbyTallObstacles(level, grounds, minX - 4, minZ - 4, maxX + 4, maxZ + 4, minY);

        // Beds: connected pieces of crop ground.
        int beds = components(cropGrounds);

        int width = maxX - minX + 1;
        int depth = maxZ - minZ + 1;
        int rectArea = Math.max(1, width * depth);
        double rectangularityGap = 1.0D - (double) subareaCells / rectArea;
        double aspectRatio = (double) Math.max(width, depth) / Math.max(1, Math.min(width, depth));
        double canopyRatio = cropCells == 0 ? 0.0D : (double) coveredCrops / cropCells;
        double cropCoverage = scanned == 0 ? 0.0D : (double) cropCells / scanned;
        double irrigationCoverage = cropCells == 0 ? 0.0D : (double) irrigated / cropCells;
        double lightCoverage = cropCells == 0 ? 0.0D : (double) lit / cropCells;
        int lightLevel = cropCells == 0 ? 0 : minLight;
        double translucentRatio = cropCells == 0 ? 0.0D : (double) translucent / cropCells;
        double shadedRatio = canopyRatio;
        double enclosureRatio = totalEdges == 0 ? 0.0D : (double) enclosedEdges / totalEdges;
        double flowerRatio = (double) allFlowerCells.size() / subareaCells;
        // Crop-derived readings report the subarea's capacity as their confidence, so harvesting one plant does
        // not drop the sample count below a measurement's min_sample and blank the subarea's traits.
        int cropSamples = Math.max(cropCells, subareaCells);
        int edgedSides = 0;
        for (int i = 0; i < 4; i++) {
            if (sideEdges[i] > 0 && sideEdged[i] == sideEdges[i]) {
                edgedSides++;
            }
        }

        put(values, "subarea_cells", subareaCells, 1);
        put(values, "edged_sides", edgedSides, 1);
        put(values, "enclosure_ratio", enclosureRatio, totalEdges);
        put(values, "has_entry", hasEntry ? 1 : 0, 1);
        put(values, "translucent_roof_ratio", translucentRatio, cropSamples);
        put(values, "roof_clear_height", roofClearHeight, 1);
        put(values, "heat_span", heatSpan, 1);
        put(values, "covered_walkway", FarmStyles.longestRun(coveredWalk), 1);
        put(values, "edge_flower_kinds", edgeFlowerKinds.size(), 1);
        put(values, "edge_flower_cells", edgeFlowerCells.size(), 1);
        put(values, "flower_ratio", flowerRatio, subareaCells);
        put(values, "tall_trellis", tallTrellis, 1);
        put(values, "rectangularity_gap", rectangularityGap, subareaCells);
        put(values, "aspect_ratio", aspectRatio, subareaCells);
        put(values, "threshing_floor_cells", FarmStyles.longestRun(floorCells), 1);
        put(values, "shaded_crop_ratio", shadedRatio, cropSamples);
        put(values, "nearby_tall_obstacles", tallObstacles, 1);
        put(values, "open_ground_cells", openGround, 1);
        put(values, "edge_workstations", edgeWorkstations, 1);
        put(values, "edge_containers", edgeContainers, 1);
        put(values, "bed_count", beds, 1);
        put(values, "growing_cells", growingCells, 1);
        put(values, "crop_cells", cropCells, scanned);
        put(values, "canopy_ratio", canopyRatio, cropSamples);
        put(values, "heat_sources", heatCount, Math.max(1, scanned));
        put(values, "water_sources", waterCount, Math.max(1, scanned));
        put(values, "light_level", lightLevel, cropSamples);
        put(values, "light_coverage", lightCoverage, cropSamples);
        put(values, "path_cells", pathCells, Math.max(1, scanned));
        put(values, "irrigation_coverage", irrigationCoverage, cropSamples);
        put(values, "crop_coverage", cropCoverage, scanned);
        put(values, "contiguous_cells", FarmStyles.contiguousCells(cropGrounds), scanned);
        put(values, "own_workstations", ownWorkstations.size(), 1);
        put(values, "own_containers", ownContainers.size(), 1);
        put(values, "shed_subarea", shed ? 1 : 0, 1);

        boolean warm = canopyRatio >= 0.60D && heatCount >= 1 && lightLevel >= 8 && waterCount >= 1;
        return new SubareaScan(parcel, warm, coveredCrops, ownWorkstations.size(), ownContainers.size(),
            ownSigns.size(), values);
    }

    private static int heatSpan(Set<BlockPos> positions) {
        if (positions.size() < 2) {
            return 0;
        }
        List<BlockPos> list = new ArrayList<>(positions);
        int span = 0;
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                int dx = Math.abs(list.get(i).getX() - list.get(j).getX());
                int dz = Math.abs(list.get(i).getZ() - list.get(j).getZ());
                span = Math.max(span, Math.max(dx, dz));
            }
        }
        return span;
    }

    private static int nearbyTallObstacles(ServerLevel level, Set<BlockPos> grounds, int minX, int minZ, int maxX,
            int maxZ, int baseY) {
        Set<BlockPos> tall = new HashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                BlockPos ground = new BlockPos(x, baseY, z);
                if (grounds.contains(ground)) {
                    continue;
                }
                boolean column = true;
                for (int dy = 1; dy <= 5; dy++) {
                    BlockPos at = ground.offset(0, dy, 0);
                    if (!level.isLoaded(at) || level.getBlockState(at).getCollisionShape(level, at).isEmpty()) {
                        column = false;
                        break;
                    }
                }
                if (column) {
                    tall.add(new BlockPos(x, 0, z));
                }
            }
        }
        return components(tall);
    }

    // ------------------------------------------------------------------------------------- area measurements

    /**
     * The new area-level metrics: natural trees and water, connected subareas and the road link, the subarea
     * counts and mixes, hay stacks, decorated interiors, greenery and platforms. Reads the farm zone and its
     * surrounding boundary bands only.
     */
    static Map<String, BuildingMetrics.Sample> area(ServerLevel level, ZoneView zone, BuildingProfile profile,
            List<Parcel> parcels, Map<String, BuildingEvaluation> subareaEvaluations,
            Map<String, SubareaScan> scans, FarmTraitState traits) {
        Map<String, BuildingMetrics.Sample> values = new LinkedHashMap<>();
        Set<BlockPos> zoneCells = zone.cells();
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos cell : zoneCells) {
            cells.add(cell.immutable());
        }
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            minY = Math.min(minY, cell.getY());
            maxY = Math.max(maxY, cell.getY());
            minX = Math.min(minX, cell.getX());
            maxX = Math.max(maxX, cell.getX());
            minZ = Math.min(minZ, cell.getZ());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        if (cells.isEmpty()) {
            put(values, "growing_streak_days", 0, 1);
            return values;
        }

        // Path network inside the zone and whether it reaches a path outside the zone.
        Set<BlockPos> pathCells = new HashSet<>();
        for (BlockPos cell : cells) {
            if (level.isLoaded(cell) && FarmStyles.isPath(level.getBlockState(cell))) {
                pathCells.add(cell);
            }
        }
        int pathToRoad = 0;
        for (BlockPos cell : pathCells) {
            for (Direction side : SIDES) {
                BlockPos outside = cell.relative(side);
                if (cells.contains(outside)) {
                    continue;
                }
                if (level.isLoaded(outside) && FarmStyles.isPath(level.getBlockState(outside))) {
                    pathToRoad = 1;
                }
            }
        }

        // Which subarea each cell belongs to, and the subareas a path piece touches.
        Map<BlockPos, String> owner = new HashMap<>();
        for (Parcel parcel : parcels) {
            for (BlockPos cell : parcel.cells()) {
                owner.put(cell.immutable(), parcel.id());
            }
        }
        int connectedSubareas = connectedSubareas(pathCells, owner);
        int subareaCount = parcels.size();

        // Every subarea equipped within four cells, and neighbouring subareas kept apart.
        int allEquipped = 1;
        if (parcels.isEmpty()) {
            allEquipped = 0;
        }
        for (Parcel parcel : parcels) {
            if (!equipped(level, parcel, 4)) {
                allEquipped = 0;
                break;
            }
        }
        int allSeparated = separated(level, parcels, owner);

        // Hay stacks: hay blocks grouped into stacks at least two layers high.
        Set<BlockPos> hay = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            for (int dy = 0; dy <= 8; dy++) {
                BlockPos at = cell.offset(0, dy, 0);
                if (level.isLoaded(at) && level.getBlockState(at).is(net.minecraft.world.level.block.Blocks.HAY_BLOCK)) {
                    hay.add(at.immutable());
                }
            }
        }
        int hayBlocks = 0;
        int hayLayers = 0;
        Set<BlockPos> unseenHay = new HashSet<>(hay);
        while (!unseenHay.isEmpty()) {
            BlockPos start = unseenHay.iterator().next();
            unseenHay.remove(start);
            Deque<BlockPos> queue = new ArrayDeque<>();
            queue.add(start);
            int size = 0;
            int low = start.getY();
            int high = start.getY();
            while (!queue.isEmpty()) {
                BlockPos at = queue.poll();
                size++;
                low = Math.min(low, at.getY());
                high = Math.max(high, at.getY());
                for (Direction side : SIDES) {
                    BlockPos next = at.relative(side);
                    if (unseenHay.remove(next)) {
                        queue.add(next);
                    }
                }
                for (int dy : new int[] {-1, 1}) {
                    BlockPos next = at.offset(0, dy, 0);
                    if (unseenHay.remove(next)) {
                        queue.add(next);
                    }
                }
            }
            int layers = high - low + 1;
            if (layers >= 2) {
                hayBlocks += size;
                hayLayers = Math.max(hayLayers, layers);
            }
        }

        int fieldSubareas = 0;
        int gardenSubareas = 0;
        int greenhouseSubareas = 0;
        int warmEquipped = 0;
        int homesteads = 0;
        int storages = 0;
        int decoAdjacent = 0;
        ResourceLocation homesteadId = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.homestead");
        ResourceLocation storageId = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.storage");
        for (Parcel parcel : parcels) {
            BuildingEvaluation evaluation = subareaEvaluations.get(parcel.id());
            if (evaluation != null && evaluation.style().status() == BuildingEvaluation.AxisStatus.MATCHED) {
                String style = evaluation.style().matched().orElse("");
                switch (style) {
                    case "field" -> fieldSubareas++;
                    case "garden" -> gardenSubareas++;
                    case "greenhouse" -> greenhouseSubareas++;
                    default -> { }
                }
            }
            Optional<ResourceLocation> kind = parcel.kind();
            if (kind.isPresent()) {
                if (homesteadId.equals(kind.get())) {
                    homesteads++;
                } else if (storageId.equals(kind.get())) {
                    storages++;
                }
            }
            SubareaScan scan = scans.get(parcel.id());
            if (scan != null && scan.warm) {
                int[] stations = ringCounts(level, parcel, 4);
                if (stations[0] >= 2 && stations[1] >= 1) {
                    warmEquipped++;
                }
            }
            if (decoratedWithin(level, parcel, 4)) {
                decoAdjacent++;
            }
        }

        // Interior decoration: kinds and cells strictly inside the zone's own border.
        Set<ResourceLocation> innerDecoKinds = new HashSet<>();
        int innerDecoCells = 0;
        for (BlockPos cell : cells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            boolean interior = true;
            for (Direction side : SIDES) {
                if (!cells.contains(cell.relative(side))) {
                    interior = false;
                    break;
                }
            }
            if (!interior) {
                continue;
            }
            Optional<ResourceLocation> deco = FarmStyles.decorationAt(level, cell);
            if (deco.isPresent()) {
                innerDecoKinds.add(deco.get());
                innerDecoCells++;
            }
        }

        // Green cells inside the zone, and a green patch beside at least one subarea.
        int greenCells = 0;
        for (BlockPos cell : cells) {
            if (level.isLoaded(cell) && green(level, cell)) {
                greenCells++;
            }
        }
        int greenPatch = 0;
        for (Parcel parcel : parcels) {
            Set<BlockPos> patch = new HashSet<>();
            for (BlockPos ground : parcel.cells()) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        BlockPos at = ground.offset(dx, 0, dz);
                        if (!level.isLoaded(at)) {
                            continue;
                        }
                        if (green(level, at)) {
                            patch.add(at.immutable());
                        }
                    }
                }
            }
            if (FarmStyles.longestRun(patch) >= 4) {
                greenPatch = 1;
                break;
            }
        }

        int naturalTrees = naturalTrees(level, cells);
        int naturalWater = naturalWater(level, cells, minY, maxY);

        put(values, "natural_trees", naturalTrees, 1);
        put(values, "natural_water_cells", naturalWater, 1);
        put(values, "growing_streak_days", traits == null ? 0 : traits.growStreak(), 1);
        put(values, "connected_subareas", connectedSubareas, 1);
        put(values, "path_to_road", pathToRoad, 1);
        put(values, "subarea_count", subareaCount, 1);
        put(values, "all_subareas_equipped", allEquipped, 1);
        put(values, "all_pairs_separated", allSeparated, 1);
        put(values, "hay_stack_blocks", hayBlocks, 1);
        put(values, "hay_stack_layers", hayLayers, 1);
        put(values, "field_subareas", fieldSubareas, 1);
        put(values, "garden_subareas", gardenSubareas, 1);
        put(values, "greenhouse_subareas", greenhouseSubareas, 1);
        put(values, "shed_subarea", shedSubareas(parcels), 1);
        put(values, "homestead_subareas", homesteads, 1);
        put(values, "storage_subareas", storages, 1);
        put(values, "warm_greenhouse_equipped", warmEquipped, 1);
        put(values, "inner_deco_kinds", innerDecoKinds.size(), 1);
        put(values, "inner_deco_cells", innerDecoCells, 1);
        put(values, "deco_adjacent_subareas", decoAdjacent, 1);
        put(values, "green_cells", greenCells, 1);
        put(values, "green_patch_near_subarea", greenPatch, 1);
        put(values, "platform_ok", platformOk(level, cells), 1);
        return values;
    }

    private static int shedSubareas(List<Parcel> parcels) {
        int count = 0;
        for (Parcel parcel : parcels) {
            if (parcel.kind().filter(FarmShed.KIND::equals).isPresent()) {
                count++;
            }
        }
        return count;
    }

    private static int connectedSubareas(Set<BlockPos> pathCells, Map<BlockPos, String> owner) {
        // A path piece links every subarea it touches; join them and report the largest linked group.
        Map<String, String> parent = new LinkedHashMap<>();
        Set<BlockPos> unseen = new HashSet<>(pathCells);
        int best = 0;
        while (!unseen.isEmpty()) {
            BlockPos start = unseen.iterator().next();
            unseen.remove(start);
            Deque<BlockPos> queue = new ArrayDeque<>();
            queue.add(start);
            Set<String> touched = new LinkedHashSet<>();
            while (!queue.isEmpty()) {
                BlockPos at = queue.poll();
                for (Direction side : SIDES) {
                    BlockPos next = at.relative(side);
                    String near = owner.get(next);
                    if (near != null) {
                        touched.add(near);
                        parent.putIfAbsent(near, near);
                    }
                    if (unseen.remove(next)) {
                        queue.add(next);
                    }
                }
            }
            if (touched.size() >= 2) {
                String first = touched.iterator().next();
                for (String id : touched) {
                    union(parent, first, id);
                }
            }
        }
        Map<String, Integer> sizes = new HashMap<>();
        for (String id : parent.keySet()) {
            String root = find(parent, id);
            int size = sizes.merge(root, 1, Integer::sum);
            if (size >= 2) {
                best = Math.max(best, size);
            }
        }
        return best;
    }

    private static String find(Map<String, String> parent, String id) {
        String current = id;
        while (!parent.get(current).equals(current)) {
            parent.put(current, parent.get(parent.get(current)));
            current = parent.get(current);
        }
        return current;
    }

    private static void union(Map<String, String> parent, String first, String second) {
        String a = find(parent, first);
        String b = find(parent, second);
        if (!a.equals(b)) {
            parent.put(a, b);
        }
    }

    /** Whether any cell within reach of the subarea carries a container or workstation. */
    private static boolean equipped(ServerLevel level, Parcel parcel, int reach) {
        for (BlockPos at : ring(parcel, reach)) {
            if (!level.isLoaded(at)) {
                continue;
            }
            for (int dy = 0; dy <= 2; dy++) {
                BlockState state = level.getBlockState(at.offset(0, dy, 0));
                if (FarmStyles.isContainer(state) || FarmStyles.isWorkstation(state)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns the number of workstations and containers within reach of a subarea. */
    private static int[] ringCounts(ServerLevel level, Parcel parcel, int reach) {
        Set<BlockPos> stations = new HashSet<>();
        Set<BlockPos> containers = new HashSet<>();
        for (BlockPos at : ring(parcel, reach)) {
            if (!level.isLoaded(at)) {
                continue;
            }
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos pos = at.offset(0, dy, 0);
                BlockState state = level.getBlockState(pos);
                if (FarmStyles.isWorkstation(state)) {
                    stations.add(pos.immutable());
                }
                if (FarmStyles.isContainer(state)) {
                    containers.add(pos.immutable());
                }
            }
        }
        return new int[] {stations.size(), containers.size()};
    }

    private static Set<BlockPos> ring(Parcel parcel, int reach) {
        Set<BlockPos> own = new HashSet<>();
        for (BlockPos cell : parcel.cells()) {
            own.add(cell.immutable());
        }
        Set<BlockPos> out = new LinkedHashSet<>();
        for (BlockPos cell : own) {
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos at = cell.offset(dx, 0, dz);
                    if (!own.contains(at)) {
                        out.add(at);
                    }
                }
            }
        }
        return out;
    }

    private static boolean decoratedWithin(ServerLevel level, Parcel parcel, int reach) {
        for (BlockPos cell : parcel.cells()) {
            if (level.isLoaded(cell) && FarmStyles.decorationAt(level, cell).isPresent()) {
                return true;
            }
        }
        for (BlockPos at : ring(parcel, reach)) {
            if (level.isLoaded(at) && FarmStyles.decorationAt(level, at).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private static int separated(ServerLevel level, List<Parcel> parcels, Map<BlockPos, String> owner) {
        Set<BlockPos> own = new HashSet<>();
        for (Parcel parcel : parcels) {
            for (BlockPos cell : parcel.cells()) {
                own.add(cell.immutable());
            }
        }
        for (Parcel parcel : parcels) {
            for (BlockPos cell : parcel.cells()) {
                if (!level.isLoaded(cell)) {
                    continue;
                }
                for (Direction side : SIDES) {
                    BlockPos one = cell.relative(side);
                    String near = owner.get(one);
                    if (near != null && !near.equals(parcel.id())) {
                        return 0;
                    }
                    if (near != null) {
                        continue;
                    }
                    BlockPos two = one.relative(side);
                    String beyond = owner.get(two);
                    if (beyond == null || beyond.equals(parcel.id())) {
                        continue;
                    }
                    BlockState middle = level.isLoaded(one) ? level.getBlockState(one) : null;
                    if (!separator(middle)) {
                        return 0;
                    }
                }
            }
        }
        return 1;
    }

    private static int naturalTrees(ServerLevel level, Set<BlockPos> cells) {
        Set<BlockPos> logColumns = new HashSet<>();
        int saplings = 0;
        for (BlockPos cell : cells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            BlockState base = level.getBlockState(cell.above());
            if (base.is(BlockTags.SAPLINGS)) {
                saplings++;
            }
            for (int dy = 1; dy <= 16; dy++) {
                BlockPos at = cell.offset(0, dy, 0);
                if (!level.isLoaded(at)) {
                    break;
                }
                if (level.getBlockState(at).is(BlockTags.LOGS)) {
                    logColumns.add(new BlockPos(cell.getX(), 0, cell.getZ()));
                    break;
                }
            }
        }
        return components(logColumns) + saplings;
    }

    private static int naturalWater(ServerLevel level, Set<BlockPos> cells, int minY, int maxY) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            minX = Math.min(minX, cell.getX());
            maxX = Math.max(maxX, cell.getX());
            minZ = Math.min(minZ, cell.getZ());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        Set<BlockPos> water = new HashSet<>();
        int low = minY - 1;
        int high = maxY + 1;
        for (int x = minX - 16; x <= maxX + 16; x++) {
            for (int z = minZ - 16; z <= maxZ + 16; z++) {
                for (int y = low; y <= high; y++) {
                    BlockPos at = new BlockPos(x, y, z);
                    if (!level.isLoaded(at)) {
                        continue;
                    }
                    if (water(level.getBlockState(at))) {
                        water.add(new BlockPos(x, 0, z));
                        break;
                    }
                }
            }
        }
        return FarmStyles.longestRun(water);
    }

    private static int platformOk(ServerLevel level, Set<BlockPos> cells) {
        Map<Integer, Set<BlockPos>> tops = new HashMap<>();
        for (BlockPos cell : cells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            int baseY = cell.getY();
            for (int y = baseY + 4; y <= baseY + 16; y++) {
                BlockPos at = new BlockPos(cell.getX(), y, cell.getZ());
                if (!level.isLoaded(at)) {
                    continue;
                }
                BlockState state = level.getBlockState(at);
                if (state.is(BlockTags.PLANKS) && level.getBlockState(at.above()).isAir()) {
                    tops.computeIfAbsent(y, ignored -> new LinkedHashSet<>()).add(at.immutable());
                }
            }
        }
        for (Map.Entry<Integer, Set<BlockPos>> levelTops : tops.entrySet()) {
            Set<BlockPos> unseen = new HashSet<>(levelTops.getValue());
            while (!unseen.isEmpty()) {
                BlockPos start = unseen.iterator().next();
                unseen.remove(start);
                Deque<BlockPos> queue = new ArrayDeque<>();
                queue.add(start);
                List<BlockPos> piece = new ArrayList<>();
                while (!queue.isEmpty()) {
                    BlockPos at = queue.poll();
                    piece.add(at);
                    for (Direction side : SIDES) {
                        BlockPos next = at.relative(side);
                        if (unseen.remove(next)) {
                            queue.add(next);
                        }
                    }
                }
                for (BlockPos at : piece) {
                    for (Direction side : SIDES) {
                        BlockPos beside = at.relative(side);
                        if (railing(level.getBlockState(beside)) || railing(level.getBlockState(beside.above()))) {
                            return 1;
                        }
                    }
                }
            }
        }
        return 0;
    }

    private static int components(Set<BlockPos> cells) {
        Set<BlockPos> unseen = new HashSet<>(cells);
        int count = 0;
        while (!unseen.isEmpty()) {
            BlockPos start = unseen.iterator().next();
            unseen.remove(start);
            Deque<BlockPos> queue = new ArrayDeque<>();
            queue.add(start);
            count++;
            while (!queue.isEmpty()) {
                BlockPos at = queue.poll();
                for (Direction side : SIDES) {
                    BlockPos next = at.relative(side);
                    if (unseen.remove(next)) {
                        queue.add(next);
                    }
                }
            }
        }
        return count;
    }

    // ----------------------------------------------------------------------------------------- predicates

    private static long columnKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    private static boolean water(BlockState state) {
        return state != null && (state.is(net.minecraft.world.level.block.Blocks.WATER)
            || state.getFluidState().is(FluidTags.WATER));
    }

    private static boolean solid(ServerLevel level, BlockPos at) {
        return !level.getBlockState(at).getCollisionShape(level, at).isEmpty();
    }

    private static boolean open(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).getCollisionShape(level, at).isEmpty();
    }

    private static boolean roofed(ServerLevel level, BlockPos ground) {
        for (int dy = 1; dy <= 8; dy++) {
            BlockPos at = ground.offset(0, dy, 0);
            if (!level.isLoaded(at)) {
                return false;
            }
            if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean flower(BlockState state) {
        return state != null && state.is(BlockTags.FLOWERS);
    }

    private static ResourceLocation flowerKind(ServerLevel level, BlockPos ground, BlockPos base) {
        BlockState above = level.getBlockState(base);
        BlockState below = level.getBlockState(ground);
        BlockState held = flower(above) ? above : below;
        return BuiltInRegistries.BLOCK.getKey(held.getBlock());
    }

    /** Glass, stained glass, glass panes and tinted glass: what a roof lets daylight through. */
    private static boolean glass(BlockState state) {
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.endsWith("glass") || path.endsWith("glass_pane");
    }

    private static boolean translucent(BlockState state) {
        return glass(state);
    }

    private static boolean enclosing(BlockState state) {
        return state != null && (state.is(BlockTags.WALLS) || state.is(BlockTags.FENCES)
            || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)
            || state.is(BlockTags.LEAVES) || glass(state));
    }

    private static boolean entry(BlockState state) {
        return state != null && (state.getBlock() instanceof DoorBlock
            || state.getBlock() instanceof FenceGateBlock);
    }

    private static boolean edging(BlockState state) {
        return state != null && (state.is(BlockTags.FENCES) || state.is(BlockTags.FENCE_GATES)
            || state.is(BlockTags.WALLS) || state.getBlock() instanceof TrapDoorBlock
            || state.getBlock() instanceof FlowerPotBlock);
    }

    private static boolean hardFloor(BlockState state) {
        return state != null && (FarmStyles.isPath(state)
            || state.is(net.minecraft.world.level.block.Blocks.STONE)
            || state.is(net.minecraft.world.level.block.Blocks.SMOOTH_STONE)
            || state.is(BlockTags.STONE_BRICKS) || state.is(BlockTags.PLANKS));
    }

    private static boolean trellis(BlockState state) {
        return state.is(BlockTags.FENCES) || state.is(net.minecraft.world.level.block.Blocks.CHAIN)
            || state.is(net.minecraft.world.level.block.Blocks.LADDER)
            || state.is(net.minecraft.world.level.block.Blocks.SCAFFOLDING);
    }

    private static boolean railing(BlockState state) {
        return state.is(BlockTags.FENCES) || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.WALLS)
            || state.getBlock() instanceof TrapDoorBlock || state.is(BlockTags.SLABS);
    }

    private static boolean separator(BlockState state) {
        return state != null && (FarmStyles.isPath(state) || water(state) || state.is(BlockTags.FENCES)
            || state.is(BlockTags.WALLS) || state.is(BlockTags.FENCE_GATES));
    }

    private static boolean green(ServerLevel level, BlockPos ground) {
        BlockState base = level.getBlockState(ground.above());
        if (base.is(BlockTags.FLOWERS) || base.is(BlockTags.LEAVES)
                || base.is(net.minecraft.world.level.block.Blocks.SHORT_GRASS)
                || base.is(net.minecraft.world.level.block.Blocks.TALL_GRASS)
                || base.is(net.minecraft.world.level.block.Blocks.FERN)
                || base.is(net.minecraft.world.level.block.Blocks.LARGE_FERN)
                || base.is(net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH)) {
            return true;
        }
        if (!base.isAir()) {
            return false;
        }
        BlockState below = level.getBlockState(ground);
        return below.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)
            || below.is(net.minecraft.world.level.block.Blocks.MOSS_BLOCK);
    }
}
