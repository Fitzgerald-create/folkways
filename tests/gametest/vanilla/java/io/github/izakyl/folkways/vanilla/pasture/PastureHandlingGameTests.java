package io.github.izakyl.folkways.vanilla.pasture;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.facility.api.DefinedFacilities;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.handling.api.HandlingRefusal;
import io.github.izakyl.folkways.core.handling.api.PenCheck;
import io.github.izakyl.folkways.core.handling.api.PenFunction;
import io.github.izakyl.folkways.core.handling.api.PenRef;
import io.github.izakyl.folkways.core.handling.api.PenRequirement;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Recourse;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class PastureHandlingGameTests {

    private static final ResourceLocation COW = ResourceLocation.withDefaultNamespace("cow");

    private static final ResourceLocation SHEEP = ResourceLocation.withDefaultNamespace("sheep");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PastureHandlingGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void targetPenChecksRefuseWrongSpeciesFullUnreachableAndAccept(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        try {
            fixture.flatFloor();
            fixture.wallAround(1, 2, 4, 5);
            ZoneInfo full = fixture.zone("full", cells(helper, 1, 2, 1, 2), COW, 1, false);
            ZoneInfo sheep = fixture.zone("sheep", cells(helper, 4, 5, 1, 2), SHEEP, 4, false);
            ZoneInfo unreachable = fixture.zone("walled", cells(helper, 1, 2, 4, 5), COW, 4, false);
            ZoneInfo good = fixture.zone("good", cells(helper, 4, 5, 4, 5), COW, 2, false);
            fixture.occupant(full, 1.5D, 1.5D, false);
            Cow mover = fixture.cow(6.5D, 6.5D, false);
            FrontView front = Fronts.of(fixture.colony);
            ServerLevel level = fixture.level;

            PenRequirement cow = PenRequirement.of(COW, PenFunction.ORDINARY);
            BlockPos moverFeet = WalkRoutes.feet(mover);
            Set<BlockPos> goodGoals = PastureTargeting.feetCells(level, good.zone(), good.parcel());
            helper.assertTrue(Enclosure.standable(level, moverFeet), "mover feet standable at " + moverFeet
                + " below=" + level.getBlockState(moverFeet.below()) + " at=" + level.getBlockState(moverFeet));
            helper.assertTrue(WalkRoutes.traversable(level, moverFeet, true), "mover feet traversable at " + moverFeet);
            helper.assertTrue(!goodGoals.isEmpty(), "good pen has feet goals: " + good);
            helper.assertTrue(WalkRoutes.find(level, moverFeet, goodGoals, true).isPresent(),
                "route from " + moverFeet + " to " + goodGoals);
            helper.assertValueEqual(PastureTargeting.check(level, front, mover, full.ref(), cow),
                new PenCheck.Refused(HandlingRefusal.PEN_FULL), "a pen at its capacity refuses another animal");
            helper.assertValueEqual(PastureTargeting.check(level, front, mover, sheep.ref(), cow),
                new PenCheck.Refused(HandlingRefusal.SPECIES_NOT_ALLOWED),
                "a pen keeping sheep refuses a cow");
            helper.assertValueEqual(PastureTargeting.check(level, front, mover, unreachable.ref(), cow),
                new PenCheck.Refused(HandlingRefusal.UNREACHABLE),
                "a walled pen without a way in is unreachable");
            helper.assertValueEqual(PastureTargeting.check(level, front, mover, good.ref(), cow),
                new PenCheck.Accepted(good.ref()), "a reachable cow pen with room accepts the cow");
            helper.assertValueEqual(PastureTargeting.check(level, front, mover,
                    new PenRef(good.ref().zone(), good.ref().parcel(), ParcelRoles.SHELTER), cow),
                new PenCheck.Refused(HandlingRefusal.NOT_A_PEN), "a non-pen role is not a target pen");

            boolean moveTarget = fixture.presence.elements().stream()
                .anyMatch(element -> element instanceof Card.Element.Target target
                    && target.routine().equals("move_animal") && target.pick() == Card.Pick.ENTITY);
            helper.assertTrue(moveTarget, "the pasture card offers an animal pick for moving it here");

            ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "handler"));
            List<DefinedFacilities.Problem> problems = fixture.presence.act(fixture.held(good),
                player, "move_animal", Map.of("target", new Value.Text(mover.getUUID().toString())))
                .orElseThrow(() -> new AssertionError("move_animal is a routine of the pasture card"));
            helper.assertTrue(problems.isEmpty(), "picking an animal to move is accepted: " + problems);
            helper.assertTrue(fixture.cardShows(good, "folkways_vanilla.pasture.handling.pending"),
                "the card shows the pending move");

            PasturePresence reloaded = new PasturePresence(fixture.colony);
            List<Node> chain = chainFor(reloaded, fixture.view(), mover.getUUID());
            helper.assertTrue(!chain.isEmpty(), "the manual order survives a reload");
            AnimalMoveNode first = (AnimalMoveNode) chain.getFirst();
            helper.assertTrue(first.task.manual, "the reloaded order is the manual one");
            helper.assertTrue(first.task.target.equals(good.ref()), "the manual order keeps its chosen pen");
            mover.discard();
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 600)
    public static void babyCowIsCarriedThroughAGateWithoutTeleport(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        try {
            fixture.flatFloor();
            BlockPos gate = fixture.gateWall();
            BlockPos source = fixture.ground(2, 2);
            ZoneInfo target = fixture.zone("target", cells(helper, 5, 7, 1, 3), COW, 4, false);
            Cow baby = fixture.cowAt(source, true);
            fixture.workerAt(2.5D, 4.5D);
            ServerPlayer player = FakePlayerFactory.get(fixture.level, new GameProfile(UUID.randomUUID(), "mover"));
            fixture.presence.act(fixture.held(target), player, "move_animal",
                Map.of("target", new Value.Text(baby.getUUID().toString()))).orElseThrow();
            List<Node> chain = chainFor(fixture.presence, fixture.view(), baby.getUUID());
            helper.assertValueEqual(chain.size(), 4, "a baby is carried: approach, carry, move and release");
            helper.assertTrue(chain.get(1) instanceof CarryAnimalNode, "the second node picks the baby up");
            helper.assertTrue(chain.get(2) instanceof MoveToPenNode, "the third node carries it to the pen");

            boolean[] opened = {false};
            boolean[] carried = {false};
            boolean[] through = {false};
            Vec3[] last = {baby.position()};
            double[] maxStep = {0.0D};
            fixture.track(helper, gate, baby, (AnimalMoveNode) chain.getFirst(), opened, carried, through, last,
                maxStep);

            tickChain(helper, fixture, chain, () -> {
                helper.assertTrue(PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level, target.ref(), baby),
                    "the baby ends inside the target pen parcel");
                helper.assertTrue(baby.getVehicle() == null, "the baby is set down at the end");
                helper.assertFalse(fixture.level.getBlockState(gate).getValue(FenceGateBlock.OPEN),
                    "the gate is closed after the move");
                helper.assertTrue(opened[0], "the gate was opened for the move");
                helper.assertTrue(carried[0], "the baby was really carried");
                helper.assertTrue(through[0], "the baby is carried while crossing the gate");
                helper.assertTrue(maxStep[0] <= 2.25D, "no tick moves the baby farther than a step: " + maxStep[0]);
            });
        } catch (RuntimeException | Error thrown) {
            fixture.close();
            throw thrown;
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 900)
    public static void nurseryAdultIsMovedOutByLeadThroughGate(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        try {
            fixture.flatFloor();
            BlockPos gate = fixture.gateWall();
            ZoneInfo nursery = fixture.zone("nursery", cells(helper, 1, 3, 1, 3), COW, 4, true);
            ZoneInfo ordinary = fixture.zone("ordinary", cells(helper, 5, 7, 1, 3), COW, 4, false);
            Cow adult = fixture.cowAt(fixture.ground(2, 2), false);
            fixture.workerAt(2.5D, 4.5D);
            fixture.presence.refresh(fixture.level.getServer());
            helper.assertTrue(PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level, nursery.ref(), adult),
                "the adult starts in the nursery pen");

            List<Node> chain = chainFor(fixture.presence, fixture.view(), adult.getUUID());
            helper.assertTrue(chain.getFirst() instanceof MoveOutOfNurseryNode,
                "an automatic nursery move starts by resolving an ordinary pen");
            helper.assertValueEqual(chain.size(), 5, "an adult is led: nursery, approach, gate, lead and release");
            helper.assertTrue(chain.get(2) instanceof OpenGateNode, "the gate node comes before leading");
            helper.assertTrue(chain.get(3) instanceof LeadAnimalNode, "the adult is led");

            boolean[] opened = {false};
            boolean[] carried = {false};
            boolean[] through = {false};
            Vec3[] last = {adult.position()};
            double[] maxStep = {0.0D};
            fixture.track(helper, gate, adult, (AnimalMoveNode) chain.getFirst(), opened, carried, through, last,
                maxStep);

            tickChain(helper, fixture, chain, () -> {
                AnimalMoveNode first = (AnimalMoveNode) chain.getFirst();
                helper.assertTrue(first.task.target != null, "moving out resolved a target pen");
                helper.assertTrue(first.task.target.equals(ordinary.ref()),
                    "the resolved target is the ordinary pen: " + first.task.target);
                helper.assertTrue(PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level,
                    ordinary.ref(), adult), "the adult ends inside the ordinary pen");
                helper.assertFalse(fixture.level.getBlockState(gate).getValue(FenceGateBlock.OPEN),
                    "the gate is closed after leading");
                helper.assertTrue(opened[0], "the gate was opened for the led animal");
                helper.assertTrue(!carried[0], "an adult is led, not carried");
                helper.assertTrue(!through[0], "the adult crosses the gate on its own feet");
                helper.assertTrue(maxStep[0] <= 2.25D, "no tick teleports the adult: " + maxStep[0]);
                helper.assertTrue(chainFor(new PasturePresence(fixture.colony), fixture.view(),
                    adult.getUUID()).isEmpty(), "the finished move leaves no order behind");
            });
        } catch (RuntimeException | Error thrown) {
            fixture.close();
            throw thrown;
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void failuresHangVisibleAndManualOrderBeatsAutomatic(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        try {
            fixture.flatFloor();
            ZoneInfo nursery = fixture.zone("nursery", cells(helper, 1, 3, 1, 3), COW, 4, true);
            ZoneInfo ordinary = fixture.zone("ordinary", cells(helper, 5, 7, 1, 3), COW, 4, false);
            ZoneInfo full = fixture.zone("full", cells(helper, 1, 2, 5, 6), COW, 1, false);
            ZoneInfo good = fixture.zone("good", cells(helper, 4, 5, 5, 6), COW, 4, false);

            Cow adult = fixture.cowAt(fixture.ground(2, 2), false);
            fixture.occupant(full, 1.5D, 5.5D, false);
            Cow mover = fixture.cow(5.5D, 2.5D, false);
            fixture.workerAt(2.5D, 4.5D);

            ServerPlayer player = FakePlayerFactory.get(fixture.level, new GameProfile(UUID.randomUUID(), "owner"));
            adult.setLeashedTo(player, true);
            fixture.presence.act(fixture.held(ordinary), player, "move_animal",
                Map.of("target", new Value.Text(adult.getUUID().toString()))).orElseThrow();
            List<Node> blocked = chainFor(fixture.presence, fixture.view(), adult.getUUID());
            AnimalMoveNode approach = (AnimalMoveNode) blocked.getFirst();
            helper.assertFalse(approach.holds(fixture.level, fixture.worker), "a player leash blocks the approach");
            helper.assertValueEqual(approach.task.phaseFailure, HandlingRefusal.PLAYER_HANDLING,
                "the refusal names player handling");
            Recourse recourse = approach.failing(fixture.level, HandlingRefusal.PLAYER_HANDLING);
            helper.assertTrue(recourse instanceof Recourse.Wait, "a blocked move waits and retries");
            helper.assertTrue(fixture.cardShows(ordinary, "folkways.refusal.handling.player_handling"),
                "the card shows why the move is waiting");
            helper.assertTrue(!chainFor(fixture.presence, fixture.view(), adult.getUUID()).isEmpty(),
                "the blocked move hangs on the plan");
            adult.dropLeash(true, false);
            Cow autoCow = fixture.cowAt(fixture.ground(3, 2), false);

            fixture.presence.act(fixture.held(full), player, "move_animal",
                Map.of("target", new Value.Text(mover.getUUID().toString()))).orElseThrow();
            List<Node> fullChain = chainFor(fixture.presence, fixture.view(), mover.getUUID());
            AnimalMoveNode fullApproach = (AnimalMoveNode) fullChain.getFirst();
            helper.assertFalse(fullApproach.holds(fixture.level, fixture.worker), "a full pen is refused");
            helper.assertValueEqual(fullApproach.task.phaseFailure, HandlingRefusal.PEN_FULL,
                "the refusal names a full pen");
            fullApproach.failing(fixture.level, HandlingRefusal.PEN_FULL);
            helper.assertTrue(fixture.cardShows(full, "folkways.refusal.handling.pen_full"),
                "the full pen card shows the waiting reason");
            helper.assertTrue(!chainFor(fixture.presence, fixture.view(), mover.getUUID()).isEmpty(),
                "the full pen move stays waiting");

            fixture.presence.refresh(fixture.level.getServer());
            List<Node> automatic = chainFor(fixture.presence, fixture.view(), autoCow.getUUID());
            helper.assertTrue(!automatic.isEmpty() && automatic.getFirst() instanceof MoveOutOfNurseryNode,
                "an adult in a nursery pen gets an automatic move-out");
            fixture.presence.act(fixture.held(ordinary), player, "move_animal",
                Map.of("target", new Value.Text(autoCow.getUUID().toString()))).orElseThrow();
            List<Node> manual = chainFor(fixture.presence, fixture.view(), autoCow.getUUID());
            helper.assertTrue(!manual.isEmpty() && manual.getFirst() instanceof ApproachAnimalNode,
                "the manual order replaces the automatic move-out");
            helper.assertTrue(((AnimalMoveNode) manual.getFirst()).task.manual, "the manual order is marked manual");
            helper.assertValueEqual(manual.stream().filter(node -> node instanceof MoveOutOfNurseryNode).count(),
                0L, "the manual order does not queue the automatic nursery step");
            helper.assertTrue(!chainFor(new PasturePresence(fixture.colony), fixture.view(),
                autoCow.getUUID()).isEmpty(), "the manual order is persisted");
            mover.discard();
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void nurseryCalfGrowthMultiplierIsConfigurableAndReloadable(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        Cleanup.on(helper, () -> {
            PastureNurseryConfig.reset();
            fixture.close();
        });
        try {
            fixture.flatFloor();
            ZoneInfo nursery = fixture.zone("nursery", cells(helper, 1, 3, 1, 3), COW, 4, true);
            ZoneInfo ordinary = fixture.zone("ordinary", cells(helper, 5, 7, 1, 3), COW, 4, false);
            helper.assertTrue(ParcelRoles.isNurseryPen(nursery.parcel()), "the nursery pen keeps its flag");
            helper.assertFalse(ParcelRoles.isNurseryPen(ordinary.parcel()),
                "an ordinary pen is not marked as a nursery");
            Cow calf = fixture.cowAt(fixture.ground(2, 2), true);
            Cow control = fixture.cowAt(fixture.ground(6, 2), true);
            calf.setNoAi(true);
            control.setNoAi(true);
            PastureNurseryConfig.reset();
            helper.assertTrue(helper.getLevel().getServer().getResourceManager()
                    .getResource(ResourceLocation.fromNamespaceAndPath("folkways_vanilla",
                        "folkways/pasture/config.json")).isPresent(),
                "the bundled pasture config resource is loaded");
            fixture.presence.refresh(helper.getLevel().getServer());
            helper.assertValueEqual(PastureNurseryConfig.growthMultiplier(), 1.5D,
                "the bundled data config sets the default growth multiplier");
            int[] started = {calf.getAge(), control.getAge()};
            int[] first = new int[2];
            helper.startSequence()
                .thenIdle(60)
                .thenExecute(() -> {
                    int calfDelta = calf.getAge() - started[0];
                    int controlDelta = control.getAge() - started[1];
                    helper.assertTrue(controlDelta >= 45 && controlDelta <= 75,
                        "the ordinary calf ages at vanilla pace: " + controlDelta);
                    int extra = calfDelta - controlDelta;
                    helper.assertTrue(extra >= 20 && extra <= 45,
                        "the nursery calf ages faster with the 1.5 multiplier: " + calfDelta + " vs "
                            + controlDelta);
                    first[0] = extra;
                    JsonObject json = JsonParser.parseString(
                        "{\"schema_version\":1,\"calf\":{\"growth_multiplier\":2.0,\"auto_move_adults\":true}}")
                        .getAsJsonObject();
                    PastureNurseryConfig.set(PastureNurseryConfig.parse(json));
                    helper.assertValueEqual(PastureNurseryConfig.growthMultiplier(), 2.0D,
                        "the parsed multiplier applies");
                    calf.setAge(-24000);
                    control.setAge(-24000);
                    started[0] = calf.getAge();
                    started[1] = control.getAge();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    int calfDelta = calf.getAge() - started[0];
                    int controlDelta = control.getAge() - started[1];
                    helper.assertTrue(controlDelta >= 30 && controlDelta <= 55,
                        "the ordinary calf ages at vanilla pace again: " + controlDelta);
                    int extra = calfDelta - controlDelta;
                    helper.assertTrue(extra >= 25 && extra <= 50,
                        "the reloaded 2.0 multiplier doubles the nursery calf's ageing: " + calfDelta + " vs "
                            + controlDelta);
                    helper.assertTrue(extra > first[0] + 5,
                        "a higher reloaded multiplier ages faster than 1.5: " + extra + " vs " + first[0]);
                    PastureNurseryConfig.reload(helper.getLevel().getServer().getResourceManager());
                    helper.assertValueEqual(PastureNurseryConfig.growthMultiplier(), 1.5D,
                        "a data-pack reload restores the bundled multiplier");
                    helper.assertTrue(PastureNurseryConfig.autoMoveAdults(),
                        "a data-pack reload restores automatic moves");
                })
                .thenSucceed();
        } catch (RuntimeException | Error thrown) {
            PastureNurseryConfig.reset();
            fixture.close();
            throw thrown;
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 150)
    public static void nurseryAutoMoveAdultsConfigCanDisableAutomaticOrders(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        Cleanup.on(helper, () -> {
            PastureNurseryConfig.reset();
            fixture.close();
        });
        try {
            fixture.flatFloor();
            ZoneInfo nursery = fixture.zone("nursery", cells(helper, 1, 3, 1, 3), COW, 4, true);
            fixture.zone("ordinary", cells(helper, 5, 7, 1, 3), COW, 4, false);
            Cow adult = fixture.cowAt(fixture.ground(2, 2), false);
            PastureNurseryConfig.set(new PastureNurseryConfig.Config(1.5D, false));
            fixture.presence.refresh(helper.getLevel().getServer());
            helper.assertTrue(chainFor(fixture.presence, fixture.view(), adult.getUUID()).isEmpty(),
                "auto_move_adults=false creates no automatic nursery order");
            PastureNurseryConfig.set(new PastureNurseryConfig.Config(1.5D, true));
            fixture.presence.refresh(helper.getLevel().getServer());
            List<Node> enabled = chainFor(fixture.presence, fixture.view(), adult.getUUID());
            helper.assertTrue(!enabled.isEmpty() && enabled.getFirst() instanceof MoveOutOfNurseryNode,
                "auto_move_adults=true creates the automatic move-out order");
            PastureNurseryConfig.set(new PastureNurseryConfig.Config(1.5D, false));
            fixture.presence.refresh(helper.getLevel().getServer());
            helper.assertTrue(chainFor(fixture.presence, fixture.view(), adult.getUUID()).isEmpty(),
                "turning auto_move_adults off removes the automatic order");
            helper.assertTrue(PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level, nursery.ref(), adult),
                "the adult stays in the nursery while automatic moves are off");
        } finally {
            PastureNurseryConfig.reset();
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 150)
    public static void nurseryAdultHangsWithPenFullWhenOrdinaryPenHasNoRoom(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        try {
            fixture.flatFloor();
            ZoneInfo nursery = fixture.zone("nursery", cells(helper, 1, 3, 1, 3), COW, 4, true);
            ZoneInfo full = fixture.zone("full", cells(helper, 5, 7, 1, 3), COW, 1, false);
            Cow adult = fixture.cowAt(fixture.ground(2, 2), false);
            fixture.occupant(full, 6.5D, 2.5D, false);
            fixture.workerAt(2.5D, 4.5D);
            fixture.presence.refresh(helper.getLevel().getServer());
            List<Node> chain = chainFor(fixture.presence, fixture.view(), adult.getUUID());
            helper.assertTrue(!chain.isEmpty() && chain.getFirst() instanceof MoveOutOfNurseryNode,
                "the nursery adult gets an automatic move-out order");
            AnimalMoveNode first = (AnimalMoveNode) chain.getFirst();
            helper.assertFalse(first.holds(fixture.level, fixture.worker), "the full ordinary pen blocks the move-out");
            helper.assertValueEqual(first.task.phaseFailure, HandlingRefusal.PEN_FULL,
                "the refusal names the full pen");
            first.failing(fixture.level, HandlingRefusal.PEN_FULL);
            helper.assertTrue(fixture.cardShows(nursery, "folkways.refusal.handling.pen_full"),
                "the nursery card shows why the adult is waiting");
            helper.assertTrue(PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level, nursery.ref(), adult),
                "the adult remains in the nursery rather than teleporting");
            helper.assertTrue(!PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level, full.ref(), adult),
                "the adult is not silently placed into the full pen");
            helper.assertTrue(!chainFor(fixture.presence, fixture.view(), adult.getUUID()).isEmpty(),
                "the blocked automatic order stays pending");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 150)
    public static void nurseryAdultHangsWithUnreachableWhenOrdinaryPenIsWalledOff(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        try {
            fixture.flatFloor();
            ZoneInfo nursery = fixture.zone("nursery", cells(helper, 1, 3, 1, 3), COW, 4, true);
            ZoneInfo walled = fixture.zone("walled", cells(helper, 5, 6, 1, 2), COW, 4, false);
            fixture.wallAround(5, 6, 1, 2);
            Cow adult = fixture.cowAt(fixture.ground(2, 2), false);
            fixture.workerAt(2.5D, 4.5D);
            fixture.presence.refresh(helper.getLevel().getServer());
            List<Node> chain = chainFor(fixture.presence, fixture.view(), adult.getUUID());
            helper.assertTrue(!chain.isEmpty() && chain.getFirst() instanceof MoveOutOfNurseryNode,
                "the nursery adult gets an automatic move-out order");
            AnimalMoveNode first = (AnimalMoveNode) chain.getFirst();
            helper.assertFalse(first.holds(fixture.level, fixture.worker),
                "a walled-off ordinary pen blocks the move-out");
            helper.assertValueEqual(first.task.phaseFailure, HandlingRefusal.UNREACHABLE,
                "the refusal names the unreachable pen");
            first.failing(fixture.level, HandlingRefusal.UNREACHABLE);
            helper.assertTrue(fixture.cardShows(nursery, "folkways.refusal.handling.unreachable"),
                "the nursery card shows the unreachable reason");
            helper.assertTrue(PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level, nursery.ref(), adult),
                "the adult remains in the nursery rather than teleporting");
            helper.assertTrue(!PastureTargeting.inside(Fronts.of(fixture.colony), fixture.level, walled.ref(), adult),
                "the adult is not silently placed into the walled pen");
            helper.assertTrue(!chainFor(fixture.presence, fixture.view(), adult.getUUID()).isEmpty(),
                "the blocked automatic order stays pending");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void penCardShowsYoungAdultCountsCapacityAndNurseryMarker(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        try {
            fixture.flatFloor();
            ZoneInfo nursery = fixture.zone("nursery", cells(helper, 1, 3, 1, 3), COW, 5, true);
            ZoneInfo ordinary = fixture.zone("ordinary", cells(helper, 5, 7, 1, 3), COW, 3, false);
            fixture.cowAt(fixture.ground(1, 1), true);
            fixture.cowAt(fixture.ground(2, 1), false);
            fixture.cowAt(fixture.ground(3, 1), false);
            fixture.cowAt(fixture.ground(6, 2), false);
            List<Line> nurseryLines = fixture.presence.lines(fixture.held(nursery), fixture.view());
            TranslatableContents nurseryCounts = cardText(nurseryLines, "folkways_vanilla.pasture.pen.counts");
            helper.assertTrue(nurseryCounts != null, "the nursery pen card shows the counts line: " + nurseryLines);
            helper.assertValueEqual(countArgs(nurseryCounts), List.of(1, 2, 5),
                "the nursery card shows 1 young, 2 adults and capacity 5");
            helper.assertTrue(mentionsKey(nurseryLines, "folkways_vanilla.pasture.pen.nursery"),
                "the pen card shows the nursery marker line");
            helper.assertTrue(mentionsKey(nurseryLines, "folkways_vanilla.pasture.pen.nursery.yes"),
                "the nursery pen is marked as a nursery");
            helper.assertTrue(!mentionsKey(nurseryLines, "folkways_vanilla.pasture.pen.nursery.no"),
                "the nursery pen is not marked as ordinary");
            List<Line> ordinaryLines = fixture.presence.lines(fixture.held(ordinary), fixture.view());
            TranslatableContents ordinaryCounts = cardText(ordinaryLines, "folkways_vanilla.pasture.pen.counts");
            helper.assertTrue(ordinaryCounts != null, "the ordinary pen card shows the counts line: " + ordinaryLines);
            helper.assertValueEqual(countArgs(ordinaryCounts), List.of(0, 1, 3),
                "the ordinary card shows 0 young, 1 adult and capacity 3");
            helper.assertTrue(mentionsKey(ordinaryLines, "folkways_vanilla.pasture.pen.nursery.no"),
                "an ordinary pen is marked as not a nursery");
            helper.assertTrue(!mentionsKey(ordinaryLines, "folkways_vanilla.pasture.pen.nursery.yes"),
                "an ordinary pen is not marked as a nursery");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    private static TranslatableContents cardText(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Text text && text.component().getContents() instanceof TranslatableContents translated
                    && translated.getKey().equals(key)) {
                return translated;
            }
        }
        return null;
    }

    private static List<Object> countArgs(TranslatableContents contents) {
        List<Object> args = new ArrayList<>();
        for (Object arg : contents.getArgs()) {
            args.add(arg instanceof Number number ? number.intValue() : arg);
        }
        return args;
    }

    private static boolean mentionsKey(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Text text && mentions(text.component(), key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentions(Component component, String key) {
        if (!(component.getContents() instanceof TranslatableContents translated)) {
            return false;
        }
        if (translated.getKey().equals(key)) {
            return true;
        }
        for (Object arg : translated.getArgs()) {
            if (arg instanceof Component nested && mentions(nested, key)) {
                return true;
            }
        }
        return false;
    }

    private static void tickChain(GameTestHelper helper, Fixture fixture, List<Node> chain, Runnable verify) {
        int[] index = {0};
        HandlingRefusal[] failure = {null};
        String[] where = {""};
        helper.onEachTick(() -> {
            if (failure[0] != null || index[0] >= chain.size()) {
                return;
            }
            AnimalMoveNode node = (AnimalMoveNode) chain.get(index[0]);
            net.minecraft.world.entity.Entity beast = fixture.level.getEntity(node.task.animal);
            where[0] = node.phase + " carry=" + node.task.carrying + " target=" + node.task.target
                + " worker=" + fixture.worker.body().position()
                + " beast=" + (beast == null ? "gone" : beast.position())
                + " follower=" + (node.task.workerFollower == null ? "none"
                    : "arrived=" + node.task.workerFollower.arrived())
                + " route=" + (node.task.approachRoute != null || node.task.carryRoute != null);
            boolean keep = node.holds(fixture.level, fixture.worker);
            if (!keep) {
                if (node.task.phaseFailure != null) {
                    failure[0] = node.task.phaseFailure;
                    node.failing(fixture.level, node.task.phaseFailure);
                } else {
                    index[0]++;
                }
            }
        });
        helper.startSequence()
            .thenWaitUntil(() -> {
                helper.assertTrue(failure[0] == null, "handling failed: " + failure[0] + " at " + where[0]);
                helper.assertTrue(index[0] >= chain.size(),
                    "handling did not finish at phase " + index[0] + " last " + where[0]);
            })
            .thenExecute(() -> {
                try {
                    verify.run();
                } finally {
                    fixture.close();
                }
            })
            .thenSucceed();
    }

    private static List<Node> chainFor(PasturePresence presence, ColonyView view, UUID animal) {
        for (Grown goal : presence.goals(view)) {
            for (Node node : goal.nodes()) {
                if (node instanceof AnimalMoveNode move && move.task.animal.equals(animal)) {
                    return goal.nodes();
                }
            }
        }
        return List.of();
    }

    private static Set<BlockPos> cells(GameTestHelper helper, int minX, int maxX, int minZ, int maxZ) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                cells.add(helper.absolutePos(new BlockPos(x, 1, z)).immutable());
            }
        }
        return cells;
    }

    private record ZoneInfo(ZoneView zone, PenRef ref, Parcel parcel, UUID zoneId) {
    }

    private static final class Fixture implements AutoCloseable {

        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos origin;
        final Colony colony;
        final ColonyFront front;
        final PasturePresence presence;
        final List<Animal> animals = new ArrayList<>();
        final List<Body> bodies = new ArrayList<>();
        Worker worker;

        Fixture(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.origin = helper.absolutePos(BlockPos.ZERO);
            this.colony = Colonies.mint(level.getServer());
            this.front = ColonyFront.of(colony);
            this.presence = colony.service(PastureContent.ID, PasturePresence.class).orElseThrow(
                () -> new AssertionError("the pasture presence service is available"));
        }

        void flatFloor() {
            for (int x = 0; x < 8; x++) {
                for (int z = 0; z < 8; z++) {
                    BlockPos ground = helper.absolutePos(new BlockPos(x, 1, z));
                    level.setBlockAndUpdate(ground, Blocks.GRASS_BLOCK.defaultBlockState());
                    for (int dy = 1; dy <= 3; dy++) {
                        level.setBlockAndUpdate(ground.above(dy), Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }

        BlockPos ground(int x, int z) {
            return helper.absolutePos(new BlockPos(x, 1, z)).immutable();
        }

        BlockPos gateWall() {
            BlockPos gate = helper.absolutePos(new BlockPos(4, 2, 2)).immutable();
            for (int z = 0; z < 8; z++) {
                BlockPos at = helper.absolutePos(new BlockPos(4, 2, z)).immutable();
                if (at.equals(gate)) {
                    level.setBlockAndUpdate(at, Blocks.OAK_FENCE_GATE.defaultBlockState());
                } else {
                    level.setBlockAndUpdate(at, Blocks.OAK_FENCE.defaultBlockState());
                }
            }
            return gate;
        }

        void wallAround(int minX, int maxX, int minZ, int maxZ) {
            for (int x = minX - 1; x <= maxX + 1; x++) {
                for (int z = minZ - 1; z <= maxZ + 1; z++) {
                    boolean edge = x == minX - 1 || x == maxX + 1 || z == minZ - 1 || z == maxZ + 1;
                    if (edge) {
                        level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 2, z)),
                            Blocks.OAK_FENCE.defaultBlockState());
                    }
                }
            }
        }

        ZoneInfo zone(String name, Set<BlockPos> cells, ResourceLocation species, int capacity, boolean nursery) {
            ColonySettings settings = ColonySettings.empty()
                .with(PastureContent.ANIMAL.key(), new ColonySettings.Value.Choice(species))
                .with(PastureContent.TARGET.key(), new ColonySettings.Value.Count(capacity))
                .with(PastureContent.SHEAR.key(), new ColonySettings.Value.Flag(false));
            ColonyZone added = front.addZone(level, PastureContent.PASTURE, cells, settings).orElseThrow(
                () -> new AssertionError("the pasture zone is drawn"));
            ParcelSettings parcelSettings = ParcelSettings.empty()
                .withChoice(PastureContent.ANIMAL.key(), species)
                .withCount(PastureContent.TARGET.key(), capacity)
                .withFlag(PastureContent.SHEAR.key(), false)
                .withFlag(ParcelRoles.NURSERY_PEN_FLAG, nursery);
            Parcel parcel = new Parcel("pen_" + name, ParcelRoles.PEN, cells, parcelSettings, Optional.of(name));
            front.addParcel(level, added.id(), parcel).orElseThrow(
                () -> new AssertionError("the pen parcel is kept"));
            ZoneView zone = front.zonesIn(level).stream().filter(found -> found.id().equals(added.id()))
                .map(ZoneView.class::cast).findFirst()
                .orElseThrow(() -> new AssertionError("the pasture zone is visible in the front"));
            Parcel kept = zone.parts().parcel(parcel.id()).orElseThrow(
                () -> new AssertionError("the pen parcel is visible"));
            return new ZoneInfo(zone, PenRef.of(zone, kept), kept, added.id());
        }

        Cow cow(double x, double z, boolean baby) {
            Cow cow = EntityType.COW.create(level);
            cow.moveTo(origin.getX() + x, origin.getY() + 2.0D, origin.getZ() + z, 0.0F, 0.0F);
            cow.setAge(baby ? -24000 : 0);
            level.addFreshEntity(cow);
            animals.add(cow);
            return cow;
        }

        Cow cowAt(BlockPos ground, boolean baby) {
            Cow cow = EntityType.COW.create(level);
            cow.moveTo(ground.getX() + 0.5D, ground.getY() + 1.0D, ground.getZ() + 0.5D, 0.0F, 0.0F);
            cow.setAge(baby ? -24000 : 0);
            level.addFreshEntity(cow);
            animals.add(cow);
            return cow;
        }

        Cow occupant(ZoneInfo zone, double x, double z, boolean baby) {
            return cow(x, z, baby);
        }

        void workerAt(double x, double z) {
            Body body = PersonBody.RESIDENT.get().create(level);
            body.mob().moveTo(origin.getX() + x, origin.getY() + 2.0D, origin.getZ() + z, 0.0F, 0.0F);
            level.addFreshEntity(body.mob());
            bodies.add(body);
            worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
        }

        void track(GameTestHelper helper, BlockPos gate, Cow beast, AnimalMoveNode node, boolean[] opened,
                boolean[] carried, boolean[] through, Vec3[] last, double[] maxStep) {
            helper.onEachTick(() -> {
                Vec3 now = beast.position();
                double moved = now.distanceTo(last[0]);
                maxStep[0] = Math.max(maxStep[0], moved);
                helper.assertTrue(moved <= 2.25D, "the animal jumped " + moved + " blocks in one tick from "
                    + last[0] + " to " + now + " carrying=" + node.task.carrying);
                last[0] = now;
                opened[0] |= level.getBlockState(gate).getValue(FenceGateBlock.OPEN);
                carried[0] |= node.task.carrying;
                if (beast.getX() >= gate.getX() && beast.getX() < gate.getX() + 1.0D) {
                    through[0] |= node.task.carrying;
                    helper.assertTrue(Math.abs(beast.getZ() - (gate.getZ() + 0.5D)) <= 1.1D,
                        "the animal crosses the wall only through the gate, z=" + beast.getZ());
                    helper.assertTrue(level.getBlockState(gate).getValue(FenceGateBlock.OPEN),
                        "the gate is open while the animal is in it");
                }
            });
        }

        ColonyView view() {
            return colony.view(level);
        }

        HoldingKind.Held held(ZoneInfo zone) {
            return new HoldingKind.Held(colony, zone.zoneId(), PastureContent.PASTURE,
                zone.zone().at(zone.zone().cells().iterator().next()), Optional.of(zone.zone()),
                Optional.empty(), zone.zone().settings());
        }

        boolean cardShows(ZoneInfo zone, String key) {
            for (Line line : presence.lines(held(zone), view())) {
                if (line instanceof Line.Blocked blocked && blocked.notice().key().equals(key)) {
                    return true;
                }
                if (line instanceof Line.Text text
                        && text.component().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translated
                        && translated.getKey().equals(key)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public void close() {
            animals.forEach(Animal::discard);
            bodies.forEach(body -> body.mob().discard());
            ColonyFront.forget(colony.id());
            colony.raze();
        }
    }
}
