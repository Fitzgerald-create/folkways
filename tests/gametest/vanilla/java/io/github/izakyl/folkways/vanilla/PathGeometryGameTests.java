package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.Blueprint;
import io.github.izakyl.folkways.core.build.BlueprintBuildOrder;
import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Commissions;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.build.draft.Chosen;
import io.github.izakyl.folkways.core.build.draft.Commission;
import io.github.izakyl.folkways.core.build.draft.DraftSite;
import io.github.izakyl.folkways.core.build.draft.Drawn;
import io.github.izakyl.folkways.core.build.draft.Hint;
import io.github.izakyl.folkways.core.build.draft.Pattern;
import io.github.izakyl.folkways.core.build.draft.Patterns;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.api.Enrollment;
import io.github.izakyl.folkways.core.front.api.PathGeometryView;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.api.operation.Commissioning;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.PathEdits;
import io.github.izakyl.folkways.core.front.engine.net.EditPathPacket;
import io.github.izakyl.folkways.core.front.engine.net.UpdatePathGeometryPacket;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.resident.api.Resident;
import io.github.izakyl.folkways.core.testing.AsyncWait;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.travel.internal.Faring;
import io.github.izakyl.folkways.core.travel.internal.graph.Roamer;
import io.github.izakyl.folkways.core.travel.internal.graph.Roaming;
import io.github.izakyl.folkways.core.travel.internal.graph.WayGraph;
import io.github.izakyl.folkways.core.travel.internal.graph.WayGraphDebug;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.person.walk.Walking;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Rounded path geometry: shared sampling, the node edit flow and the unchanged old road and way networks. */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class PathGeometryGameTests {

    private static final ResourceLocation OWNER = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID,
        "path_geometry_test");
    private static final ResourceLocation PATH = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID,
        "path_geometry_path");
    private static final ResourceLocation ROAD = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "road");

    @SubscribeEvent
    public static void enroll(Registering event) {
        event.enrollment(OWNER, new Enrollment(List.of(new Delegation(PATH, new Shape.Path(64)))));
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PathGeometryGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 600)
    public static void roundedRoadBandFollowsSharedPreviewSampling(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        ground(level, base, -6, 20, -6, 20);
        List<BlockPos> points = List.of(base, base.east(12), base.east(12).south(12));
        List<Double> radii = List.of(0.0D, 6.0D, 0.0D);
        Pattern pattern = Patterns.find(ROAD).orElseThrow();
        Drawn.Ready rounded = drawRoad(helper, pattern, new Hint.Path(points, radii), 3);
        Set<Long> roundedBand = band(rounded);
        PathGeometryView geometry = PathGeometryView.of(points, radii);
        List<Vec3> centreline = geometry.centreline();
        helper.assertTrue(centreline.size() > 3, "the rounded corner is sampled into an arc");
        for (Vec3 point : centreline) {
            BlockPos cell = BlockPos.containing(point.x, point.y, point.z);
            helper.assertTrue(roundedBand.contains(xz(cell)), "preview ribbon cell lies in the road band at " + cell);
        }
        helper.assertFalse(roundedBand.contains(xz(points.get(1))),
            "the sharp corner is cut away from the rounded road band");
        // The pattern reads the same samples the client preview uses, relative to its own anchor.
        BlockPos anchor = points.getFirst();
        List<BlockPos> relative = points.stream().map(point -> point.subtract(anchor)).toList();
        var server = new DraftSite.PathLine(relative, radii).centreline();
        helper.assertValueEqual(server.size(), centreline.size(), "Starlark reads every shared sample");
        for (int at = 0; at < centreline.size(); at++) {
            Vec3 shared = centreline.get(at);
            DraftSite.PathPoint point = server.get(at);
            helper.assertTrue(Math.abs(point.starlarkX().toDouble() + anchor.getX() - shared.x) < 1.0E-9D
                && point.starlarkY().toInt("y") + anchor.getY() == (int) Math.round(shared.y)
                && Math.abs(point.starlarkZ().toDouble() + anchor.getZ() - shared.z) < 1.0E-9D,
                "the pattern and the preview sample the same point at " + at);
        }
        // A path with no radii, or a legacy hint saved before radii existed, keeps its exact sharp shape.
        Drawn.Ready sharp = drawRoad(helper, pattern, new Hint.Path(points), 3);
        Set<Long> sharpBand = band(sharp);
        helper.assertTrue(sharpBand.contains(xz(points.get(1))), "the sharp path keeps its corner cell");
        Hint loaded = Hint.load(new Hint.Path(points).save()).orElseThrow();
        Drawn.Ready legacy = drawRoad(helper, pattern, loaded, 3);
        helper.assertTrue(band(legacy).equals(sharpBand), "a saved path without radii draws as before");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 900)
    public static void savedPathEditMarksStandingRoadForRebuildWithoutLayingIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        ground(level, base, -6, 20, -6, 20);
        List<BlockPos> points = List.of(base, base.east(12), base.east(12).south(12));
        Colony colony = Colonies.mint(level.getServer());
        Map<BlockPos, BlockState> before = snapshot(level, base, -6, 20, -6, 20, 4);
        try {
            var path = ColonyFront.of(colony).addPath(level, PATH, points, ColonySettings.empty()).orElseThrow();
            Pattern pattern = Patterns.find(ROAD).orElseThrow();
            CompletableFuture<Void> check = Commissions.commission(level, colony, ROAD,
                new Hint.Path(points).save(), Chosen.defaults(pattern.knobs()).save(), Direction.NORTH,
                "path geometry test", Optional.empty(), "tester").thenAccept(said -> {
                    helper.assertTrue(said.filed(), "road order filed: " + said.message());
                    var orders = Commissioning.source().orElseThrow().orders(colony);
                    helper.assertValueEqual(orders.size(), 1, "one road order stands");
                    UUID orderId = orders.getFirst().id();
                    PathEdits.Result result = PathEdits.apply(level, colony, path.id(), points,
                        List.of(0.0D, 3.0D, 0.0D));
                    helper.assertTrue(result.applied(), "the node edit is taken");
                    helper.assertValueEqual(result.roadsMarked(), 1, "the standing road is marked for rebuild");
                    helper.assertTrue(BuildPresence.markedForRebuild(colony, orderId),
                        "the road order waits for rebuilding");
                    helper.assertValueEqual(ColonyFront.of(colony).path(path.id()).orElseThrow().geometry().radius(1),
                        3.0D, "the saved path keeps the new corner radius");
                    helper.assertValueEqual(Commissioning.source().orElseThrow().orders(colony).size(), 1,
                        "the edit files no new order");
                    helper.assertValueEqual(Buildings.all(colony).size(), 0, "the edit builds nothing");
                    helper.assertTrue(snapshot(level, base, -6, 20, -6, 20, 4).equals(before),
                        "the edit lays no block and never silently repaves");
                    PathEdits.Result same = PathEdits.apply(level, colony, path.id(), points,
                        List.of(0.0D, 3.0D, 0.0D));
                    helper.assertTrue(same.applied() && same.roadsMarked() == 0,
                        "an unchanged edit marks nothing again");
                });
            AsyncWait.succeedWhen(helper, check, () -> { }, () -> {
                ColonyFront.forget(colony.id());
                colony.raze();
            });
        } catch (RuntimeException failure) {
            ColonyFront.forget(colony.id());
            colony.raze();
            throw failure;
        }
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void geometryEditMarksFinishedRoadForRebuildWithoutTouchingBlocks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        ground(level, base, -6, 24, -6, 24);
        List<BlockPos> points = List.of(base, base.east(12), base.east(12).south(12));
        Colony colony = Colonies.mint(level.getServer());
        Cleanup.on(helper, () -> {
            ColonyFront.forget(colony.id());
            colony.raze();
        });
        var path = ColonyFront.of(colony).addPath(level, PATH, points, ColonySettings.empty()).orElseThrow();
        Pattern pattern = Patterns.find(ROAD).orElseThrow();
        CompletableFuture<Commissions.Said> filed = Commissions.commission(level, colony, ROAD,
            new Hint.Path(points).save(), Chosen.defaults(pattern.knobs()).save(), Direction.NORTH,
            "finished road test", Optional.empty(), "tester");
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, filed::isDone, "road order filed"))
            .thenExecute(() -> {
                helper.assertTrue(filed.join().filed(), "road order filed: " + filed.join().message());
                var orders = Commissioning.source().orElseThrow().orders(colony);
                helper.assertValueEqual(orders.size(), 1, "one road order stands");
                layBlueprint(level, colony, orders.getFirst().id());
            })
            .thenWaitUntil(AsyncWait.until(helper, () -> Buildings.all(colony).size() == 1, "road built"))
            .thenExecute(() -> {
                var road = Buildings.all(colony).getFirst();
                helper.assertTrue(road.source().endsWith(":road"), "the built record is a road: " + road.source());
                Map<BlockPos, BlockState> before = snapshot(level, base, -6, 24, -6, 24, 4);
                PathEdits.Result result = PathEdits.apply(level, colony, path.id(), points,
                    List.of(0.0D, 3.0D, 0.0D));
                helper.assertTrue(result.applied(), "the node edit is taken");
                helper.assertValueEqual(result.roadsMarked(), 1, "the finished road is marked for rebuild");
                helper.assertTrue(BuildPresence.markedForRebuild(colony, road.id()),
                    "the finished road waits for rebuilding");
                helper.assertValueEqual(Buildings.all(colony).size(), 1, "the finished road stays recorded");
                helper.assertTrue(Buildings.all(colony).getFirst().id().equals(road.id()),
                    "the finished road keeps its record");
                helper.assertTrue(snapshot(level, base, -6, 24, -6, 24, 4).equals(before),
                    "the edit leaves every block as it was built");
                Operating operating = Operations.find(colony, road.id()).orElseThrow();
                helper.assertTrue(operating.kind().equals(BuildContent.ID),
                    "the marked road is listed by the colony book");
                List<Line> lines = operating.facility().lines(level, Map.of());
                helper.assertTrue(!lines.isEmpty() && lines.getFirst() instanceof Line.Text text
                    && text.component().getContents() instanceof TranslatableContents marked
                    && marked.getKey().equals("folkways.build.rebuild_marked"),
                    "the marked road shows the rebuild marker: " + lines);
                helper.assertTrue(Operations.shown(colony).stream().anyMatch(listed -> listed.id().equals(road.id())),
                    "the marked road appears in the colony book");
                PathEdits.Result same = PathEdits.apply(level, colony, path.id(), points,
                    List.of(0.0D, 3.0D, 0.0D));
                helper.assertTrue(same.applied() && same.roadsMarked() == 0,
                    "an unchanged edit marks nothing again");
            })
            .thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void nodeEditLeavesPublishedWayGraphDebugWaypointsUnchanged(GameTestHelper helper) {
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 26; z++) {
                helper.setBlock(x, 1, z, Blocks.STONE);
            }
        }
        Mob body = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        ServerLevel level = helper.getLevel();
        var kind = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "resident");
        var roamers = List.of(new Roamer(kind, Walking.INSTANCE, body));
        var resident = new Resident(body.getUUID(), kind);
        WorldPos from = WorldPos.of(level, helper.absolutePos(new BlockPos(1, 2, 1)));
        WorldPos to = WorldPos.of(level, helper.absolutePos(new BlockPos(1, 2, 25)));
        Roaming roaming = new Roaming(level);
        Faring reached = roaming.answered(ways -> ways.journey(resident, from, Set.of(to)),
            roamers, List.of(), level.getGameTime());
        helper.assertTrue(reached instanceof Faring.Yes, "the walkable floor builds a usable graph");
        WayGraph graph = (WayGraph) roaming.ways();
        Vec3 centre = Vec3.atBottomCenterOf(from.cell());
        WayGraphDebug.Snapshot snapshot = WayGraphDebug.read(level, graph, centre);
        helper.assertTrue(snapshot.points().size() >= 2 && !snapshot.edges().isEmpty(),
            "published ways contain points and links");
        Colony colony = Colonies.mint(level.getServer());
        try {
            List<BlockPos> points = List.of(helper.absolutePos(new BlockPos(0, 2, 1)),
                helper.absolutePos(new BlockPos(2, 2, 1)), helper.absolutePos(new BlockPos(2, 2, 25)));
            var path = ColonyFront.of(colony).addPath(level, PATH, points, ColonySettings.empty()).orElseThrow();
            PathEdits.Result result = PathEdits.apply(level, colony, path.id(), points,
                List.of(0.0D, 0.75D, 0.0D));
            helper.assertTrue(result.applied(), "the node edit is taken");
            helper.assertTrue(PathGeometryView.of(points, List.of(0.0D, 0.75D, 0.0D)).centreline().size() > 3,
                "the saved path is now rounded");
            helper.assertTrue(WayGraphDebug.read(level, graph, centre).equals(snapshot),
                "node editing leaves every published waypoint and link unchanged");
            helper.assertTrue(roaming.ways() == graph, "node editing does not rebuild published ways");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
            body.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 600)
    public static void geometryPacketsPreserveRadiiAndSharedSampling(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> points = List.of(helper.absolutePos(new BlockPos(1, 2, 1)),
            helper.absolutePos(new BlockPos(5, 2, 1)), helper.absolutePos(new BlockPos(5, 2, 5)));
        List<Double> radii = List.of(0.0D, 2.25D, 0.0D);
        UUID colonyId = UUID.randomUUID();
        UUID pathId = UUID.randomUUID();
        var update = new UpdatePathGeometryPacket(colonyId, pathId, points, radii);
        var edit = new EditPathPacket(colonyId, pathId, points, radii);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            UpdatePathGeometryPacket.STREAM_CODEC.encode(buffer, update);
            UpdatePathGeometryPacket decodedUpdate = UpdatePathGeometryPacket.STREAM_CODEC.decode(buffer);
            helper.assertTrue(decodedUpdate.equals(update) && !buffer.isReadable(),
                "the node edit packet keeps its colony, path, points and radii");
            EditPathPacket.STREAM_CODEC.encode(buffer, edit);
            EditPathPacket decodedEdit = EditPathPacket.STREAM_CODEC.decode(buffer);
            helper.assertTrue(decodedEdit.equals(edit) && !buffer.isReadable(),
                "the editor opening packet keeps the saved geometry");
            PathGeometryView view = PathGeometryView.of(decodedEdit.points(), decodedEdit.radii());
            helper.assertTrue(view.centreline().equals(RouteGeometry.sample(points, radii)),
                "client preview sampling agrees with server pattern sampling");
        } finally {
            buffer.release();
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 5000)
    public static void districtRoadPaintStillPrintsRoadAndKeepsResidentRoute(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 12, 3);
        Cleanup.on(helper, fixture::close);
        Walking.INSTANCE.fit(fixture.resident);
        fixture.resident.setOnGround(true);
        var destination = fixture.origin.east(11);
        var before = fixture.resident.getNavigation().createPath(destination, 0);
        helper.assertTrue(before != null && before.canReach(), "unpaved route is reachable");
        fixture.road(12, false);
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> fixture.hasOrder(":road"), "road order"))
            .thenExecute(() -> {
                var planned = fixture.resident.getNavigation().createPath(destination, 0);
                helper.assertTrue(planned != null && planned.canReach() && planned.sameAs(before),
                    "district planning leaves the resident's route unchanged");
                fixture.complete(fixture.orders().getFirst());
            })
            .thenWaitUntil(AsyncWait.until(helper, () -> fixture.buildingCount(":road") == 1, "road built"))
            .thenExecute(() -> {
                for (int x = 0; x < 12; x++) {
                    helper.assertTrue(fixture.level.getBlockState(fixture.origin.east(x).below())
                        .is(io.github.izakyl.folkways.core.resident.api.Gait.FAST_WALK),
                        "district paint still prints a paved road at x=" + x);
                }
            }).thenSucceed();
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

    private static Drawn.Ready drawRoad(GameTestHelper helper, Pattern pattern, Hint hint, int width) {
        var drawn = pattern.drawOn(new Commission(hint, settings(pattern, width), pattern.capture(helper.getLevel(),
            hint), Direction.NORTH, 42L));
        helper.assertTrue(drawn instanceof Drawn.Ready, "road drawn: " + drawn);
        return (Drawn.Ready) drawn;
    }

    private static io.github.izakyl.folkways.core.front.api.Settings settings(Pattern pattern, int width) {
        Chosen defaults = Chosen.defaults(pattern.knobs());
        return new io.github.izakyl.folkways.core.front.api.Settings() {
            @Override
            public boolean flag(String key) {
                return key.equals("lights") ? false : defaults.flag(key);
            }

            @Override
            public int count(String key) {
                return key.equals("width") ? width : defaults.count(key);
            }

            @Override
            public ResourceLocation choice(String key) {
                return defaults.choice(key);
            }

            @Override
            public Optional<ItemSpec> items(String key) {
                return defaults.items(key);
            }
        };
    }

    private static Set<Long> band(Drawn.Ready ready) {
        Set<Long> cells = new HashSet<>();
        for (var cell : ready.draft().cells()) {
            String role = cell.source().role();
            if (!role.equals("surface") && !role.equals("edge")) {
                continue;
            }
            BlockPos at = ready.corner().offset(cell.offset());
            cells.add(xz(at));
        }
        return cells;
    }

    private static long xz(BlockPos pos) {
        return new BlockPos(pos.getX(), 0, pos.getZ()).asLong();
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
}
