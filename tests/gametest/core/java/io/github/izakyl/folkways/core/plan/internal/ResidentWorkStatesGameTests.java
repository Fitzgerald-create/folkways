package io.github.izakyl.folkways.core.plan.internal;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.assignment.api.AssignmentState;
import io.github.izakyl.folkways.core.assignment.api.ResidentAssignments;
import io.github.izakyl.folkways.core.assignment.api.ResidentFacilityAssignments;
import io.github.izakyl.folkways.core.colony.internal.ColonyData;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.world.api.Stances;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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

@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysCoreMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ResidentWorkStatesGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ResidentWorkStatesGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void fourStatesAreMutuallyExclusiveAndSparse(GameTestHelper helper) {
        var colony = new ColonyData().works();
        UUID resident = UUID.randomUUID(), other = UUID.randomUUID();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        helper.assertTrue(ResidentFacilityAssignments.read(colony).isEmpty(), "a fresh colony keeps no states");
        ResidentAssignments fresh = ResidentFacilityAssignments.read(colony).forResident(resident);
        helper.assertTrue(fresh.stateOf(a) == AssignmentState.NORMAL && !fresh.overridden(a),
            "an unset facility reads as Normal and is not stored");

        helper.assertTrue(ResidentFacilityAssignments.set(colony, resident, a, AssignmentState.PRIORITY),
            "setting Priority stores an override");
        helper.assertTrue(ResidentFacilityAssignments.read(colony).forResident(resident).stateOf(a)
            == AssignmentState.PRIORITY, "the stored state reads back as chosen");
        helper.assertFalse(ResidentFacilityAssignments.set(colony, resident, a, AssignmentState.PRIORITY),
            "setting the same state again changes nothing");

        helper.assertTrue(ResidentFacilityAssignments.set(colony, resident, a, AssignmentState.IGNORE),
            "a facility holds one state at a time");
        ResidentAssignments ignored = ResidentFacilityAssignments.read(colony).forResident(resident);
        helper.assertTrue(ignored.stateOf(a) == AssignmentState.IGNORE && ignored.facilities().size() == 1,
            "the new state replaces the old one");

        helper.assertTrue(ResidentFacilityAssignments.set(colony, resident, a, AssignmentState.EXCLUSIVE),
            "Exclusive replaces Ignore on the same facility");
        helper.assertTrue(ResidentFacilityAssignments.set(colony, resident, b, AssignmentState.EXCLUSIVE),
            "a second Exclusive replaces the earlier binding");
        ResidentAssignments bound = ResidentFacilityAssignments.read(colony).forResident(resident);
        helper.assertTrue(bound.exclusive().equals(Optional.of(b))
            && bound.stateOf(a) == AssignmentState.NORMAL && !bound.overridden(a),
            "only one Exclusive binding exists and the earlier facility returns to Normal");
        helper.assertFalse(ResidentFacilityAssignments.set(colony, resident, b, AssignmentState.EXCLUSIVE),
            "re-setting the current binding changes nothing");

        helper.assertFalse(ResidentFacilityAssignments.setBatch(colony, Set.of(resident), Set.of(a, b),
            AssignmentState.EXCLUSIVE),
            "a batch Exclusive over several facilities is refused");
        helper.assertTrue(ResidentFacilityAssignments.read(colony).forResident(resident).stateOf(a)
            == AssignmentState.NORMAL, "the refused batch leaves states untouched");

        helper.assertTrue(ResidentFacilityAssignments.setBatch(colony, Set.of(resident, other), Set.of(a),
            AssignmentState.EXCLUSIVE), "a batch Exclusive over one facility binds every selected resident");
        ResidentFacilityAssignments afterBatch = ResidentFacilityAssignments.read(colony);
        helper.assertTrue(afterBatch.forResident(resident).exclusive().equals(Optional.of(a))
            && afterBatch.forResident(other).exclusive().equals(Optional.of(a))
            && afterBatch.forResident(resident).stateOf(b) == AssignmentState.NORMAL,
            "each resident keeps one binding and the old binding is cleared");
        helper.assertTrue(ResidentFacilityAssignments.setBatch(colony, Set.of(resident, other), Set.of(a),
            AssignmentState.NORMAL), "Normal clears the batch states");
        helper.assertTrue(ResidentFacilityAssignments.read(colony).isEmpty(),
            "Normal removes the override instead of storing it");
        helper.assertTrue(ResidentFacilityAssignments.read(colony).forResident(other).stateOf(b)
            == AssignmentState.NORMAL, "a resident who never received an override stays Normal everywhere");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void assignmentsSurviveReloadAndKeepRemovedFacilities(GameTestHelper helper) {
        var colony = new ColonyData().works();
        UUID resident = UUID.randomUUID();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), missing = UUID.randomUUID();
        ResidentFacilityAssignments.set(colony, resident, a, AssignmentState.PRIORITY);
        ResidentFacilityAssignments.set(colony, resident, b, AssignmentState.EXCLUSIVE);
        ResidentFacilityAssignments.set(colony, resident, missing, AssignmentState.IGNORE);
        ResidentFacilityAssignments stored = ResidentFacilityAssignments.read(colony);
        CompoundTag saved = stored.save();
        helper.assertTrue(saved.getCompound("residents").getCompound(resident.toString()).getAllKeys().size() == 3,
            "only non-normal states are saved for the resident");
        CompoundTag savedStates = saved.getCompound("residents").getCompound(resident.toString());
        helper.assertTrue(savedStates.getAllKeys().stream().noneMatch(key -> "normal".equals(savedStates.getString(key))),
            "Normal is never written");

        var reloaded = new ColonyData().works();
        reloaded.keep(ResidentFacilityAssignments.ID, saved);
        ResidentAssignments restored = ResidentFacilityAssignments.read(reloaded).forResident(resident);
        helper.assertTrue(restored.stateOf(a) == AssignmentState.PRIORITY
            && restored.exclusive().equals(Optional.of(b))
            && restored.stateOf(missing) == AssignmentState.IGNORE,
            "states survive a save and reload, including a facility that no longer exists");
        helper.assertTrue(ResidentFacilityAssignments.read(reloaded) == ResidentFacilityAssignments.read(reloaded),
            "reads are cached by the kept bag revision");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void defaultNormalKeepsExistingWorkSelection(GameTestHelper helper) {
        var fixture = new PlanningFixture(helper);
        var base = fixture.crew.hands().getFirst();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        Grown facilityWork = work(fixture, first);
        Grown otherFacilityWork = work(fixture, second);
        Grown plainWork = work(fixture, null);
        List<Grown> works = List.of(facilityWork, otherFacilityWork, plainWork);
        Schedule normal = schedule(fixture, fixture.crew, works);
        helper.assertTrue(takes(normal, base.id(), facilityWork) && takes(normal, base.id(), otherFacilityWork)
            && takes(normal, base.id(), plainWork) && normal.unassigned().isEmpty(),
            "with no overrides the resident takes facility work of either kind and unowned work");
        Schedule explicit = schedule(fixture, new Crew(List.of(hand(base, ResidentAssignments.EMPTY))), works);
        helper.assertTrue(equalTours(normal, base.id(), explicit, base.id()),
            "an empty sparse map behaves exactly like the default crew");
        Schedule normalStored = schedule(fixture, new Crew(List.of(hand(base, ResidentAssignments.of(
            Map.of(first, AssignmentState.NORMAL, second, AssignmentState.NORMAL))))), works);
        helper.assertTrue(equalTours(normal, base.id(), normalStored, base.id()),
            "explicit Normal states behave exactly like no override");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void ignoredFacilityIsNeverTakenWhileOtherWorkIs(GameTestHelper helper) {
        var fixture = new PlanningFixture(helper);
        var base = fixture.crew.hands().getFirst();
        UUID blocked = UUID.randomUUID(), open = UUID.randomUUID();
        Grown ignoredWork = work(fixture, blocked);
        Grown otherWork = work(fixture, open);
        Grown plainWork = work(fixture, null);
        var hand = hand(base, ResidentAssignments.of(Map.of(blocked, AssignmentState.IGNORE)));
        Schedule plan = schedule(fixture, new Crew(List.of(hand)), List.of(ignoredWork, otherWork, plainWork));
        helper.assertFalse(takes(plan, base.id(), ignoredWork), "Ignored facility work is never assigned");
        helper.assertTrue(takes(plan, base.id(), otherWork) && takes(plan, base.id(), plainWork),
            "work at other facilities and unowned work stays available");
        helper.assertTrue(plan.unassigned().stream().anyMatch(refused -> refused.node().equals(
            ignoredWork.nodes().getFirst().id()) && refused.why() == Unassigned.Reason.NOT_ASSIGNED),
            "the ignored work is refused as not assigned");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void priorityFacilityWinsCandidateOrderingWithoutPreemption(GameTestHelper helper) {
        var first = new PlanningFixture(helper);
        var second = new PlanningFixture(helper);
        var keen = first.crew.hands().getFirst();
        var plain = second.crew.hands().getFirst();
        UUID facility = UUID.randomUUID();
        Grown work = work(first, facility);
        List<Grown> works = List.of(work);
        Schedule baseline = schedule(first, new Crew(List.of(hand(plain, ResidentAssignments.EMPTY),
            hand(keen, ResidentAssignments.EMPTY))), works);
        helper.assertTrue(takes(baseline, plain.id(), work) && !takes(baseline, keen.id(), work),
            "with equal licence tiers the earlier hand takes the work");

        Schedule prioritized = schedule(first, new Crew(List.of(hand(plain, ResidentAssignments.EMPTY),
            hand(keen, ResidentAssignments.of(Map.of(facility, AssignmentState.PRIORITY))))), works);
        helper.assertTrue(takes(prioritized, keen.id(), work) && !takes(prioritized, plain.id(), work),
            "Priority on the facility wins candidate ordering against an equal normal hand");

        UUID heldNode = work.nodes().getFirst().id();
        var holder = new Crew.Hand(plain.who(), plain.at(), plain.packCells(), plain.packCapacity(), plain.pace(),
            plain.licences(), plain.tools(), Optional.of(heldNode), plain.cargo(), plain.toolRules(),
            plain.space(), plain.personalOnly(), plain.operators(), ResidentAssignments.EMPTY);
        Schedule preempted = schedule(first, new Crew(List.of(holder, hand(keen, ResidentAssignments.of(
            Map.of(facility, AssignmentState.PRIORITY))))), works);
        helper.assertTrue(takes(preempted, plain.id(), work) && !takes(preempted, keen.id(), work),
            "Priority never preempts work another resident already holds");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void exclusiveResidentOnlyTakesBoundFacilityWork(GameTestHelper helper) {
        var fixture = new PlanningFixture(helper);
        var base = fixture.crew.hands().getFirst();
        UUID bound = UUID.randomUUID(), elsewhere = UUID.randomUUID();
        Grown boundWork = work(fixture, bound);
        Grown elsewhereWork = work(fixture, elsewhere);
        Grown plainWork = work(fixture, null);
        var hand = hand(base, ResidentAssignments.of(Map.of(bound, AssignmentState.EXCLUSIVE)));
        Schedule plan = schedule(fixture, new Crew(List.of(hand)), List.of(boundWork, elsewhereWork, plainWork));
        helper.assertTrue(takes(plan, base.id(), boundWork), "Exclusive takes work at the bound facility");
        helper.assertFalse(takes(plan, base.id(), elsewhereWork), "Exclusive refuses other facilities");
        helper.assertFalse(takes(plan, base.id(), plainWork), "Exclusive refuses work outside the bound facility");
        helper.assertTrue(plan.unassigned().size() == 2, "the two refused works stay unassigned");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void exclusiveResidentDoesNotReserveFacilityAgainstOthers(GameTestHelper helper) {
        var first = new PlanningFixture(helper);
        var second = new PlanningFixture(helper);
        var bound = first.crew.hands().getFirst();
        var other = second.crew.hands().getFirst();
        UUID facility = UUID.randomUUID();
        Grown work = work(first, facility);
        var exclusive = hand(bound, ResidentAssignments.of(Map.of(facility, AssignmentState.EXCLUSIVE)));
        Schedule plan = schedule(first, new Crew(List.of(hand(other, ResidentAssignments.EMPTY), exclusive)),
            List.of(work));
        helper.assertTrue(takes(plan, other.id(), work) && !takes(plan, bound.id(), work),
            "another resident can still take the facility when an exclusive resident did not win it");
        helper.succeed();
    }

    private static boolean equalTours(Schedule one, UUID oneResident, Schedule other, UUID otherResident) {
        List<UUID> left = one.tours().get(oneResident) == null ? List.of() : one.tours().get(oneResident).nodes();
        List<UUID> right = other.tours().get(otherResident) == null ? List.of()
            : other.tours().get(otherResident).nodes();
        return left.equals(right) && one.unassigned().size() == other.unassigned().size();
    }

    private static Schedule schedule(PlanningFixture fixture, Crew crew, List<Grown> works) {
        Node[] nodes = works.stream().flatMap(work -> work.nodes().stream()).toArray(Node[]::new);
        return Shown.schedule(new Tours(), Shown.delta(nodes), crew, fixture.ways, 0, true);
    }

    private static boolean takes(Schedule plan, UUID resident, Grown work) {
        var tour = plan.tours().get(resident);
        return tour != null && tour.nodes().contains(work.nodes().getFirst().id());
    }

    private static Crew.Hand hand(Crew.Hand base, ResidentAssignments assignments) {
        return new Crew.Hand(base.who(), base.at(), base.packCells(), base.packCapacity(), base.pace(),
            base.licences(), base.tools(), base.holding(), base.cargo(), base.toolRules(), base.space(),
            base.personalOnly(), base.operators(), assignments);
    }

    private static Grown work(PlanningFixture fixture, UUID facility) {
        NodeSpec.Builder builder = NodeSpec.of(UUID.randomUUID(), ResourceLocation.withDefaultNamespace("assignment_test"),
            new WorkSite.AtBlock(fixture.source), Stances.WHEREVER, Workload.Once.of(1));
        if (facility != null) {
            builder.facility(facility);
        }
        NodeSpec spec = builder.done();
        return Grown.of(new Node() {
            @Override
            public NodeSpec spec() {
                return spec;
            }

            @Override
            public Outcome commit(ServerLevel level, Worker who) {
                return Outcome.done();
            }
        });
    }
}
