package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.engine.Enrollments;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureSources;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricValue;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W73: every leisure facility family — zoo, aquarium, restaurant, public tavern, tea house, theatre, bathhouse and
 * fairground — is loaded from the single {@code folkways/leisure/} folder and evaluated by the same evidence,
 * trait and metric-source model. One recognized facility may carry both a leisure value and a scenery value, and a
 * facility with scenery contribution but no road access reports the generic unreachable notice. The reserved
 * data-only families stay inert.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class LeisureFamilyGameTests {

    private static final List<ResourceLocation> RESERVED = List.of(
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "botanical_garden"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "museum"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "observation_tower"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "plaza"));

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(LeisureFamilyGameTests.class);
    }

    private static void walk(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys);
        }
    }

    private static List<String> keys(List<Line> lines) {
        List<String> keys = new ArrayList<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys);
            }
        }
        return keys;
    }

    private static String argument(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                String found = argument(text.component(), key);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String argument(Component component, String key) {
        if (component.getContents() instanceof TranslatableContents translated) {
            if (translated.getKey().equals(key) && translated.getArgs().length > 0) {
                return String.valueOf(translated.getArgs()[0]);
            }
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    String found = argument(child, key);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            String found = argument(sibling, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static int evidenceCount(List<Line> lines, String ruleKey) {
        for (Line line : lines) {
            if (line instanceof Line.Text text
                    && text.component().getContents() instanceof TranslatableContents translated
                    && (translated.getKey().equals("folkways.venue.card.evidence_required")
                        || translated.getKey().equals("folkways.venue.card.evidence"))
                    && translated.getArgs().length >= 2 && translated.getArgs()[0] instanceof Component name
                    && name.getContents() instanceof TranslatableContents rule && rule.getKey().equals(ruleKey)) {
                return ((Number) translated.getArgs()[1]).intValue();
            }
        }
        return -1;
    }

    private static void assertClose(GameTestHelper helper, double expected, double actual, String message) {
        helper.assertTrue(Math.abs(expected - actual) <= 1.0E-9D,
            message + " (expected " + expected + ", got " + actual + ")");
    }

    private static Set<BlockPos> placeZoo(ServerLevel level, BlockPos center, Mob cow) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos cell = center.offset(dx, 0, dz);
                level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                cells.add(cell);
            }
        }
        level.setBlockAndUpdate(center.offset(-1, 0, -1), Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(center.offset(0, 0, -1), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
        level.setBlockAndUpdate(center.offset(-1, 0, 0), Blocks.LANTERN.defaultBlockState());
        cow.setNoAi(true);
        cow.moveTo(center.getX() + 0.5D, center.getY(), center.getZ() + 0.5D, 0.0F, 0.0F);
        level.addFreshEntity(cow);
        return cells;
    }

    private static Set<BlockPos> placeAquarium(ServerLevel level, BlockPos origin, Mob fish, boolean water) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                BlockPos cell = origin.offset(dx, 0, dz);
                level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                cells.add(cell);
            }
        }
        if (water) {
            level.setBlockAndUpdate(origin, Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(origin.east(), Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(origin.south(), Blocks.WATER.defaultBlockState());
        }
        if (fish != null) {
            fish.setNoAi(true);
            fish.moveTo(origin.getX() + 1.5D, origin.getY() + 0.2D, origin.getZ() + 1.5D, 0.0F, 0.0F);
            level.addFreshEntity(fish);
        }
        return cells;
    }

    private static Set<BlockPos> flatCells(ServerLevel level, BlockPos center) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos cell = center.offset(dx, 0, dz);
                level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                cells.add(cell);
            }
        }
        return cells;
    }

    private static FacilityDetail detailOf(Colony colony, ServerLevel level, UUID zoneId, ResourceLocation family) {
        HeldFacilities.Held held = HeldFacilities.find(colony, zoneId)
            .orElseThrow(() -> new AssertionError("the leisure zone has a facility card: " + zoneId));
        FacilityDetail detail = FacilityDetail.EMPTY;
        for (HoldingKind kind : Enrollments.kinds(colony, family)) {
            FacilityDetail part = kind.detail(held.view(), colony.view(level));
            if (part.leisure().isPresent()) {
                detail = part;
            }
        }
        return detail;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void leisureZonesRecognizeFromWorldEvidenceAndPublishIndependentMetricSources(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        Mob fish = EntityType.TROPICAL_FISH.create(level);
        try {
            helper.assertTrue(cow != null && fish != null, "the test animals are created");
            ColonyFront front = ColonyFront.of(colony);

            BlockPos zooCenter = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> zooCells = placeZoo(level, zooCenter, cow);
            ColonyZone zoo = front.addZone(level, LeisureContent.ZOO, zooCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty()
                    && FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty(),
                "holding a zoo zone publishes nothing before its card is read");
            HeldFacilities.Held zooHeld = HeldFacilities.find(colony, zoo.id())
                .orElseThrow(() -> new AssertionError("the zoo zone has a facility card"));
            List<Line> zooLines = zooHeld.lines(level, Map.of());
            List<String> zooKeys = keys(zooLines);
            helper.assertTrue(zooKeys.contains("folkways.venue.zoo.name"),
                "the zoo card names its family: " + zooKeys);
            helper.assertTrue(zooKeys.contains("folkways.venue.card.recognized"),
                "the zoo card is recognized: " + zooKeys);
            helper.assertTrue(zooKeys.contains("folkways.venue.zoo.evidence.animals"),
                "the zoo card lists the required animals: " + zooKeys);
            helper.assertTrue(zooKeys.contains("folkways.venue.zoo.evidence.plants"),
                "the zoo card lists the planted habitat: " + zooKeys);
            helper.assertTrue(!zooKeys.contains("folkways.venue.card.unrecognized"),
                "the zoo card is not marked unrecognized: " + zooKeys);

            ResourceLocation zooSource = LeisureSources.sourceId(LeisureContent.ZOO, zoo.id());
            helper.assertTrue(zooKeys.contains("folkways.venue.card.unreachable"),
                "a zoo with scenery traits and no road at all reports that no road reaches it: " + zooKeys);
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, zooSource).isEmpty(),
                "the recognized zoo publishes no scenery source until a road reaches it");
            FacilityMetricSource zooLeisure = FacilityMetricField.source(FacilityMetric.LEISURE, zooSource)
                .orElseThrow(() -> new AssertionError("the recognized zoo publishes its evidence to LEISURE"));
            helper.assertTrue(zooLeisure.family().equals(LeisureContent.ZOO),
                "the zoo source keeps its own leisure family");
            assertClose(helper, 5.0D, zooLeisure.score(FacilityMetric.LEISURE),
                "the zoo's five satisfied evidence rules go to LEISURE without road access");
            assertClose(helper, 0.0D, zooLeisure.score(FacilityMetric.SCENERY),
                "the zoo's scenery traits are not carried by the LEISURE entry");
            FacilityMetricValue zooLocal = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(),
                FacilityScenerySources.anchor(zooCells));
            assertClose(helper, 0.0D, zooLocal.display(), "a zoo with no road adds no local scenery");
            assertClose(helper, 5.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE,
                level.dimension(), FacilityScenerySources.anchor(zooCells)),
                "a zoo with no road still adds its local leisure value");
            helper.assertTrue("0.0".equals(argument(zooLines, "folkways.card.scenery")),
                "the zoo card shows zero scenery without a road: "
                    + argument(zooLines, "folkways.card.scenery"));
            helper.assertTrue("5.0".equals(argument(zooLines, "folkways.leisure.card.leisure")),
                "the zoo card shows its local leisure without a road: "
                    + argument(zooLines, "folkways.leisure.card.leisure"));
            FacilityDetail zooDetail = detailOf(colony, level, zoo.id(), LeisureContent.ZOO);
            assertClose(helper, 5.0D, zooDetail.leisure().orElseThrow(),
                "the unified detail carries the unreached zoo leisure value");
            assertClose(helper, 0.0D, zooDetail.scenery().orElseThrow(),
                "the unified detail carries the unreached zoo scenery value");
            helper.assertTrue(!zooDetail.exhibits().isEmpty(), "the zoo detail lists its evidence");

            BlockPos zooRoad = zooCenter.offset(2, 0, 0);
            level.setBlockAndUpdate(zooRoad.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(zooRoad, Blocks.AIR.defaultBlockState());
            helper.assertTrue(RoadMarks.paint(level, colony,
                    Set.of(new Cell(zooRoad.getX(), zooRoad.getZ())), false).applied(),
                "marking a road column beside the zoo applies");
            List<Line> roadZooLines = zooHeld.lines(level, Map.of());
            FacilityMetricSource publishedZoo = FacilityMetricField.source(FacilityMetric.SCENERY, zooSource)
                .orElseThrow(() -> new AssertionError("the road-reachable zoo publishes a scenery source"));
            helper.assertTrue(publishedZoo.family().equals(LeisureContent.ZOO),
                "the zoo source keeps its own family");
            assertClose(helper, 4.0D, publishedZoo.score(FacilityMetric.SCENERY),
                "the zoo's four active scenery traits go to SCENERY once a road reaches it");
            assertClose(helper, 5.0D, FacilityMetricField.source(FacilityMetric.LEISURE, zooSource)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "the zoo's five evidence weights stay in LEISURE after a road reaches it");
            FacilityMetricValue zooRoadLocal = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(),
                FacilityScenerySources.anchor(zooCells));
            assertClose(helper, 4.0D, zooRoadLocal.display(), "the reached zoo local scenery display");
            helper.assertTrue("4.0".equals(argument(roadZooLines, "folkways.card.scenery")),
                "the reached zoo card shows its local scenery: "
                    + argument(roadZooLines, "folkways.card.scenery"));
            helper.assertTrue(!keys(roadZooLines).contains("folkways.venue.card.unreachable"),
                "the reached zoo no longer reports an unreachable road: " + keys(roadZooLines));
            FacilityDetail zooRoadDetail = detailOf(colony, level, zoo.id(), LeisureContent.ZOO);
            assertClose(helper, 4.0D, zooRoadDetail.scenery().orElseThrow(),
                "the reached zoo detail shows its scenery value");
            assertClose(helper, 5.0D, zooRoadDetail.leisure().orElseThrow(),
                "the reached zoo detail keeps its leisure value");

            zooHeld.lines(level, Map.of());
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 1
                    && FacilityMetricField.source(FacilityMetric.SCENERY, zooSource).isPresent()
                    && FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1
                    && FacilityMetricField.source(FacilityMetric.LEISURE, zooSource).isPresent(),
                "reading the reached zoo card again keeps one entry per metric");
            assertClose(helper, 4.0D,
                FacilityMetricField.source(FacilityMetric.SCENERY, zooSource).orElseThrow()
                    .score(FacilityMetric.SCENERY),
                "reading the reached zoo card again does not double count scenery");
            assertClose(helper, 5.0D,
                FacilityMetricField.source(FacilityMetric.LEISURE, zooSource).orElseThrow()
                    .score(FacilityMetric.LEISURE),
                "reading the reached zoo card again does not double count leisure");

            BlockPos aquariumOrigin = helper.absolutePos(new BlockPos(8, 3, 2));
            Set<BlockPos> aquariumCells = placeAquarium(level, aquariumOrigin, fish, true);
            ColonyZone aquarium = front.addZone(level, LeisureContent.AQUARIUM, aquariumCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the aquarium zone is added"));
            ResourceLocation aquariumSource = LeisureSources.sourceId(LeisureContent.AQUARIUM, aquarium.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, aquariumSource).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, aquariumSource).isEmpty(),
                "holding an aquarium zone publishes nothing before its card is read");
            HeldFacilities.Held aquariumHeld = HeldFacilities.find(colony, aquarium.id())
                .orElseThrow(() -> new AssertionError("the aquarium zone has a facility card"));
            List<Line> aquariumLines = aquariumHeld.lines(level, Map.of());
            List<String> aquariumKeys = keys(aquariumLines);
            helper.assertTrue(aquariumKeys.contains("folkways.venue.aquarium.name"),
                "the aquarium card names its family: " + aquariumKeys);
            helper.assertTrue(aquariumKeys.contains("folkways.venue.card.recognized"),
                "the aquarium card is recognized: " + aquariumKeys);
            helper.assertTrue(aquariumKeys.contains("folkways.venue.aquarium.evidence.water"),
                "the aquarium card lists the required water: " + aquariumKeys);
            helper.assertTrue(aquariumKeys.contains("folkways.venue.aquarium.evidence.fish"),
                "the aquarium card lists the fish: " + aquariumKeys);
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, aquariumSource).isEmpty(),
                "the recognized aquarium publishes no scenery source until a road reaches it");
            assertClose(helper, 2.0D, FacilityMetricField.source(FacilityMetric.LEISURE, aquariumSource)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "the aquarium's water and fish evidence go to LEISURE without road access");
            assertClose(helper, 0.0D, FacilityMetricField.ownDisplay(FacilityMetric.SCENERY, aquariumSource),
                "an unreached aquarium adds no scenery of its own");
            FacilityMetricValue dryAquariumLocal = FacilityMetricField.local(FacilityMetric.SCENERY,
                level.dimension(), FacilityScenerySources.anchor(aquariumCells));
            helper.assertTrue(dryAquariumLocal.contributions().size() == 1
                    && dryAquariumLocal.contributions().getFirst().source().id().equals(zooSource),
                "the reading beside an unreached aquarium carries only the reached zoo inside the local radius: "
                    + dryAquariumLocal.contributions());
            helper.assertTrue("0.0".equals(argument(aquariumLines, "folkways.card.scenery")),
                "the aquarium card shows zero scenery without a road: "
                    + argument(aquariumLines, "folkways.card.scenery"));
            BlockPos aquariumRoad = aquariumOrigin.offset(2, 0, 0);
            level.setBlockAndUpdate(aquariumRoad.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(aquariumRoad, Blocks.AIR.defaultBlockState());
            helper.assertTrue(RoadMarks.paint(level, colony,
                    Set.of(new Cell(aquariumRoad.getX(), aquariumRoad.getZ())), false).applied(),
                "marking a road column beside the aquarium applies");
            aquariumLines = aquariumHeld.lines(level, Map.of());
            FacilityMetricSource publishedAquarium = FacilityMetricField
                .source(FacilityMetric.SCENERY, aquariumSource)
                .orElseThrow(() -> new AssertionError("the road-reachable aquarium publishes a scenery source"));
            assertClose(helper, 2.0D, publishedAquarium.score(FacilityMetric.SCENERY),
                "the aquarium's two active scenery traits go to SCENERY once a road reaches it");
            assertClose(helper, 2.0D, FacilityMetricField.source(FacilityMetric.LEISURE, aquariumSource)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "the aquarium's water and fish evidence stay in LEISURE");
            assertClose(helper, 2.0D, FacilityMetricField.ownDisplay(FacilityMetric.SCENERY, aquariumSource),
                "the reached aquarium's own scenery display");
            FacilityMetricValue aquariumLocal = FacilityMetricField.local(FacilityMetric.SCENERY,
                level.dimension(), FacilityScenerySources.anchor(aquariumCells));
            helper.assertTrue(aquariumLocal.contributions().size() == 1
                    && aquariumLocal.contributions().getFirst().source().id().equals(zooSource)
                    && aquariumLocal.display() > 2.0D,
                "the surrounding reading beside the aquarium keeps the stronger zoo with local_top_n 1: "
                    + aquariumLocal.contributions());
            helper.assertTrue("2.0".equals(argument(aquariumLines, "folkways.card.scenery")),
                "the aquarium card shows its local scenery: "
                    + argument(aquariumLines, "folkways.card.scenery"));
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 2,
                "the SCENERY regional index counts both reached leisure facilities once");
            assertClose(helper, 6.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "the SCENERY regional display adds both reached leisure facilities once");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).contributions().size() == 2,
                "the LEISURE regional index counts both reached leisure facilities once");
            assertClose(helper, 7.0D,
                FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).display(),
                "the LEISURE regional display adds both reached leisure facilities once");

            BlockPos dryAt = helper.absolutePos(new BlockPos(13, 3, 6));
            level.setBlockAndUpdate(dryAt.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(dryAt, Blocks.STONE.defaultBlockState());
            ColonyZone dry = front.addZone(level, LeisureContent.AQUARIUM, Set.of(dryAt), ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the dry aquarium zone is added"));
            ResourceLocation drySource = LeisureSources.sourceId(LeisureContent.AQUARIUM, dry.id());
            HeldFacilities.Held dryHeld = HeldFacilities.find(colony, dry.id()).orElseThrow();
            List<String> dryKeys = keys(dryHeld.lines(level, Map.of()));
            helper.assertTrue(dryKeys.contains("folkways.venue.card.unrecognized"),
                "an aquarium without water is not recognized: " + dryKeys);
            helper.assertTrue(!dryKeys.contains("folkways.venue.card.recognized"),
                "an unrecognized aquarium never shows recognized: " + dryKeys);
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, drySource).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, drySource).isEmpty(),
                "an unrecognized leisure facility publishes neither metric source");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 2
                    && FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).contributions()
                        .size() == 2,
                "an unrecognized leisure facility adds nothing to either regional index");
            helper.succeed();
        } finally {
            if (cow != null) {
                cow.discard();
            }
            if (fish != null) {
                fish.discard();
            }
            RoadMarks.forgetAll();
            Roads.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void reservedAndProductionFamiliesNeverBecomeLeisureAndSourcesStayExplicit(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos origin = helper.absolutePos(new BlockPos(2, 3, 2));
            BlockPos second = origin.east();
            level.setBlockAndUpdate(origin.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(second.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(origin, Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(second, Blocks.WATER.defaultBlockState());
            ColonyZone fishery = front.addZone(level, FishingContent.FISHERY, Set.of(origin, second),
                ColonySettings.empty()).orElseThrow(() -> new AssertionError("the fishery zone is added"));
            HeldFacilities.Held fisheryHeld = HeldFacilities.find(colony, fishery.id())
                .orElseThrow(() -> new AssertionError("the fishery zone has a facility card"));
            List<String> fisheryKeys = keys(fisheryHeld.lines(level, Map.of()));
            helper.assertTrue(fisheryKeys.stream().noneMatch(key -> key.startsWith("folkways.venue.")
                    || key.startsWith("folkways.leisure.")),
                "a fishery card never shows leisure facility lines: " + fisheryKeys);
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).stream().noneMatch(source ->
                    source.family().equals(LeisureContent.ZOO) || source.family().equals(LeisureContent.AQUARIUM))
                    && FacilityMetricField.sources(FacilityMetric.LEISURE).stream().noneMatch(source ->
                        source.family().equals(LeisureContent.ZOO)
                            || source.family().equals(LeisureContent.AQUARIUM)),
                "a fishery zone never publishes a leisure family metric source");

            for (ResourceLocation production : List.of(FarmingContent.PLOT, PastureContent.PASTURE, MineContent.ID,
                    FishingContent.FISHERY, ForestryContent.FORESTRY)) {
                helper.assertTrue(LeisureFamilies.of(production).isEmpty(),
                    "production facility " + production + " is not a leisure family");
            }
            for (ResourceLocation reserved : RESERVED) {
                LeisureFamily family = LeisureFamilies.of(reserved)
                    .orElseThrow(() -> new AssertionError("reserved family " + reserved + " is registered"));
                helper.assertTrue(!family.implemented(),
                    "reserved family " + reserved + " is a data slot only");
                helper.assertTrue(family.evidence().isEmpty(),
                    "reserved family " + reserved + " declares no evidence rules");
                LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family, Map.of());
                helper.assertTrue(!evaluation.recognized(),
                    "reserved family " + reserved + " can never be recognized");
                helper.assertTrue(evaluation.score(FacilityMetric.LEISURE) == 0.0D
                        && evaluation.score(FacilityMetric.SCENERY) == 0.0D,
                    "reserved family " + reserved + " never scores");
                helper.assertTrue(LeisureSources.publish(family, new UUID(0L, reserved.hashCode()),
                        level.dimension(), origin, evaluation) == null,
                    "reserved family " + reserved + " cannot publish leisure or scenery");
            }

            UUID productionId = new UUID(0L, 0xA11L);
            UUID venueId = new UUID(0L, 0xB22L);
            BlockPos venueOrigin = helper.absolutePos(new BlockPos(6, 3, 2));
            BlockPos productionOrigin = venueOrigin.offset(4, 0, 0);
            LeisureFamily zoo = LeisureFamilies.required(LeisureContent.ZOO);
            helper.assertTrue(zoo.implemented(), "the zoo family is implemented");
            LeisureFamily aquarium = LeisureFamilies.required(LeisureContent.AQUARIUM);
            helper.assertTrue(aquarium.implemented(), "the aquarium family is implemented");

            FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(
                FacilityMetricSource.facilityId(FishingContent.FISHERY, productionId), FishingContent.FISHERY,
                Set.of(), FacilityMetric.SCENERY, 1.0D, level.dimension(), productionOrigin));
            LeisureEvaluation recognized = LeisureEvaluation.evaluate(zoo, Map.of("animals", 1, "plants", 1));
            assertClose(helper, 2.0D, recognized.score(FacilityMetric.LEISURE),
                "two evidence weights go to LEISURE");
            assertClose(helper, 1.0D, recognized.score(FacilityMetric.SCENERY),
                "species diversity I goes to SCENERY");
            ResourceLocation venueSourceId = LeisureSources.sourceId(LeisureContent.ZOO, venueId);
            FacilityMetricSource publishedVenue = LeisureSources.publish(zoo, venueId, level.dimension(),
                venueOrigin, recognized);
            helper.assertTrue(publishedVenue != null,
                "a recognized leisure facility explicitly publishes to the facility metric field");
            assertClose(helper, 2.0D, publishedVenue.score(FacilityMetric.LEISURE),
                "the leisure evidence goes only to LEISURE");
            assertClose(helper, 0.0D, publishedVenue.score(FacilityMetric.SCENERY),
                "the leisure source carries no scenery score");
            assertClose(helper, 1.0D, FacilityMetricField.source(FacilityMetric.SCENERY, venueSourceId)
                .orElseThrow().score(FacilityMetric.SCENERY),
                "the scenery trait goes to its own unified SCENERY source");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 2,
                "the leisure SCENERY entry sits beside the production source instead of replacing it");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1,
                "the leisure LEISURE entry is its own source");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 2,
                "each SCENERY source contributes its own family once");
            assertClose(helper, 2.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "production and leisure scenery add once each");
            assertClose(helper, 2.0D,
                FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).display(),
                "production scenery never counts towards the LEISURE regional index");
            LeisureSources.publish(zoo, venueId, level.dimension(), venueOrigin, recognized);
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 2
                    && FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1,
                "republishing the same leisure facility keeps one entry per metric");
            assertClose(helper, 2.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "republishing the same leisure facility does not double count");
            LeisureEvaluation missing = LeisureEvaluation.evaluate(zoo, Map.of());
            helper.assertTrue(LeisureSources.publish(zoo, venueId, level.dimension(), venueOrigin,
                    missing) == null, "an unrecognized evaluation publishes nothing");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, venueSourceId).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, venueSourceId).isEmpty(),
                "an unrecognized evaluation removes both metric entries of the leisure facility");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 1,
                "the production source stays alone in SCENERY after the leisure facility is removed");
            assertClose(helper, 1.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "the production scenery stays alone after the leisure facility is removed");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void leisureCardsCarryNoProductionProfileGradeOrW9Settings(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> zooCells = placeZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, LeisureContent.ZOO, zooCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id())
                .orElseThrow(() -> new AssertionError("the zoo zone has a facility card"));
            helper.assertTrue(held.kind().equals(LeisureContent.ZOO),
                "the zoo zone is held under the zoo delegation");
            helper.assertTrue(held.invalidReason(level).isEmpty(),
                "a leisure card carries no invalid state");
            helper.assertTrue(held.projections(level, Map.of()).isEmpty(),
                "a leisure facility has no production projections");
            helper.assertTrue(held.routines().isEmpty(), "a leisure facility offers no production routines");
            helper.assertTrue(held.readings(level).isEmpty(), "a leisure facility has no production readings");
            helper.assertTrue(held.switches().isEmpty(), "a leisure facility has no production switches");
            helper.assertTrue(held.parameters().isEmpty(),
                "a leisure facility has no style, craft or beauty parameters: " + held.parameters());
            helper.assertTrue(held.card().parameters().isEmpty(),
                "the leisure card adds no parameter elements");
            helper.assertTrue(held.card().elements().stream().noneMatch(element ->
                    element instanceof Card.Element.Toggle || element instanceof Card.Element.Rows
                        || element instanceof Card.Element.Readout),
                "the leisure card adds no production elements");
            helper.assertTrue(BuildingProfiles.of(LeisureContent.ZOO).isEmpty(),
                "the zoo has no building profile or facility grade");
            helper.assertTrue(OutputProfiles.of(LeisureContent.ZOO).isEmpty(),
                "the zoo has no production output profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, center, LeisureContent.ZOO) == 0,
                "the zoo earns no W12 housing facility level");
            List<String> zooKeys = keys(held.lines(level, Map.of()));
            helper.assertTrue(zooKeys.contains("folkways.venue.card.evidence_required"),
                "the leisure card marks the required evidence: " + zooKeys);

            BlockPos aquariumAt = helper.absolutePos(new BlockPos(8, 3, 2));
            level.setBlockAndUpdate(aquariumAt.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(aquariumAt, Blocks.WATER.defaultBlockState());
            ColonyZone aquarium = front.addZone(level, LeisureContent.AQUARIUM, Set.of(aquariumAt),
                ColonySettings.empty()).orElseThrow(() -> new AssertionError("the aquarium zone is added"));
            HeldFacilities.Held aquariumHeld = HeldFacilities.find(colony, aquarium.id())
                .orElseThrow(() -> new AssertionError("the aquarium zone has a facility card"));
            helper.assertTrue(aquariumHeld.kind().equals(LeisureContent.AQUARIUM),
                "the aquarium zone is held under the aquarium delegation");
            helper.assertTrue(!aquariumHeld.kind().equals(FishingContent.FISHERY),
                "an aquarium is never held as a fishery");
            helper.assertTrue(BuildingProfiles.of(LeisureContent.AQUARIUM).isEmpty(),
                "the aquarium has no building profile or facility grade");
            helper.assertTrue(OutputProfiles.of(LeisureContent.AQUARIUM).isEmpty(),
                "the aquarium has no production output profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, aquariumAt, LeisureContent.AQUARIUM) == 0,
                "the aquarium earns no W12 housing facility level");
            helper.assertTrue(LeisureFamilies.of(FishingContent.FISHERY).isEmpty(),
                "the fishery delegation is not an aquarium family");
            List<String> aquariumKeys = keys(aquariumHeld.lines(level, Map.of()));
            helper.assertTrue(aquariumKeys.contains("folkways.venue.aquarium.name")
                && aquariumKeys.contains("folkways.venue.card.recognized"),
                "the aquarium card reads its own leisure family: " + aquariumKeys);
            helper.assertTrue(aquariumKeys.stream().noneMatch(key -> key.startsWith("folkways.fishing.")),
                "the aquarium card shows no fishery lines: " + aquariumKeys);
            helper.succeed();
        } finally {
            if (cow != null) {
                cow.discard();
            }
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void zooEvidenceCountsBlocksStandingAboveTheZoneLayer(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(4, 3, 4));
            Set<BlockPos> cells = new LinkedHashSet<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos cell = center.offset(dx, 0, dz);
                    level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(cell.above(), Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(cell.above(2), Blocks.AIR.defaultBlockState());
                    cells.add(cell);
                }
            }
            // Every piece of evidence stands one or two blocks above the zone layer; the layer itself stays air
            // except the dirt under the water.
            level.setBlockAndUpdate(center, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 1, 0), Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 1, -1), Blocks.OAK_LEAVES.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 1, -1), Blocks.STONE_BRICKS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 1, 1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 2, 1), Blocks.LANTERN.defaultBlockState());
            cow.setNoAi(true);
            cow.moveTo(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D, 0.0F, 0.0F);
            level.addFreshEntity(cow);
            ColonyZone zoo = front.addZone(level, LeisureContent.ZOO, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id()).orElseThrow();
            List<Line> lines = held.lines(level, Map.of());
            helper.assertTrue(keys(lines).contains("folkways.venue.card.recognized"),
                "the zoo recognizes evidence standing above the zone layer: " + keys(lines));
            helper.assertValueEqual(evidenceCount(lines, "folkways.venue.zoo.evidence.animals"), 1,
                "the animal above the zone is counted");
            helper.assertValueEqual(evidenceCount(lines, "folkways.venue.zoo.evidence.plants"), 1,
                "the leaves one layer above the zone are counted");
            helper.assertValueEqual(evidenceCount(lines, "folkways.venue.zoo.evidence.water"), 1,
                "the water one layer above the zone is counted");
            helper.assertValueEqual(evidenceCount(lines, "folkways.venue.zoo.evidence.paths"), 1,
                "the stone bricks one layer above the zone are counted");
            helper.assertValueEqual(evidenceCount(lines, "folkways.venue.zoo.evidence.seats"), 1,
                "the stairs one layer above the zone are counted");
            helper.assertValueEqual(evidenceCount(lines, "folkways.venue.zoo.evidence.lights"), 1,
                "the lantern two layers above the zone is counted");
            helper.succeed();
        } finally {
            if (cow != null) {
                cow.discard();
            }
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void releasingLeisureRemovesItsMetricSources(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> zooCells = placeZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, LeisureContent.ZOO, zooCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id()).orElseThrow();
            held.lines(level, Map.of());
            ResourceLocation sourceId = LeisureSources.sourceId(LeisureContent.ZOO, zoo.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty(),
                "the unreached zoo publishes no scenery source when its card is read");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).isPresent(),
                "the unreached zoo still publishes its leisure source when its card is read");
            BlockPos road = center.offset(2, 0, 0);
            level.setBlockAndUpdate(road.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(road, Blocks.AIR.defaultBlockState());
            helper.assertTrue(RoadMarks.paint(level, colony,
                    Set.of(new Cell(road.getX(), road.getZ())), false).applied(),
                "marking a road column beside the zoo applies");
            held.lines(level, Map.of());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isPresent(),
                "the road-reached zoo publishes its scenery source when its card is read");
            helper.assertTrue(front.erase(zoo.id()), "the leisure zone is released");
            helper.assertTrue(colony.claim(zoo.id()).isEmpty(),
                "the released leisure zone is no longer held");
            helper.assertTrue(HeldFacilities.find(colony, zoo.id()).isEmpty(),
                "the released leisure zone has no facility card");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).isEmpty(),
                "releasing the leisure facility removes both metric entries");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().isEmpty()
                    && FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).contributions()
                        .isEmpty(),
                "the released leisure facility contributes nothing to either regional index");
            helper.succeed();
        } finally {
            if (cow != null) {
                cow.discard();
            }
            RoadMarks.forgetAll();
            Roads.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void leisureFamiliesLoadAsLeisureAndStayDistinctFromExistingFacilities(GameTestHelper helper) {
        LeisureFamily restaurant = LeisureFamilies.of(LeisureContent.RESTAURANT)
            .orElseThrow(() -> new AssertionError("the restaurant leisure family is loaded"));
        LeisureFamily tavern = LeisureFamilies.of(LeisureContent.PUBLIC_TAVERN)
            .orElseThrow(() -> new AssertionError("the public tavern leisure family is loaded"));
        helper.assertTrue(restaurant.implemented() && tavern.implemented(),
            "both first leisure families are implemented");
        helper.assertTrue(!restaurant.name().equals(LeisureFamilies.required(LeisureContent.PUBLIC_TAVERN).name()),
            "public tavern and restaurant keep distinct display names");
        helper.assertTrue(!tavern.name().equals(LeisureFamilies.required(LeisureContent.RESTAURANT).name()),
            "restaurant and public tavern keep distinct display names");

        for (ResourceLocation kind : LeisureContent.FAMILIES) {
            var categories = FacilityCatalog.categories(kind);
            helper.assertTrue(categories.contains(FacilityCatalog.Category.LEISURE),
                "leisure family " + kind + " is listed in the leisure category: " + categories);
            helper.assertTrue(!categories.contains(FacilityCatalog.Category.PRODUCTION),
                "leisure family " + kind + " is not registered as production: " + categories);
        }
        for (ResourceLocation production : List.of(FarmingContent.PLOT, PastureContent.PASTURE, MineContent.ID,
                FishingContent.FISHERY, ForestryContent.FORESTRY)) {
            helper.assertTrue(LeisureFamilies.of(production).isEmpty(),
                "production facility " + production + " is not a leisure family");
        }
        for (ResourceLocation kind : List.of(LeisureContent.ZOO, LeisureContent.AQUARIUM)) {
            LeisureFamily family = LeisureFamilies.required(kind);
            helper.assertTrue(family.implemented(),
                "zoo and aquarium are implemented leisure families after the merge: " + kind);
            helper.assertTrue(FacilityCatalog.categories(kind).contains(FacilityCatalog.Category.LEISURE),
                "zoo and aquarium stay in the leisure category: " + kind);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void restaurantEvidenceCountsFurnitureStandingAboveTheZoneLayer(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(4, 3, 4));
            Set<BlockPos> cells = new LinkedHashSet<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos cell = center.offset(dx, 0, dz);
                    level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(cell.above(), Blocks.AIR.defaultBlockState());
                    cells.add(cell);
                }
            }
            // Seats, kitchen, torch and plant stand one layer above the zone cells; the layer itself holds
            // only inert support blocks (stone under the torch, grass under the flower).
            level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0), Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 1, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 1, -1), Blocks.SMOKER.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 1, -1), Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 1, 0), Blocks.DANDELION.defaultBlockState());
            ColonyZone restaurant = front.addZone(level, LeisureContent.RESTAURANT, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the restaurant zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, restaurant.id()).orElseThrow();
            List<Line> lines = held.lines(level, Map.of());
            helper.assertTrue(keys(lines).contains("folkways.venue.card.recognized"),
                "the restaurant recognizes furniture standing above the zone layer: " + keys(lines));
            helper.assertValueEqual(evidenceCount(lines, "folkways.leisure.restaurant.evidence.seats"), 1,
                "the stairs one layer above the zone count as seats");
            helper.assertValueEqual(evidenceCount(lines, "folkways.leisure.restaurant.evidence.kitchen"), 1,
                "the smoker one layer above the zone counts as a kitchen");
            helper.assertValueEqual(evidenceCount(lines, "folkways.leisure.restaurant.evidence.lights"), 1,
                "the torch one layer above the zone counts as a light");
            helper.assertValueEqual(evidenceCount(lines, "folkways.leisure.restaurant.evidence.greenery"), 1,
                "the dandelion one layer above the zone counts as greenery");
            helper.assertTrue("8.0".equals(argument(lines, "folkways.leisure.card.leisure")),
                "the restaurant leisure counts its furniture above the zone layer: "
                    + argument(lines, "folkways.leisure.card.leisure"));
            helper.assertTrue("0.0".equals(argument(lines, "folkways.card.scenery")),
                "a leisure-only restaurant shows zero scenery: "
                    + argument(lines, "folkways.card.scenery"));
            helper.assertTrue(keys(lines).contains("folkways.venue.card.unreachable"),
                "a restaurant's active scenery traits report unreachable roads without a road: "
                    + keys(lines));
            LeisureEvaluation restaurantEvaluation = LeisureEvaluation.evaluate(
                LeisureFamilies.required(LeisureContent.RESTAURANT),
                Map.of("seats", 1, "kitchen", 1, "lights", 1, "greenery", 1));
            assertClose(helper, 4.0D, restaurantEvaluation.ownScenery(),
                "the restaurant's four active trait levels each carry scenery 1");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void restaurantAndPublicTavernPublishLeisureAndShowInDetail(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);

            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> restaurantCells = flatCells(level, center);
            level.setBlockAndUpdate(center.offset(-1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 0, -1), Blocks.SMOKER.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0).below(), Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0), Blocks.DANDELION.defaultBlockState());
            ColonyZone restaurant = front.addZone(level, LeisureContent.RESTAURANT, restaurantCells,
                ColonySettings.empty()).orElseThrow(() -> new AssertionError("the restaurant zone is added"));
            HeldFacilities.Held restaurantHeld = HeldFacilities.find(colony, restaurant.id())
                .orElseThrow(() -> new AssertionError("the restaurant zone has a facility card"));
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty()
                    && FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "holding a leisure facility publishes nothing before its card is read");

            List<Line> restaurantLines = restaurantHeld.lines(level, Map.of());
            List<String> restaurantKeys = keys(restaurantLines);
            helper.assertTrue(restaurantKeys.contains("folkways.leisure.restaurant.name"),
                "the restaurant card names its family: " + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.venue.card.recognized"),
                "the restaurant card is recognized: " + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.venue.card.evidence_required"),
                "the restaurant card marks required seating: " + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.leisure.card.leisure"),
                "the restaurant card shows the shared leisure line: " + restaurantKeys);
            helper.assertTrue("8.0".equals(argument(restaurantLines, "folkways.leisure.card.leisure")),
                "the restaurant card shows its local leisure including active traits: "
                    + argument(restaurantLines, "folkways.leisure.card.leisure"));
            helper.assertTrue("0.0".equals(argument(restaurantLines, "folkways.card.scenery")),
                "the restaurant card shows zero scenery: "
                    + argument(restaurantLines, "folkways.card.scenery"));
            helper.assertTrue(restaurantKeys.contains("folkways.venue.card.unreachable"),
                "the restaurant's active scenery traits report unreachable roads without a road: "
                    + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.venue.card.trait_active")
                    && restaurantKeys.contains("folkways.venue.card.trait_locked"),
                "the restaurant card lists active and locked trait levels: " + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.leisure.restaurant.trait.restaurant_scale_1")
                    && restaurantKeys.contains("folkways.leisure.restaurant.trait.garden_restaurant"),
                "the restaurant card names its trait levels: " + restaurantKeys);

            ResourceLocation restaurantSource =
                LeisureSources.sourceId(LeisureContent.RESTAURANT, restaurant.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).isPresent(),
                "the recognized restaurant publishes a leisure source");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "seats, kitchen, lights and greenery plus four active trait effects");
            assertClose(helper, 8.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, level.dimension(),
                FacilityScenerySources.anchor(restaurantCells)), "the restaurant local leisure display");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "without road access the restaurant's own scenery stays unpublished");
            assertClose(helper, 0.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, level.dimension(),
                FacilityScenerySources.anchor(restaurantCells)),
                "without road access the restaurant adds no local scenery");

            restaurantHeld.lines(level, Map.of());
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1
                    && FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).isPresent(),
                "reading the restaurant card again keeps its one leisure source");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "reading the restaurant card again does not double count");

            FacilityDetail detail = detailOf(colony, level, restaurant.id(), LeisureContent.RESTAURANT);
            helper.assertTrue(detail.leisure().isPresent(),
                "the W59 facility detail shell receives the leisure value");
            assertClose(helper, 8.0D, detail.leisure().orElseThrow(),
                "the detail leisure value matches the leisure read layer");
            helper.assertTrue(detail.traits().size() == 6,
                "the W59 detail shell receives every restaurant trait level: " + detail.traits().size());
            helper.assertTrue(detail.traits().stream().anyMatch(status -> status.active())
                    && detail.traits().stream().anyMatch(status -> !status.unlocked()),
                "the detail shell shows unlocked and locked trait levels together");
            assertClose(helper, 0.0D, detail.scenery().orElseThrow(),
                "the detail scenery value stays zero while no road access publishes it");
            helper.assertTrue(!detail.exhibits().isEmpty(),
                "the detail shell receives the furnishing/evidence summary");
            helper.assertTrue(BuildingProfiles.of(LeisureContent.RESTAURANT).isEmpty()
                    && OutputProfiles.of(LeisureContent.RESTAURANT).isEmpty(),
                "a leisure facility carries no building or production profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, center, LeisureContent.RESTAURANT) == 0,
                "a leisure facility earns no W12 facility grade");
            helper.assertTrue(restaurantHeld.routines().isEmpty() && restaurantHeld.readings(level).isEmpty(),
                "a leisure facility has no production routines or readings");

            BlockPos tavernCenter = helper.absolutePos(new BlockPos(8, 3, 2));
            Set<BlockPos> tavernCells = flatCells(level, tavernCenter);
            level.setBlockAndUpdate(tavernCenter.offset(-1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(tavernCenter.offset(0, 0, -1), Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(tavernCenter.offset(1, 0, -1), Blocks.LANTERN.defaultBlockState());
            ColonyZone tavern = front.addZone(level, LeisureContent.PUBLIC_TAVERN, tavernCells,
                ColonySettings.empty()).orElseThrow(() -> new AssertionError("the public tavern zone is added"));
            HeldFacilities.Held tavernHeld = HeldFacilities.find(colony, tavern.id())
                .orElseThrow(() -> new AssertionError("the public tavern zone has a facility card"));
            List<Line> tavernLines = tavernHeld.lines(level, Map.of());
            List<String> tavernKeys = keys(tavernLines);
            helper.assertTrue(tavernKeys.contains("folkways.leisure.public_tavern.name"),
                "the public tavern card names its own family: " + tavernKeys);
            helper.assertTrue(!tavernKeys.contains("folkways.leisure.restaurant.name"),
                "the public tavern card is distinguishable from a restaurant: " + tavernKeys);
            helper.assertTrue(tavernKeys.contains("folkways.venue.card.recognized"),
                "the public tavern card is recognized: " + tavernKeys);
            helper.assertTrue("6.0".equals(argument(tavernLines, "folkways.leisure.card.leisure")),
                "the public tavern card shows its local leisure including active traits: "
                    + argument(tavernLines, "folkways.leisure.card.leisure"));
            helper.assertTrue(tavernKeys.contains("folkways.leisure.public_tavern.trait.waterside_tavern")
                    && tavernKeys.contains("folkways.leisure.public_tavern.trait.music_tavern"),
                "the public tavern card names its waterside and music trait levels even when locked: "
                    + tavernKeys);

            ResourceLocation tavernSource = LeisureSources.sourceId(LeisureContent.PUBLIC_TAVERN, tavern.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, tavernSource).isPresent(),
                "the recognized public tavern publishes a leisure source");
            assertClose(helper, 6.0D, FacilityMetricField.source(FacilityMetric.LEISURE, tavernSource)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "seats, bar and lights plus three active trait effects");
            assertClose(helper, 14.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, level.dimension()),
                "the regional leisure index adds both leisure families once");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "without road access neither leisure venue publishes its own scenery");

            helper.assertTrue(front.erase(restaurant.id()), "the restaurant zone is released");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).isEmpty(),
                "releasing the restaurant removes its leisure source");
            assertClose(helper, 6.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, level.dimension()),
                "the released restaurant contributes nothing to the regional leisure index");
            helper.assertTrue(front.erase(tavern.id()), "the public tavern zone is released");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, tavernSource).isEmpty(),
                "releasing the public tavern removes its leisure source");
            helper.assertTrue(FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension())
                    .contributions().isEmpty(),
                "released leisure venues leave no regional contribution");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "releasing leisure venues never leaves or creates scenery sources");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void roadReachableSixFamilyLeisurePublishesOwnSceneryThroughUnifiedSource(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> cells = flatCells(level, center);
            level.setBlockAndUpdate(center.offset(-1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 0, -1), Blocks.SMOKER.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0).below(), Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0), Blocks.DANDELION.defaultBlockState());
            ColonyZone restaurant = front.addZone(level, LeisureContent.RESTAURANT, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the restaurant zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, restaurant.id()).orElseThrow();
            ResourceLocation sourceId = LeisureSources.sourceId(LeisureContent.RESTAURANT, restaurant.id());
            helper.assertTrue(sourceId.equals(FacilityMetricSource.facilityId(LeisureContent.RESTAURANT,
                    restaurant.id())),
                "the leisure facility shares the one facility-id source key production uses");

            List<Line> dry = held.lines(level, Map.of());
            helper.assertTrue(keys(dry).contains("folkways.venue.card.unreachable"),
                "without a road the restaurant reports its own scenery as unreachable: " + keys(dry));
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty(),
                "without a road the restaurant's own scenery is not published");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId)
                .orElseThrow().score(FacilityMetric.LEISURE), "restaurant leisure stays 8 without a road");
            LeisureEvaluation evaluation = LeisureEvaluation.evaluate(
                LeisureFamilies.required(LeisureContent.RESTAURANT),
                Map.of("seats", 1, "kitchen", 1, "lights", 1, "greenery", 1));
            assertClose(helper, 4.0D, evaluation.ownScenery(),
                "the restaurant's own scenery is the sum of its four active trait levels");

            BlockPos road = center.offset(2, 0, 0);
            level.setBlockAndUpdate(road.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(road, Blocks.AIR.defaultBlockState());
            helper.assertTrue(RoadMarks.paint(level, colony, Set.of(new Cell(road.getX(), road.getZ())), false)
                    .applied(), "marking a road beside the restaurant applies");
            List<Line> reached = held.lines(level, Map.of());
            FacilityMetricSource scenery = FacilityMetricField.source(FacilityMetric.SCENERY, sourceId)
                .orElseThrow(() -> new AssertionError("the reached restaurant publishes a scenery source"));
            helper.assertTrue(scenery.family().equals(LeisureContent.RESTAURANT),
                "the scenery source keeps the leisure family");
            helper.assertTrue(scenery.tags().equals(LeisureFamilies.required(LeisureContent.RESTAURANT).tags()),
                "the unified scenery source keeps the family tags");
            assertClose(helper, evaluation.ownScenery(), scenery.score(FacilityMetric.SCENERY),
                "the published SCENERY score equals the restaurant's own scenery value");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "the restaurant leisure value is unchanged by the road");
            helper.assertTrue("4.0".equals(argument(reached, "folkways.card.scenery")),
                "the reached restaurant card shows its local scenery: "
                    + argument(reached, "folkways.card.scenery"));
            helper.assertTrue(!keys(reached).contains("folkways.venue.card.unreachable"),
                "the reached restaurant no longer reports unreachable: " + keys(reached));
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 1
                    && FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1,
                "one SCENERY source and one LEISURE source share the facility id");

            helper.assertTrue(front.erase(restaurant.id()), "the restaurant zone is released");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).isEmpty(),
                "releasing a six-family leisure facility removes both unified metric sources");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }
}
