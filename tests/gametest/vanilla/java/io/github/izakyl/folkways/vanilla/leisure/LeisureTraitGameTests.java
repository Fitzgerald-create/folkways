package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.card.api.Card;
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
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueSources;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitLevel;
import io.github.izakyl.folkways.core.trait.api.TraitLine;
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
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
public final class LeisureTraitGameTests {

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

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void restaurantTraitsUnlockTogetherAndShowLockedTiersOnCardAndDetail(GameTestHelper helper) {
        FacilityMetricField.clear();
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

            ResourceLocation sourceId = LeisureVenueSources.sourceId(LeisureContent.RESTAURANT, restaurant.id());
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).orElseThrow().score(FacilityMetric.LEISURE),
                "restaurant leisure source includes evidence and active trait effects");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "restaurant traits never publish an M30 scenery source automatically");
            assertClose(helper, 0.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, level.dimension(),
                io.github.izakyl.folkways.vanilla.scenery.FacilityScenerySources.anchor(cells)),
                "restaurant traits never flow into scenery");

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
            FacilityMetricField.clear();
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void publicTavernWatersideAndMusicTraitsStayLockedUntilPresent(GameTestHelper helper) {
        FacilityMetricField.clear();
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
            ResourceLocation sourceId = LeisureVenueSources.sourceId(LeisureContent.PUBLIC_TAVERN, tavern.id());
            assertClose(helper, 10.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).orElseThrow().score(FacilityMetric.LEISURE),
                "tavern leisure source reflects unlocked water and music evidence and traits");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "unlocked tavern traits still publish no M30 scenery source");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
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
        helper.assertTrue(LeisureFamilies.all().keySet().equals(expected.keySet()),
            "the six shipped leisure families load: " + LeisureFamilies.all().keySet());
        for (Map.Entry<ResourceLocation, Set<String>> entry : expected.entrySet()) {
            LeisureVenueFamily family = LeisureFamilies.required(entry.getKey());
            Set<String> ids = new LinkedHashSet<>();
            family.traits().forEach(line -> ids.add(line.id()));
            helper.assertTrue(ids.equals(entry.getValue()),
                "family " + entry.getKey() + " carries its M34 example trait lines: " + ids);
            for (TraitLine line : family.traits()) {
                helper.assertTrue(!line.stack(), "shipped leisure trait line keeps stack false: " + line.id());
                for (TraitLevel level : line.levels()) {
                    helper.assertTrue(level.effects().keySet().equals(Set.of(TraitEffects.LEISURE)),
                        "shipped leisure trait level only carries the leisure effect: " + line.id() + "/" + level.tier());
                    helper.assertTrue(level.effect(TraitEffects.LEISURE) == 1.0D,
                        "shipped leisure trait level uses the conservative effect 1: " + line.id() + "/"
                            + level.tier());
                }
            }
            helper.assertTrue(!family.scenerySource(), "shipped leisure family stays non-scenery: " + entry.getKey());
        }
        // The bundled mood config sits in the same folder but is never parsed as a leisure family.
        helper.assertTrue(LeisureFamilies.of(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mood"))
                .isEmpty(), "leisure mood config is not a venue family");
        helper.assertTrue(LeisureFamilies.diagnostics().stream()
                .noneMatch(diagnostic -> diagnostic.source().contains("/folkways/leisure/mood.json")),
            "leisure family reload skips the mood config without diagnostics: " + LeisureFamilies.diagnostics());

        LeisureVenueFamily reservedCheck = LeisureFamilies.required(LeisureContent.RESTAURANT);
        LeisureEvaluation cheap = LeisureEvaluation.evaluate(reservedCheck, Map.of("seats", 1));
        helper.assertTrue(cheap.recognized() && cheap.score() == 2.0D,
            "a minimal recognized restaurant is evidence 1 plus its one unlocked scale trait");
        helper.succeed();
    }
}
