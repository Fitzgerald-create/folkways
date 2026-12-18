package io.github.izakyl.folkways.core.plan.internal;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.assignment.api.AssignmentState;
import io.github.izakyl.folkways.core.assignment.api.ExclusiveBinding;
import io.github.izakyl.folkways.core.assignment.api.FacilityWorkPolicies;
import io.github.izakyl.folkways.core.assignment.api.FacilityWorkPolicy;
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
public final class FacilityWorkAdmissionGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityWorkAdmissionGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void facilityPoliciesAreHardFiltersWhileUnsetKeepsBaseline(GameTestHelper helper) {
        var fixture = new PlanningFixture(helper);
        var base = fixture.crew.hands().getFirst();
        UUID facility = UUID.randomUUID(), open = UUID.randomUUID();
        Grown facilityWork = work(fixture, facility);
        Grown openWork = work(fixture, open);
        Grown plainWork = work(fixture, null);
        List<Grown> works = List.of(facilityWork, openWork, plainWork);

        Schedule baseline = schedule(fixture, fixture.crew, works);
        Schedule explicitEmpty = schedule(fixture, new Crew(List.of(
            hand(base, ResidentAssignments.EMPTY, FacilityWorkPolicies.empty()))), works);
        helper.assertTrue(equalTours(baseline, base.id(), explicitEmpty, base.id()),
            "no facility policy behaves exactly like the baseline crew");
        helper.assertTrue(takes(baseline, base.id(), facilityWork) && takes(baseline, base.id(), openWork)
            && takes(baseline, base.id(), plainWork), "an unset policy leaves every work available");

        UUID other = UUID.randomUUID();
        FacilityWorkPolicies blacklist = new FacilityWorkPolicies(Map.of(facility,
            FacilityWorkPolicy.of(Set.of(), Set.of(base.id()), Set.of())));
        Schedule blocked = schedule(fixture, new Crew(List.of(
            hand(base, ResidentAssignments.EMPTY, blacklist))), works);
        helper.assertFalse(takes(blocked, base.id(), facilityWork), "a blacklisted resident is never assigned");
        helper.assertTrue(takes(blocked, base.id(), openWork) && takes(blocked, base.id(), plainWork),
            "other facilities and untied work stay unaffected by one facility policy");
        helper.assertTrue(blocked.unassigned().stream().anyMatch(refused ->
            refused.node().equals(facilityWork.nodes().getFirst().id())
                && refused.why() == Unassigned.Reason.NOT_ASSIGNED),
            "the blacklisted work is refused as not assigned");

        FacilityWorkPolicies whitelistOther = new FacilityWorkPolicies(Map.of(facility,
            FacilityWorkPolicy.of(Set.of(other), Set.of(), Set.of())));
        Schedule notListed = schedule(fixture, new Crew(List.of(
            hand(base, ResidentAssignments.EMPTY, whitelistOther))), List.of(facilityWork));
        helper.assertFalse(takes(notListed, base.id(), facilityWork),
            "a non-empty whitelist admits only its members");

        FacilityWorkPolicies whitelistBase = new FacilityWorkPolicies(Map.of(facility,
            FacilityWorkPolicy.of(Set.of(base.id()), Set.of(), Set.of())));
        Schedule listed = schedule(fixture, new Crew(List.of(
            hand(base, ResidentAssignments.EMPTY, whitelistBase))), List.of(facilityWork));
        helper.assertTrue(takes(listed, base.id(), facilityWork), "a whitelisted resident is accepted");

        FacilityWorkPolicies dedicatedOther = new FacilityWorkPolicies(Map.of(facility,
            FacilityWorkPolicy.of(Set.of(), Set.of(), Set.of(other))));
        Schedule excluded = schedule(fixture, new Crew(List.of(
            hand(base, ResidentAssignments.EMPTY, dedicatedOther))), List.of(facilityWork));
        helper.assertFalse(takes(excluded, base.id(), facilityWork),
            "a dedicated facility excludes every other resident");

