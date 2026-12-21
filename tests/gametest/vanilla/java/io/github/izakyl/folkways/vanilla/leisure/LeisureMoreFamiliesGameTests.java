package io.github.izakyl.folkways.vanilla.leisure;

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
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureServices;
import io.github.izakyl.folkways.core.leisure.api.LeisureSources;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitLevel;
import io.github.izakyl.folkways.core.trait.api.TraitLine;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import io.github.izakyl.folkways.core.leisure.api.VenueEvidenceRule;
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
public final class LeisureMoreFamiliesGameTests {

    private static final List<ResourceLocation> ADDED = List.of(LeisureContent.TEA_HOUSE, LeisureContent.THEATRE,
        LeisureContent.BATHHOUSE, LeisureContent.FAIRGROUND);

    private static final List<ResourceLocation> LEISURE_ONLY = List.of(LeisureContent.RESTAURANT,
        LeisureContent.PUBLIC_TAVERN, LeisureContent.TEA_HOUSE, LeisureContent.THEATRE, LeisureContent.BATHHOUSE,
        LeisureContent.FAIRGROUND);

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(LeisureMoreFamiliesGameTests.class);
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
    public static void moreLeisureFamiliesLoadConservativelyAndStayDistinct(GameTestHelper helper) {
        FacilityMetricField.clear();
        FacilityMetricField.clear();
        Set<String> names = new LinkedHashSet<>();
        for (ResourceLocation kind : LeisureContent.FAMILIES) {
            LeisureFamily family = LeisureFamilies.required(kind);
            helper.assertTrue(family.implemented(), "leisure family " + kind + " is implemented");
            helper.assertTrue(names.add(family.name()),
                "leisure family " + kind + " has its own display name: " + family.name());
            helper.assertTrue(FacilityCatalog.categories(kind).contains(FacilityCatalog.Category.LEISURE),
                "leisure family " + kind + " is listed as leisure: " + FacilityCatalog.categories(kind));
            helper.assertTrue(!FacilityCatalog.categories(kind).contains(FacilityCatalog.Category.PRODUCTION),
                "leisure family " + kind + " is not production: " + FacilityCatalog.categories(kind));
            helper.assertTrue(LeisureServices.all().isEmpty() && LeisureServices.of(kind).isEmpty(),
                "no future service or dining provider ships for " + kind);
        }
        for (ResourceLocation kind : LEISURE_ONLY) {
            LeisureFamily family = LeisureFamilies.required(kind);
            for (TraitLine line : family.traits()) {
                helper.assertTrue(!line.stack(), "shipped leisure trait line keeps stack false: " + kind + "/"
                    + line.id());
                for (TraitLevel level : line.levels()) {
                    helper.assertTrue(level.effects().keySet().equals(Set.of(TraitEffects.LEISURE,
                            TraitEffects.SCENERY)),
                        "shipped leisure trait level carries leisure and scenery effects: " + kind + "/" + line.id()
                            + "/" + level.tier());
                    helper.assertTrue(level.effect(TraitEffects.LEISURE) == 1.0D
                            && level.effect(TraitEffects.SCENERY) == 1.0D,
                        "shipped leisure trait level uses the conservative effect 1 for each metric: " + kind + "/"
                            + line.id() + "/" + level.tier());
                }
            }
        }
        for (ResourceLocation kind : ADDED) {
            LeisureFamily family = LeisureFamilies.required(kind);
            helper.assertTrue(family.evidence().stream().anyMatch(VenueEvidenceRule::required),
                "new leisure family " + kind + " declares a required evidence rule in data");
            helper.assertTrue(!family.evidence().isEmpty(),
                "new leisure family " + kind + " declares its evidence in data");
            LeisureEvaluation empty = LeisureEvaluation.evaluate(family, Map.of());
            helper.assertTrue(!empty.recognized() && empty.score(FacilityMetric.LEISURE) == 0.0D
                    && empty.score(FacilityMetric.SCENERY) == 0.0D,
                "new leisure family " + kind + " is unrecognized and scores zero without evidence");
            helper.assertTrue(empty.traits().statuses().stream().noneMatch(TraitStatus::unlocked),
                "new leisure family " + kind + " unlocks no trait without evidence");
            helper.assertTrue(LeisureSources.publish(family, UUID.randomUUID(),
                    net.minecraft.world.level.Level.OVERWORLD, BlockPos.ZERO, empty) == null,
                "new leisure family " + kind + " publishes no leisure source while unrecognized");
        }
        helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty() && FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
            "unrecognized new leisure families publish neither leisure nor scenery sources");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void moreLeisureFamiliesLeaveExistingFacilityValuesAlone(GameTestHelper helper) {
        LeisureFamily restaurant = LeisureFamilies.required(LeisureContent.RESTAURANT);
        LeisureEvaluation restaurantScore = LeisureEvaluation.evaluate(restaurant,
            Map.of("seats", 1, "kitchen", 1, "lights", 1, "greenery", 1));
        helper.assertTrue(restaurantScore.recognized(), "the restaurant stays recognized with its evidence");
        assertClose(helper, 8.0D, restaurantScore.score(FacilityMetric.LEISURE),
            "the new families leave the shipped restaurant leisure score unchanged");
        assertClose(helper, 4.0D, restaurantScore.score(FacilityMetric.SCENERY),
            "the restaurant's four active trait levels carry scenery 1 each");
        assertClose(helper, 4.0D, restaurantScore.ownScenery(),
            "the restaurant own scenery equals its active scenery trait effects");
        LeisureEvaluation minimalRestaurant = LeisureEvaluation.evaluate(restaurant, Map.of("seats", 1));
        helper.assertTrue(minimalRestaurant.recognized(), "a minimal restaurant stays recognized");
        assertClose(helper, 2.0D, minimalRestaurant.score(FacilityMetric.LEISURE),
            "the restaurant minimum evidence plus scale I trait leisure stays unchanged");
        assertClose(helper, 1.0D, minimalRestaurant.ownScenery(),
            "the restaurant minimum activates scale I with scenery 1");

        LeisureFamily tavern = LeisureFamilies.required(LeisureContent.PUBLIC_TAVERN);
        LeisureEvaluation tavernScore = LeisureEvaluation.evaluate(tavern,
            Map.of("seats", 1, "bar", 1, "lights", 1));
        helper.assertTrue(tavernScore.recognized(), "the public tavern stays recognized with its evidence");
        assertClose(helper, 6.0D, tavernScore.score(FacilityMetric.LEISURE),
            "the new families leave the shipped public tavern leisure score unchanged");
        assertClose(helper, 3.0D, tavernScore.traits().effect(TraitEffects.SCENERY),
            "the public tavern's three active trait levels carry scenery 1 each");
        assertClose(helper, 3.0D, tavernScore.ownScenery(),
            "the public tavern own scenery equals its active scenery trait effects");

        for (ResourceLocation kind : ADDED) {
            LeisureFamily family = LeisureFamilies.required(kind);
            LeisureEvaluation empty = LeisureEvaluation.evaluate(family, Map.of());
            assertClose(helper, 0.0D, empty.score(FacilityMetric.LEISURE),
                "new leisure family " + kind + " still adds nothing without evidence");
            assertClose(helper, 0.0D, empty.score(FacilityMetric.SCENERY),
                "new leisure family " + kind + " adds no scenery without evidence");
            helper.assertTrue(!empty.recognized(), "new leisure family " + kind + " stays unrecognized by default");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void newLeisureFamiliesPublishLeisureAndGateOwnSceneryByRoad(GameTestHelper helper) {
        FacilityMetricField.clear();
        FacilityMetricField.clear();
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);

            // Tea house / cafe: seats 1, greenery 1, water 1, books 1, lights 1 = 5 evidence; 4 active traits = 9.
            BlockPos teaCenter = helper.absolutePos(new BlockPos(2, 3, 2));
            Set<BlockPos> teaCells = flatCells(level, teaCenter);
            level.setBlockAndUpdate(teaCenter.offset(-1, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(teaCenter.offset(0, 0, -1), Blocks.OAK_LEAVES.defaultBlockState());
            level.setBlockAndUpdate(teaCenter.offset(1, 0, -1), Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(teaCenter.offset(-1, 0, 0), Blocks.BOOKSHELF.defaultBlockState());
            level.setBlockAndUpdate(teaCenter.offset(0, 0, 0), Blocks.TORCH.defaultBlockState());
            ColonyZone tea = front.addZone(level, LeisureContent.TEA_HOUSE, teaCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the tea house zone is added"));
            HeldFacilities.Held teaHeld = HeldFacilities.find(colony, tea.id())
                .orElseThrow(() -> new AssertionError("the tea house zone has a facility card"));
            List<Line> teaLines = teaHeld.lines(level, Map.of());
            List<String> teaKeys = keys(teaLines);
            helper.assertTrue(teaKeys.contains("folkways.leisure.tea_house.name"),
                "the tea house card names its own family: " + teaKeys);
            helper.assertTrue(teaKeys.contains("folkways.venue.card.recognized"),
                "the tea house card is recognized: " + teaKeys);
            helper.assertTrue(teaKeys.contains("folkways.leisure.tea_house.evidence.books"),
                "the tea house card lists its reading evidence: " + teaKeys);
            helper.assertTrue(teaKeys.contains("folkways.leisure.tea_house.trait.courtyard_tea_room")
                    && teaKeys.contains("folkways.leisure.tea_house.trait.waterside_tea_house")
                    && teaKeys.contains("folkways.leisure.tea_house.trait.book_tea_room")
                    && teaKeys.contains("folkways.leisure.tea_house.trait.quiet_tea_seating"),
                "the tea house card lists all its trait levels: " + teaKeys);
            helper.assertTrue("9.0".equals(argument(teaLines, "folkways.leisure.card.leisure")),
                "the tea house card shows its local leisure including active traits: "
                    + argument(teaLines, "folkways.leisure.card.leisure"));
            Map<String, TraitLineView> teaTraits = traitLines(teaLines);
            helper.assertTrue(teaTraits.size() == 4, "the tea house card lists every trait level: "
                + teaTraits.size());
            for (TraitLineView view : teaTraits.values()) {
                helper.assertTrue(view.stateKey().equals("folkways.venue.card.trait_active"),
                    "each tea house trait is active: " + view.nameKey() + "/" + view.stateKey());
            }
            ResourceLocation teaSource = LeisureSources.sourceId(LeisureContent.TEA_HOUSE, tea.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, teaSource).isPresent(),
                "the recognized tea house publishes a leisure source");
            assertClose(helper, 9.0D, FacilityMetricField.source(FacilityMetric.LEISURE, teaSource).orElseThrow().score(FacilityMetric.LEISURE),
                "tea house evidence plus four active trait effects");
            assertClose(helper, 9.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, level.dimension(),
                FacilityScenerySources.anchor(teaCells)), "the tea house local leisure display");
            FacilityDetail teaDetail = detailOf(colony, level, tea.id(), LeisureContent.TEA_HOUSE);
            helper.assertTrue(teaDetail.leisure().isPresent(), "the W59 detail shell receives tea house leisure");
            assertClose(helper, 9.0D, teaDetail.leisure().orElseThrow(), "the tea house detail leisure value");
            assertClose(helper, 0.0D, teaDetail.scenery().orElseThrow(),
                "the tea house detail scenery value stays zero without road access");
            helper.assertTrue(teaDetail.traits().size() == 4,
                "the W59 detail shell receives tea house trait levels: " + teaDetail.traits().size());

            // Theatre / music stage: stage, seats, lights and music = 4 evidence rules; active stage, seating II,
            // night performance and concert hall = 4; seating I is unlocked but superseded and seating III is locked.
            BlockPos theatreCenter = helper.absolutePos(new BlockPos(7, 3, 2));
            Set<BlockPos> theatreCells = flatCells(level, theatreCenter);
            level.setBlockAndUpdate(theatreCenter.offset(-1, 0, -1), Blocks.RED_CARPET.defaultBlockState());
            level.setBlockAndUpdate(theatreCenter.offset(0, 0, -1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(theatreCenter.offset(1, 0, -1), Blocks.SPRUCE_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(theatreCenter.offset(-1, 0, 0), Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(theatreCenter.offset(0, 0, 0), Blocks.NOTE_BLOCK.defaultBlockState());
            ColonyZone theatre = front.addZone(level, LeisureContent.THEATRE, theatreCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the theatre zone is added"));
            HeldFacilities.Held theatreHeld = HeldFacilities.find(colony, theatre.id())
                .orElseThrow(() -> new AssertionError("the theatre zone has a facility card"));
            List<Line> theatreLines = theatreHeld.lines(level, Map.of());
            List<String> theatreKeys = keys(theatreLines);
            helper.assertTrue(theatreKeys.contains("folkways.leisure.theatre.name"),
                "the theatre card names its own family: " + theatreKeys);
            helper.assertTrue(theatreKeys.contains("folkways.venue.card.recognized"),
                "the theatre card is recognized: " + theatreKeys);
            helper.assertTrue(theatreKeys.contains("folkways.leisure.theatre.trait.theatre_seating_1")
                    && theatreKeys.contains("folkways.leisure.theatre.trait.theatre_seating_2")
                    && theatreKeys.contains("folkways.leisure.theatre.trait.theatre_seating_3")
                    && theatreKeys.contains("folkways.leisure.theatre.trait.concert_hall"),
                "the theatre card lists every trait level: " + theatreKeys);
            helper.assertTrue("8.0".equals(argument(theatreLines, "folkways.leisure.card.leisure")),
                "the theatre card shows its local leisure including active traits: "
                    + argument(theatreLines, "folkways.leisure.card.leisure"));
            Map<String, TraitLineView> theatreTraits = traitLines(theatreLines);
            helper.assertTrue(theatreTraits.size() == 6, "the theatre card lists every trait level: "
                + theatreTraits.size());
            helper.assertTrue(theatreTraits.get("folkways.leisure.theatre.trait.theatre_seating_1").stateKey()
                    .equals("folkways.venue.card.trait_unlocked"),
                "theatre seating I is unlocked but superseded by seating II");
            helper.assertTrue(theatreTraits.get("folkways.leisure.theatre.trait.theatre_seating_2").stateKey()
                    .equals("folkways.venue.card.trait_active"), "theatre seating II is the active tier");
            helper.assertTrue(theatreTraits.get("folkways.leisure.theatre.trait.theatre_seating_3").stateKey()
                    .equals("folkways.venue.card.trait_locked"), "theatre seating III stays locked at two seats");
            ResourceLocation theatreSource = LeisureSources.sourceId(LeisureContent.THEATRE, theatre.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, theatreSource).isPresent(),
                "the recognized theatre publishes a leisure source");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, theatreSource).orElseThrow().score(FacilityMetric.LEISURE),
                "theatre evidence plus event and active seating trait effects");
            FacilityDetail theatreDetail = detailOf(colony, level, theatre.id(), LeisureContent.THEATRE);
            helper.assertTrue(theatreDetail.leisure().isPresent(),
                "the W59 detail shell receives theatre leisure");
            assertClose(helper, 8.0D, theatreDetail.leisure().orElseThrow(), "the theatre detail leisure value");
            assertClose(helper, 0.0D, theatreDetail.scenery().orElseThrow(),
                "the theatre detail scenery value stays zero without road access");
            helper.assertTrue(theatreDetail.traits().size() == 6,
                "the W59 detail shell receives theatre trait levels: " + theatreDetail.traits().size());

            // Bathhouse / hot spring: pool 1, steam 1, seats 1, lights 1 = 4 evidence; 4 active traits = 8.
            BlockPos bathCenter = helper.absolutePos(new BlockPos(2, 3, 7));
            Set<BlockPos> bathCells = flatCells(level, bathCenter);
            level.setBlockAndUpdate(bathCenter.offset(-1, 0, -1), Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(bathCenter.offset(1, 0, -1), Blocks.CAMPFIRE.defaultBlockState());
            level.setBlockAndUpdate(bathCenter.offset(-1, 0, 1), Blocks.OAK_STAIRS.defaultBlockState());
            level.setBlockAndUpdate(bathCenter.offset(1, 0, 1), Blocks.TORCH.defaultBlockState());
            ColonyZone bath = front.addZone(level, LeisureContent.BATHHOUSE, bathCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the bathhouse zone is added"));
            HeldFacilities.Held bathHeld = HeldFacilities.find(colony, bath.id())
                .orElseThrow(() -> new AssertionError("the bathhouse zone has a facility card"));
            List<Line> bathLines = bathHeld.lines(level, Map.of());
            List<String> bathKeys = keys(bathLines);
            helper.assertTrue(bathKeys.contains("folkways.leisure.bathhouse.name"),
                "the bathhouse card names its own family: " + bathKeys);
            helper.assertTrue(bathKeys.contains("folkways.venue.card.recognized"),
                "the bathhouse card is recognized: " + bathKeys);
            helper.assertTrue("8.0".equals(argument(bathLines, "folkways.leisure.card.leisure")),
                "the bathhouse card shows its local leisure including active traits: "
                    + argument(bathLines, "folkways.leisure.card.leisure"));
            helper.assertTrue(traitLines(bathLines).size() == 4,
                "the bathhouse card lists every trait level: " + traitLines(bathLines).size());
            ResourceLocation bathSource = LeisureSources.sourceId(LeisureContent.BATHHOUSE, bath.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, bathSource).isPresent(),
                "the recognized bathhouse publishes a leisure source");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, bathSource).orElseThrow().score(FacilityMetric.LEISURE),
                "bathhouse evidence plus four active trait effects");
            FacilityDetail bathDetail = detailOf(colony, level, bath.id(), LeisureContent.BATHHOUSE);
            helper.assertTrue(bathDetail.leisure().isPresent(),
                "the W59 detail shell receives bathhouse leisure");
            assertClose(helper, 8.0D, bathDetail.leisure().orElseThrow(), "the bathhouse detail leisure value");
            assertClose(helper, 0.0D, bathDetail.scenery().orElseThrow(),
                "the bathhouse detail scenery value stays zero without road access");
            helper.assertTrue(bathDetail.traits().size() == 4,
                "the W59 detail shell receives bathhouse trait levels: " + bathDetail.traits().size());

            // Fairground / amusement fair: stalls 1, games 1, lights 1, seats 1 = 4 evidence; 4 active traits = 8.
            BlockPos fairCenter = helper.absolutePos(new BlockPos(7, 3, 7));
            Set<BlockPos> fairCells = flatCells(level, fairCenter);
            level.setBlockAndUpdate(fairCenter.offset(-1, 0, -1), Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(fairCenter.offset(1, 0, -1), Blocks.TARGET.defaultBlockState());
            level.setBlockAndUpdate(fairCenter.offset(-1, 0, 1), Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(fairCenter.offset(1, 0, 1), Blocks.OAK_STAIRS.defaultBlockState());
            ColonyZone fair = front.addZone(level, LeisureContent.FAIRGROUND, fairCells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the fairground zone is added"));
            HeldFacilities.Held fairHeld = HeldFacilities.find(colony, fair.id())
                .orElseThrow(() -> new AssertionError("the fairground zone has a facility card"));
            List<Line> fairLines = fairHeld.lines(level, Map.of());
            List<String> fairKeys = keys(fairLines);
            helper.assertTrue(fairKeys.contains("folkways.leisure.fairground.name"),
                "the fairground card names its own family: " + fairKeys);
            helper.assertTrue(fairKeys.contains("folkways.venue.card.recognized"),
                "the fairground card is recognized: " + fairKeys);
            helper.assertTrue("8.0".equals(argument(fairLines, "folkways.leisure.card.leisure")),
                "the fairground card shows its local leisure including active traits: "
                    + argument(fairLines, "folkways.leisure.card.leisure"));
            helper.assertTrue(traitLines(fairLines).size() == 4,
                "the fairground card lists every trait level: " + traitLines(fairLines).size());
            ResourceLocation fairSource = LeisureSources.sourceId(LeisureContent.FAIRGROUND, fair.id());
            helper.assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, fairSource).isPresent(),
                "the recognized fairground publishes a leisure source");
            assertClose(helper, 8.0D, FacilityMetricField.source(FacilityMetric.LEISURE, fairSource).orElseThrow().score(FacilityMetric.LEISURE),
                "fairground evidence plus four active trait effects");
            FacilityDetail fairDetail = detailOf(colony, level, fair.id(), LeisureContent.FAIRGROUND);
            helper.assertTrue(fairDetail.leisure().isPresent(),
                "the W59 detail shell receives fairground leisure");
            assertClose(helper, 8.0D, fairDetail.leisure().orElseThrow(), "the fairground detail leisure value");
            assertClose(helper, 0.0D, fairDetail.scenery().orElseThrow(),
                "the fairground detail scenery value stays zero without road access");
            helper.assertTrue(fairDetail.traits().size() == 4,
                "the W59 detail shell receives fairground trait levels: " + fairDetail.traits().size());

            assertClose(helper, 33.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, level.dimension()),
                "the regional leisure index adds all four new leisure families once");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "none of the new leisure venues publishes scenery without road access");
            assertClose(helper, 0.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, level.dimension(),
                FacilityScenerySources.anchor(teaCells)),
                "own scenery traits stay unpublished without road access");

            for (ColonyZone zone : List.of(tea, theatre, bath, fair)) {
                helper.assertTrue(front.erase(zone.id()), "the zone is released: " + zone.id());
            }
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty(),
                "releasing the new leisure zones removes all their leisure sources");
            assertClose(helper, 0.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, level.dimension()),
                "released new leisure zones contribute nothing to the regional index");
            helper.assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty(),
                "releasing new leisure zones never leaves scenery sources behind");
            helper.succeed();
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            FacilityMetricField.clear();
            FacilityMetricField.clear();
        }
    }
}
