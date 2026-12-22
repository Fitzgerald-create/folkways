package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.internal.ColonyData;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.plan.internal.PlanningFixture;
import io.github.izakyl.folkways.core.plan.internal.Shown;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.runtime.ColonyLabor;
import io.github.izakyl.folkways.core.schedule.api.ScheduleGate;
import io.github.izakyl.folkways.core.schedule.api.ScheduleKind;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.travel.internal.ColonyWays;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Urge;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.internal.BodyRunner;
import io.github.izakyl.folkways.core.world.api.Reach;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.leisure.LeisureContent;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import io.github.izakyl.folkways.vanilla.person.PersonContent;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import io.github.izakyl.folkways.vanilla.person.walk.Walking;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W81: after work, a resident on a schedule walks to a public leisure venue the colony already holds and stays
 * there with the existing leisure activities. A venue it cannot reach, one too far to walk, one with no time
 * left in the slot and one whose chunk is not loaded all leave it strolling where it stands; nothing is forced
 * and nothing is moved for it, and an ordinary visit takes nothing from anyone.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class LeisureVenueGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(LeisureVenueGameTests.class);
    }

    // Acceptance: a reachable venue is the destination, the resident walks there and stays, and nothing is moved
    // for it.
    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 600)
    public static void aReachableVenueIsTheDestinationAndTheResidentWalksThereAndStays(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        // The walk runs on after this method returns, so the fixture is released when the test ends.
        Cleanup.on(helper, stage::close);
        ColonyZone zoo = stage.venue(stage.home.offset(8, 0, 0), LeisureContent.ZOO);
        ResidentEntity actor = stage.resident(stage.home);
        long day = stage.level.getDayTime();
        stage.level.setDayTime(14400);
        try {
            Urge urge = stage.leisure.urge(stage.who(actor), stage.view, true).orElseThrow();
            Node visit = urge.take().get();
            BlockPos at = visit.spec().site().cell();
            helper.assertTrue(stage.inVenue(zoo, at),
                "the venue the colony holds is the destination: " + at);
            helper.assertTrue(stage.level.getBlockState(at.below()).is(Blocks.STONE),
                "the resident stands on the venue floor once it is there");
            helper.assertValueEqual(actor.blockPosition(), stage.home,
                "choosing a venue moves nobody: the resident still stands where it was");

            BodyRunner runner = stage.runner(actor);
            stage.offer(runner, actor, urge, visit);
            // A real walk is planned on the colony's ways, and nothing surveys them unless a test does.
            helper.onEachTick(() -> {
                ColonyWays.advance(stage.data(), stage.level);
                stage.labor.tick(runner, stage.level, actor);
            });
            double before = stage.living.mood(actor.getUUID()).leisure;
            helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(stage.atVenue(zoo, actor),
                    "the resident walks into the venue: at " + actor.position()
                        + " block " + actor.blockPosition() + " target " + at
                        + " stage " + runner.executionStage() + " standing " + runner.standing()))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(stage.atVenue(zoo, actor),
                        "and stays there for the visit: at " + actor.position());
                    helper.assertTrue(stage.living.mood(actor.getUUID()).leisure > before,
                        "the existing leisure activity moves the resident's own Mood.leisure");
                })
                .thenExecute(() -> stage.level.setDayTime(day))
                .thenSucceed();
        } catch (RuntimeException | AssertionError failure) {
            stage.level.setDayTime(day);
            throw failure;
        }
    }

    // Acceptance: an unreachable venue leaves the resident strolling nearby; nothing is forced or teleported.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void anUnreachableVenueLeavesTheResidentStrollingNearby(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            ColonyZone walled = stage.venue(stage.home.offset(8, 0, 0), LeisureContent.TEA_HOUSE);
            stage.wallAround(walled);
            ResidentEntity actor = stage.resident(stage.home);
            clocked(stage.level, 14400, () -> {
                Node visit = stage.leisure.urge(stage.who(actor), stage.view, true).orElseThrow().take().get();
                helper.assertFalse(stage.inVenue(walled, visit.spec().site().cell()),
                    "a venue with no way in is not the destination");
                helper.assertTrue(stage.near(visit.spec().site().cell()),
                    "the resident strolls where it stands instead: " + visit.spec().site().cell());
                helper.assertValueEqual(actor.blockPosition(), stage.home, "and nobody moved it");
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: a venue too far to walk to leaves the resident strolling nearby.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aVenueBeyondWalkingDistanceLeavesTheResidentStrollingNearby(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            // Straight up over this test's own footprint: beyond walking reach without placing a platform in a
            // neighbouring structure, where it would cover another test's ground.
            BlockPos far = stage.home.offset(-1, 80, 0);
            stage.floor(far.offset(-1, -1, -1), far.offset(1, -1, 1));
            ColonyZone distant = stage.venue(far, LeisureContent.AQUARIUM);
            helper.assertTrue(stage.level.isLoaded(far), "the far venue is loaded, so distance is what turns it down");
            ResidentEntity actor = stage.resident(stage.home);
            clocked(stage.level, 14400, () -> {
                Node visit = stage.leisure.urge(stage.who(actor), stage.view, true).orElseThrow().take().get();
                helper.assertFalse(stage.inVenue(distant, visit.spec().site().cell()),
                    "a venue beyond walking distance is not the destination");
                helper.assertTrue(stage.near(visit.spec().site().cell()),
                    "the resident strolls where it stands instead: " + visit.spec().site().cell());
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: a venue whose chunk is not loaded leaves the resident strolling nearby.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aVenueInAnUnloadedChunkLeavesTheResidentStrollingNearby(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            BlockPos far = stage.home.offset(400, 0, 0);
            ColonyZone distant = stage.venue(far, LeisureContent.THEATRE);
            helper.assertFalse(stage.level.isLoaded(far), "the far venue's chunk really is not loaded");
            ResidentEntity actor = stage.resident(stage.home);
            clocked(stage.level, 14400, () -> {
                Node visit = stage.leisure.urge(stage.who(actor), stage.view, true).orElseThrow().take().get();
                helper.assertFalse(stage.inVenue(distant, visit.spec().site().cell()),
                    "a venue in an unloaded chunk is not the destination");
                helper.assertTrue(stage.near(visit.spec().site().cell()),
                    "the resident strolls where it stands instead: " + visit.spec().site().cell());
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: with no time left in the slot to walk and stay, the resident strolls nearby.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aVenueWithNoTimeLeftInTheSlotLeavesTheResidentStrollingNearby(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            ColonyZone tavern = stage.venue(stage.home.offset(8, 0, 0), LeisureContent.PUBLIC_TAVERN);
            ResidentEntity actor = stage.resident(stage.home);
            // The last twenty ticks of the leisure slot leave no time for a walk and a stay.
            clocked(stage.level, 14400 + 2380, () -> {
                helper.assertValueEqual(ScheduleGate.now(stage.colony, stage.level, actor.resident()).orElseThrow(),
                    ScheduleKind.LEISURE, "it is still the leisure slot");
                Node visit = stage.leisure.urge(stage.who(actor), stage.view, true).orElseThrow().take().get();
                helper.assertFalse(stage.inVenue(tavern, visit.spec().site().cell()),
                    "a venue that cannot be reached and stayed in before the slot ends is not the destination");
                helper.assertTrue(stage.near(visit.spec().site().cell()),
                    "the resident strolls where it stands instead: " + visit.spec().site().cell());
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: an ordinary visit consumes nothing at all.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void anOrdinaryVisitConsumesNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            ColonyZone bathhouse = stage.venue(stage.home.offset(8, 0, 0), LeisureContent.BATHHOUSE);
            ResidentEntity actor = stage.resident(stage.home);
            actor.pack().setItem(0, new ItemStack(Items.BREAD, 5));
            List<ItemStack> pack = stage.pack(actor);
            int entities = stage.entities();
            clocked(stage.level, 14400, () -> {
                Worker who = stage.who(actor);
                Node visit = stage.leisure.urge(who, stage.view, true).orElseThrow().take().get();
                helper.assertTrue(visit.spec().needs().isEmpty() && visit.spec().gives().isEmpty()
                        && visit.spec().leaves().isEmpty() && visit.spec().tools().isEmpty(),
                    "a visit declares no goods, no tools and no product");
                BlockPos at = visit.spec().site().cell();
                helper.assertTrue(stage.inVenue(bathhouse, at), "the visit is to the venue");
                actor.moveTo(at.getX() + 0.5D, at.getY(), at.getZ() + 0.5D, 0.0F, 0.0F);
                for (int tick = 0; tick < 100; tick++) {
                    helper.assertTrue(((Workload.Continuous) visit.spec().workload()).holds(stage.level, who),
                        "the visit goes on");
                }
                helper.assertTrue(stage.samePack(actor, pack),
                    "the resident's pack is untouched: it was " + pack + " and is " + stage.pack(actor));
                helper.assertValueEqual(stage.entities(), entities, "a visit creates no entity");
                helper.assertTrue(stage.level.getBlockState(at).isAir()
                        && stage.level.getBlockState(at.below()).is(Blocks.STONE),
                    "a visit changes no block");
                visit.ended(stage.level, Ending.DROPPED);
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: a work slot with no suitable work falls back to leisure and goes to a reachable venue, and the
    // slot stays a work slot.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aWorkSlotWithNoWorkGoesToAReachableVenue(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            ColonyZone fairground = stage.venue(stage.home.offset(8, 0, 0), LeisureContent.FAIRGROUND);
            ResidentEntity actor = stage.resident(stage.home);
            clocked(stage.level, 0, () -> {
                helper.assertValueEqual(ScheduleGate.now(stage.colony, stage.level, actor.resident()).orElseThrow(),
                    ScheduleKind.WORK, "06:00 is a work slot");
                Urge fallback = stage.leisure.urge(stage.who(actor), stage.view, true).orElseThrow();
                helper.assertValueEqual(fallback.priority(), Urge.Priority.IDLE,
                    "the fallback ranks below work, so work wins as soon as there is some");
                Node visit = fallback.take().get();
                helper.assertTrue(stage.inVenue(fairground, visit.spec().site().cell()),
                    "the fallback walks to the venue the colony holds");
                helper.assertValueEqual(ScheduleGate.now(stage.colony, stage.level, actor.resident()).orElseThrow(),
                    ScheduleKind.WORK, "the fallback does not rewrite the slot");
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: with no venue at all, leisure is exactly what it was.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void withoutAVenueLeisureBehavesAsBefore(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            ResidentEntity actor = stage.resident(stage.home);
            clocked(stage.level, 14400, () -> {
                Worker who = stage.who(actor);
                Node stroll = stage.leisure.urge(who, stage.view, true).orElseThrow().take().get();
                BlockPos at = stroll.spec().site().cell();
                helper.assertTrue(stage.near(at), "with no venue the resident strolls where it stands: " + at);
                double before = stage.living.mood(actor.getUUID()).leisure;
                for (int tick = 0; tick < 100; tick++) {
                    helper.assertTrue(((Workload.Continuous) stroll.spec().workload()).holds(stage.level, who),
                        "the existing activity goes on");
                }
                helper.assertTrue(stage.living.mood(actor.getUUID()).leisure > before,
                    "and the resident's own Mood.leisure still moves");
                stroll.ended(stage.level, Ending.DROPPED);
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: residents spread over the venues the colony holds; one resident per venue at a time.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void oneResidentPerVenueAtATime(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            ColonyZone zoo = stage.venue(stage.home.offset(8, 0, 0), LeisureContent.ZOO);
            ResidentEntity first = stage.resident(stage.home);
            // A stroll picks a cell up to six blocks from wherever the resident stands, and near() reads that
            // against home: standing three off let a legitimate stroll land eight away and fail by chance.
            ResidentEntity second = stage.resident(stage.home.offset(0, 0, 1));
            clocked(stage.level, 14400, () -> {
                Node visit = stage.leisure.urge(stage.who(first), stage.view, true).orElseThrow().take().get();
                helper.assertTrue(stage.inVenue(zoo, visit.spec().site().cell()),
                    "the first resident takes the venue");
                Node stroll = stage.leisure.urge(stage.who(second), stage.view, true).orElseThrow().take().get();
                helper.assertFalse(stage.inVenue(zoo, stroll.spec().site().cell()),
                    "the second resident does not pile into the same venue");
                helper.assertTrue(stage.near(stroll.spec().site().cell()),
                    "it strolls where it stands instead: " + stroll.spec().site().cell());
                visit.ended(stage.level, Ending.DROPPED);
                Node freed = stage.leisure.urge(stage.who(second), stage.view, true).orElseThrow().take().get();
                helper.assertTrue(stage.near(freed.spec().site().cell()),
                    "the second resident is not chosen again while its own stroll is still on");
                freed.ended(stage.level, Ending.DROPPED);
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance (W80 gap): a slot boundary ends a venue visit that was under way, and nothing it was holding
    // is lost: the pack and the queued work stand as they were. A visit takes no seat and draws no stock, so
    // there is nothing of that kind for the boundary to lose.
    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aSlotBoundaryEndsAVenueVisitAndKeepsEverythingConserved(GameTestHelper helper) {
        Stage stage = new Stage(helper);
        try {
            ColonyZone restaurant = stage.venue(stage.home.offset(8, 0, 0), LeisureContent.RESTAURANT);
            ResidentEntity actor = stage.resident(stage.home);
            actor.pack().setItem(0, new ItemStack(Items.BREAD, 3));
            List<ItemStack> pack = stage.pack(actor);
            BodyRunner runner = stage.runner(actor);
            Node job = stage.job(actor, runner);
            clocked(stage.level, 14400, () -> {
                Urge urge = stage.living.urges(stage.who(actor), stage.view).stream()
                    .filter(offered -> offered.id().equals(Leisure.URGE)).findFirst().orElseThrow();
                Node visit = urge.take().get();
                helper.assertTrue(stage.inVenue(restaurant, visit.spec().site().cell()),
                    "the resident sets out for the venue");
                stage.offer(runner, actor, urge, visit);
                for (int tick = 0; tick < 20; tick++) {
                    ColonyWays.advance(stage.data(), stage.level);
                    stage.labor.tick(runner, stage.level, actor);
                }
                helper.assertTrue(runner.ownBusiness(), "the visit is the resident's own business while it runs");

                // The clock crosses into the sleep block: the boundary ends whatever was running.
                stage.level.setDayTime(16800);
                stage.interrupt(actor, runner);
                helper.assertTrue(runner.holding().isEmpty(), "the slot boundary ends the visit");
                helper.assertValueEqual(actor.leisureMotion(), "", "and the resident stops showing its activity");
                helper.assertTrue(stage.samePack(actor, pack),
                    "nothing left the pack: it was " + pack + " and is " + stage.pack(actor));
                helper.assertTrue(stage.labor.onTheGraph(job.id()),
                    "the work the resident had queued still stands on the plan");
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // The clock is moved and restored inside one synchronous call, so no other fixture sees it.
    private static void clocked(ServerLevel level, long dayTime, Runnable body) {
        long day = level.getDayTime();
        level.setDayTime(dayTime);
        try {
            body.run();
        } finally {
            level.setDayTime(day);
        }
    }

    /** A colony with a walkable floor, a resident or two and a public venue or two. */
    private static final class Stage implements AutoCloseable {
        final GameTestHelper helper;
        final ServerLevel level;
        final Colony colony;
        final ColonyFront front;
        final LivingPresence living;
        final Leisure leisure;
        final ColonyView view;
        final BlockPos home;
        final List<ResidentEntity> actors = new ArrayList<>();
        ColonyLabor labor;
        ColonyData data;
        final List<BodyRunner> runners = new ArrayList<>();

        Stage(GameTestHelper helper) {
            this.helper = helper;
            level = helper.getLevel();
            colony = Colonies.mint(level.getServer());
            front = ColonyFront.of(colony);
            living = colony.service(LivingContent.ID, LivingPresence.class).orElseGet(() -> new LivingPresence(colony));
            leisure = new Leisure(colony, living);
            view = colony.view(level);
            home = helper.absolutePos(new BlockPos(2, 3, 2));
            floor(home.offset(-6, -1, -6), home.offset(20, -1, 8));
        }

        void floor(BlockPos from, BlockPos to) {
            for (BlockPos at : BlockPos.betweenClosed(from, to)) {
                level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(at.above(2), Blocks.AIR.defaultBlockState());
            }
        }

        ColonyZone venue(BlockPos center, ResourceLocation family) {
            Set<BlockPos> cells = new LinkedHashSet<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    cells.add(center.offset(dx, 0, dz));
                }
            }
            return front.addZone(level, family, cells, ColonySettings.empty())
                .orElseThrow(() -> new IllegalStateException("the venue zone could not be held"));
        }

        /** Seals a venue in behind a wall three blocks high, one cell outside every cell it holds. */
        void wallAround(ColonyZone zone) {
            int minX = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxZ = Integer.MIN_VALUE;
            int floor = 0;
            for (BlockPos cell : zone.cells()) {
                minX = Math.min(minX, cell.getX());
                maxX = Math.max(maxX, cell.getX());
                minZ = Math.min(minZ, cell.getZ());
                maxZ = Math.max(maxZ, cell.getZ());
                floor = cell.getY();
            }
            for (int x = minX - 1; x <= maxX + 1; x++) {
                for (int z = minZ - 1; z <= maxZ + 1; z++) {
                    if (x != minX - 1 && x != maxX + 1 && z != minZ - 1 && z != maxZ + 1) {
                        continue;
                    }
                    for (int y = floor; y <= floor + 2; y++) {
                        level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState());
                    }
                }
            }
        }

        ResidentEntity resident(BlockPos at) {
            ResidentEntity person = PersonBody.RESIDENT.get().create(level);
            person.moveTo(at.getX() + 0.5D, at.getY(), at.getZ() + 0.5D, 0.0F, 0.0F);
            // A body that has not landed yet has no path to anywhere, and the live navigation answers nothing
            // for it; the walking fixtures stand their bodies on the floor the same way.
            person.setOnGround(true);
            level.addFreshEntity(person);
            Walking.INSTANCE.fit(person);
            colony.hold(PersonContent.ID, Claimed.Entity.of(person))
                .orElseThrow(() -> new IllegalStateException("the resident could not be enrolled"));
            person.joinColony(colony.id());
            actors.add(person);
            return person;
        }

        Worker who(ResidentEntity actor) {
            return TestWorker.of(actor).effects(Effects.NONE);
        }

        /** Takes up a node of the resident's own, as the labour does: readied, then offered. */
        void offer(BodyRunner runner, ResidentEntity actor, Urge urge, Node node) {
            helper.assertTrue(labor.execution().personal().ready(node, level), "the visit is ready");
            runner.offer(level, actor, urge, node);
        }

        /** The colony's own record, which both its ways and its labour are kept against. */
        ColonyData data() {
            if (data == null) {
                data = ColonyData.find(level.getServer(), colony.id()).orElseThrow();
            }
            return data;
        }

        BodyRunner runner(ResidentEntity actor) {
            if (labor == null) {
                labor = new ColonyLabor(data(), level.dimension());
            }
            BodyRunner runner = new BodyRunner(actor.getUUID(), labor.execution());
            runners.add(runner);
            return runner;
        }

        /** A piece of colony work on the resident's route, which a boundary must not lose. */
        Node job(ResidentEntity actor, BodyRunner runner) {
            Node job = new Node() {
                private final NodeSpec spec = NodeSpec.of(UUID.randomUUID(), LivingContent.ID, WorkSite.on(actor),
                    Stances.WHEREVER, Workload.Once.of(1000)).done();

                @Override
                public NodeSpec spec() {
                    return spec;
                }

                @Override
                public Outcome commit(ServerLevel level, Worker worker) {
                    return Outcome.done();
                }
            };
            PlanningFixture.apply(labor, level, List.of(), Shown.delta(job));
            runner.follow(List.of(job.id()));
            return job;
        }

        void interrupt(ResidentEntity actor, BodyRunner runner) {
            try {
                var method = ColonyLabor.class.getDeclaredMethod("interrupt", ServerLevel.class, ColonyView.class,
                    Body.class, BodyRunner.class);
                method.setAccessible(true);
                method.invoke(labor, level, view, actor, runner);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("could not interrupt the runner", failure);
            }
        }

        /** Whether the body stands where the engine counts as standing in the venue: within reach of one of its cells. */
        boolean atVenue(ColonyZone zone, ResidentEntity actor) {
            return zone.cells().stream().anyMatch(cell -> Reach.standingAt(actor.position(), cell));
        }
        boolean inVenue(ColonyZone zone, BlockPos at) {
            return zone.cells().contains(at) || zone.cells().contains(at.below());
        }

        /** Within the radius the existing local stroll picks from. */
        boolean near(BlockPos at) {
            return Math.abs(at.getX() - home.getX()) <= 7 && Math.abs(at.getZ() - home.getZ()) <= 7
                && Math.abs(at.getY() - home.getY()) <= 2;
        }

        List<ItemStack> pack(ResidentEntity actor) {
            List<ItemStack> pack = new ArrayList<>();
            for (int slot = 0; slot < actor.pack().getContainerSize(); slot++) {
                pack.add(actor.pack().getItem(slot).copy());
            }
            return pack;
        }

        /** Whether the pack still holds what a snapshot took, by what each slot holds rather than by identity. */
        boolean samePack(ResidentEntity actor, List<ItemStack> before) {
            if (actor.pack().getContainerSize() != before.size()) {
                return false;
            }
            for (int slot = 0; slot < before.size(); slot++) {
                if (!ItemStack.matches(before.get(slot), actor.pack().getItem(slot))) {
                    return false;
                }
            }
            return true;
        }

        int entities() {
            int total = 0;
            for (net.minecraft.world.entity.Entity ignored : level.getAllEntities()) {
                total++;
            }
            return total;
        }

        @Override
        public void close() {
            for (BodyRunner runner : runners) {
                runner.abandon();
            }
            if (labor != null) {
                labor.close();
            }
            for (ResidentEntity actor : actors) {
                actor.discard();
            }
            leisure.clear();
            ColonyFront.forget(colony.id());
            colony.raze();
        }
    }
}