        FacilityWorkPolicies dedicatedBase = new FacilityWorkPolicies(Map.of(facility,
            FacilityWorkPolicy.of(Set.of(), Set.of(), Set.of(base.id()))));
        Schedule chosen = schedule(fixture, new Crew(List.of(
            hand(base, ResidentAssignments.EMPTY, dedicatedBase))), List.of(facilityWork));
        helper.assertTrue(takes(chosen, base.id(), facilityWork), "the dedicated resident is accepted");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void facilityRefusalStillBlocksExclusiveResident(GameTestHelper helper) {
        var fixture = new PlanningFixture(helper);
        var base = fixture.crew.hands().getFirst();
        UUID bound = UUID.randomUUID(), elsewhere = UUID.randomUUID();
        Grown boundWork = work(fixture, bound);
        Grown elsewhereWork = work(fixture, elsewhere);
        ResidentAssignments exclusive = ResidentAssignments.of(Map.of(bound, AssignmentState.EXCLUSIVE));
        FacilityWorkPolicies blacklist = new FacilityWorkPolicies(Map.of(bound,
            FacilityWorkPolicy.of(Set.of(), Set.of(base.id()), Set.of())));
        Schedule plan = schedule(fixture, new Crew(List.of(hand(base, exclusive, blacklist))),
            List.of(boundWork, elsewhereWork));
        helper.assertFalse(takes(plan, base.id(), boundWork),
            "a facility policy still refuses an Exclusive resident at the bound facility");
        helper.assertFalse(takes(plan, base.id(), elsewhereWork),
            "Exclusive still refuses other facilities");
        helper.assertTrue(plan.unassigned().size() == 2,
            "both works stay unassigned instead of rebinding the resident");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityPoliciesSurviveReloadAndKeepRemovedFacilities(GameTestHelper helper) {
        var colony = new ColonyData().works();
        UUID resident = UUID.randomUUID(), other = UUID.randomUUID();
        UUID facility = UUID.randomUUID(), removed = UUID.randomUUID();
        helper.assertTrue(FacilityWorkPolicies.read(colony).isEmpty(), "a fresh colony keeps no policies");

        helper.assertTrue(FacilityWorkPolicies.toggleWhitelist(colony, facility, resident),
            "whitelist stores one resident");
        helper.assertTrue(FacilityWorkPolicies.toggleBlacklist(colony, facility, resident),
            "blacklist stores one resident");
        helper.assertTrue(FacilityWorkPolicies.toggleDedicated(colony, facility, resident),
            "dedication stores the resident");
        helper.assertTrue(FacilityWorkPolicies.toggleDedicated(colony, facility, other),
            "with the default limit of one a new dedication replaces the old one");
        FacilityWorkPolicy stored = FacilityWorkPolicies.read(colony).forFacility(facility);
        helper.assertTrue(stored.whitelisted(resident) && stored.blacklisted(resident)
            && stored.dedicatedTo(other) && !stored.dedicatedTo(resident),
            "the policy keeps the whitelist, blacklist and one dedicated resident");
        helper.assertFalse(FacilityWorkPolicies.set(colony, facility,
            FacilityWorkPolicy.of(Set.of(), Set.of(), Set.of(resident, other))),
            "a policy with more dedicated residents than the limit is refused");
        helper.assertTrue(FacilityWorkPolicies.toggleBlacklist(colony, removed, resident),
            "a policy can be stored for a facility that is later removed");
        helper.assertTrue(FacilityWorkPolicies.read(colony) == FacilityWorkPolicies.read(colony),
            "reads are cached by the kept bag revision");

        CompoundTag saved = FacilityWorkPolicies.read(colony).save();
        CompoundTag savedFacility = saved.getCompound("facilities").getCompound(facility.toString());
        helper.assertTrue(savedFacility.contains("whitelist") && savedFacility.contains("blacklist")
            && savedFacility.contains("dedicated") && savedFacility.getCompound("blacklist").getAllKeys().size() == 1,
            "only non-empty lists are written for a facility");
        helper.assertTrue(saved.getCompound("facilities").contains(removed.toString()),
            "a removed facility's policy is saved unchanged");

        var reloaded = new ColonyData().works();
        reloaded.keep(FacilityWorkPolicies.ID, saved);
        FacilityWorkPolicies after = FacilityWorkPolicies.read(reloaded);
        helper.assertTrue(stored.equals(after.forFacility(facility)),
            "policies survive a save and reload");
        helper.assertTrue(after.forFacility(removed).blacklisted(resident),
            "a removed facility's policy is kept instead of pruned");
        helper.assertTrue(FacilityWorkPolicies.read(reloaded) == FacilityWorkPolicies.read(reloaded),
            "reloaded reads are cached until the kept bag changes");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void exclusiveBindingComesOnlyFromResidentExclusiveState(GameTestHelper helper) {
        var colony = new ColonyData().works();
        UUID resident = UUID.randomUUID(), other = UUID.randomUUID();
        UUID facility = UUID.randomUUID(), dedicated = UUID.randomUUID();
        FacilityWorkPolicies.toggleDedicated(colony, facility, resident);
        FacilityWorkPolicies.toggleWhitelist(colony, dedicated, resident);
        helper.assertTrue(ExclusiveBinding.of(colony, resident).isEmpty(),
            "facility dedication and whitelist never create an Exclusive binding");
        helper.assertTrue(ExclusiveBinding.all(colony).isEmpty(),
            "a colony with no resident Exclusive states has no bindings");

        ResidentFacilityAssignments.set(colony, resident, facility, AssignmentState.EXCLUSIVE);
        ResidentFacilityAssignments.set(colony, other, dedicated, AssignmentState.PRIORITY);
        helper.assertTrue(ExclusiveBinding.of(colony, resident)
            .equals(Optional.of(new ExclusiveBinding(resident, facility))),
            "a resident Exclusive state produces the read-only binding");
        helper.assertTrue(ExclusiveBinding.of(colony, other).isEmpty(),
            "a Priority state produces no binding");
        List<ExclusiveBinding> all = ExclusiveBinding.all(colony);
        helper.assertTrue(all.size() == 1 && all.getFirst().equals(new ExclusiveBinding(resident, facility)),
            "the colony list contains only resident Exclusive bindings");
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

    private static Crew.Hand hand(Crew.Hand base, ResidentAssignments assignments,
            FacilityWorkPolicies facilityPolicies) {
        return new Crew.Hand(base.who(), base.at(), base.packCells(), base.packCapacity(), base.pace(),
            base.licences(), base.tools(), base.holding(), base.cargo(), base.toolRules(), base.space(),
            base.personalOnly(), base.operators(), assignments, facilityPolicies);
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
