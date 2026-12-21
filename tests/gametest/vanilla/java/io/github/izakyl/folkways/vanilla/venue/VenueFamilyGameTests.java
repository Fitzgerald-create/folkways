package io.github.izakyl.folkways.vanilla.venue;

import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricValue;
import io.github.izakyl.folkways.core.venue.api.VenueEvaluation;
import io.github.izakyl.folkways.core.venue.api.VenueFamilies;
import io.github.izakyl.folkways.core.venue.api.VenueFamily;
import io.github.izakyl.folkways.core.venue.api.VenueScenerySources;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import io.github.izakyl.folkways.vanilla.scenery.FacilityScenerySources;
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

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class VenueFamilyGameTests {

    private static final List<ResourceLocation> RESERVED = List.of(
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "botanical_garden"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "museum"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "observation_tower"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "plaza"));

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(VenueFamilyGameTests.class);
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

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void venueZonesRecognizeFromWorldEvidenceAndPublishIndependentMetricSources(GameTestHelper helper) {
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
            ColonyZone zoo = front.addZone(level, VenueContent.ZOO, zooCells, ColonySettings.empty())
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

            ResourceLocation zooSource = VenueScenerySources.sourceId(VenueContent.ZOO, zoo.id());
            helper.assertTrue(zooKeys.contains("folkways.venue.card.unreachable"),
                "a zoo with no road at all reports that no road reaches it: " + zooKeys);
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, zooSource).isEmpty(),
                "the recognized zoo publishes no scenery source until a road reaches it");
            FacilityMetricSource zooLeisure = FacilityMetricField.source(FacilityMetric.LEISURE, zooSource)
                .orElseThrow(() -> new AssertionError("the recognized zoo publishes its evidence to LEISURE"));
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
            helper.assertTrue("0.0".equals(argument(zooLines, "folkways.venue.card.scenery")),
                "the zoo card shows zero scenery without a road: "
                    + argument(zooLines, "folkways.venue.card.scenery"));

            BlockPos zooRoad = zooCenter.offset(2, 0, 0);
            level.setBlockAndUpdate(zooRoad.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(zooRoad, Blocks.AIR.defaultBlockState());
            helper.assertTrue(RoadMarks.paint(level, colony,
                    Set.of(new Cell(zooRoad.getX(), zooRoad.getZ())), false).applied(),
                "marking a road column beside the zoo applies");
            List<Line> roadZooLines = zooHeld.lines(level, Map.of());
            FacilityMetricSource publishedZoo = FacilityMetricField.source(FacilityMetric.SCENERY, zooSource)
                .orElseThrow(() -> new AssertionError("the road-reachable zoo publishes a scenery source"));
            helper.assertTrue(publishedZoo.family().equals(VenueContent.ZOO),
                "the zoo source keeps its own family");
            assertClose(helper, 4.0D, publishedZoo.score(FacilityMetric.SCENERY),
                "the zoo's four active scenery traits go to SCENERY once a road reaches it");
            assertClose(helper, 5.0D, FacilityMetricField.source(FacilityMetric.LEISURE, zooSource)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "the zoo's five evidence weights stay in LEISURE after a road reaches it");
            FacilityMetricValue zooRoadLocal = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(),
                FacilityScenerySources.anchor(zooCells));
            assertClose(helper, 4.0D, zooRoadLocal.display(), "the reached zoo local scenery display");
            helper.assertTrue("4.0".equals(argument(roadZooLines, "folkways.venue.card.scenery")),
                "the reached zoo card shows its local scenery: "
                    + argument(roadZooLines, "folkways.venue.card.scenery"));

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
            ColonyZone aquarium = front.addZone(level, VenueContent.AQUARIUM, aquariumCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the aquarium zone is added"));
            ResourceLocation aquariumSource = VenueScenerySources.sourceId(VenueContent.AQUARIUM, aquarium.id());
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
            FacilityMetricValue dryAquariumLocal = FacilityMetricField.local(FacilityMetric.SCENERY,
                level.dimension(), FacilityScenerySources.anchor(aquariumCells));
            assertClose(helper, 0.0D, dryAquariumLocal.display(), "an unreached aquarium adds no scenery");
            helper.assertTrue("0.0".equals(argument(aquariumLines, "folkways.venue.card.scenery")),
                "the aquarium card shows zero scenery without a road: "
                    + argument(aquariumLines, "folkways.venue.card.scenery"));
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
            FacilityMetricValue aquariumLocal = FacilityMetricField.local(FacilityMetric.SCENERY,
                level.dimension(), FacilityScenerySources.anchor(aquariumCells));
            assertClose(helper, 2.0D, aquariumLocal.display(), "the aquarium local scenery display");
            helper.assertTrue("2.0".equals(argument(aquariumLines, "folkways.venue.card.scenery")),
                "the aquarium card shows its local scenery: "
                    + argument(aquariumLines, "folkways.venue.card.scenery"));
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 2,
                "the SCENERY regional index counts both reached venues once");
            assertClose(helper, 6.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "the SCENERY regional display adds both reached venues once");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).contributions().size() == 2,
                "the LEISURE regional index counts both reached venues once");
            assertClose(helper, 7.0D,
                FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).display(),
                "the LEISURE regional display adds both reached venues once");

            BlockPos dryAt = helper.absolutePos(new BlockPos(13, 3, 6));
            level.setBlockAndUpdate(dryAt.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(dryAt, Blocks.STONE.defaultBlockState());
            ColonyZone dry = front.addZone(level, VenueContent.AQUARIUM, Set.of(dryAt), ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the dry aquarium zone is added"));
            ResourceLocation drySource = VenueScenerySources.sourceId(VenueContent.AQUARIUM, dry.id());
            HeldFacilities.Held dryHeld = HeldFacilities.find(colony, dry.id()).orElseThrow();
            List<String> dryKeys = keys(dryHeld.lines(level, Map.of()));
            helper.assertTrue(dryKeys.contains("folkways.venue.card.unrecognized"),
                "an aquarium without water is not recognized: " + dryKeys);
            helper.assertTrue(!dryKeys.contains("folkways.venue.card.recognized"),
                "an unrecognized aquarium never shows recognized: " + dryKeys);
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, drySource).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, drySource).isEmpty(),
                "an unrecognized venue publishes neither metric source");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 2
                    && FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).contributions()
                        .size() == 2,
                "an unrecognized venue adds nothing to either regional index");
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
    public static void reservedAndProductionFamiliesNeverBecomeVenuesAndSourcesStayExplicit(GameTestHelper helper) {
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
            helper.assertTrue(fisheryKeys.stream().noneMatch(key -> key.startsWith("folkways.venue.")),
                "a fishery card never shows venue lines: " + fisheryKeys);
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).stream().noneMatch(source ->
                    source.family().equals(VenueContent.ZOO) || source.family().equals(VenueContent.AQUARIUM))
                    && FacilityMetricField.sources(FacilityMetric.LEISURE).stream().noneMatch(source ->
                        source.family().equals(VenueContent.ZOO) || source.family().equals(VenueContent.AQUARIUM)),
                "a fishery zone never publishes a venue metric source");

            for (ResourceLocation production : List.of(FarmingContent.PLOT, PastureContent.PASTURE, MineContent.ID,
                    FishingContent.FISHERY, ForestryContent.FORESTRY)) {
                helper.assertTrue(VenueFamilies.of(production).isEmpty(),
                    "production facility " + production + " is not a venue family");
            }
            for (ResourceLocation reserved : RESERVED) {
                VenueFamily family = VenueFamilies.of(reserved)
                    .orElseThrow(() -> new AssertionError("reserved family " + reserved + " is registered"));
                helper.assertTrue(!family.implemented(),
                    "reserved family " + reserved + " is a data slot only");
                helper.assertTrue(family.evidence().isEmpty(),
                    "reserved family " + reserved + " declares no evidence rules");
                VenueEvaluation evaluation = VenueEvaluation.evaluate(family, Map.of());
                helper.assertTrue(!evaluation.recognized(),
                    "reserved family " + reserved + " can never be recognized");
                helper.assertTrue(VenueScenerySources.publish(family, new UUID(0L, reserved.hashCode()),
                        level.dimension(), origin, evaluation) == null,
                    "reserved family " + reserved + " cannot publish scenery");
            }

            UUID productionId = new UUID(0L, 0xA11L);
            UUID venueId = new UUID(0L, 0xB22L);
            BlockPos venueOrigin = helper.absolutePos(new BlockPos(6, 3, 2));
            BlockPos productionOrigin = venueOrigin.offset(4, 0, 0);
            VenueFamily zoo = VenueFamilies.required(VenueContent.ZOO);
            helper.assertTrue(zoo.implemented(), "the zoo family is implemented");
            VenueFamily aquarium = VenueFamilies.required(VenueContent.AQUARIUM);
            helper.assertTrue(aquarium.implemented(), "the aquarium family is implemented");

            FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(
                FacilityMetricSource.facilityId(FishingContent.FISHERY, productionId), FishingContent.FISHERY,
                Set.of(), FacilityMetric.SCENERY, 1.0D, level.dimension(), productionOrigin));
            VenueEvaluation recognized = VenueEvaluation.evaluate(zoo, Map.of("animals", 1, "plants", 1));
            assertClose(helper, 3.0D, recognized.score(), "two evidence weights plus species diversity I");
            ResourceLocation venueSourceId = VenueScenerySources.sourceId(VenueContent.ZOO, venueId);
            FacilityMetricSource publishedVenue = VenueScenerySources.publish(zoo, venueId, level.dimension(),
                venueOrigin, recognized);
            helper.assertTrue(publishedVenue != null,
                "a recognized venue explicitly publishes to the facility metric field");
            assertClose(helper, 2.0D, publishedVenue.score(FacilityMetric.LEISURE),
                "the venue evidence goes only to LEISURE");
            assertClose(helper, 1.0D, publishedVenue.score(FacilityMetric.SCENERY),
                "the venue scenery trait goes only to SCENERY");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 2,
                "the venue SCENERY entry sits beside the production source instead of replacing it");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1,
                "the venue LEISURE entry is its own source");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 2,
                "each SCENERY source contributes its own family once");
            assertClose(helper, 2.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "production and venue scenery add once each");
            assertClose(helper, 2.0D,
                FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).display(),
                "production scenery never counts towards the LEISURE regional index");
            VenueScenerySources.publish(zoo, venueId, level.dimension(), venueOrigin, recognized);
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).size() == 2
                    && FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1,
                "republishing the same venue keeps one entry per metric");
            assertClose(helper, 2.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "republishing the same venue does not double count");
            VenueEvaluation missing = VenueEvaluation.evaluate(zoo, Map.of());
            helper.assertTrue(VenueScenerySources.publish(zoo, venueId, level.dimension(), venueOrigin,
                    missing) == null, "an unrecognized evaluation publishes nothing");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, venueSourceId).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, venueSourceId).isEmpty(),
                "an unrecognized evaluation removes both metric entries of the venue");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().size() == 1,
                "the production source stays alone in SCENERY after the venue is removed");
            assertClose(helper, 1.0D,
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).display(),
                "the production scenery stays alone after the venue is removed");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void venueCardsCarryNoProductionProfileGradeOrW9Settings(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> zooCells = placeZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, VenueContent.ZOO, zooCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id())
                .orElseThrow(() -> new AssertionError("the zoo zone has a facility card"));
            helper.assertTrue(held.kind().equals(VenueContent.ZOO),
                "the zoo zone is held under the zoo delegation");
            helper.assertTrue(held.invalidReason(level).isEmpty(),
                "a venue card carries no invalid state");
            helper.assertTrue(held.projections(level, Map.of()).isEmpty(),
                "a venue has no production projections");
            helper.assertTrue(held.routines().isEmpty(), "a venue offers no production routines");
            helper.assertTrue(held.readings(level).isEmpty(), "a venue has no production readings");
            helper.assertTrue(held.switches().isEmpty(), "a venue has no production switches");
            helper.assertTrue(held.parameters().isEmpty(),
                "a venue has no style, craft or beauty parameters: " + held.parameters());
            helper.assertTrue(held.card().parameters().isEmpty(),
                "the venue card adds no parameter elements");
            helper.assertTrue(held.card().elements().stream().noneMatch(element ->
                    element instanceof Card.Element.Toggle || element instanceof Card.Element.Rows
                        || element instanceof Card.Element.Readout),
                "the venue card adds no production elements");
            helper.assertTrue(BuildingProfiles.of(VenueContent.ZOO).isEmpty(),
                "the zoo has no building profile or facility grade");
            helper.assertTrue(OutputProfiles.of(VenueContent.ZOO).isEmpty(),
                "the zoo has no production output profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, center, VenueContent.ZOO) == 0,
                "the zoo earns no W12 housing facility level");
            List<String> zooKeys = keys(held.lines(level, Map.of()));
            helper.assertTrue(zooKeys.contains("folkways.venue.card.evidence_required"),
                "the venue card marks the required evidence: " + zooKeys);

            BlockPos aquariumAt = helper.absolutePos(new BlockPos(8, 3, 2));
            level.setBlockAndUpdate(aquariumAt.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(aquariumAt, Blocks.WATER.defaultBlockState());
            ColonyZone aquarium = front.addZone(level, VenueContent.AQUARIUM, Set.of(aquariumAt),
                ColonySettings.empty()).orElseThrow(() -> new AssertionError("the aquarium zone is added"));
            HeldFacilities.Held aquariumHeld = HeldFacilities.find(colony, aquarium.id())
                .orElseThrow(() -> new AssertionError("the aquarium zone has a facility card"));
            helper.assertTrue(aquariumHeld.kind().equals(VenueContent.AQUARIUM),
                "the aquarium zone is held under the aquarium delegation");
            helper.assertTrue(!aquariumHeld.kind().equals(FishingContent.FISHERY),
                "an aquarium is never held as a fishery");
            helper.assertTrue(BuildingProfiles.of(VenueContent.AQUARIUM).isEmpty(),
                "the aquarium has no building profile or facility grade");
            helper.assertTrue(OutputProfiles.of(VenueContent.AQUARIUM).isEmpty(),
                "the aquarium has no production output profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, aquariumAt, VenueContent.AQUARIUM) == 0,
                "the aquarium earns no W12 housing facility level");
            helper.assertTrue(VenueFamilies.of(FishingContent.FISHERY).isEmpty(),
                "the fishery delegation is not an aquarium family");
            List<String> aquariumKeys = keys(aquariumHeld.lines(level, Map.of()));
            helper.assertTrue(aquariumKeys.contains("folkways.venue.aquarium.name")
                && aquariumKeys.contains("folkways.venue.card.recognized"),
                "the aquarium card reads its own venue family: " + aquariumKeys);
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
            ColonyZone zoo = front.addZone(level, VenueContent.ZOO, cells, ColonySettings.empty())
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
    public static void releasingVenueRemovesItsMetricSources(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> zooCells = placeZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, VenueContent.ZOO, zooCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id()).orElseThrow();
            held.lines(level, Map.of());
            ResourceLocation sourceId = VenueScenerySources.sourceId(VenueContent.ZOO, zoo.id());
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
            helper.assertTrue(front.erase(zoo.id()), "the venue zone is released");
            helper.assertTrue(colony.claim(zoo.id()).isEmpty(),
                "the released venue zone is no longer held");
            helper.assertTrue(HeldFacilities.find(colony, zoo.id()).isEmpty(),
                "the released venue zone has no facility card");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty()
                    && FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).isEmpty(),
                "releasing the venue removes both metric entries");
            helper.assertTrue(
                FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension()).contributions().isEmpty()
                    && FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).contributions()
                        .isEmpty(),
                "the released venue contributes nothing to either regional index");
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
}
