package io.github.izakyl.folkways.vanilla.venue;

import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.card.api.Card;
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
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import io.github.izakyl.folkways.core.venue.api.VenueEvaluation;
import io.github.izakyl.folkways.core.venue.api.VenueFamilies;
import io.github.izakyl.folkways.core.venue.api.VenueFamily;
import io.github.izakyl.folkways.core.venue.api.VenueScenerySources;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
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
public final class VenueTraitGameTests {

    private static final ResourceLocation ZOO = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "zoo");
    private static final ResourceLocation AQUARIUM =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "aquarium");
    private static final ResourceLocation BOTANICAL =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "botanical_garden");
    private static final ResourceLocation MUSEUM =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "museum");
    private static final ResourceLocation TOWER =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "observation_tower");
    private static final ResourceLocation PLAZA =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "plaza");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(VenueTraitGameTests.class);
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

    private static void collectTranslated(Component component, String key, List<TranslatableContents> found) {
        if (component.getContents() instanceof TranslatableContents translated) {
            if (translated.getKey().equals(key)) {
                found.add(translated);
            }
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    collectTranslated(child, key, found);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            collectTranslated(sibling, key, found);
        }
    }

    private record TraitLineView(String nameKey, String stateKey, Component label) {
    }

    private static Map<String, TraitLineView> traitLines(List<Line> lines) {
        Map<String, TraitLineView> found = new LinkedHashMap<>();
        for (Line line : lines) {
            if (!(line instanceof Line.Text text)) {
                continue;
            }
            Component component = text.component();
            if (!(component.getContents() instanceof TranslatableContents translated)
                    || !translated.getKey().equals("folkways.venue.card.trait")) {
                continue;
            }
            Object[] args = translated.getArgs();
            Component name = (Component) args[0];
            Component state = (Component) args[1];
            String nameKey = name.getContents() instanceof TranslatableContents nameTranslated
                ? nameTranslated.getKey() : name.getString();
            String stateKey = state.getContents() instanceof TranslatableContents stateTranslated
                ? stateTranslated.getKey() : state.getString();
            found.put(nameKey, new TraitLineView(nameKey, stateKey, component));
        }
        return found;
    }

    private static Set<String> traitIds(VenueFamily family) {
        Set<String> ids = new LinkedHashSet<>();
        family.traits().forEach(line -> ids.add(line.id()));
        return ids;
    }

    private static void assertClose(GameTestHelper helper, double expected, double actual, String message) {
        helper.assertTrue(Math.abs(expected - actual) <= 1.0E-9D,
            message + " (expected " + expected + ", got " + actual + ")");
    }

    private static Set<BlockPos> placeMinimalZoo(ServerLevel level, BlockPos center, Mob cow) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos cell = center.offset(dx, 0, dz);
                level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
                cells.add(cell);
            }
        }
        cow.setNoAi(true);
        cow.moveTo(center.getX() + 0.5D, center.getY(), center.getZ() + 0.5D, 0.0F, 0.0F);
        level.addFreshEntity(cow);
        return cells;
    }

    private static Set<BlockPos> placeCompleteZoo(ServerLevel level, BlockPos center, Mob cow) {
        Set<BlockPos> cells = placeMinimalZoo(level, center, cow);
        level.setBlockAndUpdate(center.offset(-1, 0, -1), Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(center.offset(0, 0, -1), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
        level.setBlockAndUpdate(center.offset(-1, 0, 0), Blocks.LANTERN.defaultBlockState());
        level.setBlockAndUpdate(center.offset(0, 0, 1), Blocks.WATER.defaultBlockState());
        return cells;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void venueTraitsUnlockTogetherAndTieredLineTakesHighestUnlocked(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            VenueFamily zooFamily = VenueFamilies.required(ZOO);
            VenueEvaluation tiered = VenueEvaluation.evaluate(zooFamily,
                Map.of("animals", 2, "plants", 1, "water", 1, "paths", 1, "seats", 1, "lights", 1));
            helper.assertTrue(tiered.recognized(), "the zoo with animals and four optional rules is recognized");
            // evidence 6 + species diversity tier II (1, not I and II stacked) + four other lines (4) = 11.
            assertClose(helper, 11.0D, tiered.score(), "only the highest unlocked tier of a line counts");
            List<TraitStatus> species = tiered.traits().line("species_diversity");
            helper.assertTrue(species.size() == 3, "the tiered line reports all three levels");
            helper.assertTrue(species.get(0).unlocked() && !species.get(0).active(),
                "tier I is unlocked but superseded by tier II");
            helper.assertTrue(species.get(1).unlocked() && species.get(1).active(),
                "tier II is the active tier");
            helper.assertTrue(!species.get(2).unlocked() && !species.get(2).active(),
                "tier III stays locked at two animals");
            TraitRequirement missingTier = species.get(2).missing().getFirst();
            helper.assertTrue(missingTier.current() == 2.0D && missingTier.target() == 3.0D,
                "locked tier III exposes current 2 and target 3: " + missingTier);
            long activeLines = tiered.traits().active().stream().map(TraitStatus::lineId).distinct().count();
            helper.assertTrue(activeLines == 5,
                "all five satisfied trait lines are active together: " + activeLines);
            helper.assertTrue(tiered.traits().active().stream().anyMatch(s -> s.lineId().equals("natural_habitat"))
                && tiered.traits().active().stream().anyMatch(s -> s.lineId().equals("education_display"))
                && tiered.traits().active().stream().anyMatch(s -> s.lineId().equals("visiting_route"))
                && tiered.traits().active().stream().anyMatch(s -> s.lineId().equals("clean_maintenance")),
                "different trait lines stack beside each other");

            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(3, 3, 3));
            Set<BlockPos> cells = placeCompleteZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, ZOO, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id()).orElseThrow();
            List<Line> lines = held.lines(level, Map.of());
            Map<String, TraitLineView> traits = traitLines(lines);
            helper.assertTrue(traits.get("folkways.venue.zoo.trait.species_diversity_1") != null
                    && traits.get("folkways.venue.zoo.trait.species_diversity_1").stateKey()
                        .equals("folkways.venue.card.trait_active"),
                "the world zoo unlocks species diversity I on its normal card: " + traits.keySet());
            helper.assertTrue(traits.get("folkways.venue.zoo.trait.species_diversity_2").stateKey()
                    .equals("folkways.venue.card.trait_locked"),
                "the next tier stays locked when only one animal is visible");
            helper.assertTrue(traits.get("folkways.venue.zoo.trait.natural_habitat").stateKey()
                    .equals("folkways.venue.card.trait_active"),
                "natural habitat unlocks alongside species diversity");
            helper.assertTrue(traits.get("folkways.venue.zoo.trait.visiting_route").stateKey()
                    .equals("folkways.venue.card.trait_active"),
                "the visiting route unlocks alongside the other lines");
            ResourceLocation sourceId = VenueScenerySources.sourceId(ZOO, zoo.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty(),
                "a zoo with no road reaches no scenery source yet");
            assertClose(helper, 6.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "the zoo evidence still publishes to LEISURE without a road");
            BlockPos road = center.offset(2, 0, 0);
            level.setBlockAndUpdate(road.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(road, Blocks.AIR.defaultBlockState());
            helper.assertTrue(RoadMarks.paint(level, colony,
                    Set.of(new Cell(road.getX(), road.getZ())), false).applied(),
                "marking a road column beside the zoo applies");
            held.lines(level, Map.of());
            FacilityMetricSource published = FacilityMetricField.source(FacilityMetric.SCENERY, sourceId)
                .orElseThrow();
            // five active zoo scenery traits go to SCENERY; six evidence weights stay in LEISURE.
            assertClose(helper, 5.0D, published.score(FacilityMetric.SCENERY),
                "venue scenery includes all active scenery trait effects once a road reaches it");
            assertClose(helper, 6.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "venue evidence stays in LEISURE once a road reaches it");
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
    public static void lockedVenueTraitsStayReadableOnCardWithHoverData(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> cells = placeMinimalZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, ZOO, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id()).orElseThrow();
            List<Line> lines = held.lines(level, Map.of());
            Map<String, TraitLineView> traits = traitLines(lines);
            for (String levelKey : List.of("species_diversity_1", "species_diversity_2", "species_diversity_3",
                    "natural_habitat", "education_display", "visiting_route", "clean_maintenance")) {
                helper.assertTrue(traits.containsKey("folkways.venue.zoo.trait." + levelKey),
                    "normal card lists trait level " + levelKey + ": " + traits.keySet());
            }
            TraitLineView active = traits.get("folkways.venue.zoo.trait.species_diversity_1");
            helper.assertTrue(active.stateKey().equals("folkways.venue.card.trait_active"),
                "species diversity I is active for one visible animal");
            TraitLineView locked = traits.get("folkways.venue.zoo.trait.natural_habitat");
            helper.assertTrue(locked.stateKey().equals("folkways.venue.card.trait_locked"),
                "natural habitat is shown locked in normal mode: " + locked.stateKey());
            HoverEvent hover = locked.label().getStyle().getHoverEvent();
            helper.assertTrue(hover != null, "locked trait line carries hover data");
            Component tooltip = hover.getValue(HoverEvent.Action.SHOW_TEXT);
            helper.assertTrue(tooltip != null, "locked trait line hover has text");
            List<String> tooltipKeys = new ArrayList<>();
            walk(tooltip, tooltipKeys);
            helper.assertTrue(tooltipKeys.contains("folkways.venue.card.trait_condition")
                    && tooltipKeys.contains("folkways.venue.card.trait_missing")
                    && tooltipKeys.contains("folkways.venue.card.trait_requirement"),
                "locked trait hover shows condition, current/target and missing: " + tooltipKeys);
            List<TranslatableContents> requirements = new ArrayList<>();
            collectTranslated(tooltip, "folkways.venue.card.trait_requirement", requirements);
            helper.assertTrue(requirements.size() >= 2,
                "natural habitat hover lists its condition and missing requirements: " + requirements.size());
            boolean sawMissingPlants = false;
            for (TranslatableContents requirement : requirements) {
                Object[] args = requirement.getArgs();
                Component metric = (Component) args[0];
                String metricKey = metric.getContents() instanceof TranslatableContents translated
                    ? translated.getKey() : metric.getString();
                if (metricKey.equals("folkways.venue.zoo.evidence.plants")
                        && "0".equals(String.valueOf(args[1])) && "1".equals(String.valueOf(args[2]))) {
                    sawMissingPlants = true;
                }
            }
            helper.assertTrue(sawMissingPlants, "missing plant requirement shows current 0 and target 1");

            HoverEvent activeHover = active.label().getStyle().getHoverEvent();
            helper.assertTrue(activeHover != null, "unlocked trait line carries hover data");
            List<String> activeKeys = new ArrayList<>();
            walk(activeHover.getValue(HoverEvent.Action.SHOW_TEXT), activeKeys);
            helper.assertTrue(activeKeys.contains("folkways.venue.card.trait_none"),
                "unlocked trait hover shows no missing requirements: " + activeKeys);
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
    public static void venueTraitsAvoidW9SlotsGradesAndReservedDataStaysInert(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            Map<ResourceLocation, Set<String>> expected = new LinkedHashMap<>();
            expected.put(ZOO, Set.of("species_diversity", "natural_habitat", "education_display", "visiting_route",
                "clean_maintenance"));
            expected.put(AQUARIUM, Set.of("coral_reef", "deep_sea", "ecosystem", "clear_water", "visiting_route",
                "lighting_display"));
            expected.put(BOTANICAL, Set.of("plant_diversity", "four_season_garden", "greenhouse_rainforest",
                "water_garden", "understory_layers", "visiting_route"));
            expected.put(MUSEUM, Set.of("collection_system", "natural_history", "art_display", "local_culture",
                "exhibit_lighting", "visiting_route"));
            expected.put(TOWER, Set.of("view", "astronomy", "night_lighting", "accessible_access", "rest_seats"));
            expected.put(PLAZA, Set.of("fountain", "music_stage", "garden_plaza", "gathering_space", "night_lighting",
                "clean_maintenance"));
            for (Map.Entry<ResourceLocation, Set<String>> entry : expected.entrySet()) {
                VenueFamily family = VenueFamilies.required(entry.getKey());
                helper.assertTrue(traitIds(family).equals(entry.getValue()),
                    "family " + entry.getKey() + " carries its v3 example trait lines: " + traitIds(family));
                family.traits().forEach(line -> helper.assertTrue(!line.stack(),
                    "shipped trait lines default to highest unlocked tier only: " + line.id()));
            }
            helper.assertTrue(VenueFamilies.required(ZOO).implemented()
                    && VenueFamilies.required(AQUARIUM).implemented(),
                "only zoo and aquarium are implemented families");
            for (ResourceLocation reserved : List.of(BOTANICAL, MUSEUM, TOWER, PLAZA)) {
                VenueFamily family = VenueFamilies.required(reserved);
                helper.assertTrue(!family.implemented(), "reserved family stays unimplemented: " + reserved);
                helper.assertTrue(!family.traits().isEmpty(), "reserved family keeps data-only traits: " + reserved);
                VenueEvaluation evaluation = VenueEvaluation.evaluate(family, Map.of("exhibits", 99, "plants", 99,
                    "view", 99, "water", 99, "stage", 99));
                helper.assertTrue(!evaluation.recognized() && evaluation.score() == 0.0D,
                    "reserved trait data never makes a family recognizable or scored: " + reserved);
                helper.assertTrue(evaluation.traits().statuses().isEmpty(),
                    "reserved trait data is never evaluated: " + reserved);
                helper.assertTrue(VenueScenerySources.publish(family, new UUID(0L, reserved.hashCode()),
                        level.dimension(), helper.absolutePos(new BlockPos(2, 3, 2)), evaluation) == null,
                    "reserved trait data cannot publish scenery: " + reserved);
            }

            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(3, 3, 3));
            Set<BlockPos> cells = placeMinimalZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, ZOO, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id()).orElseThrow();
            helper.assertTrue(held.parameters().isEmpty() && held.card().parameters().isEmpty(),
                "venue traits add no W9 style/craft/beauty slot parameters");
            helper.assertTrue(held.card().elements().stream().noneMatch(element ->
                    element instanceof Card.Element.Toggle || element instanceof Card.Element.Rows
                        || element instanceof Card.Element.Readout),
                "venue card has no grade or exclusive route elements");
            helper.assertTrue(BuildingProfiles.of(ZOO).isEmpty() && BuildingProfiles.of(AQUARIUM).isEmpty(),
                "venue families have no W9 building profile or grade track");
            helper.assertTrue(OutputProfiles.of(ZOO).isEmpty() && OutputProfiles.of(AQUARIUM).isEmpty(),
                "venue families have no M21 production profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, center, ZOO) == 0,
                "venue traits grant no W12 facility level");
            helper.assertTrue(keys(held.lines(level, Map.of())).stream().noneMatch(key ->
                    key.startsWith("folkways.building.") || key.startsWith("folkways.output.")
                        || key.startsWith("folkways.fishing.")),
                "venue trait card adds no production or W9 lines");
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
}
