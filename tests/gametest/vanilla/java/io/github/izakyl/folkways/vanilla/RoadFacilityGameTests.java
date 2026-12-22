package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Marks;
import io.github.izakyl.folkways.core.build.RoadGrades;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.street.api.FacilityInfluences;
import io.github.izakyl.folkways.core.street.api.FootfallSource;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlan;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.core.street.api.StreetScenerySource;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W67: a road is a facility. Cells marked as road with the district tool enter the one {@link Roads} register and
 * the unified road judgement, appear in the colony's facility list and card with the three street crowd states,
 * receive nearby scenery and footfall as incoming influence, give access to a district facility whose edge faces
 * them, and are cached on demand against the revisions they read.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class RoadFacilityGameTests {

    private static final String INFLUENCE_CHIP = "folkways.road.influence.chip";

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(RoadFacilityGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void markedRoadJoinsUnifiedRegisterAndFacilityCard(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 6);
        Cleanup.on(helper, () -> {
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        Set<Cell> columns = cells(fixture, 2, 2, 5, 1);
        RoadMarks.Outcome painted = RoadMarks.paint(fixture.level, fixture.colony, columns, false);
        helper.assertTrue(painted.applied(), "marking road cells applies: " + painted.reason());
        UUID roadId = painted.road().orElseThrow();

        Roads.Road road = Roads.find(fixture.colony, roadId).orElseThrow();
        helper.assertTrue(road.marked(), "player-marked cells register as a marked road");
        helper.assertTrue(road.district().isEmpty(), "a marked road belongs to no district");
        helper.assertFalse(road.network(), "a marked road is not a district street network");
        helper.assertValueEqual(road.tier(), "marked", "a marked road carries the marked tier");
        helper.assertTrue(road.resolvable() && !road.segments().isEmpty(),
            "the marked columns resolve into centreline segments");
        helper.assertValueEqual(road.surface().size(), 5, "the road keeps its five marked surface columns");
        helper.assertValueEqual(Roads.of(fixture.colony).stream().filter(found -> found.id().equals(roadId)).count(),
            1L, "the marked road is registered once");

        Set<Cell> judged = Districts.roads(fixture.colony, fixture.level);
        for (Cell column : columns) {
            helper.assertTrue(judged.contains(column),
                "the unified road judgement sees the marked column " + column);
            helper.assertTrue(Roads.cells(fixture.colony, fixture.level.dimension()).contains(column),
                "the unified road register covers the marked column " + column);
        }

        Operating operating = Operations.find(fixture.colony, roadId).orElseThrow();
        helper.assertValueEqual(operating.kind(), BuildContent.ID, "the marked road is listed as a build facility");
        helper.assertValueEqual(contents(operating.title()).getKey(), "folkways.road.manual",
            "the marked road names itself as a marked road");
        Card.Element.Choice choice = crowdChoice(operating.facility().card());
        helper.assertTrue(choice.options().equals(List.of("normal", "reduced", "none")),
            "the marked road shares the three-state street crowd card");
        helper.assertTrue(Operations.shown(fixture.colony).stream().anyMatch(listed -> listed.id().equals(roadId)),
            "the marked road appears in the colony book");
        helper.assertValueEqual(Operations.all(fixture.colony).stream()
            .filter(listed -> listed.id().equals(roadId)).count(), 1L, "the marked road is listed once");

        List<Line> cardLines = operating.facility().lines(fixture.level, Map.of());
        Line.Chip chip = chip(cardLines, INFLUENCE_CHIP).orElseThrow();
        TranslatableContents chipTitle = contents(chip.title());
        helper.assertValueEqual(chipTitle.getKey(), INFLUENCE_CHIP, "the road card carries the influence chip");
        helper.assertValueEqual(chipTitle.getArgs()[0].toString(), "0", "no facility influences the lone road yet");
        helper.assertValueEqual(chipTitle.getArgs()[1].toString(), "0", "the lone road serves no facility yet");
        helper.assertValueEqual(chip.tone(), Line.Tone.NEUTRAL, "the influence chip stays quiet");
        Line.Chip gradeChip = chip(cardLines, "folkways.road.grade.chip").orElseThrow();
        TranslatableContents gradeTitle = contents(gradeChip.title());
        helper.assertValueEqual(contents((Component) gradeTitle.getArgs()[0]).getKey(),
            "folkways.road.grade.branch", "a short narrow marked road shows the branch grade");
        helper.assertTrue(chip(cardLines, "folkways.road.leads.chip").isPresent(),
            "the road card also carries the leads-to chip");

        StreetCrowdPlan plan = StreetCrowdPlans.plan(fixture.level, fixture.colony, StreetCrowdSettings.defaults(LifePreset.LIFE),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(found -> found.owner().equals(roadId)).findFirst().orElseThrow();
        helper.assertTrue(plan.resolvable(), "the crowd plan resolves the marked road");
        helper.assertFalse(plan.segments().isEmpty(), "the marked road draws its centreline segments");

        RoadMarks.forgetAll();
        Roads.forget();
        helper.assertValueEqual(RoadMarks.all(fixture.colony).size(), 1, "road marks are kept in the colony kept data");
        helper.assertTrue(Roads.find(fixture.colony, roadId).map(Roads.Road::marked).orElse(false),
            "the road register reads the marks back after forgetting its cache");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void roadReceivesSceneryAndFootfallFromNearbyFacility(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 6);
        ResourceLocation family = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID,
            "road_facility_test_scenery");
        Cleanup.on(helper, () -> {
            FacilityMetricField.removeFamily(FacilityMetric.SCENERY, family);
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        UUID roadId = RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 2, 2, 5, 1), false).road()
            .orElseThrow();
        RoadMarks.Point sample = RoadMarks.all(fixture.colony).getFirst().cells().stream()
            .filter(point -> point.x() == fixture.origin.getX() + 3 && point.z() == fixture.origin.getZ() + 2)
            .findFirst().orElseThrow();
        BlockPos anchor = new BlockPos(sample.x(), sample.y(), sample.z());
        Building house = new Building(UUID.randomUUID(), "building:road_facility_test_house", new CompoundTag(),
            "Nearby house", WorldPos.of(fixture.level, anchor), Direction.NORTH, List.of(anchor),
            new Marks(Map.of("part:surface", List.of(anchor))), fixture.level.getGameTime(), Optional.empty());
        Building recorded = Buildings.completed(fixture.colony, house);
        ResourceLocation sourceId = FacilityMetricSource.facilityId(family, recorded.id());
        FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(sourceId, family, Set.of(),
            FacilityMetric.SCENERY, 4.0D, fixture.level.dimension(), anchor));

        FacilityInfluences.Report report = FacilityInfluences.of(fixture.level, fixture.colony, roadId);
        FacilityInfluences.Influence scenery = report
            .incomingFrom(recorded.id(), FacilityInfluences.Mechanism.SCENERY).orElseThrow();
        helper.assertTrue(scenery.strength() > 0.0D, "the nearby facility's scenery reaches the road");
        helper.assertValueEqual(scenery.at(), anchor, "the scenery link names the source anchor");
        FacilityInfluences.Influence footfall = report
            .incomingFrom(recorded.id(), FacilityInfluences.Mechanism.FOOTFALL).orElseThrow();
        helper.assertTrue(footfall.strength() > 0.0D, "the nearby completed building counts as road footfall");
        helper.assertTrue(FacilityInfluences.ofRoad(fixture.level, fixture.colony, roadId).orElseThrow()
            .equals(report), "the road is queried through the same influence report");

        TranslatableContents chip = contents(chip(Operations.find(fixture.colony, roadId).orElseThrow()
            .facility().lines(fixture.level, Map.of()), INFLUENCE_CHIP).orElseThrow().title());
        helper.assertValueEqual(chip.getArgs()[0].toString(), "1",
            "the card chip counts the facility influencing the road");

        helper.assertTrue(FacilityInfluences.of(fixture.level, fixture.colony, roadId) == report,
            "the influence report is cached while the revisions it reads stay the same");
        FacilityMetricField.remove(FacilityMetric.SCENERY, sourceId);
        FacilityInfluences.Report after = FacilityInfluences.of(fixture.level, fixture.colony, roadId);
        helper.assertTrue(after.incomingFrom(recorded.id(), FacilityInfluences.Mechanism.SCENERY).isEmpty(),
            "removing the scenery source refreshes the cached report");
        helper.assertTrue(after.incomingFrom(recorded.id(), FacilityInfluences.Mechanism.FOOTFALL).isPresent(),
            "the footfall link stays after the scenery source is gone");

        helper.assertTrue(RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 2, 2, 5, 1), true).applied(),
            "erasing every marked column applies");
        helper.assertTrue(Roads.find(fixture.colony, roadId).isEmpty(),
            "erasing the last marked column drops the road from the register");
        helper.assertTrue(FacilityInfluences.of(fixture.level, fixture.colony, roadId).incoming().isEmpty(),
            "the erased road has no influences left");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void markedRoadGivesAccessToNearbyDistrictFacility(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 10);
        Cleanup.on(helper, () -> {
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        District district = fixture.paint("zoo", fixture.rect(2, 2, 4, 4));
        Set<Cell> roadColumns = cells(fixture, 2, 6, 4, 1);
        RoadMarks.Outcome painted = RoadMarks.paint(fixture.level, fixture.colony, roadColumns, false);
        helper.assertTrue(painted.applied(), "the roadside columns are marked: " + painted.reason());
        UUID roadId = painted.road().orElseThrow();

        FacilityInfluences.Report districtReport = FacilityInfluences.of(fixture.level, fixture.colony,
            district.id());
        helper.assertTrue(districtReport.incomingFrom(roadId, FacilityInfluences.Mechanism.ACCESS).isPresent(),
            "the district facility receives accessibility from the road beside its edge");
        helper.assertValueEqual(districtReport.incomingFrom(roadId, FacilityInfluences.Mechanism.ACCESS)
            .orElseThrow().kind(), BuildContent.ID, "the access link names the road's facility kind");

        FacilityInfluences.Report roadReport = FacilityInfluences.of(fixture.level, fixture.colony, roadId);
        helper.assertTrue(roadReport.outgoingTo(district.id(), FacilityInfluences.Mechanism.ACCESS).isPresent(),
            "the road reports the district facility it gives access to");
        helper.assertValueEqual(roadReport.outgoingTo(district.id(), FacilityInfluences.Mechanism.ACCESS)
            .orElseThrow().kind(), Operations.find(fixture.colony, district.id()).orElseThrow().kind(),
            "the access link names the served facility kind");

        List<Line> roadLines = Operations.find(fixture.colony, roadId).orElseThrow()
            .facility().lines(fixture.level, Map.of());
        TranslatableContents roadChip = contents(chip(roadLines, INFLUENCE_CHIP).orElseThrow().title());
        helper.assertValueEqual(roadChip.getArgs()[1].toString(), "1",
            "the road card chip counts the district facility it serves");
        Line.Chip leads = chip(roadLines, "folkways.road.leads.chip").orElseThrow();
        TranslatableContents leadsTitle = contents(leads.title());
        String served = Operations.find(fixture.colony, district.id()).orElseThrow().title().getString();
        helper.assertTrue(((Component) leadsTitle.getArgs()[0]).getString().contains(served),
            "the leads-to chip names the served facility: " + leadsTitle.getArgs()[0]);

        helper.assertTrue(RoadMarks.paint(fixture.level, fixture.colony, roadColumns, true).applied(),
            "erasing the roadside columns applies");
        helper.assertTrue(FacilityInfluences.of(fixture.level, fixture.colony, district.id())
                .incomingFrom(roadId, FacilityInfluences.Mechanism.ACCESS).isEmpty(),
            "erasing the road removes the district facility's access link");
        helper.assertTrue(FacilityInfluences.of(fixture.level, fixture.colony, district.id())
                .incoming(FacilityInfluences.Mechanism.ACCESS).isEmpty(),
            "the district facility reports no remaining road access");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void roadMarkStrokesJoinEraseAndRefuseInvalidGround(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 8);
        Cleanup.on(helper, () -> {
            RoadMarks.forgetAll();
            Roads.forget();
            FacilityInfluences.forgetAll();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });

        helper.assertValueEqual(RoadMarks.paint(fixture.level, fixture.colony, Set.of(), false).reason(),
            "invalid_arguments", "an empty stroke is refused");
        Set<Cell> far = Set.of(new Cell(fixture.origin.getX() + 100_000, fixture.origin.getZ() + 100_000));
        helper.assertValueEqual(RoadMarks.paint(fixture.level, fixture.colony, far, false).reason(), "not_loaded",
            "ground outside the loaded world is refused as not loaded");
        helper.assertValueEqual(RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 1, 1, 1, 1), true)
            .reason(), "not_marked", "erasing where no road is marked is refused");

        UUID first = RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 1, 1, 3, 1), false).road()
            .orElseThrow();
        UUID second = RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 8, 1, 2, 1), false).road()
            .orElseThrow();
        helper.assertTrue(!first.equals(second), "disjoint strokes open separate roads");
        UUID joined = RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 4, 1, 2, 1), false).road()
            .orElseThrow();
        helper.assertValueEqual(joined, first, "a stroke touching a marked road joins it");
        helper.assertValueEqual(RoadMarks.all(fixture.colony).size(), 2, "two marked roads stand");

        RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 8, 1, 2, 1), true);
        helper.assertTrue(RoadMarks.all(fixture.colony).stream().noneMatch(road -> road.id().equals(second)),
            "erasing every column of one road drops that road only");
        helper.assertTrue(RoadMarks.all(fixture.colony).stream().anyMatch(road -> road.id().equals(first)),
            "the untouched marked road stays");
        helper.assertTrue(Roads.find(fixture.colony, first).isPresent(), "the remaining road is still registered");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void roadGradesDeriveFromWidthAndLengthAndCanBePinnedFromCard(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 6);
        Cleanup.on(helper, () -> {
            RoadGrades.forget();
            RoadMarks.forgetAll();
            Roads.forget();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        UUID roadId = RoadMarks.paint(fixture.level, fixture.colony, cells(fixture, 2, 2, 3, 1), false).road()
            .orElseThrow();
        Roads.Road road = Roads.find(fixture.colony, roadId).orElseThrow();
        helper.assertValueEqual(road.grade(), "branch", "a short narrow marked road defaults to a branch road");
        Operating operating = Operations.find(fixture.colony, roadId).orElseThrow();
        Card.Element.Choice grade = operating.facility().card().parameters().stream()
            .filter(Card.Element.Choice.class::isInstance).map(Card.Element.Choice.class::cast)
            .filter(element -> element.param().equals("road_grade")).findFirst().orElseThrow();
        helper.assertValueEqual(grade.options(), List.of("auto", "main", "branch"),
            "the card offers the automatic, main and branch road grades");
        helper.assertTrue(operating.setParameter("road_grade", new Value.Text("bogus")).size() == 1,
            "an unknown grade is refused");
        helper.assertTrue(operating.setParameter("road_grade", new Value.Text("main")).isEmpty(),
            "a player can pin the road to main");
        helper.assertValueEqual(Roads.find(fixture.colony, roadId).orElseThrow().grade(), "main",
            "the pinned main grade reaches the unified road register");
        Operating pinned = Operations.find(fixture.colony, roadId).orElseThrow();
        helper.assertValueEqual(pinned.parameters().get("road_grade"), new Value.Text("main"),
            "the pinned grade is read back as the road parameter");
        helper.assertTrue(pinned.setParameter("road_grade", new Value.Text("auto")).isEmpty(),
            "auto clears the pin");
        helper.assertValueEqual(Roads.find(fixture.colony, roadId).orElseThrow().grade(), "branch",
            "the cleared road follows the automatic branch grade again");

        CompoundTag wide = new CompoundTag();
        wide.putDouble("width", 5.0D);
        BlockPos anchor = new BlockPos(fixture.origin.getX() + 1, fixture.origin.getY(),
            fixture.origin.getZ() + 4);
        Building built = Buildings.completed(fixture.colony, new Building(UUID.randomUUID(),
            "pattern:folkways_vanilla:road", wide, "Wide road", WorldPos.of(fixture.level, anchor),
            Direction.NORTH, List.of(anchor), new Marks(Map.of("part:surface", List.of(anchor))),
            fixture.level.getGameTime()));
        Roads.Road wideRoad = Roads.find(fixture.colony, built.id()).orElseThrow();
        helper.assertValueEqual(wideRoad.grade(), "main", "a road at or above the configured width is main");
        helper.assertValueEqual(wideRoad.tier(), "road", "a built road keeps its style tier");
        helper.assertValueEqual(wideRoad.width(), 5.0D, "the road width comes from its build settings");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void shippedRoadStylesAreRecognisedFromTheirOwnSurfaceParts(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 14, 8);
        Cleanup.on(helper, () -> {
            RoadMarks.forgetAll();
            Roads.forget();
            StreetCrowdPlans.forget();
            ColonyFront.forget(fixture.colony.id());
            fixture.close();
        });
        BlockPos a = new BlockPos(fixture.origin.getX() + 2, fixture.origin.getY(), fixture.origin.getZ() + 2);
        BlockPos b = a.east();
        Building bridge = Buildings.completed(fixture.colony, new Building(UUID.randomUUID(),
            "pattern:folkways_vanilla:arch_bridge", new CompoundTag(), "Bridge", WorldPos.of(fixture.level, a),
            Direction.NORTH, List.of(a, b), new Marks(Map.of("part:deck", List.of(a, b))),
            fixture.level.getGameTime()));
        Roads.Road bridgeRoad = Roads.find(fixture.colony, bridge.id())
            .orElseThrow(() -> new AssertionError("an arch bridge registers as a road from its deck part"));
        helper.assertValueEqual(bridgeRoad.surface().size(), 2, "the bridge surface is its deck cells");

        BlockPos c = a.offset(0, 0, 3);
        Building dock = Buildings.completed(fixture.colony, new Building(UUID.randomUUID(),
            "pattern:folkways_vanilla:dock", new CompoundTag(), "Dock", WorldPos.of(fixture.level, c),
            Direction.NORTH, List.of(c), new Marks(Map.of("part:deck", List.of(c), "part:landing", List.of(c.west()))),
            fixture.level.getGameTime()));
        Roads.Road dockRoad = Roads.find(fixture.colony, dock.id())
            .orElseThrow(() -> new AssertionError("a dock registers as a road from its deck and landing parts"));
        helper.assertValueEqual(dockRoad.surface().size(), 2, "the dock surface covers its deck and landing");

        BlockPos d = a.offset(3, 0, 0);
        Building paving = Buildings.completed(fixture.colony, new Building(UUID.randomUUID(),
            "pattern:folkways_vanilla:district_road", new CompoundTag(), "Paving",
            WorldPos.of(fixture.level, d), Direction.NORTH, List.of(d),
            new Marks(Map.of("part:paving", List.of(d))), fixture.level.getGameTime()));
        helper.assertTrue(Roads.find(fixture.colony, paving.id()).isPresent(),
            "a district road registers from its paving part");

        BlockPos e = a.offset(3, 0, 3);
        Building wall = Buildings.completed(fixture.colony, new Building(UUID.randomUUID(),
            "pattern:folkways_vanilla:city_wall", new CompoundTag(), "Wall", WorldPos.of(fixture.level, e),
            Direction.NORTH, List.of(e), new Marks(Map.of("part:walk", List.of(e))),
            fixture.level.getGameTime()));
        helper.assertTrue(Roads.find(fixture.colony, wall.id()).isEmpty(),
            "a city wall walkway is not a colony road");
        Building railway = Buildings.completed(fixture.colony, new Building(UUID.randomUUID(),
            "pattern:folkways_vanilla:railway", new CompoundTag(), "Rail", WorldPos.of(fixture.level, e),
            Direction.NORTH, List.of(e), new Marks(Map.of("part:deck", List.of(e))),
            fixture.level.getGameTime()));
        helper.assertTrue(Roads.find(fixture.colony, railway.id()).isEmpty(),
            "a railway track is not a colony road");
        helper.succeed();
    }

    private static Card.Element.Choice crowdChoice(Card card) {
        return card.parameters().stream().filter(Card.Element.Choice.class::isInstance)
            .map(Card.Element.Choice.class::cast).filter(element -> element.param().equals("street_crowd"))
            .findFirst().orElseThrow();
    }

    private static Optional<Line.Chip> chip(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Chips chips) {
                for (Line.Chip chip : chips.chips()) {
                    if (contents(chip.title()).getKey().equals(key)) {
                        return Optional.of(chip);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static TranslatableContents contents(Component component) {
        if (component.getContents() instanceof TranslatableContents contents) {
            return contents;
        }
        throw new AssertionError("expected a translatable component, got " + component);
    }

    private static Set<Cell> cells(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width, int depth) {
        Set<Cell> cells = new HashSet<>();
        for (int a = x; a < x + width; a++) {
            for (int b = z; b < z + depth; b++) {
                cells.add(new Cell(fixture.origin.getX() + a, fixture.origin.getZ() + b));
            }
        }
        return cells;
    }
}
