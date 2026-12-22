package io.github.izakyl.folkways.vanilla;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.Blueprint;
import io.github.izakyl.folkways.core.build.BlueprintBuildOrder;
import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Commissions;
import io.github.izakyl.folkways.core.build.DistrictGrowth;
import io.github.izakyl.folkways.core.build.Marks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.draft.Chosen;
import io.github.izakyl.folkways.core.build.draft.Hint;
import io.github.izakyl.folkways.core.build.draft.Pattern;
import io.github.izakyl.folkways.core.build.draft.Patterns;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.api.Enrollment;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.core.front.api.operation.Commissioning;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.net.StreetCrowdPacket;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricValue;
import io.github.izakyl.folkways.core.street.api.FootfallSource;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlan;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPolicies;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPolicy;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSnapshot;
import io.github.izakyl.folkways.core.street.api.StreetScenerySource;
import io.github.izakyl.folkways.core.testing.AsyncWait;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Street crowd: derived road graph, conservative defaults, three-state policy card, scenery read and old roads. */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class StreetCrowdGameTests {

    private static final ResourceLocation ROAD = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "road");
    private static final ResourceLocation SCENERY = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID,
        "street_crowd_test_scenery");
    private static final ResourceLocation OWNER = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID,
        "street_crowd_test");
    private static final ResourceLocation PATH = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID,
        "street_crowd_path");

    @SubscribeEvent
    public static void enroll(Registering event) {
        event.enrollment(OWNER, new Enrollment(List.of(new Delegation(PATH, new Shape.Path(64)))));
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(StreetCrowdGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void streetCrowdPlanFollowsRoutePolicyAndNeverTouchesBlocks(GameTestHelper helper)
            throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        ground(level, base, -6, 20, -6, 18);
        List<BlockPos> points = List.of(base, base.east(12), base.east(12).south(12));
        Colony colony = Colonies.mint(level.getServer());
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
        });
        ColonyFront.of(colony).addPath(level, PATH, points, ColonySettings.empty()).orElseThrow();
        Pattern pattern = Patterns.find(ROAD).orElseThrow();
        CompletableFuture<Commissions.Said> filed = Commissions.commission(level, colony, ROAD,
            new Hint.Path(points).save(), Chosen.defaults(pattern.knobs()).save(), Direction.NORTH,
            "street crowd test", Optional.empty(), "tester");
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, filed::isDone, "road order filed"))
            .thenExecute(() -> {
                helper.assertTrue(filed.join().filed(), "road order filed: " + filed.join().message());
                var orders = Commissioning.source().orElseThrow().orders(colony);
                helper.assertValueEqual(orders.size(), 1, "one road order stands");
                layBlueprint(level, colony, orders.getFirst().id());
            })
            .thenWaitUntil(AsyncWait.until(helper, () -> Buildings.all(colony).size() == 1, "road built"))
            .thenExecute(() -> verifyRoad(helper, level, base, colony, points))
            .thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void streetCrowdCacheRefreshesEnvironmentOnDaylightAndWeather(GameTestHelper helper)
            throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        ground(level, base, -6, 20, -6, 18);
        List<BlockPos> points = List.of(base, base.east(12), base.east(12).south(12));
        Colony colony = Colonies.mint(level.getServer());
        long savedDayTime = level.getDayTime();
        StreetCrowdSettings.reload(manager(Map.of("folkways_test:folkways/street_crowd/config.json", """
            {"base_density": 1.0, "max_density": 1.0, "segment_length": 16, "footfall_enabled": false,
             "environment_enabled": true, "day_ratio": 1.0, "night_ratio": 0.5,
             "rain_ratio": 0.25, "snow_ratio": 0.25}
            """)));
        Cleanup.on(helper, () -> {
            StreetCrowdSettings.reload(level.getServer().getResourceManager());
            level.setDayTime(savedDayTime);
            level.setWeatherParameters(6000, 0, false, false);
            StreetCrowdPlans.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
        });
        ColonyFront.of(colony).addPath(level, PATH, points, ColonySettings.empty()).orElseThrow();
        Pattern pattern = Patterns.find(ROAD).orElseThrow();
        CompletableFuture<Commissions.Said> filed = Commissions.commission(level, colony, ROAD,
            new Hint.Path(points).save(), Chosen.defaults(pattern.knobs()).save(), Direction.NORTH,
            "street crowd environment test", Optional.empty(), "tester");
        var cached = new StreetCrowdPlans.Computed[1];
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, filed::isDone, "road order filed"))
            .thenExecute(() -> {
                helper.assertTrue(filed.join().filed(), "road order filed: " + filed.join().message());
                var orders = Commissioning.source().orElseThrow().orders(colony);
                layBlueprint(level, colony, orders.getFirst().id());
            })
            .thenWaitUntil(AsyncWait.until(helper, () -> Buildings.all(colony).size() == 1, "road built"))
            .thenExecute(() -> {
                level.setWeatherParameters(6000, 0, false, false);
                level.setDayTime(6000L);
            })
            .thenIdle(2)
            .thenExecute(() -> {
                UUID owner = Buildings.all(colony).getFirst().id();
                helper.assertTrue(level.isDay() && !level.isRaining(), "the test starts in clear daylight");
                cached[0] = StreetCrowdPlans.current(colony, level);
                for (StreetCrowdPlan.SegmentPlan segment : planOf(helper, cached[0], owner).segments()) {
                    helper.assertTrue(Math.abs(segment.environment() - 1.0D) < 1.0E-6D,
                        "clear daylight uses the day ratio one");
                    helper.assertTrue(Math.abs(segment.density() - 1.0D) < 1.0E-6D,
                        "clear daylight keeps the day density");
                }
                helper.assertTrue(StreetCrowdPlans.current(colony, level) == cached[0],
                    "unchanged day and weather reuse the cached plan");
                level.setDayTime(18000L);
            })
            .thenIdle(2)
            .thenExecute(() -> {
                UUID owner = Buildings.all(colony).getFirst().id();
                helper.assertTrue(!level.isDay(), "the test has reached night");
                StreetCrowdPlans.Computed night = StreetCrowdPlans.current(colony, level);
                helper.assertTrue(night != cached[0], "night refreshes the cached plan");
                cached[0] = night;
                for (StreetCrowdPlan.SegmentPlan segment : planOf(helper, night, owner).segments()) {
                    helper.assertTrue(Math.abs(segment.environment() - 0.5D) < 1.0E-6D,
                        "night applies the night ratio");
                    helper.assertTrue(Math.abs(segment.density() - 0.5D) < 1.0E-6D,
                        "night density drops to the night ratio");
                }
                level.setDayTime(6000L);
                level.setWeatherParameters(0, 6000, true, false);
            })
            .thenIdle(25)
            .thenExecute(() -> {
                UUID owner = Buildings.all(colony).getFirst().id();
                helper.assertTrue(level.isDay() && level.isRaining(), "the test has reached daylight rain");
                StreetCrowdPlans.Computed rain = StreetCrowdPlans.current(colony, level);
                helper.assertTrue(rain != cached[0], "rain refreshes the cached plan");
                for (StreetCrowdPlan.SegmentPlan segment : planOf(helper, rain, owner).segments()) {
                    helper.assertTrue(Math.abs(segment.environment() - 0.25D) < 1.0E-6D,
                        "daylight rain applies the rain ratio");
                    helper.assertTrue(Math.abs(segment.density() - 0.25D) < 1.0E-6D,
                        "rain density follows the refreshed environment factor");
                }
            })
            .thenSucceed();
    }

    private static void verifyRoad(GameTestHelper helper, ServerLevel level, BlockPos base, Colony colony,
            List<BlockPos> points) {
        Building road = Buildings.all(colony).getFirst();
        helper.assertTrue(road.source().endsWith(":road"), "the built record is a road: " + road.source());
        helper.assertTrue(road.route().isPresent(), "a finished road keeps its marked route geometry");
        helper.assertTrue(road.route().get().points().equals(points), "the saved route keeps its control points");
        helper.assertTrue(!road.marks().cells().getOrDefault("part:surface", List.of()).isEmpty(),
            "the road keeps its surface marks");
        Map<BlockPos, BlockState> before = snapshot(level, base, -6, 20, -6, 18, 4);
        int buildingsBefore = Buildings.all(colony).size();

        // A bare street: no source of another test may leak into the reading of this road.
        FacilityMetricField.clear();
        StreetCrowdSettings defaults = StreetCrowdSettings.defaults(LifePreset.LIFE);
        var conservative = StreetCrowdPlans.plan(level, colony, defaults, StreetScenerySource.shared(),
            FootfallSource.nearbyBuildings());
        StreetCrowdPlan conservativeRoad = only(helper, conservative, road.id());
        helper.assertTrue(conservativeRoad.resolvable(), "the road with a route is resolvable");
        helper.assertValueEqual(conservativeRoad.segments().size(), 2, "two 12 block spans at a 16 block cut are two segments");
        for (StreetCrowdPlan.SegmentPlan segment : conservativeRoad.segments()) {
            helper.assertTrue(Math.abs(segment.length() - 12.0D) < 1.0E-6D,
                "the segment keeps the sampled route length");
            helper.assertTrue(Math.abs(segment.density() - defaults.baseDensity()) < 1.0E-6D,
                "the shipped life tier keeps a bare street at its base density");
            helper.assertValueEqual(segment.target(), 0,
                "the shipped low tier alone carries no walker on a bare street");
        }

        StreetCrowdSettings configured = parse("""
            {"base_density": 1.0, "max_density": 1.0, "segment_length": 16, "footfall_enabled": false}
            """);
        StreetCrowdPlan normal = StreetCrowdPlans.plan(level, colony, configured, StreetScenerySource.shared(),
            FootfallSource.nearbyBuildings()).plans().stream().filter(plan -> plan.owner().equals(road.id()))
            .findFirst().orElseThrow();
        helper.assertValueEqual(normal.policy(), StreetCrowdPolicy.NORMAL, "the default policy is normal");
        for (StreetCrowdPlan.SegmentPlan segment : normal.segments()) {
            helper.assertTrue(Math.abs(segment.density() - 1.0D) < 1.0E-6D,
                "base density one gives density one");
            helper.assertValueEqual(segment.target(), 1, "target is round(density * length / 16)");
            helper.assertValueEqual(segment.widthFactor(), 1.0D, "width bonus defaults to zero");
        }

        helper.assertTrue(StreetCrowdPolicies.set(colony, road.id(), StreetCrowdPolicy.REDUCED),
            "the reduced policy is stored");
        StreetCrowdPlan reduced = StreetCrowdPlans.plan(level, colony, configured, StreetScenerySource.shared(),
            FootfallSource.nearbyBuildings()).plans().stream().filter(plan -> plan.owner().equals(road.id()))
            .findFirst().orElseThrow();
        helper.assertValueEqual(reduced.policy(), StreetCrowdPolicy.REDUCED, "the reduced policy is read back");
        for (StreetCrowdPlan.SegmentPlan segment : reduced.segments()) {
            helper.assertTrue(Math.abs(segment.density() - 0.5D) < 1.0E-6D,
                "reduced scales density by the documented ratio 0.5");
            helper.assertValueEqual(segment.target(), 0,
                "the rounded reduced target is zero for a 12 block segment");
        }
        helper.assertTrue(StreetCrowdPolicies.set(colony, road.id(), StreetCrowdPolicy.NONE),
            "the none policy is stored");
        StreetCrowdPlan none = StreetCrowdPlans.plan(level, colony, configured, StreetScenerySource.shared(),
            FootfallSource.nearbyBuildings()).plans().stream().filter(plan -> plan.owner().equals(road.id()))
            .findFirst().orElseThrow();
        helper.assertTrue(none.segments().stream().allMatch(segment -> segment.density() == 0.0D && segment.target() == 0),
            "none turns off every walker");
        StreetCrowdPolicies.set(colony, road.id(), StreetCrowdPolicy.NORMAL);

        Operating operating = Operations.find(colony, road.id()).orElseThrow();
        helper.assertValueEqual(operating.kind(), BuildContent.ID, "the road is listed by the colony book");
        Card.Element.Choice choice = operating.facility().card().parameters().stream()
            .filter(Card.Element.Choice.class::isInstance).map(Card.Element.Choice.class::cast)
            .filter(element -> element.param().equals("street_crowd")).findFirst().orElseThrow();
        helper.assertTrue(choice.options().equals(List.of("normal", "reduced", "none")),
            "the card offers the three street crowd states");
        helper.assertValueEqual(choice.initial(), Optional.of("normal"), "the card starts at normal");
        helper.assertValueEqual(operating.parameters().get("street_crowd"), new Value.Text("normal"),
            "the parameter reports normal");
        helper.assertTrue(operating.setParameter("street_crowd", new Value.Text("reduced")).isEmpty(),
            "the card sets reduced");
        helper.assertValueEqual(StreetCrowdPolicies.of(colony, road.id()), StreetCrowdPolicy.REDUCED,
            "the card change is stored");
        helper.assertValueEqual(operating.parameters().get("street_crowd"), new Value.Text("reduced"),
            "the parameter reports reduced");
        helper.assertTrue(!operating.setParameter("street_crowd", new Value.Text("bogus")).isEmpty(),
            "an unknown policy is refused");
        helper.assertValueEqual(StreetCrowdPolicies.of(colony, road.id()), StreetCrowdPolicy.REDUCED,
            "a refused choice leaves the policy alone");
        helper.assertTrue(operating.setParameter("street_crowd", new Value.Text("none")).isEmpty(),
            "the card sets none");
        helper.assertValueEqual(StreetCrowdPolicies.of(colony, road.id()), StreetCrowdPolicy.NONE,
            "the card none change is stored");
        helper.assertTrue(operating.setParameter("street_crowd", new Value.Text("normal")).isEmpty(),
            "the card sets normal again");
        helper.assertValueEqual(StreetCrowdPolicies.of(colony, road.id()), StreetCrowdPolicy.NORMAL,
            "normal is the stored default and is not kept");

        StreetCrowdPolicies.set(colony, road.id(), StreetCrowdPolicy.NONE);
        var cachedNone = StreetCrowdPlans.current(colony, level);
        helper.assertValueEqual(planOf(helper, cachedNone, road.id()).policy(), StreetCrowdPolicy.NONE,
            "the cached plan sees the policy change");
        StreetCrowdPolicies.set(colony, road.id(), StreetCrowdPolicy.REDUCED);
        var cachedReduced = StreetCrowdPlans.current(colony, level);
        helper.assertValueEqual(planOf(helper, cachedReduced, road.id()).policy(), StreetCrowdPolicy.REDUCED,
            "the cached plan refreshes on another policy change");
        StreetCrowdPolicies.set(colony, road.id(), StreetCrowdPolicy.NORMAL);

        StreetCrowdSnapshot snapshot = StreetCrowdSnapshot.of(colony.id(), level.dimension(),
            StreetCrowdPlans.plan(level, colony, configured, StreetScenerySource.shared(),
                FootfallSource.nearbyBuildings()), configured);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            var packet = new StreetCrowdPacket(colony.id(), snapshot);
            StreetCrowdPacket.STREAM_CODEC.encode(buffer, packet);
            StreetCrowdPacket decoded = StreetCrowdPacket.STREAM_CODEC.decode(buffer);
            helper.assertTrue(decoded.equals(packet) && !buffer.isReadable(),
                "the street crowd packet keeps its snapshot and leaves the buffer empty");
        } finally {
            buffer.release();
        }

        ResourceLocation sceneryFamily =
            ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "street_crowd_test_family");
        FacilityMetricSource scenery = new FacilityMetricSource(SCENERY, sceneryFamily, Set.of(),
            FacilityMetric.SCENERY, 5.0D, level.dimension(), base.east(6));
        FacilityMetricField.register(FacilityMetric.SCENERY, scenery);
        FacilityMetricField.register(FacilityMetric.LEISURE, new FacilityMetricSource(SCENERY, sceneryFamily,
            Set.of(), FacilityMetric.LEISURE, 9.0D, level.dimension(), base.east(6)));
        try {
            FacilityMetricValue readingBefore = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(),
                base.east(6));
            int sourcesBefore = FacilityMetricField.sources(FacilityMetric.SCENERY).size();
            double streetDirect = StreetScenerySource.shared().value(level, Vec3.atCenterOf(base.east(6)),
                Vec3.atCenterOf(base.east(6)), 1);
            helper.assertTrue(Math.abs(streetDirect - readingBefore.value()) < 1.0E-9D,
                "the shared street scenery source reads the SCENERY metric and ignores the LEISURE entry");
            StreetCrowdSettings scenerySettings = parse("""
                {"base_density": 0.5, "max_density": 1.0, "scenery_weight": 1.0, "segment_length": 16,
                 "footfall_enabled": false}
                """);
            StreetCrowdPlan withScenery = StreetCrowdPlans.plan(level, colony, scenerySettings,
                StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
                .filter(plan -> plan.owner().equals(road.id())).findFirst().orElseThrow();
            StreetCrowdPlan.SegmentPlan segment = withScenery.segments().stream()
                .filter(seen -> seen.scenery() > 0.0D).findFirst().orElseThrow();
            helper.assertTrue(segment.scenery() > 0.0D, "the shared W46 scenery field feeds the street reading");
            double expected = Math.max(0.0D, Math.min(1.0D, 0.5D * (1.0D + segment.scenery())));
            helper.assertTrue(Math.abs(segment.density() - expected) < 1.0E-6D,
                "the segment density applies the documented scenery formula");
            helper.assertTrue(FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(), base.east(6))
                    .equals(readingBefore),
                "planning reads the SCENERY metric without changing its value");
            helper.assertValueEqual(FacilityMetricField.sources(FacilityMetric.SCENERY).size(), sourcesBefore,
                "planning never registers scenery sources");
        } finally {
            FacilityMetricField.remove(SCENERY);
        }

        helper.assertValueEqual(Buildings.all(colony).size(), buildingsBefore, "planning and policy changes build nothing");
        helper.assertTrue(Buildings.all(colony).getFirst().id().equals(road.id()),
            "the finished road keeps its record");
        helper.assertTrue(snapshot(level, base, -6, 20, -6, 18, 4).equals(before),
            "planning, policies and scenery reads never touch any block");
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void legacyRoadWithoutRouteIsUnresolvedButStillHasACard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        Colony colony = Colonies.mint(level.getServer());
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
        });
        BlockPos surface = base.east(2);
        BlockState beforeBase = level.getBlockState(base);
        BlockState beforeSurface = level.getBlockState(surface);
        Building legacy = new Building(UUID.randomUUID(), "pattern:folkways_core:legacy_road", new CompoundTag(),
            "Old road", WorldPos.of(level, base), Direction.NORTH, List.of(base),
            new Marks(Map.of("part:surface", List.of(surface))), level.getGameTime());
        Building recorded = Buildings.completed(colony, legacy);
        helper.assertTrue(recorded.route().isEmpty(), "a building saved before routes has no route geometry");

        StreetCrowdPlan plan = StreetCrowdPlans.plan(level, colony, StreetCrowdSettings.defaults(LifePreset.LIFE),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(found -> found.owner().equals(recorded.id())).findFirst().orElseThrow();
        helper.assertValueEqual(plan.policy(), StreetCrowdPolicy.NORMAL, "an old road defaults to normal");
        helper.assertFalse(plan.resolvable(), "an old road without a route is unresolved");
        helper.assertValueEqual(plan.unresolvedReason(), "no_route", "the old road says why it is unresolved");
        helper.assertTrue(plan.segments().isEmpty(), "the old road draws no segments and no walkers");
        helper.assertTrue(StreetCrowdPlans.plan(level, colony, StreetCrowdSettings.defaults(LifePreset.LIFE),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(found -> found.owner().equals(recorded.id()))
            .allMatch(found -> found.segments().stream().allMatch(segment -> segment.target() == 0)),
            "nothing on an unresolved road has a walker target");

        Operating operating = Operations.find(colony, recorded.id()).orElseThrow();
        helper.assertValueEqual(operating.kind(), BuildContent.ID, "the old road still has a colony book card");
        List<Line> lines = operating.facility().lines(level, Map.of());
        helper.assertTrue(!lines.isEmpty() && lines.getFirst() instanceof Line.Text text
            && text.component().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents marked
            && marked.getKey().equals("folkways.street.unresolved"),
            "the old road card says it is unresolved: " + lines);
        helper.assertTrue(lines.stream().anyMatch(line -> line instanceof Line.Chips chips
            && chips.chips().stream().anyMatch(chip -> chip.title().getContents()
                instanceof net.minecraft.network.chat.contents.TranslatableContents title
                && title.getKey().equals("folkways.road.influence.chip"))),
            "the old road card carries the influence chip: " + lines);
        helper.assertTrue(operating.setParameter("street_crowd", new Value.Text("reduced")).isEmpty(),
            "the old road still accepts a policy choice");
        helper.assertValueEqual(StreetCrowdPolicies.of(colony, recorded.id()), StreetCrowdPolicy.REDUCED,
            "the old road policy is stored");
        StreetCrowdPlan reduced = StreetCrowdPlans.plan(level, colony, StreetCrowdSettings.defaults(LifePreset.LIFE),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(found -> found.owner().equals(recorded.id())).findFirst().orElseThrow();
        helper.assertValueEqual(reduced.policy(), StreetCrowdPolicy.REDUCED,
            "the old road plan reads the stored policy");
        helper.assertValueEqual(Buildings.all(colony).size(), 1, "the old road stays recorded once");
        helper.assertTrue(level.getBlockState(base).equals(beforeBase)
            && level.getBlockState(surface).equals(beforeSurface),
            "the old road plan and card write no blocks");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2000)
    public static void printedDistrictRoadKeepsRouteAndStreetCrowdSeesWalkers(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 34, 8);
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            fixture.close();
        });
        UUID roadId = UUID.randomUUID();
        fixture.paint(roadId, "road", fixture.rect(2, 2, 28, 1), new CompoundTag(), "print");
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> !DistrictGrowth.generating(fixture.colony, roadId)
                && !districtBuildings(fixture.colony, roadId).isEmpty(), "printed district road raised"))
            .thenExecute(() -> {
                List<Building> printed = districtBuildings(fixture.colony, roadId);
                helper.assertTrue(!printed.isEmpty(), "the printed road district raised a road building");
                for (Building building : printed) {
                    helper.assertTrue(building.route().isPresent(),
                        "a printed district road keeps its route: " + building.source());
                }
                Roads.forget();
                StreetCrowdSettings configured = parse("""
                    {"base_density": 1.0, "max_density": 1.0, "segment_length": 16, "footfall_enabled": false}
                    """);
                List<StreetCrowdPlan> plans = StreetCrowdPlans.plan(fixture.level, fixture.colony, configured,
                    StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
                    .filter(plan -> printed.stream().anyMatch(building -> building.id().equals(plan.owner())))
                    .toList();
                helper.assertTrue(!plans.isEmpty(), "the printed district road appears in the street crowd plan");
                for (StreetCrowdPlan plan : plans) {
                    helper.assertTrue(plan.resolvable(),
                        "the printed district road is resolvable: " + plan.unresolvedReason());
                    helper.assertFalse(plan.segments().isEmpty(),
                        "the printed district road is cut into walker segments");
                    helper.assertTrue(plan.segments().stream().allMatch(segment -> segment.target() > 0),
                        "every printed span carries at least one walker: "
                            + plan.segments().stream().map(StreetCrowdPlan.SegmentPlan::target).toList());
                }
                int walkers = plans.stream().flatMap(plan -> plan.segments().stream())
                    .mapToInt(StreetCrowdPlan.SegmentPlan::target).sum();
                helper.assertTrue(walkers > 0, "the printed district road carries walkers: " + walkers);
            })
            .thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void districtRoadWithoutRouteDerivesCentrelineForStreetCrowd(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        Colony colony = Colonies.mint(level.getServer());
        Cleanup.on(helper, () -> {
            StreetCrowdPlans.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
        });
        UUID district = UUID.randomUUID();
        CompoundTag settings = new CompoundTag();
        settings.putString("district:id", district.toString());
        List<BlockPos> surface = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            surface.add(base.east(i));
        }
        Building road = new Building(UUID.randomUUID(), "pattern:folkways_vanilla:road", settings,
            "Old district road", WorldPos.of(level, base), Direction.NORTH, List.of(base),
            new Marks(Map.of("part:surface", surface)), level.getGameTime());
        Building recorded = Buildings.completed(colony, road);
        helper.assertTrue(recorded.route().isEmpty(), "the saved district road has no route");

        StreetCrowdSettings configured = parse("""
            {"base_density": 1.0, "max_density": 1.0, "segment_length": 16, "footfall_enabled": false}
            """);
        StreetCrowdPlan plan = StreetCrowdPlans.plan(level, colony, configured,
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(found -> found.owner().equals(recorded.id())).findFirst().orElseThrow();
        helper.assertTrue(plan.resolvable(),
            "a district road saved without a route derives its centreline from the surface: "
                + plan.unresolvedReason());
        helper.assertFalse(plan.segments().isEmpty(), "the derived centreline has segments");
        helper.assertTrue(plan.segments().stream().noneMatch(segment -> segment.length() < 1.0D),
            "the derived centreline is cut into spans, not single cells: "
                + plan.segments().stream().map(StreetCrowdPlan.SegmentPlan::length).toList());
        int walkers = plan.segments().stream().mapToInt(StreetCrowdPlan.SegmentPlan::target).sum();
        helper.assertTrue(walkers > 0, "the derived centreline keeps the walkers: " + walkers);
        helper.assertValueEqual(plan.policy(), StreetCrowdPolicy.NORMAL, "the derived district road keeps normal");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void shippedStreetTierCarriesWalkersOnlyBesideScenery(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        Colony colony = Colonies.mint(level.getServer());
        FacilityMetricField.clear();
        Cleanup.on(helper, () -> {
            FacilityMetricField.clear();
            FacilityMetricSettings.reload(level.getServer().getResourceManager());
            StreetCrowdPlans.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
        });
        CompoundTag settings = new CompoundTag();
        settings.putString("district:id", UUID.randomUUID().toString());
        List<BlockPos> surface = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            surface.add(base.east(i));
        }
        Building road = new Building(UUID.randomUUID(), "pattern:folkways_vanilla:road", settings,
            "Low tier street", WorldPos.of(level, base), Direction.NORTH, List.of(base),
            new Marks(Map.of("part:surface", surface)), level.getGameTime());
        Building recorded = Buildings.completed(colony, road);

        StreetCrowdPlan bare = planOf(helper, StreetCrowdPlans.plan(level, colony, StreetCrowdSettings.defaults(LifePreset.LIFE),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()), recorded.id());
        helper.assertTrue(bare.resolvable(), "the derived centreline is resolvable");
        helper.assertFalse(bare.segments().isEmpty(), "the derived centreline has segments");
        helper.assertTrue(bare.segments().stream().allMatch(segment -> segment.scenery() == 0.0D
                && segment.target() == 0),
            "a bare street under the shipped low tier carries no walker: "
                + bare.segments().stream().map(StreetCrowdPlan.SegmentPlan::target).toList());

        // A decorated facility three blocks beside the road, never on one of its sample points.
        ResourceLocation family =
            ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "street_crowd_low_tier_family");
        FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(SCENERY, family, Set.of(),
            FacilityMetric.SCENERY, 8.0D, level.dimension(), base.east(11).south(3)));
        StreetCrowdPlan decorated = planOf(helper, StreetCrowdPlans.plan(level, colony,
            StreetCrowdSettings.defaults(LifePreset.LIFE), StreetScenerySource.shared(), FootfallSource.nearbyBuildings()),
            recorded.id());
        helper.assertTrue(decorated.segments().stream().allMatch(segment -> segment.scenery() > 0.0D),
            "the scenery beside the road reaches every segment sample: "
                + decorated.segments().stream().map(StreetCrowdPlan.SegmentPlan::scenery).toList());
        helper.assertTrue(decorated.segments().stream().allMatch(segment -> segment.target() >= 1),
            "every span beside the scenery carries at least one walker: "
                + decorated.segments().stream().map(StreetCrowdPlan.SegmentPlan::target).toList());

        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json",
            "{\"schema_version\": 1, \"local_radius\": 0.0}")));
        StreetCrowdPlan quiet = planOf(helper, StreetCrowdPlans.plan(level, colony, StreetCrowdSettings.defaults(LifePreset.LIFE),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()), recorded.id());
        helper.assertTrue(quiet.segments().stream().allMatch(segment -> segment.scenery() == 0.0D
                && segment.target() == 0),
            "with the local radius back at zero the same street is quiet again: "
                + quiet.segments().stream().map(StreetCrowdPlan.SegmentPlan::target).toList());
        helper.succeed();
    }

    private static List<Building> districtBuildings(Colony colony, UUID districtId) {
        String id = districtId.toString();
        return Buildings.all(colony).stream()
            .filter(building -> id.equals(building.settings().getString("district:id")))
            .toList();
    }

    private static StreetCrowdPlan only(GameTestHelper helper, StreetCrowdPlans.Computed computed, UUID owner) {
        List<StreetCrowdPlan> matching = computed.plans().stream().filter(plan -> plan.owner().equals(owner))
            .toList();
        helper.assertValueEqual(matching.size(), 1, "the road has exactly one street plan");
        return matching.getFirst();
    }

    private static StreetCrowdPlan planOf(GameTestHelper helper, StreetCrowdPlans.Computed computed, UUID owner) {
        return computed.plans().stream().filter(plan -> plan.owner().equals(owner)).findFirst().orElseThrow();
    }

    private static StreetCrowdSettings parse(String json) {
        return StreetCrowdSettings.parse("test", JsonParser.parseString(json).getAsJsonObject());
    }

    // Match the construction target directly, as the other construction GameTests do.
    private static void layBlueprint(ServerLevel level, Colony colony, UUID orderId) {
        Reader book = Reader.of(colony.kept(BuildContent.ID).getCompound("book"));
        var order = book.children("buildOrders").stream()
            .map(entry -> BlueprintBuildOrder.load(entry, level.registryAccess()).orElseThrow())
            .filter(filed -> filed.id().equals(orderId)).findFirst().orElseThrow();
        var blueprint = book.children("blueprints").stream()
            .map(entry -> Blueprint.load(entry, level.registryAccess()).orElseThrow())
            .filter(drawing -> drawing.id().equals(order.blueprintId())).findFirst().orElseThrow();
        for (var block : blueprint.blocks()) {
            level.setBlock(order.anchor().cell().offset(block.offset()), block.state(),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private static void ground(ServerLevel level, BlockPos base, int minX, int maxX, int minZ, int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                BlockPos at = base.offset(x, 0, z);
                level.getChunkAt(at);
                level.setBlockAndUpdate(at, Blocks.GRASS_BLOCK.defaultBlockState());
                for (int y = 1; y <= 6; y++) {
                    level.setBlockAndUpdate(at.above(y), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    private static Map<BlockPos, BlockState> snapshot(ServerLevel level, BlockPos base, int minX, int maxX,
            int minZ, int maxZ, int height) {
        Map<BlockPos, BlockState> states = new HashMap<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = -1; y <= height; y++) {
                    BlockPos at = base.offset(x, y, z);
                    states.put(at, level.getBlockState(at));
                }
            }
        }
        return states;
    }

    private static ResourceManager manager(Map<String, String> files) {
        Map<ResourceLocation, Resource> resources = new LinkedHashMap<>();
        files.forEach((key, text) -> resources.put(ResourceLocation.parse(key), resource(text)));
        return new ResourceManager() {
            @Override
            public Set<String> getNamespaces() {
                return resources.keySet().stream().map(ResourceLocation::getNamespace).collect(Collectors.toSet());
            }

            @Override
            public List<Resource> getResourceStack(ResourceLocation location) {
                Resource found = resources.get(location);
                return found == null ? List.of() : List.of(found);
            }

            @Override
            public Map<ResourceLocation, Resource> listResources(String path, Predicate<ResourceLocation> filter) {
                String prefix = path + "/";
                Map<ResourceLocation, Resource> listed = new LinkedHashMap<>();
                resources.forEach((id, resource) -> {
                    if (id.getPath().startsWith(prefix) && filter.test(id)) {
                        listed.put(id, resource);
                    }
                });
                return listed;
            }

            @Override
            public Map<ResourceLocation, List<Resource>> listResourceStacks(String path,
                    Predicate<ResourceLocation> filter) {
                Map<ResourceLocation, List<Resource>> listed = new LinkedHashMap<>();
                listResources(path, filter).forEach((id, resource) -> listed.put(id, List.of(resource)));
                return listed;
            }

            @Override
            public Stream<PackResources> listPacks() {
                return Stream.empty();
            }

            @Override
            public Optional<Resource> getResource(ResourceLocation location) {
                return Optional.ofNullable(resources.get(location));
            }
        };
    }

    private static Resource resource(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new Resource(null, () -> new ByteArrayInputStream(bytes));
    }
}
