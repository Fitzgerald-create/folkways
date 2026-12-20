package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueFamily;
import io.github.izakyl.folkways.core.venue.api.VenueEvidenceRule;
import io.github.izakyl.folkways.core.world.api.BlockWatch;
import io.github.izakyl.folkways.core.world.api.Interests;
import io.github.izakyl.folkways.vanilla.world.GeometryCache;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/**
 * Reads a leisure venue's configured world evidence on demand. Block counts are cached through the existing
 * {@link GeometryCache} so block or fluid changes inside the watched cells invalidate them, and entity evidence is
 * counted only when a card or query asks for it. Nothing here runs on a tick or starts a scanner of its own.
 */
final class LeisureSurveys {

    /** How many blocks above a zone cell the evidence scan reaches, so what stands on the ground counts. */
    private static final int ABOVE = 4;

    private final GeometryCache<UUID, Map<String, Integer>> blocks = new GeometryCache<>();

    Optional<LeisureEvaluation> evaluate(ServerLevel level, ZoneView zone, LeisureVenueFamily family) {
        List<BlockPos> cells = scanCells(zone.cells(), family.scanMargin());
        if (cells.isEmpty()) {
            return Optional.of(LeisureEvaluation.evaluate(family, Map.of()));
        }
        for (BlockPos cell : cells) {
            if (!level.isLoaded(cell)) {
                return Optional.empty();
            }
        }
        Map<String, Integer> blockCounts = blocks.get(zone.id(), level, family,
            () -> BlockWatch.Shape.cells(cells), Interests.ANY, () -> countBlocks(level, family, cells));
        Map<String, Integer> counts = new HashMap<>(blockCounts);
        countEntities(level, family, cells, counts);
        return Optional.of(LeisureEvaluation.evaluate(family, counts));
    }

    void remove(UUID zone) {
        blocks.remove(zone);
    }

    void close() {
        blocks.close();
    }

    /**
     * The cells a zone's evidence is read from: its own layer and the blocks above each cell (torches, stairs,
     * leaves and water sit on the ground, one or more blocks above the zone layer), never below it, where paths
     * would count buried stone. With a margin the box is widened in every direction and raised the same way.
     */
    private static List<BlockPos> scanCells(Set<BlockPos> cells, int margin) {
        if (margin <= 0) {
            Set<BlockPos> scanned = new LinkedHashSet<>();
            for (BlockPos cell : new TreeSet<>(cells)) {
                for (int up = 0; up <= ABOVE; up++) {
                    scanned.add(cell.above(up));
                }
            }
            return List.copyOf(scanned);
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        List<BlockPos> expanded = new ArrayList<>();
        for (BlockPos cell : BlockPos.betweenClosed(new BlockPos(minX - margin, minY - margin, minZ - margin),
                new BlockPos(maxX + margin, maxY + margin + ABOVE, maxZ + margin))) {
            expanded.add(cell.immutable());
        }
        return expanded;
    }

    private static Map<String, Integer> countBlocks(ServerLevel level, LeisureVenueFamily family, List<BlockPos> cells) {
        Map<String, Integer> counts = new HashMap<>();
        Map<String, List<ResourceLocation>> rules = new LinkedHashMap<>();
        for (VenueEvidenceRule rule : family.evidence()) {
            if (rule.kind() == VenueEvidenceRule.Kind.BLOCK) {
                rules.put(rule.id(), rule.matches());
            }
        }
        if (rules.isEmpty()) {
            return counts;
        }
        for (BlockPos cell : cells) {
            ResourceLocation block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(cell).getBlock());
            for (Map.Entry<String, List<ResourceLocation>> rule : rules.entrySet()) {
                if (rule.getValue().contains(block)) {
                    counts.merge(rule.getKey(), 1, Integer::sum);
                }
            }
        }
        return counts;
    }

    private static void countEntities(ServerLevel level, LeisureVenueFamily family, List<BlockPos> cells,
            Map<String, Integer> counts) {
        List<VenueEvidenceRule> rules = family.evidence().stream()
            .filter(rule -> rule.kind() == VenueEvidenceRule.Kind.ENTITY).toList();
        if (rules.isEmpty()) {
            return;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        AABB box = new AABB(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
        for (Entity entity : level.getEntitiesOfClass(Entity.class, box, Entity::isAlive)) {
            ResourceLocation type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            for (VenueEvidenceRule rule : rules) {
                if (rule.matches().contains(type)) {
                    counts.merge(rule.id(), 1, Integer::sum);
                }
            }
        }
    }
}
