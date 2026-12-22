package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.internal.ColonyData;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.inventory.internal.InventoryObservations;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.runtime.ColonyLabor;
import io.github.izakyl.folkways.core.schedule.api.ScheduleGate;
import io.github.izakyl.folkways.core.schedule.api.ScheduleKind;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.travel.internal.ColonyWays;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Urge;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.internal.BodyRunner;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.leisure.LeisureContent;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import io.github.izakyl.folkways.vanilla.person.PersonContent;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import io.github.izakyl.folkways.vanilla.person.walk.Walking;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W82: eating is a leisure activity, and every meal spends stock that already exists. A resident whose day is
 * scheduled walks to a dining venue the colony already holds and eats what that venue's own storage containers
 * really hold; nothing has to be set out on its tables, a venue whose storage holds nothing edible feeds nobody,
 * an ordinary visit takes nothing, the night and an emergency meal never set out for one, and nothing is
 * restocked, ordered or created.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class DiningVenueGameTests {

    // A venue table with a real inventory of its own, kept apart from the furniture other suites register.
    // It stays empty in every test here: a venue meal takes its food from the venue's storage, never from a display.
    static final Map<WorldPos, Container> DISPLAYS = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        DiningTables.register(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "test_venue_table"),
            new DiningTables.Table() {
                public boolean matches(ServerLevel level, BlockPos at) {
                    return level.getBlockState(at).is(Blocks.COPPER_BLOCK) && DISPLAYS.containsKey(WorldPos.of(level, at));
                }
                public Container inventory(ServerLevel level, BlockPos at) { return DISPLAYS.get(WorldPos.of(level, at)); }
            });
        event.register(DiningVenueGameTests.class);
    }

    // Acceptance: a recognised venue with stock is where the resident eats, and its stock really goes down.
    @GameTest(batch = "dining_venue", template = "sight_range", timeoutTicks = 1200)
    public static void aRecognisedVenueWithStockIsWhereTheResidentEatsAndItsStockIsSpent(GameTestHelper helper) {
        // The venue stands a short walk away, as the existing leisure venue walk already proves one can be.
        // The walk runs on after this method returns, so Stage.open already registered the release with Cleanup.
        Stage stage = Stage.open(helper, 10, 8);
        stage.venue(LeisureContent.RESTAURANT);
        stage.stock(1);
        stage.observe();
        long day = stage.level.getDayTime();
        stage.level.setDayTime(14400);
        try {
            helper.assertValueEqual(ScheduleGate.now(stage.colony, stage.level, stage.actor.resident()).orElseThrow(),
                ScheduleKind.LEISURE, "it is the leisure slot");
            Urge urge = eating(stage).orElseThrow();
            Node meal = urge.take().get();
            helper.assertValueEqual(meal.spec().site().cell(), stage.table,
                "the venue the colony holds is where the meal is");
            helper.assertValueEqual(meal.spec().doing(), LivingContent.DINING_EATING,
                "and it is the existing eating action, not a new kind of meal");
            helper.assertValueEqual(stage.actor.blockPosition(), stage.home,
                "choosing a venue moves nobody: the resident still stands where it was");

            BodyRunner runner = stage.runner();
            stage.offer(runner, urge, meal);
            long[] arrived = {-1L};
            // A real walk is planned on the colony's ways, and nothing surveys them unless a test does.
            helper.onEachTick(() -> {
                ColonyWays.advance(stage.data(), stage.level);
                stage.labor.tick(runner, stage.level, stage.actor);
                if (arrived[0] < 0 && stage.actor.blockPosition().distSqr(stage.table) <= 16) {
                    arrived[0] = stage.level.getGameTime();
                }
            });
            helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(arrived[0] > 0,
                    "the resident walks to the venue: at " + stage.actor.blockPosition()
                        + " stage " + runner.executionStage() + " standing " + runner.standing()
                        + " meal " + meal.planned(stage.level) + " stock " + stage.stock))
                .thenExecute(() -> settle(stage, meal))
                .thenSucceed();
        } finally {
            // Nothing after the choice reads the clock, and the day belongs to every other test in the batch
            // as well, so it is handed back before the walk begins.
            stage.level.setDayTime(day);
        }
    }

    // Acceptance: a recognised venue with nothing on its table cannot feed anyone, and the resident eats what it
    // carries instead.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void aRecognisedVenueWithoutStockCannotFeedTheResidentAndThePackIsSpentInstead(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 10, 24)) {
            stage.venue(LeisureContent.TEA_HOUSE);
            stage.actor.pack().setItem(0, new ItemStack(Items.BREAD, 2));
            stage.observe();
            clocked(stage.level, 14400, () -> {
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.SPARE, false).isEmpty(),
                    "a venue with nothing on its table offers no meal at all");
                Node meal = eating(stage).orElseThrow().take().get();
                helper.assertTrue(meal instanceof EatAction, "the resident eats what it carries instead");
                helper.assertTrue(meal.commit(stage.level, stage.worker) instanceof Outcome.Done,
                    "the carried ration can be eaten");
                helper.assertValueEqual(stage.actor.pack().getItem(0).getCount(), 1,
                    "one carried ration is spent");
                helper.assertTrue(stage.stock.isEmpty(), "the venue's storage is still empty: nothing was created");
                helper.assertValueEqual(stage.living.foodLevelOf(stage.actor.getUUID()).orElseThrow(), 15,
                    "and the ration nourishes");
            });
        }
        helper.succeed();
    }

    // Acceptance: with no stock anywhere the resident eats nothing.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void withoutAnyStockAtAllTheResidentEatsNothing(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 10, 24)) {
            stage.venue(LeisureContent.PUBLIC_TAVERN);
            stage.observe();
            clocked(stage.level, 14400, () -> {
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.SPARE, false).isEmpty(),
                    "an empty venue table offers no meal");
                helper.assertTrue(eating(stage).isEmpty(),
                    "and with nothing to carry the resident is offered no meal at all");
                helper.assertTrue(stage.stock.isEmpty(), "no food appears in the venue's storage");
                helper.assertValueEqual(stage.living.foodLevelOf(stage.actor.getUUID()).orElseThrow(), 10,
                    "the belly is unchanged");
            });
        }
        helper.succeed();
    }

    // Acceptance: an ordinary visit to a dining venue consumes nothing.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void anOrdinaryVisitToADiningVenueConsumesNothing(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 20, 24)) {
            stage.venue(LeisureContent.RESTAURANT);
            stage.stock(3);
            stage.observe();
            clocked(stage.level, 14400, () -> {
                helper.assertTrue(eating(stage).isEmpty(), "a full belly asks for no meal");
                Urge visit = stage.living.urges(stage.worker, stage.view).stream()
                    .filter(offered -> offered.id().equals(Leisure.URGE)).findFirst().orElseThrow();
                Node node = visit.take().get();
                helper.assertTrue(stage.inVenue(node.spec().site().cell()),
                    "the resident visits the dining venue as any other: " + node.spec().site().cell());
                helper.assertTrue(node.spec().needs().isEmpty() && node.spec().gives().isEmpty()
                        && node.spec().leaves().isEmpty() && node.spec().tools().isEmpty(),
                    "an ordinary visit declares no goods, no tools and no product");
                for (int tick = 0; tick < 100; tick++) {
                    helper.assertTrue(((Workload.Continuous) node.spec().workload()).holds(stage.level, stage.worker),
                        "the visit goes on");
                }
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 3,
                    "an ordinary visit takes nothing from the venue's storage");
                node.ended(stage.level, Ending.DROPPED);
            });
        }
        helper.succeed();
    }

    // Acceptance: the night sends nobody to a venue, and an ordinary hunger does not break it at all.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void theNightSendsNoResidentToAVenue(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 10, 24)) {
            stage.venue(LeisureContent.RESTAURANT);
            stage.stock(1);
            stage.observe();
            clocked(stage.level, 16800, () -> {
                helper.assertValueEqual(ScheduleGate.now(stage.colony, stage.level, stage.actor.resident()).orElseThrow(),
                    ScheduleKind.SLEEP, "it is the sleep block");
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.SPARE, false).isEmpty(),
                    "the night offers no venue meal");
                helper.assertTrue(eating(stage).isEmpty(),
                    "and an ordinary hunger does not break the night");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1, "the venue's storage is untouched");
            });
        }
        helper.succeed();
    }

    // Acceptance: the emergency valve still eats, still spends stock, and never sets out early for a venue.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void anEmergencyMealInTheNightEatsWhatTheResidentCarriesAndNoVenue(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 2, 24)) {
            stage.venue(LeisureContent.PUBLIC_TAVERN);
            stage.stock(1);
            stage.actor.pack().setItem(0, new ItemStack(Items.BREAD, 2));
            stage.observe();
            clocked(stage.level, 16800, () -> {
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.NOW, true).isEmpty(),
                    "an emergency meal never sets out for a venue");
                Node meal = eating(stage).orElseThrow().take().get();
                helper.assertTrue(meal instanceof EatAction, "it eats what is at hand");
                helper.assertTrue(meal.commit(stage.level, stage.worker) instanceof Outcome.Done,
                    "the emergency ration is eaten");
                helper.assertValueEqual(stage.actor.pack().getItem(0).getCount(), 1,
                    "and it is spent from the pack");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1, "the venue's storage is untouched");
            });
        }
        helper.succeed();
    }

    // Acceptance: in a work slot the meal waits behind work, and only the fallback may use a venue.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void aWorkSlotOffersTheVenueMealOnlyAsAFallback(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 10, 24)) {
            stage.venue(LeisureContent.RESTAURANT);
            stage.stock(1);
            stage.observe();
            clocked(stage.level, 0, () -> {
                helper.assertValueEqual(ScheduleGate.now(stage.colony, stage.level, stage.actor.resident()).orElseThrow(),
                    ScheduleKind.WORK, "06:00 is a work slot");
                Urge fallback = eating(stage).orElseThrow();
                helper.assertValueEqual(fallback.priority(), Urge.Priority.IDLE,
                    "the meal ranks below work, so ready work wins");
                Node meal = fallback.take().get();
                helper.assertValueEqual(meal.spec().site().cell(), stage.table,
                    "with no work left the fallback may eat at the venue");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1,
                    "choosing it spends nothing yet");
                meal.ended(stage.level, Ending.DROPPED);
            });
        }
        helper.succeed();
    }

    // Acceptance: an emergency in a work slot eats at hand and never turns into a trip to a venue.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void anEmergencyInAWorkSlotEatsAtHandAndNoVenue(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 2, 24)) {
            stage.venue(LeisureContent.RESTAURANT);
            stage.stock(1);
            stage.actor.pack().setItem(0, new ItemStack(Items.BREAD, 2));
            stage.observe();
            clocked(stage.level, 0, () -> {
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.NOW, true).isEmpty(),
                    "an emergency meal never sets out for a venue");
                Node meal = eating(stage).orElseThrow().take().get();
                helper.assertTrue(meal instanceof EatAction, "it eats what it carries");
                helper.assertTrue(meal.commit(stage.level, stage.worker) instanceof Outcome.Done,
                    "the emergency ration is eaten");
                helper.assertValueEqual(stage.actor.pack().getItem(0).getCount(), 1, "and it is spent");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1, "the venue's storage is untouched");
            });
        }
        helper.succeed();
    }

    // Acceptance: a venue beyond walking distance is not a destination.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void aVenueBeyondWalkingDistanceIsNotChosen(GameTestHelper helper) {
        // Far enough to be out of walking distance, and still inside this test's own ground: a fixture that
        // reaches past its own plot would write over the next test's blocks.
        try (Stage stage = Stage.open(helper, 10, 56)) {
            stage.venue(LeisureContent.RESTAURANT);
            stage.stock(1);
            stage.actor.pack().setItem(0, new ItemStack(Items.BREAD, 2));
            stage.observe();
            clocked(stage.level, 14400, () -> {
                helper.assertTrue(stage.level.isLoaded(stage.table),
                    "the far venue is loaded, so distance is what turns it down");
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.SPARE, false).isEmpty(),
                    "a venue beyond walking distance offers no meal");
                Node meal = eating(stage).orElseThrow().take().get();
                helper.assertTrue(meal instanceof EatAction, "the resident eats what it carries");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1, "the far venue's storage is untouched");
            });
        }
        helper.succeed();
    }

    // Acceptance: a venue that cannot be reached and eaten in before the slot ends is not a destination.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void aVenueWithNoTimeLeftInTheSlotIsNotChosen(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 10, 24)) {
            stage.venue(LeisureContent.TEA_HOUSE);
            stage.stock(1);
            stage.actor.pack().setItem(0, new ItemStack(Items.BREAD, 2));
            stage.observe();
            // The last twenty ticks of the leisure slot leave no time for a walk and a meal.
            clocked(stage.level, 14400 + 2380, () -> {
                helper.assertValueEqual(ScheduleGate.now(stage.colony, stage.level, stage.actor.resident()).orElseThrow(),
                    ScheduleKind.LEISURE, "it is still the leisure slot");
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.SPARE, false).isEmpty(),
                    "a venue that cannot be reached and eaten in before the slot ends offers no meal");
                Node meal = eating(stage).orElseThrow().take().get();
                helper.assertTrue(meal instanceof EatAction, "the resident eats what it carries instead");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1, "the venue's storage is untouched");
            });
        }
        helper.succeed();
    }

    // Acceptance: a venue with no way in is not a destination.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void anUnreachableVenueIsNotChosen(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 10, 24)) {
            stage.venue(LeisureContent.RESTAURANT);
            stage.wallAround();
            stage.stock(1);
            stage.actor.pack().setItem(0, new ItemStack(Items.BREAD, 2));
            stage.observe();
            clocked(stage.level, 14400, () -> {
                helper.assertTrue(stage.dining.urge(stage.worker, stage.view, Urge.SPARE, false).isEmpty(),
                    "a venue with no way in offers no meal");
                Node meal = eating(stage).orElseThrow().take().get();
                helper.assertTrue(meal instanceof EatAction, "the resident eats what it carries");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1, "the sealed venue's storage is untouched");
            });
        }
        helper.succeed();
    }

    // Acceptance: a slot boundary ends a venue meal, and the serving it had reserved stays on the table.
    @GameTest(batch = "dining_venue", template = "sight_range", timeoutTicks = 600)
    public static void aSlotBoundaryEndsAVenueMealAndKeepsItsServing(GameTestHelper helper) {
        Stage stage = Stage.open(helper, 10, 24);
        try {
            stage.venue(LeisureContent.RESTAURANT);
            stage.stock(1);
            stage.observe();
            BodyRunner runner = stage.runner();
            clocked(stage.level, 14400, () -> {
                Urge urge = eating(stage).orElseThrow();
                Node meal = urge.take().get();
                helper.assertValueEqual(meal.spec().site().cell(), stage.table, "the resident sets out for the venue");
                stage.offer(runner, urge, meal);
                for (int tick = 0; tick < 20; tick++) {
                    ColonyWays.advance(stage.data(), stage.level);
                    stage.labor.tick(runner, stage.level, stage.actor);
                }
                helper.assertTrue(runner.ownBusiness(), "the meal is the resident's own business while it runs");

                // The clock crosses into the sleep block: the boundary ends whatever was running.
                stage.level.setDayTime(16800);
                stage.interrupt(runner);
                helper.assertTrue(runner.holding().isEmpty(), "the slot boundary ends the meal");
                helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1,
                    "the serving it had reserved stays in the venue's storage");
                helper.assertValueEqual(stage.living.foodLevelOf(stage.actor.getUUID()).orElseThrow(), 10,
                    "and no nourishment is granted");
            });
        } finally {
            stage.close();
        }
        helper.succeed();
    }

    // Acceptance: eating comes first, a venue table is never restocked, and the rest of the slot stays leisure.
    @GameTest(batch = "dining_venue", template = "sight_range")
    public static void aVenueMealIsNeverRestockedAndLeavesTheSlotForLeisure(GameTestHelper helper) {
        try (Stage stage = Stage.open(helper, 10, 24)) {
            stage.venue(LeisureContent.RESTAURANT);
            stage.stock(1);
            stage.observe();
            clocked(stage.level, 14400, () -> {
                List<Urge> before = stage.living.urges(stage.worker, stage.view);
                helper.assertValueEqual(before.getFirst().id(), LivingPresence.EAT,
                    "eating comes before any other leisure");
                Node meal = before.getFirst().take().get();
                helper.assertTrue(meal.commit(stage.level, stage.worker) instanceof Outcome.Done,
                    "the venue meal completes");
                helper.assertTrue(stage.stock.isEmpty(), "the venue's own storage is spent");
                stage.observe();
                helper.assertTrue(stage.dining.goals(stage.view).stream()
                        .flatMap(grown -> grown.nodes().stream())
                        .noneMatch(node -> node.spec().focus()
                            .filter(at -> at.equals(stage.table) || at.equals(stage.pantry)).isPresent()),
                    "a venue is never restocked: no order, no cook and no waiter");
                List<Urge> after = stage.living.urges(stage.worker, stage.view);
                helper.assertTrue(after.stream().noneMatch(offered -> offered.id().equals(LivingPresence.EAT)),
                    "with nothing left to eat the resident is offered no second meal");
                helper.assertTrue(after.stream().anyMatch(offered -> offered.id().equals(Leisure.URGE)),
                    "and the rest of the slot is still leisure");
            });
        }
        helper.succeed();
    }

    /** The resident's own eating urge, as the living rules offer it in this slot. */
    private static Optional<Urge> eating(Stage stage) {
        return stage.living.urges(stage.worker, stage.view).stream()
            .filter(offered -> offered.id().equals(LivingPresence.EAT)).findFirst();
    }

    /**
     * Settles at the venue the very meal the resident set out with. The day is shared with every other test in
     * the batch, so nothing here asks the living rules what is on offer again: the meal in hand is the meal it
     * walks with, and settlement trusts arrival exactly as a table meal already does.
     */
    private static void settle(Stage stage, Node meal) {
        GameTestHelper helper = stage.helper;
        try {
            helper.assertValueEqual(stage.stock.getItem(0).getCount(), 1,
                "walking to a venue eats nothing on the way");
            helper.assertValueEqual(meal.spec().site().cell(), stage.table,
                "the meal it set out with is still the venue's own");
            helper.assertTrue(meal.commit(stage.level, stage.worker) instanceof Outcome.Done,
                "and the resident finishes it at the venue");
            helper.assertTrue(stage.stock.isEmpty(), "the venue's own storage really is spent");
            helper.assertTrue(stage.display.isEmpty(), "and nothing was ever taken from a table display");
            helper.assertValueEqual(stage.living.foodLevelOf(stage.actor.getUUID()).orElseThrow(), 15,
                "the meal really nourishes the resident");
            helper.assertTrue(stage.living.mood(stage.actor.getUUID()).since(Mood.Kind.DINED) >= 0,
                "the existing dining mood is kept");
            helper.assertTrue(stage.actor.blockPosition().distSqr(stage.table) <= 16,
                "the resident ate at the venue itself: " + stage.actor.blockPosition());
        } catch (GameTestAssertException assertion) {
            throw assertion;
        } catch (RuntimeException | AssertionError failure) {
            // A sequence step may only fail an assertion: anything else takes the whole test server down.
            helper.assertTrue(false, "the venue meal could not be settled at the venue: " + failure);
        }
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

    /** A colony with a walkable floor, a dining venue with a table of its own and one resident with a known belly. */
    private static final class Stage implements AutoCloseable {
        final GameTestHelper helper;
        final ServerLevel level;
        final Colony colony;
        final ColonyFront front;
        final LivingPresence seeded;
        final LivingPresence living;
        final Dining dining;
        final ColonyView view;
        final BlockPos home;
        final BlockPos table;
        final BlockPos chair;
        final BlockPos pantry;
        final Container display;
        final Container stock;
        final ResidentEntity actor;
        final TestWorker worker;
        final List<BodyRunner> runners = new ArrayList<>();
        // Every block this fixture writes, with what stood there before it: a fixture that shares one level with
        // the rest of its batch can only leave the level as it found it by remembering what it changed.
        private final Map<BlockPos, BlockState> placed = new LinkedHashMap<>();
        private boolean closed;
        ColonyZone venue;
        ColonyLabor labor;
        ColonyData data;

        private Stage(GameTestHelper helper, int foodLevel, int reach) {
            this.helper = helper;
            level = helper.getLevel();
            colony = Colonies.mint(level.getServer());
            front = ColonyFront.of(colony);
            // The furthest block this fixture writes is reach + 3 in x and -4 in z from here, so it starts at z = 8
            // to keep every one of them inside the 96 x 64 x 32 sight_range structure the runner owns and clears.
            home = helper.absolutePos(new BlockPos(2, 3, 8));
            table = home.offset(reach, 0, 0);
            chair = table.south();
            // The venue's own storage, inside its zone and beside its table: where a venue meal takes its food from.
            pantry = table.offset(-1, 0, -1);
            floor(home.offset(-2, -1, -2), home.offset(2, -1, 2));
            floor(table.offset(-2, -1, -2), table.offset(3, -1, 3));
            if (reach > 4 && reach <= 48) {
                floor(home.offset(2, -1, -2), table.offset(-2, -1, 3));
            }
            put(table, Blocks.COPPER_BLOCK.defaultBlockState());
            put(chair, Blocks.OAK_STAIRS.defaultBlockState());
            put(pantry, Blocks.CHEST.defaultBlockState());
            display = new SimpleContainer(2);
            DISPLAYS.put(WorldPos.of(level, table), display);
            stock = Containers.at(level, pantry)
                .orElseThrow(() -> new IllegalStateException("the venue's storage could not be placed"));
            actor = PersonBody.RESIDENT.get().create(level);
            actor.moveTo(home.getX() + 0.5D, home.getY(), home.getZ() + 0.5D, 0.0F, 0.0F);
            // A body that has not landed yet has no path to anywhere, and the live navigation answers nothing for it.
            actor.setOnGround(true);
            level.addFreshEntity(actor);
            Walking.INSTANCE.fit(actor);
            colony.hold(PersonContent.ID, Claimed.Entity.of(actor))
                .orElseThrow(() -> new IllegalStateException("the resident could not be enrolled"));
            actor.joinColony(colony.id());
            seeded = new LivingPresence(colony);
            colony.keep(LivingContent.ID, Writer.of(seeded.save()).blob("pets",
                    Writer.of().longValue("next_attempt", -1L).uuids("pets", List.of()).tag()).children("hunger",
                    List.of(actor.getUUID()), id -> Writer.of().uuid("resident", id).integer("FoodLevel", foodLevel)
                    .decimal("Saturation", 0).decimal("Exhaustion", 0).tag()).tag());
            living = new LivingPresence(colony);
            dining = new Dining(colony, living, new java.util.Random(0xD1A1A6L));
            view = colony.view(level);
            worker = TestWorker.of(actor).effects(Effects.NONE);
        }

        /** Writes a block, remembering what stood there so {@link #close()} can hand it back. */
        private void put(BlockPos at, BlockState state) {
            BlockPos cell = at.immutable();
            placed.putIfAbsent(cell, level.getBlockState(cell));
            level.setBlockAndUpdate(cell, state);
        }

        void floor(BlockPos from, BlockPos to) {
            for (BlockPos at : BlockPos.betweenClosed(from, to)) {
                put(at, Blocks.STONE.defaultBlockState());
                put(at.above(), Blocks.AIR.defaultBlockState());
                put(at.above(2), Blocks.AIR.defaultBlockState());
            }
        }

        /** Holds the venue's own table and chair as a public facility of that family. */
        ColonyZone venue(ResourceLocation family) {
            Set<BlockPos> cells = new LinkedHashSet<>(List.of(table, chair, pantry));
            venue = front.addZone(level, family, cells, ColonySettings.empty())
                .orElseThrow(() -> new IllegalStateException("the venue zone could not be held"));
            return venue;
        }

        /** Seals the venue in behind a wall three blocks high, three cells outside every cell it holds. */
        void wallAround() {
            int minX = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxZ = Integer.MIN_VALUE;
            int floor = 0;
            for (BlockPos cell : venue.cells()) {
                minX = Math.min(minX, cell.getX());
                maxX = Math.max(maxX, cell.getX());
                minZ = Math.min(minZ, cell.getZ());
                maxZ = Math.max(maxZ, cell.getZ());
                floor = cell.getY();
            }
            for (int x = minX - 3; x <= maxX + 3; x++) {
                for (int z = minZ - 3; z <= maxZ + 3; z++) {
                    if (x != minX - 3 && x != maxX + 3 && z != minZ - 3 && z != maxZ + 3) {
                        continue;
                    }
                    for (int y = floor; y <= floor + 2; y++) {
                        put(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState());
                    }
                }
            }
        }

        /** Whether a cell belongs to the venue the colony holds. */
        boolean inVenue(BlockPos at) {
            return venue.cells().contains(at) || venue.cells().contains(at.below());
        }

        /** Makes the venue table's own stock and the resident's own pack visible to the colony. */
        void observe() {
            dining.refresh(level.getServer());
            InventoryObservations.publish(data(), level, Map.of(actor.getUUID(), actor), 10000);
        }

        /** Puts this many rations in the venue's own storage, which is where a venue meal takes its food from. */
        void stock(int count) {
            stock.setItem(0, new ItemStack(Items.BREAD, count));
            stock.setChanged();
        }

        /** Takes up a node of the resident's own, as the labour does: readied, then offered. */
        void offer(BodyRunner runner, Urge urge, Node node) {
            helper.assertTrue(labor.execution().personal().ready(node, level), "the meal is ready");
            runner.offer(level, actor, urge, node);
        }

        /** The colony's own record, which both its ways and its labour are kept against. */
        ColonyData data() {
            if (data == null) {
                data = ColonyData.find(level.getServer(), colony.id()).orElseThrow();
            }
            return data;
        }

        BodyRunner runner() {
            if (labor == null) {
                labor = new ColonyLabor(data(), level.dimension());
            }
            BodyRunner runner = new BodyRunner(actor.getUUID(), labor.execution());
            runners.add(runner);
            return runner;
        }

        void interrupt(BodyRunner runner) {
            try {
                var method = ColonyLabor.class.getDeclaredMethod("interrupt", ServerLevel.class, ColonyView.class,
                    Body.class, BodyRunner.class);
                method.setAccessible(true);
                method.invoke(labor, level, view, actor, runner);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("could not interrupt the runner", failure);
            }
        }

        /**
         * Opens the fixture and takes the level back when the test ends, passed or failed. A fixture that writes
         * blocks is never built any other way: the batch it runs in shares one level with every other test in it.
         */
        static Stage open(GameTestHelper helper, int foodLevel, int reach) {
            Stage stage = new Stage(helper, foodLevel, reach);
            Cleanup.on(helper, stage::close);
            return stage;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            for (BodyRunner runner : runners) {
                runner.abandon();
            }
            if (labor != null) {
                labor.close();
            }
            dining.clear();
            // Both presences registered this colony's rooms with the view from above, which answers for every
            // colony in the level and not for this one alone. Razing the colony never tells them, so they are
            // closed here: what they still hold would otherwise be read by every later test in the batch.
            seeded.closed(Closing.RAZED);
            living.closed(Closing.RAZED);
            DISPLAYS.remove(WorldPos.of(level, table));
            actor.discard();
            ColonyFront.forget(colony.id());
            colony.raze();
            // Nothing this fixture placed is left behind for another test in the level to trip over.
            placed.forEach((at, was) -> level.setBlockAndUpdate(at, was));
            placed.clear();
        }
    }
}
