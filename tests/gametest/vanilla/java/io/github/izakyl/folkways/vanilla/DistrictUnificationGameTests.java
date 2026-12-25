package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Marks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictContents;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictKinds;
import io.github.izakyl.folkways.core.build.district.DistrictPlan;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.draft.Hint;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.street.api.FootfallSource;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlan;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPolicies;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPolicy;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.core.street.api.StreetScenerySource;
import io.github.izakyl.folkways.core.testing.AsyncWait;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W64: the district paint entry, the unified road register and judgement, districts as ordinary facilities and the
 * extensible district content registry.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class DistrictUnificationGameTests {

    private static final ResourceLocation ROAD = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "road");
    private static final ResourceLocation RESIDENTIAL =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "residential");
    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "farm");
    private static final ResourceLocation GROUNDWORK =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "groundwork");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(DistrictUnificationGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 400)
    public static void handDrawnRoadUsesUnifiedRegisterJudgementAndCard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        Colony colony = Colonies.mint(level.getServer());
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
        });
        List<BlockPos> points = List.of(base, base.east(12));
        List<BlockPos> surface = IntStream.rangeClosed(0, 11).mapToObj(base::east).toList();
        Building hand = new Building(UUID.randomUUID(), "pattern:" + ROAD, new CompoundTag(), "Hand road",
            WorldPos.of(level, base), Direction.NORTH, points,
            new Marks(Map.of("part:surface", surface)), level.getGameTime(), Optional.of(new Hint.Path(points)));
        Building recorded = Buildings.completed(colony, hand);

        Roads.Road road = Roads.find(colony, recorded.id()).orElseThrow();
        helper.assertFalse(road.network(), "a hand-drawn road is its own building entry");
        helper.assertTrue(road.district().isEmpty(), "a hand-drawn road belongs to no district");
        helper.assertTrue(road.resolvable() && !road.segments().isEmpty(), "the route geometry resolves the road");
        helper.assertTrue(road.surface().contains(base), "the marked surface is kept on the road");
        helper.assertValueEqual(Roads.of(colony).stream().filter(found -> found.id().equals(recorded.id())).count(),
            1L, "the hand-drawn road is registered once");

        Set<DistrictPlan.Cell> ways = Districts.roads(colony, level);
        helper.assertTrue(ways.contains(new DistrictPlan.Cell(base.getX(), base.getZ())),
            "the unified roads judgement sees a hand-drawn road surface");

        Operating operating = Operations.find(colony, recorded.id()).orElseThrow();
        helper.assertValueEqual(operating.kind(), BuildContent.ID, "the road is listed as a build facility");
        Card.Element.Choice choice = crowdChoice(operating.facility().card());
        helper.assertTrue(choice.options().equals(List.of("normal", "reduced", "none")),
            "the unified road card offers the three street crowd states");
        helper.assertTrue(operating.setParameter("street_crowd", new Value.Text("reduced")).isEmpty(),
            "the road card sets the policy");
        helper.assertValueEqual(StreetCrowdPolicies.of(colony, recorded.id()), StreetCrowdPolicy.REDUCED,
            "the policy is kept under the road id");
        helper.assertTrue(Operations.shown(colony).stream().anyMatch(listed -> listed.id().equals(recorded.id())),
            "the road appears in the colony book");

        StreetCrowdPlan plan = StreetCrowdPlans.plan(level, colony, StreetCrowdSettings.defaults(LifePreset.LIFE),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(found -> found.owner().equals(recorded.id())).findFirst().orElseThrow();
        helper.assertTrue(plan.resolvable(), "the crowd plan resolves the hand-drawn road");
        helper.assertValueEqual(plan.policy(), StreetCrowdPolicy.REDUCED, "the crowd plan reads the road policy");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2000)
    public static void districtGrownRoadUsesTheSameRegisterJudgementAndCard(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 3);
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            fixture.close();
        });
        fixture.road(12, false);
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> fixture.hasOrder(":road"), "road order"))
            .thenExecute(() -> fixture.complete(fixture.orders().getFirst()))
            .thenWaitUntil(AsyncWait.until(helper, () -> fixture.buildingCount(":road") == 1, "road built"))
            .thenExecute(() -> {
                Building built = Buildings.all(fixture.colony).stream()
                    .filter(building -> building.source().contains(":road")).findFirst().orElseThrow();
                Roads.Road road = Roads.find(fixture.colony, built.id()).orElseThrow();
                helper.assertTrue(road.district().isPresent(), "the grown road remembers its district");
                helper.assertValueEqual(Roads.of(fixture.colony).stream()
                    .filter(found -> found.id().equals(road.id())).count(), 1L,
                    "the grown road is registered once");
                helper.assertTrue(!road.surface().isEmpty(), "the grown road keeps its surface marks");
                BlockPos any = road.surface().iterator().next();
                helper.assertTrue(Districts.roads(fixture.colony, fixture.level)
                        .contains(new DistrictPlan.Cell(any.getX(), any.getZ())),
                    "the unified roads judgement sees the grown road surface");

                Operating operating = Operations.find(fixture.colony, road.id()).orElseThrow();
                helper.assertValueEqual(operating.kind(), BuildContent.ID, "the grown road is a build facility");
                Card.Element.Choice choice = crowdChoice(operating.facility().card());
                helper.assertTrue(choice.options().equals(List.of("normal", "reduced", "none")),
                    "the grown road shares the street crowd card");
                helper.assertTrue(operating.setParameter("street_crowd", new Value.Text("reduced")).isEmpty(),
                    "the grown road card sets the policy");
                helper.assertValueEqual(StreetCrowdPolicies.of(fixture.colony, road.id()), StreetCrowdPolicy.REDUCED,
                    "the policy is kept under the road id");
                helper.assertTrue(Operations.shown(fixture.colony).stream()
                        .anyMatch(listed -> listed.id().equals(road.id())),
                    "the grown road appears in the colony book");

                StreetCrowdPlan plan = StreetCrowdPlans.plan(fixture.level, fixture.colony,
                        StreetCrowdSettings.defaults(LifePreset.LIFE), StreetScenerySource.shared(), FootfallSource.nearbyBuildings())
                    .plans().stream().filter(found -> found.owner().equals(road.id())).findFirst().orElseThrow();
                helper.assertValueEqual(plan.policy(), StreetCrowdPolicy.REDUCED,
                    "the crowd plan reads the grown road policy");
            })
            .thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 400)
    public static void districtIsAnOrdinaryFacilityWithCardActions(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 12);
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            fixture.close();
        });
        District district = fixture.paint("residential", fixture.rect(1, 1, 8, 8));
        Operating operating = Operations.find(fixture.colony, district.id()).orElseThrow();
        helper.assertTrue(operating instanceof DistrictFacilities.DistrictFacility,
            "the district is found as a district facility");
        DistrictFacilities.DistrictFacility facility = (DistrictFacilities.DistrictFacility) operating;
        helper.assertValueEqual(facility.kind(), RESIDENTIAL, "the facility kind comes from the registry");
        helper.assertTrue(facility.icon().isPresent(), "the facility wears a registry icon");
        helper.assertValueEqual(Operations.all(fixture.colony).stream()
            .filter(listed -> listed.id().equals(district.id())).count(), 1L,
            "the district is listed once in the colony facilities");
        helper.assertTrue(Operations.shown(fixture.colony).stream()
                .anyMatch(listed -> listed.id().equals(district.id())),
            "the district is shown in the colony book");
        helper.assertTrue(!facility.lines(fixture.level, Map.of()).isEmpty(),
            "the district status lines are readable through the facility");
        Card card = facility.card();
        helper.assertTrue(card.elements().stream().anyMatch(Card.Element.Lines.class::isInstance),
            "the district card carries the unified lines element");
        Set<String> routines = buttonRoutines(card);
        helper.assertTrue(routines.contains(DistrictFacilities.PAUSE) && routines.contains(DistrictFacilities.RETRY)
            && routines.contains(DistrictFacilities.DELETE), "the district card offers pause, retry and delete");
        helper.assertFalse(routines.contains(DistrictFacilities.RESUME), "a running district is not paused");

        helper.assertTrue(facility.run(null, DistrictFacilities.PAUSE, Map.of()).isEmpty(), "pause is accepted");
        helper.assertTrue(BuildPresence.districtPaused(fixture.colony, district.id()), "the district is paused");
        Operating paused = Operations.find(fixture.colony, district.id()).orElseThrow();
        Set<String> pausedRoutines = buttonRoutines(paused.facility().card());
        helper.assertTrue(pausedRoutines.contains(DistrictFacilities.RESUME)
            && !pausedRoutines.contains(DistrictFacilities.PAUSE), "a paused district offers resume instead");
        helper.assertTrue(paused.facility().lines(fixture.level, Map.of()).stream().anyMatch(line ->
                line instanceof Line.Text text && text.component().getContents()
                    instanceof net.minecraft.network.chat.contents.TranslatableContents contents
                    && contents.getKey().equals("folkways.district.realize.paused")),
            "a paused district says so in its lines");

        helper.assertTrue(paused.run(null, DistrictFacilities.RESUME, Map.of()).isEmpty(), "resume is accepted");
        helper.assertFalse(BuildPresence.districtPaused(fixture.colony, district.id()), "the district resumes");

        helper.assertTrue(paused.run(null, DistrictFacilities.DELETE, Map.of()).isEmpty(), "delete is accepted");
        helper.assertTrue(Districts.all(fixture.colony).stream().noneMatch(found -> found.id().equals(district.id())),
            "the deleted district is gone");
        helper.assertTrue(Operations.find(fixture.colony, district.id()).isEmpty(),
            "the deleted district is no longer a facility");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 400)
    public static void fieldDistrictDelegatesItsHeldZoneWithoutDuplicating(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 18, 18);
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            fixture.close();
        });
        CompoundTag knobs = new CompoundTag();
        knobs.putString("crop", "minecraft:carrots");
        District district = fixture.paint("farm", fixture.rect(1, 1, 8, 8), knobs);
        HeldFacilities.Held held = HeldFacilities.find(fixture.colony, district.id()).orElseThrow();
        List<Operating> matching = Operations.all(fixture.colony).stream()
            .filter(listed -> listed.id().equals(district.id())).toList();
        helper.assertValueEqual(matching.size(), 1, "the field district and its held zone list once");
        helper.assertTrue(matching.getFirst() instanceof DistrictFacilities.DistrictFacility,
            "the district facility wins over the duplicate held listing");
        DistrictFacilities.DistrictFacility facility = (DistrictFacilities.DistrictFacility) matching.getFirst();
        helper.assertTrue(facility.field().isPresent(), "the field district keeps its held zone");
        helper.assertTrue(facility.field().get().holding().id().equals(held.holding().id()),
            "the delegated held zone is the district's own field zone");
        helper.assertValueEqual(facility.kind(), FARM, "the field district keeps its registered facility kind");
        List<Line> heldLines = held.lines(fixture.level, Map.of());
        List<Line> lines = facility.lines(fixture.level, Map.of());
        helper.assertTrue(lines.size() >= heldLines.size() && lines.subList(0, heldLines.size()).equals(heldLines),
            "the district status lines start with the held field's lines");
        Set<String> routines = buttonRoutines(facility.card());
        helper.assertTrue(routines.contains(DistrictFacilities.PAUSE) && routines.contains(DistrictFacilities.RETRY)
            && routines.contains(DistrictFacilities.DELETE), "the field card keeps the district actions");
        helper.assertFalse(routines.contains(HeldFacilities.EDIT_NODES)
            || routines.contains(HeldFacilities.SUBAREAS),
            "the held node edit and subarea buttons are dropped from the district card");
        Operating found = Operations.find(fixture.colony, district.id()).orElseThrow();
        helper.assertTrue(found instanceof DistrictFacilities.DistrictFacility,
            "finding the field district returns the district facility");
        helper.assertTrue(found.facility().parameters().equals(facility.parameters()),
            "the field parameters are read through the held zone");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void districtContentRegistryIsExtensible(GameTestHelper helper) {
        DistrictContents.Content farm = DistrictContents.find(FARM).orElseThrow();
        helper.assertValueEqual(farm.stage(), DistrictContents.Stage.FIELD, "farm is a field content");
        helper.assertValueEqual(DistrictContents.find(ROAD).orElseThrow().stage(), DistrictContents.Stage.STANDARD,
            "road is a standard content");
        helper.assertValueEqual(DistrictContents.find(GROUNDWORK).orElseThrow().stage(),
            DistrictContents.Stage.GROUNDWORK, "groundwork is a groundwork content");
        helper.assertValueEqual(DistrictContents.titleKey(FARM), "folkways.district.kind.folkways_vanilla.farm",
            "the registry names the district kind translation key");
        helper.assertTrue(DistrictContents.all().size() >= 7, "the builtin contents are registered");
        helper.assertTrue(DistrictKinds.find(FARM).isPresent(), "the farm district kind is loaded");
        helper.assertValueEqual(DistrictContents.of(DistrictKinds.find(FARM).orElseThrow()).stage(),
            DistrictContents.Stage.FIELD, "of resolves the registered content");

        ResourceLocation custom = ResourceLocation.fromNamespaceAndPath("folkways_core", "test_district_content");
        ResourceLocation customFacility = ResourceLocation.fromNamespaceAndPath("folkways_core", "test_facility");
        DistrictContents.unregister(custom);
        try {
            DistrictContents.Content fallback = DistrictContents.content(custom);
            helper.assertValueEqual(fallback.facilityKind(), custom, "an unregistered kind falls back to itself");
            helper.assertValueEqual(fallback.stage(), DistrictContents.Stage.STANDARD,
                "an unregistered kind falls back to the standard stage");
            DistrictContents.register(new DistrictContents.Content(custom, customFacility,
                ResourceLocation.withDefaultNamespace("emerald"), DistrictContents.Stage.FIELD,
                (level, colony, district) -> List.of(Line.text(net.minecraft.network.chat.Component.literal("x")))));
            DistrictContents.Content registered = DistrictContents.find(custom).orElseThrow();
            helper.assertValueEqual(registered.facilityKind(), customFacility, "a registered content names its kind");
            helper.assertValueEqual(registered.stage(), DistrictContents.Stage.FIELD, "a registered content picks its stage");
            helper.assertTrue(DistrictContents.content(custom).equals(registered), "content resolves the registration");
            helper.assertTrue(DistrictContents.all().stream().anyMatch(content -> content.kind().equals(custom)),
                "all lists the registered content");
        } finally {
            DistrictContents.unregister(custom);
        }
        helper.assertTrue(DistrictContents.find(custom).isEmpty(), "unregistering restores the fallback");
        helper.succeed();
    }

    private static Card.Element.Choice crowdChoice(Card card) {
        return card.parameters().stream().filter(Card.Element.Choice.class::isInstance)
            .map(Card.Element.Choice.class::cast).filter(element -> element.param().equals("street_crowd"))
            .findFirst().orElseThrow();
    }

    private static Set<String> buttonRoutines(Card card) {
        return card.elements().stream().filter(Card.Element.Button.class::isInstance)
            .map(element -> ((Card.Element.Button) element).routine()).collect(Collectors.toSet());
    }
}
