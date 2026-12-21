package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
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
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueSources;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.venue.api.VenueFamilies;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import io.github.izakyl.folkways.vanilla.scenery.FacilityScenerySources;
import io.github.izakyl.folkways.vanilla.venue.VenueContent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class LeisureVenueGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(LeisureVenueGameTests.class);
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
                    && (translated.getKey().equals("folkways.leisure.card.evidence_required")
                        || translated.getKey().equals("folkways.leisure.card.evidence"))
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

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void leisureFamiliesLoadAsLeisureAndStayDistinctFromExistingFacilities(GameTestHelper helper) {
        LeisureVenueFamily restaurant = LeisureFamilies.of(LeisureContent.RESTAURANT)
            .orElseThrow(() -> new AssertionError("the restaurant leisure family is loaded"));
        LeisureVenueFamily tavern = LeisureFamilies.of(LeisureContent.PUBLIC_TAVERN)
            .orElseThrow(() -> new AssertionError("the public tavern leisure family is loaded"));
        helper.assertTrue(restaurant.implemented() && tavern.implemented(),
            "both first leisure families are implemented");
        helper.assertTrue(!restaurant.scenerySource() && !tavern.scenerySource(),
            "leisure venues are not scenery sources by default");
        helper.assertTrue(!"folkways.leisure.restaurant.name".equals(tavern.name()),
            "public tavern and restaurant keep distinct display names");
        helper.assertTrue(!"folkways.leisure.public_tavern.name".equals(restaurant.name()),
            "restaurant and public tavern keep distinct display names");
        helper.assertTrue(VenueFamilies.of(LeisureContent.RESTAURANT).isEmpty()
                && VenueFamilies.of(LeisureContent.PUBLIC_TAVERN).isEmpty(),
            "leisure venue families are not venue families");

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
        helper.assertTrue(LeisureFamilies.of(VenueContent.ZOO).isEmpty()
                && LeisureFamilies.of(VenueContent.AQUARIUM).isEmpty(),
            "zoo and aquarium remain venue families until the family merge");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void restaurantEvidenceCountsFurnitureStandingAboveTheZoneLayer(GameTestHelper helper) {
        FacilityMetricField.clear();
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
            helper.assertTrue(keys(lines).contains("folkways.leisure.card.recognized"),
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
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void restaurantAndPublicTavernPublishLeisureAndShowInDetail(GameTestHelper helper) {
        FacilityMetricField.clear();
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
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty() && FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "holding a leisure venue publishes nothing before its card is read");

            List<Line> restaurantLines = restaurantHeld.lines(level, Map.of());
            List<String> restaurantKeys = keys(restaurantLines);
            helper.assertTrue(restaurantKeys.contains("folkways.leisure.restaurant.name"),
                "the restaurant card names its family: " + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.leisure.card.recognized"),
                "the restaurant card is recognized: " + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.leisure.card.evidence_required"),
                "the restaurant card marks required seating: " + restaurantKeys);
            helper.assertTrue("8.0".equals(argument(restaurantLines, "folkways.leisure.card.leisure")),
                "the restaurant card shows its local leisure including active traits: "
                    + argument(restaurantLines, "folkways.leisure.card.leisure"));
            helper.assertTrue(restaurantKeys.contains("folkways.venue.card.trait_active")
                    && restaurantKeys.contains("folkways.venue.card.trait_locked"),
                "the restaurant card lists active and locked trait levels: " + restaurantKeys);
            helper.assertTrue(restaurantKeys.contains("folkways.leisure.restaurant.trait.restaurant_scale_1")
                    && restaurantKeys.contains("folkways.leisure.restaurant.trait.garden_restaurant"),
                "the restaurant card names its trait levels: " + restaurantKeys);

            ResourceLocation restaurantSource =
                LeisureVenueSources.sourceId(LeisureContent.RESTAURANT, restaurant.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).isPresent(),
                "the recognized restaurant publishes a leisure source");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).orElseThrow().score(FacilityMetric.LEISURE),
                "seats, kitchen, lights and greenery plus four active trait effects");
            assertClose(helper, 8.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, level.dimension(),
                FacilityScenerySources.anchor(restaurantCells)), "the restaurant local leisure display");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "a leisure-only venue never publishes an M30 scenery source automatically");
            assertClose(helper, 0.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, level.dimension(),
                FacilityScenerySources.anchor(restaurantCells)), "leisure does not flow into scenery");

            restaurantHeld.lines(level, Map.of());
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).size() == 1
                    && FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).isPresent(),
                "reading the restaurant card again keeps its one leisure source");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).orElseThrow().score(FacilityMetric.LEISURE),
                "reading the restaurant card again does not double count");

            FacilityDetail detail = FacilityDetail.EMPTY;
            for (HoldingKind kind : Enrollments.kinds(colony, LeisureContent.RESTAURANT)) {
                FacilityDetail part = kind.detail(restaurantHeld.view(), colony.view(level));
                if (part.leisure().isPresent()) {
                    detail = part;
                }
            }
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
                "the detail scenery value is independent and zero without explicit scenery registration");
            helper.assertTrue(!detail.exhibits().isEmpty(),
                "the detail shell receives the venue furnishing/evidence summary");
            helper.assertTrue(BuildingProfiles.of(LeisureContent.RESTAURANT).isEmpty()
                    && OutputProfiles.of(LeisureContent.RESTAURANT).isEmpty(),
                "a leisure venue carries no building or production profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, center, LeisureContent.RESTAURANT) == 0,
                "a leisure venue earns no W12 facility grade");
            helper.assertTrue(restaurantHeld.routines().isEmpty() && restaurantHeld.readings(level).isEmpty(),
                "a leisure venue has no production routines or readings");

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
            helper.assertTrue(tavernKeys.contains("folkways.leisure.card.recognized"),
                "the public tavern card is recognized: " + tavernKeys);
            helper.assertTrue("6.0".equals(argument(tavernLines, "folkways.leisure.card.leisure")),
                "the public tavern card shows its local leisure including active traits: "
                    + argument(tavernLines, "folkways.leisure.card.leisure"));
            helper.assertTrue(tavernKeys.contains("folkways.leisure.public_tavern.trait.waterside_tavern")
                    && tavernKeys.contains("folkways.leisure.public_tavern.trait.music_tavern"),
                "the public tavern card names its waterside and music trait levels even when locked: "
                    + tavernKeys);

            ResourceLocation tavernSource = LeisureVenueSources.sourceId(LeisureContent.PUBLIC_TAVERN, tavern.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, tavernSource).isPresent(),
                "the recognized public tavern publishes a leisure source");
            assertClose(helper, 6.0D, FacilityMetricField.source(FacilityMetric.LEISURE, tavernSource).orElseThrow().score(FacilityMetric.LEISURE),
                "seats, bar and lights plus three active trait effects");
            assertClose(helper, 14.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, level.dimension()),
                "the regional leisure index adds both leisure families once");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "neither leisure venue automatically counts as scenery");

            helper.assertTrue(front.erase(restaurant.id()), "the restaurant zone is released");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, restaurantSource).isEmpty(),
                "releasing the restaurant removes its leisure source");
            assertClose(helper, 6.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, level.dimension()),
                "the released restaurant contributes nothing to the regional leisure index");
            helper.assertTrue(front.erase(tavern.id()), "the public tavern zone is released");
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, tavernSource).isEmpty(),
                "releasing the public tavern removes its leisure source");
            helper.assertTrue(FacilityMetricField.region(FacilityMetric.LEISURE, level.dimension()).contributions().isEmpty(),
                "released leisure venues leave no regional contribution");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "releasing leisure venues never leaves or creates scenery sources");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
            FacilityMetricField.clear();
        }
    }
}
