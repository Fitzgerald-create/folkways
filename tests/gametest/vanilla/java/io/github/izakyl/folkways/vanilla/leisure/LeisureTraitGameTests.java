package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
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
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitLevel;
import io.github.izakyl.folkways.core.trait.api.TraitLine;
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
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

/**
 * W73: the single leisure trait model covers every leisure family. The eight shipped families carry additive trait
 * lines; the six leisure-only families carry leisure effects only, while zoo and aquarium keep their scenery trait
 * effects so the same facility shows a leisure value and a scenery value at once. Trait unlock, tier selection,
 * locked hover data and reserved data-only slots behave identically for every family.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class LeisureTraitGameTests {

    private static final ResourceLocation ZOO = LeisureContent.ZOO;
    private static final ResourceLocation AQUARIUM = LeisureContent.AQUARIUM;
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
        event.register(LeisureTraitGameTests.class);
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

    private static Set<String> traitIds(LeisureFamily family) {
        Set<String> ids = new LinkedHashSet<>();
        family.traits().forEach(line -> ids.add(line.id()));
        return ids;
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

    private static boolean sawRequirement(Component tooltip, String metricKey, String current, String target) {
        List<TranslatableContents> requirements = new ArrayList<>();
        collectTranslated(tooltip, "folkways.venue.card.trait_requirement", requirements);
        for (TranslatableContents requirement : requirements) {
            Object[] args = requirement.getArgs();
            Component metric = (Component) args[0];
            String key = metric.getContents() instanceof TranslatableContents translated
                ? translated.getKey() : metric.getString();
            if (key.equals(metricKey) && current.equals(String.valueOf(args[1]))
                    && target.equals(String.valueOf(args[2]))) {
                return true;
            }
        }
        return false;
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
    public static void restaurantTraitsUnlockTogetherAndShowLockedTiersOnCardAndDetail(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> cells = flatCells(level, center);
            level.setBlockAndUpdate(center.offset(-1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.SPRUCE_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 0, -1), Blocks.SMOKER.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 0, 0), Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0).below(), Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(center.offset(-1, 0, 0), Blocks.DANDELION.defaultBlockState());
            ColonyZone restaurant = front.addZone(level, LeisureContent.RESTAURANT, cells,
                ColonySettings.empty()).orElseThrow(() -> new AssertionError("the restaurant zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, restaurant.id())
                .orElseThrow(() -> new AssertionError("the restaurant zone has a facility card"));

            // evidence seats 1 + kitchen 1 + lights 1 + greenery 1 = 4; traits scale II 1 + garden + night + display 1 = 4.
            List<Line> lines = held.lines(level, Map.of());
            helper.assertTrue("8.0".equals(argument(lines, "folkways.leisure.card.leisure")),
                "restaurant card adds all active trait leisure effects: "
                    + argument(lines, "folkways.leisure.card.leisure"));
            helper.assertTrue("0.0".equals(argument(lines, "folkways.venue.card.scenery")),
                "restaurant card shows zero scenery: " + argument(lines, "folkways.venue.card.scenery"));
            helper.assertTrue(keys(lines).contains("folkways.venue.card.unreachable"),
                "restaurant scenery traits report the unreachable road notice without a road: " + keys(lines));
            Map<String, TraitLineView> traits = traitLines(lines);
            helper.assertTrue(traits.size() == 6, "the restaurant card lists every trait level: " + traits.size());
            helper.assertTrue(traits.get("folkways.leisure.restaurant.trait.restaurant_scale_1").stateKey()
                    .equals("folkways.venue.card.trait_unlocked"),
                "scale I is unlocked but superseded by scale II");
            helper.assertTrue(traits.get("folkways.leisure.restaurant.trait.restaurant_scale_2").stateKey()
                    .equals("folkways.venue.card.trait_active"), "scale II is the active tier");
            helper.assertTrue(traits.get("folkways.leisure.restaurant.trait.restaurant_scale_3").stateKey()
                    .equals("folkways.venue.card.trait_locked"), "scale III stays locked at two seats");
            for (String single : List.of("garden_restaurant", "night_restaurant", "display_kitchen")) {
                helper.assertTrue(traits.get("folkways.leisure.restaurant.trait." + single).stateKey()
                        .equals("folkways.venue.card.trait_active"),
                    "restaurant trait unlocks alongside the others: " + single);
            }

            TraitLineView locked = traits.get("folkways.leisure.restaurant.trait.restaurant_scale_3");
            HoverEvent hover = locked.label().getStyle().getHoverEvent();
            helper.assertTrue(hover != null, "locked restaurant trait carries hover data");
            Component tooltip = hover.getValue(HoverEvent.Action.SHOW_TEXT);
            List<String> tooltipKeys = new ArrayList<>();
            walk(tooltip, tooltipKeys);
            helper.assertTrue(tooltipKeys.contains("folkways.venue.card.trait_condition")
                    && tooltipKeys.contains("folkways.venue.card.trait_missing")
                    && tooltipKeys.contains("folkways.venue.card.trait_requirement"),
                "locked restaurant trait hover shows condition, current/target and missing: " + tooltipKeys);
            helper.assertTrue(sawRequirement(tooltip, "folkways.leisure.restaurant.evidence.seats", "2", "3"),
                "locked scale III shows seats current 2 and target 3");
            TraitLineView active = traits.get("folkways.leisure.restaurant.trait.garden_restaurant");
            HoverEvent activeHover = active.label().getStyle().getHoverEvent();
            helper.assertTrue(activeHover != null, "unlocked restaurant trait carries hover data");
            List<String> activeKeys = new ArrayList<>();
            walk(activeHover.getValue(HoverEvent.Action.SHOW_TEXT), activeKeys);
            helper.assertTrue(activeKeys.contains("folkways.venue.card.trait_none"),
                "unlocked restaurant trait hover shows no missing requirements: " + activeKeys);

            ResourceLocation sourceId = LeisureSources.sourceId(LeisureContent.RESTAURANT, restaurant.id());
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "restaurant leisure source includes evidence and active trait effects");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "without road access the restaurant's own scenery stays unpublished");
            assertClose(helper, 0.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, level.dimension(),
                FacilityScenerySources.anchor(cells)),
                "without road access the restaurant adds no local scenery");
            LeisureEvaluation restaurantEvaluation = LeisureEvaluation.evaluate(
                LeisureFamilies.required(LeisureContent.RESTAURANT),
                Map.of("seats", 2, "kitchen", 1, "lights", 1, "greenery", 1));
            assertClose(helper, 4.0D, restaurantEvaluation.ownScenery(),
                "the restaurant's four active trait levels each carry scenery 1");

            FacilityDetail detail = FacilityDetail.EMPTY;
            for (HoldingKind kind : Enrollments.kinds(colony, LeisureContent.RESTAURANT)) {
                FacilityDetail part = kind.detail(held.view(), colony.view(level));
                if (part.leisure().isPresent()) {
                    detail = part;
                }
            }
            assertClose(helper, 8.0D, detail.leisure().orElseThrow(),
                "W59 detail leisure value includes active trait effects");
            helper.assertTrue(detail.traits().size() == 6,
                "W59 detail shell receives all restaurant trait statuses: " + detail.traits().size());
            TraitStatus scaleThree = detail.traits().stream()
                .filter(status -> status.lineId().equals("restaurant_scale") && status.tier() == 3)
                .findFirst().orElseThrow();
            helper.assertTrue(!scaleThree.unlocked() && !scaleThree.active(),
                "detail shell reports locked scale III");
            TraitRequirement gap = scaleThree.missing().getFirst();
            helper.assertTrue(gap.current() == 2.0D && gap.target() == 3.0D,
                "detail shell locked trait keeps current 2 and target 3: " + gap);
            helper.assertTrue(detail.traits().stream().filter(TraitStatus::active).count() == 4,
                "detail shell marks exactly the four active restaurant traits");

            helper.assertTrue(held.parameters().isEmpty() && held.card().parameters().isEmpty(),
                "restaurant traits add no W9 slot parameters");
            helper.assertTrue(held.card().elements().stream().noneMatch(element ->
                    element instanceof Card.Element.Toggle || element instanceof Card.Element.Rows
                        || element instanceof Card.Element.Readout),
                "restaurant card has no grade or exclusive route elements");
            helper.assertTrue(BuildingProfiles.of(LeisureContent.RESTAURANT).isEmpty()
                    && OutputProfiles.of(LeisureContent.RESTAURANT).isEmpty(),
                "restaurant traits add no production or building profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, center, LeisureContent.RESTAURANT) == 0,
                "restaurant traits grant no W12 facility grade");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void publicTavernWatersideAndMusicTraitsStayLockedUntilPresent(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(8, 3, 2));
            Set<BlockPos> cells = flatCells(level, center);
            level.setBlockAndUpdate(center.offset(-1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(center.offset(0, 0, -1), Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 0, -1), Blocks.LANTERN.defaultBlockState());
            ColonyZone tavern = front.addZone(level, LeisureContent.PUBLIC_TAVERN, cells,
                ColonySettings.empty()).orElseThrow(() -> new AssertionError("the public tavern zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, tavern.id()).orElseThrow();

            // evidence seats 1 + bar 1 + lights 1 = 3; traits scale I + night + barrel display = 3.
            List<Line> lines = held.lines(level, Map.of());
            helper.assertTrue("6.0".equals(argument(lines, "folkways.leisure.card.leisure")),
                "tavern card adds its three active trait effects: "
                    + argument(lines, "folkways.leisure.card.leisure"));
            Map<String, TraitLineView> traits = traitLines(lines);
            helper.assertTrue(traits.size() == 7, "tavern card lists every trait level: " + traits.size());
            helper.assertTrue(traits.get("folkways.leisure.public_tavern.trait.tavern_scale_1").stateKey()
                    .equals("folkways.venue.card.trait_active"), "tavern scale I is active");
            helper.assertTrue(traits.get("folkways.leisure.public_tavern.trait.night_tavern").stateKey()
                    .equals("folkways.venue.card.trait_active"), "night tavern is active with lights");
            helper.assertTrue(traits.get("folkways.leisure.public_tavern.trait.barrel_display").stateKey()
                    .equals("folkways.venue.card.trait_active"), "barrel display is active with a barrel");
            for (String missing : List.of("waterside_tavern", "music_tavern")) {
                TraitLineView locked = traits.get("folkways.leisure.public_tavern.trait." + missing);
                helper.assertTrue(locked.stateKey().equals("folkways.venue.card.trait_locked"),
                    "tavern trait is shown locked without its evidence: " + missing);
                HoverEvent hover = locked.label().getStyle().getHoverEvent();
                helper.assertTrue(hover != null, "locked tavern trait carries hover data");
                Component tooltip = hover.getValue(HoverEvent.Action.SHOW_TEXT);
                String metric = missing.equals("waterside_tavern")
                    ? "folkways.leisure.public_tavern.evidence.water"
                    : "folkways.leisure.public_tavern.evidence.music";
                helper.assertTrue(sawRequirement(tooltip, metric, "0", "1"),
                    "locked " + missing + " shows current 0 and target 1");
            }

            FacilityDetail detail = FacilityDetail.EMPTY;
            for (HoldingKind kind : Enrollments.kinds(colony, LeisureContent.PUBLIC_TAVERN)) {
                FacilityDetail part = kind.detail(held.view(), colony.view(level));
                if (part.leisure().isPresent()) {
                    detail = part;
                }
            }
            helper.assertTrue(detail.traits().size() == 7,
                "W59 detail shell receives all tavern trait statuses: " + detail.traits().size());
            helper.assertTrue(detail.traits().stream().filter(status -> !status.unlocked()).count() == 4,
                "detail shell shows tavern scale II/III, waterside and music locked");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "tavern traits never publish an M30 scenery source automatically");

            // Adding water and music blocks unlocks both remaining traits and adds their evidence and trait points.
            level.setBlockAndUpdate(center.offset(0, 0, 0), Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(center.offset(1, 0, 0), Blocks.NOTE_BLOCK.defaultBlockState());
            List<Line> unlocked = held.lines(level, Map.of());
            Map<String, TraitLineView> unlockedTraits = traitLines(unlocked);
            helper.assertTrue(unlockedTraits.get("folkways.leisure.public_tavern.trait.waterside_tavern").stateKey()
                    .equals("folkways.venue.card.trait_active"),
                "waterside tavern unlocks beside water: " + unlockedTraits.keySet());
            helper.assertTrue(unlockedTraits.get("folkways.leisure.public_tavern.trait.music_tavern").stateKey()
                    .equals("folkways.venue.card.trait_active"),
                "music tavern unlocks beside a note block: " + unlockedTraits.keySet());
            // evidence adds water + music = 5; active traits scale I, night, waterside, music, barrel display = 5.
            helper.assertTrue("10.0".equals(argument(unlocked, "folkways.leisure.card.leisure")),
                "unlocked tavern traits add their leisure effects once: "
                    + argument(unlocked, "folkways.leisure.card.leisure"));
            ResourceLocation sourceId = LeisureSources.sourceId(LeisureContent.PUBLIC_TAVERN, tavern.id());
            assertClose(helper, 10.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "tavern leisure source reflects unlocked water and music evidence and traits");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "unlocked tavern traits still publish no M30 scenery source");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void leisureTraitsUnlockTogetherAndTieredLineTakesHighestUnlocked(GameTestHelper helper) {
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        Mob cow = EntityType.COW.create(level);
        try {
            helper.assertTrue(cow != null, "the test animal is created");
            LeisureFamily zooFamily = LeisureFamilies.required(ZOO);
            LeisureEvaluation tiered = LeisureEvaluation.evaluate(zooFamily,
                Map.of("animals", 2, "plants", 1, "water", 1, "paths", 1, "seats", 1, "lights", 1));
            helper.assertTrue(tiered.recognized(), "the zoo with animals and four optional rules is recognized");
            // evidence 6 goes to LEISURE; species diversity tier II (1, not I and II stacked) + four other lines
            // (4) = 5 go to SCENERY.
            assertClose(helper, 6.0D, tiered.score(FacilityMetric.LEISURE),
                "the zoo evidence weights go to LEISURE");
            assertClose(helper, 5.0D, tiered.score(FacilityMetric.SCENERY),
                "only the highest unlocked tier of a line counts towards SCENERY");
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
            ResourceLocation sourceId = LeisureSources.sourceId(ZOO, zoo.id());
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
                "leisure scenery includes all active scenery trait effects once a road reaches it");
            assertClose(helper, 6.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId)
                .orElseThrow().score(FacilityMetric.LEISURE),
                "leisure evidence stays in LEISURE once a road reaches it");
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
    public static void lockedLeisureTraitsStayReadableOnCardWithHoverData(GameTestHelper helper) {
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
            boolean sawMissingPlants = sawRequirement(tooltip, "folkways.venue.zoo.evidence.plants", "0", "1");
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
    public static void leisureTraitsAvoidW9SlotsGradesAndReservedDataStaysInert(GameTestHelper helper) {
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
                LeisureFamily family = LeisureFamilies.required(entry.getKey());
                helper.assertTrue(traitIds(family).equals(entry.getValue()),
                    "family " + entry.getKey() + " carries its v3 example trait lines: " + traitIds(family));
                family.traits().forEach(line -> helper.assertTrue(!line.stack(),
                    "shipped trait lines default to highest unlocked tier only: " + line.id()));
            }
            helper.assertTrue(LeisureFamilies.required(ZOO).implemented()
                    && LeisureFamilies.required(AQUARIUM).implemented()
                    && LeisureFamilies.required(LeisureContent.RESTAURANT).implemented()
                    && LeisureFamilies.required(LeisureContent.FAIRGROUND).implemented(),
                "zoo, aquarium and the shipped leisure families are implemented families");
            for (ResourceLocation reserved : List.of(BOTANICAL, MUSEUM, TOWER, PLAZA)) {
                LeisureFamily family = LeisureFamilies.required(reserved);
                helper.assertTrue(!family.implemented(), "reserved family stays unimplemented: " + reserved);
                helper.assertTrue(!family.traits().isEmpty(), "reserved family keeps data-only traits: " + reserved);
                LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family, Map.of("exhibits", 99,
                    "plants", 99, "view", 99, "water", 99, "stage", 99));
                helper.assertTrue(!evaluation.recognized()
                        && evaluation.score(FacilityMetric.LEISURE) == 0.0D
                        && evaluation.score(FacilityMetric.SCENERY) == 0.0D,
                    "reserved trait data never makes a family recognizable or scored: " + reserved);
                helper.assertTrue(evaluation.traits().statuses().isEmpty(),
                    "reserved trait data is never evaluated: " + reserved);
                helper.assertTrue(LeisureSources.publish(family, new UUID(0L, reserved.hashCode()),
                        level.dimension(), helper.absolutePos(new BlockPos(2, 3, 2)), evaluation) == null,
                    "reserved trait data cannot publish leisure or scenery: " + reserved);
            }

            ColonyFront front = ColonyFront.of(colony);
            BlockPos center = helper.absolutePos(new BlockPos(3, 3, 3));
            Set<BlockPos> cells = placeMinimalZoo(level, center, cow);
            ColonyZone zoo = front.addZone(level, ZOO, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the zoo zone is added"));
            HeldFacilities.Held held = HeldFacilities.find(colony, zoo.id()).orElseThrow();
            helper.assertTrue(held.parameters().isEmpty() && held.card().parameters().isEmpty(),
                "leisure traits add no W9 style/craft/beauty slot parameters");
            helper.assertTrue(held.card().elements().stream().noneMatch(element ->
                    element instanceof Card.Element.Toggle || element instanceof Card.Element.Rows
                        || element instanceof Card.Element.Readout),
                "leisure card has no grade or exclusive route elements");
            helper.assertTrue(BuildingProfiles.of(ZOO).isEmpty() && BuildingProfiles.of(AQUARIUM).isEmpty(),
                "leisure families have no W9 building profile or grade track");
            helper.assertTrue(OutputProfiles.of(ZOO).isEmpty() && OutputProfiles.of(AQUARIUM).isEmpty(),
                "leisure families have no M21 production profile");
            helper.assertTrue(HousingRooms.facilityLevel(level, center, ZOO) == 0,
                "leisure traits grant no W12 facility level");
            helper.assertTrue(keys(held.lines(level, Map.of())).stream().noneMatch(key ->
                    key.startsWith("folkways.building.") || key.startsWith("folkways.output.")
                        || key.startsWith("folkways.fishing.")),
                "leisure trait card adds no production or W9 lines");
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
    public static void shippedLeisureTraitsAreAdditiveDataOnlyAndLeaveReservedSlotsAlone(GameTestHelper helper) {
        Map<ResourceLocation, Set<String>> expected = new LinkedHashMap<>();
        expected.put(LeisureContent.RESTAURANT, Set.of("restaurant_scale", "garden_restaurant", "night_restaurant",
            "display_kitchen"));
        expected.put(LeisureContent.PUBLIC_TAVERN, Set.of("tavern_scale", "night_tavern", "waterside_tavern",
            "music_tavern", "barrel_display"));
        expected.put(LeisureContent.TEA_HOUSE, Set.of("courtyard_tea_room", "waterside_tea_house", "book_tea_room",
            "quiet_tea_seating"));
        expected.put(LeisureContent.THEATRE, Set.of("performance_stage", "theatre_seating", "night_performance",
            "concert_hall"));
        expected.put(LeisureContent.BATHHOUSE, Set.of("bath_pool", "hot_spring", "rest_area", "night_bath"));
        expected.put(LeisureContent.FAIRGROUND, Set.of("festival_market", "amusement_rides", "night_fair",
            "gathering_space"));
        helper.assertTrue(LeisureFamilies.all().keySet().containsAll(expected.keySet()),
            "the six shipped leisure families load beside zoo and aquarium: " + LeisureFamilies.all().keySet());
        helper.assertTrue(LeisureFamilies.all().size() == 12,
            "the single leisure folder holds eight implemented families and four reserved slots: "
                + LeisureFamilies.all().keySet());
        for (Map.Entry<ResourceLocation, Set<String>> entry : expected.entrySet()) {
            LeisureFamily family = LeisureFamilies.required(entry.getKey());
            Set<String> ids = new LinkedHashSet<>();
            family.traits().forEach(line -> ids.add(line.id()));
            helper.assertTrue(ids.equals(entry.getValue()),
                "family " + entry.getKey() + " carries its M34 example trait lines: " + ids);
            for (TraitLine line : family.traits()) {
                helper.assertTrue(!line.stack(), "shipped leisure trait line keeps stack false: " + line.id());
                for (TraitLevel level : line.levels()) {
                    helper.assertTrue(level.effects().keySet().equals(Set.of(TraitEffects.LEISURE,
                            TraitEffects.SCENERY)),
                        "shipped leisure trait level carries leisure and scenery effects: " + line.id() + "/"
                            + level.tier());
                    helper.assertTrue(level.effect(TraitEffects.LEISURE) == 1.0D
                            && level.effect(TraitEffects.SCENERY) == 1.0D,
                        "shipped leisure trait level uses the conservative effect 1 for each metric: " + line.id()
                            + "/" + level.tier());
                }
            }
        }
        for (ResourceLocation kind : List.of(LeisureContent.ZOO, LeisureContent.AQUARIUM,
                LeisureContent.RESTAURANT, LeisureContent.PUBLIC_TAVERN, LeisureContent.TEA_HOUSE,
                LeisureContent.THEATRE, LeisureContent.BATHHOUSE, LeisureContent.FAIRGROUND)) {
            helper.assertTrue(LeisureFamilies.required(kind).implemented(),
                "shipped family is implemented: " + kind);
        }
        for (ResourceLocation reserved : List.of(BOTANICAL, MUSEUM, TOWER, PLAZA)) {
            helper.assertTrue(!LeisureFamilies.required(reserved).implemented(),
                "reserved family stays unimplemented: " + reserved);
        }
        // The moved mood config sits outside the leisure folder and is never parsed as a leisure family.
        helper.assertTrue(LeisureFamilies.of(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mood"))
                .isEmpty(), "the moved mood config is not a leisure family");
        helper.assertTrue(LeisureFamilies.diagnostics().isEmpty(),
            "the shipped leisure folder loads without diagnostics: " + LeisureFamilies.diagnostics());

        LeisureFamily restaurant = LeisureFamilies.required(LeisureContent.RESTAURANT);
        LeisureEvaluation cheap = LeisureEvaluation.evaluate(restaurant, Map.of("seats", 1));
        helper.assertTrue(cheap.recognized() && cheap.score(FacilityMetric.LEISURE) == 2.0D
                && cheap.score(FacilityMetric.SCENERY) == 1.0D && cheap.ownScenery() == 1.0D,
            "a minimal recognized restaurant is evidence 1 plus its scale trait's leisure 1 and scenery 1");
        helper.succeed();
    }
}
