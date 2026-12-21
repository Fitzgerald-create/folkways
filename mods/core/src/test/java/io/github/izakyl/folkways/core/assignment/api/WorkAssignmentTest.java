package io.github.izakyl.folkways.core.assignment.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import org.junit.Test;

public final class WorkAssignmentTest {

    private static final UUID LOW = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID HIGH = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    public void statesRoundTripAndDefaultIsNormal() {
        assertEquals(AssignmentState.NORMAL, AssignmentState.DEFAULT);
        for (AssignmentState state : AssignmentState.values()) {
            assertEquals(Optional.of(state), AssignmentState.parse(state.key()));
        }
        assertTrue(AssignmentState.parse("normal").isPresent());
        assertEquals(Optional.empty(), AssignmentState.parse("normal "));
        assertEquals(Optional.empty(), AssignmentState.parse(null));
    }

    @Test
    public void sparseAssignmentsDropNormalAndKeepOneExclusive() {
        ResidentAssignments assignments = ResidentAssignments.of(Map.of(
            LOW, AssignmentState.PRIORITY,
            HIGH, AssignmentState.EXCLUSIVE,
            OTHER, AssignmentState.NORMAL));
        assertEquals(AssignmentState.PRIORITY, assignments.stateOf(LOW));
        assertEquals(AssignmentState.NORMAL, assignments.stateOf(OTHER));
        assertFalse(assignments.overridden(OTHER));
        assertEquals(Optional.of(HIGH), assignments.exclusive());
        assertEquals(2, assignments.facilities().size());

        ResidentAssignments malformed = new ResidentAssignments(Map.of(
            HIGH, AssignmentState.EXCLUSIVE, LOW, AssignmentState.EXCLUSIVE));
        assertEquals(Optional.of(LOW), malformed.exclusive());
        assertEquals(1, malformed.facilities().size());
        assertEquals(AssignmentState.NORMAL, malformed.stateOf(HIGH));
    }

    @Test
    public void resolverRefusesIgnoreAndExclusiveElsewhereButNeverSkipsExclusiveBinding() {
        ResidentAssignments normal = ResidentAssignments.EMPTY;
        assertFalse(WorkAssignmentResolver.refuses(normal, Optional.of(LOW)));
        assertFalse(WorkAssignmentResolver.refuses(normal, Optional.empty()));

        ResidentAssignments ignoring = ResidentAssignments.of(Map.of(LOW, AssignmentState.IGNORE));
        assertTrue(WorkAssignmentResolver.refuses(ignoring, Optional.of(LOW)));
        assertFalse(WorkAssignmentResolver.refuses(ignoring, Optional.of(HIGH)));
        assertFalse(WorkAssignmentResolver.refuses(ignoring, Optional.empty()));

        ResidentAssignments exclusive = ResidentAssignments.of(Map.of(LOW, AssignmentState.EXCLUSIVE));
        assertFalse(WorkAssignmentResolver.refuses(exclusive, Optional.of(LOW)));
        assertTrue(WorkAssignmentResolver.refuses(exclusive, Optional.of(HIGH)));
        assertTrue(WorkAssignmentResolver.refuses(exclusive, Optional.empty()));

        ResidentAssignments mixed = ResidentAssignments.of(Map.of(
            LOW, AssignmentState.EXCLUSIVE, HIGH, AssignmentState.PRIORITY));
        assertFalse(WorkAssignmentResolver.refuses(mixed, Optional.of(LOW)));
        assertTrue(WorkAssignmentResolver.refuses(mixed, Optional.of(HIGH)));
    }

    @Test
    public void priorityLowersOnlyTheTierOfItsFacilityWithinConfiguration() {
        ResidentAssignments assignments = ResidentAssignments.of(Map.of(
            LOW, AssignmentState.PRIORITY, HIGH, AssignmentState.EXCLUSIVE, OTHER, AssignmentState.IGNORE));
        assertEquals(1, WorkAssignmentResolver.tier(assignments, Optional.of(LOW), 2, 1));
        assertEquals(0, WorkAssignmentResolver.tier(assignments, Optional.of(LOW), 0, 2));
        assertEquals(2, WorkAssignmentResolver.tier(assignments, Optional.of(HIGH), 2, 1));
        assertEquals(2, WorkAssignmentResolver.tier(assignments, Optional.of(OTHER), 2, 1));
        assertEquals(2, WorkAssignmentResolver.tier(assignments, Optional.empty(), 2, 1));
        assertEquals(2, WorkAssignmentResolver.tier(ResidentAssignments.EMPTY, Optional.of(LOW), 2, 1));
        assertEquals(2, WorkAssignmentResolver.tier(assignments, Optional.of(LOW), 2, 0));
    }

    @Test
    public void resolverExplainsRealConflicts() {
        ResidentAssignments ignored = ResidentAssignments.of(Map.of(LOW, AssignmentState.IGNORE));
        assertEquals(Optional.of("missing"), WorkAssignmentResolver.conflict(ignored, LOW, false, true));
        assertEquals(Optional.of("ignored"), WorkAssignmentResolver.conflict(ignored, LOW, true, true));

        ResidentAssignments exclusive = ResidentAssignments.of(Map.of(LOW, AssignmentState.EXCLUSIVE));
        assertEquals(Optional.of("exclusive_elsewhere"),
            WorkAssignmentResolver.conflict(exclusive, HIGH, true, true));
        assertEquals(Optional.of("exclusive_refused"),
            WorkAssignmentResolver.conflict(exclusive, LOW, true, false));
        assertEquals(Optional.empty(), WorkAssignmentResolver.conflict(exclusive, LOW, true, true));

        ResidentAssignments priority = ResidentAssignments.of(Map.of(LOW, AssignmentState.PRIORITY));
        assertEquals(Optional.of("whitelist"), WorkAssignmentResolver.conflict(priority, LOW, true, false));
        assertEquals(Optional.empty(), WorkAssignmentResolver.conflict(priority, LOW, true, true));
        assertEquals(Optional.empty(), WorkAssignmentResolver.conflict(ResidentAssignments.EMPTY, LOW, true, true));
    }

    @Test
    public void settingsDefaultToTheMostConservativeStepAndRejectInvalidFiles() {
        assertEquals(1, WorkAssignmentSettings.defaults().priorityTierSteps());
        JsonObject empty = JsonParser.parseString("{}").getAsJsonObject();
        assertEquals(1, WorkAssignmentSettings.parse("empty", empty).priorityTierSteps());
        JsonObject configured = JsonParser.parseString(
            "{\"schema_version\":1,\"priority_tier_steps\":0}").getAsJsonObject();
        assertEquals(0, WorkAssignmentSettings.parse("zero", configured).priorityTierSteps());
        assertThrows(IllegalArgumentException.class, () -> WorkAssignmentSettings.parse("unknown",
            JsonParser.parseString("{\"other\":1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> WorkAssignmentSettings.parse("version",
            JsonParser.parseString("{\"schema_version\":2}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> WorkAssignmentSettings.parse("negative",
            JsonParser.parseString("{\"priority_tier_steps\":-1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> WorkAssignmentSettings.parse("fraction",
            JsonParser.parseString("{\"priority_tier_steps\":1.5}").getAsJsonObject()));
    }

    @Test
    public void savedAssignmentsAreSparseAndTolerantOfUnknownIdsAndStates() {
        UUID resident = UUID.randomUUID();
        ResidentAssignments assignments = ResidentAssignments.of(Map.of(
            LOW, AssignmentState.PRIORITY, HIGH, AssignmentState.EXCLUSIVE));
        ResidentFacilityAssignments store = new ResidentFacilityAssignments(Map.of(resident, assignments));
        CompoundTag saved = store.save();
        assertTrue(saved.getCompound("residents").contains(resident.toString()));
        CompoundTag states = saved.getCompound("residents").getCompound(resident.toString());
        assertEquals(2, states.getAllKeys().size());
        assertFalse(states.contains("normal"));

        ResidentFacilityAssignments restored = ResidentFacilityAssignments.from(saved);
        assertEquals(assignments, restored.forResident(resident));
        assertTrue(ResidentFacilityAssignments.from(new CompoundTag()).isEmpty());

        CompoundTag dirty = saved.copy();
        CompoundTag list = dirty.getCompound("residents");
        CompoundTag entries = list.getCompound(resident.toString());
        entries.putString("not-a-uuid", "priority");
        entries.putString(OTHER.toString(), "something_else");
        entries.putString(UUID.randomUUID().toString(), "normal");
        assertEquals(assignments, ResidentFacilityAssignments.from(dirty).forResident(resident));
    }

    @Test
    public void facilityPolicyRefusalIsBlacklistThenDedicatedThenWhitelist() {
        FacilityWorkPolicy empty = FacilityWorkPolicy.EMPTY;
        assertEquals(Optional.empty(), WorkAssignmentResolver.policyRefusal(empty, LOW));
        assertTrue(empty.isEmpty());
        assertEquals(FacilityWorkPolicy.EMPTY, FacilityWorkPolicy.of(Set.of(), null, Set.of()));

        FacilityWorkPolicy whitelist = FacilityWorkPolicy.of(Set.of(LOW), Set.of(), Set.of());
        assertEquals(Optional.empty(), WorkAssignmentResolver.policyRefusal(whitelist, LOW));
        assertEquals(Optional.of("not_whitelisted"), WorkAssignmentResolver.policyRefusal(whitelist, HIGH));

        FacilityWorkPolicy blacklist = FacilityWorkPolicy.of(Set.of(LOW), Set.of(LOW), Set.of(LOW));
        assertEquals(Optional.of("blacklisted"), WorkAssignmentResolver.policyRefusal(blacklist, LOW));

        FacilityWorkPolicy dedicated = FacilityWorkPolicy.of(Set.of(), Set.of(), Set.of(HIGH));
        assertEquals(Optional.empty(), WorkAssignmentResolver.policyRefusal(dedicated, HIGH));
        assertEquals(Optional.of("dedicated_other"), WorkAssignmentResolver.policyRefusal(dedicated, LOW));

        FacilityWorkPolicy layered = FacilityWorkPolicy.of(Set.of(LOW), Set.of(), Set.of(HIGH));
        assertEquals(Optional.of("dedicated_other"), WorkAssignmentResolver.policyRefusal(layered, LOW));
        assertEquals(Optional.of("dedicated_other"), WorkAssignmentResolver.policyRefusal(layered, OTHER));
        assertEquals(Optional.of("not_whitelisted"), WorkAssignmentResolver.policyRefusal(layered, HIGH));

        FacilityWorkPolicies policies = new FacilityWorkPolicies(Map.of(LOW, blacklist, HIGH, whitelist));
        assertEquals(Optional.of("blacklisted"),
            WorkAssignmentResolver.facilityRefusal(policies, LOW, Optional.of(LOW)));
        assertEquals(Optional.of("not_whitelisted"),
            WorkAssignmentResolver.facilityRefusal(policies, OTHER, Optional.of(HIGH)));
        assertEquals(Optional.empty(), WorkAssignmentResolver.facilityRefusal(policies, LOW, Optional.of(HIGH)));
        assertEquals(Optional.empty(), WorkAssignmentResolver.facilityRefusal(policies, OTHER, Optional.empty()));
        assertEquals(Optional.empty(), WorkAssignmentResolver.facilityRefusal(policies, OTHER, Optional.of(OTHER)));
        assertTrue(WorkAssignmentResolver.refuses(ResidentAssignments.EMPTY, policies, LOW, Optional.of(LOW)));
        assertTrue(WorkAssignmentResolver.refuses(ResidentAssignments.EMPTY, policies, OTHER, Optional.of(HIGH)));
        assertFalse(WorkAssignmentResolver.refuses(ResidentAssignments.EMPTY, policies, LOW, Optional.of(HIGH)));
        assertFalse(WorkAssignmentResolver.refuses(ResidentAssignments.EMPTY, policies, OTHER, Optional.empty()));
    }

    @Test
    public void conflictLayersFacilityPolicyAfterResidentStatesAndBeforeOperators() {
        FacilityWorkPolicy whitelist = FacilityWorkPolicy.of(Set.of(LOW), Set.of(), Set.of());
        assertEquals(Optional.of("missing"),
            WorkAssignmentResolver.conflict(ResidentAssignments.EMPTY, LOW, false, false, whitelist, HIGH));
        assertEquals(Optional.of("not_whitelisted"),
            WorkAssignmentResolver.conflict(ResidentAssignments.EMPTY, LOW, true, false, whitelist, HIGH));
        assertEquals(Optional.empty(),
            WorkAssignmentResolver.conflict(ResidentAssignments.EMPTY, LOW, true, true, whitelist, LOW));
        assertEquals(Optional.of("whitelist"),
            WorkAssignmentResolver.conflict(ResidentAssignments.EMPTY, LOW, true, false, whitelist, LOW));
        ResidentAssignments ignored = ResidentAssignments.of(Map.of(LOW, AssignmentState.IGNORE));
        assertEquals(Optional.of("ignored"),
            WorkAssignmentResolver.conflict(ignored, LOW, true, true, whitelist, HIGH));
        ResidentAssignments exclusive = ResidentAssignments.of(Map.of(HIGH, AssignmentState.EXCLUSIVE));
        assertEquals(Optional.of("exclusive_elsewhere"),
            WorkAssignmentResolver.conflict(exclusive, LOW, true, true, whitelist, LOW));
        ResidentAssignments bound = ResidentAssignments.of(Map.of(LOW, AssignmentState.EXCLUSIVE));
        assertEquals(Optional.of("not_whitelisted"),
            WorkAssignmentResolver.conflict(bound, LOW, true, false, whitelist, HIGH));
        assertEquals(Optional.of("exclusive_refused"),
            WorkAssignmentResolver.conflict(bound, LOW, true, false, whitelist, LOW));
    }

    @Test
    public void noCandidateSeparatesRealReasons() {
        FacilityWorkPolicy blacklist = FacilityWorkPolicy.of(Set.of(), Set.of(LOW, HIGH), Set.of());
        assertEquals(Optional.of("no_residents"), WorkAssignmentResolver.noCandidate(LOW, blacklist, List.of(),
            id -> ResidentAssignments.EMPTY, id -> true));
        assertEquals(Optional.of("blacklisted"), WorkAssignmentResolver.noCandidate(LOW, blacklist,
            List.of(LOW, HIGH), id -> ResidentAssignments.EMPTY, id -> true));

        FacilityWorkPolicy whitelist = FacilityWorkPolicy.of(Set.of(OTHER), Set.of(LOW), Set.of());
        assertEquals(Optional.of("no_candidates"), WorkAssignmentResolver.noCandidate(LOW, whitelist,
            List.of(LOW, HIGH), id -> ResidentAssignments.EMPTY, id -> true));
        assertEquals(Optional.empty(), WorkAssignmentResolver.noCandidate(LOW, whitelist,
            List.of(LOW, OTHER), id -> ResidentAssignments.EMPTY, id -> true));

        FacilityWorkPolicy dedicated = FacilityWorkPolicy.of(Set.of(), Set.of(), Set.of(HIGH));
        assertEquals(Optional.of("dedicated_missing"), WorkAssignmentResolver.noCandidate(LOW, dedicated,
            List.of(LOW), id -> ResidentAssignments.EMPTY, id -> true));
        assertEquals(Optional.empty(), WorkAssignmentResolver.noCandidate(LOW, dedicated,
            List.of(LOW, HIGH), id -> ResidentAssignments.EMPTY, id -> true));
        assertEquals(Optional.of("whitelist"), WorkAssignmentResolver.noCandidate(LOW, dedicated,
            List.of(LOW, HIGH), id -> ResidentAssignments.EMPTY, id -> false));
        assertEquals(Optional.of("ignored"), WorkAssignmentResolver.noCandidate(LOW, dedicated,
            List.of(LOW, HIGH), id -> ResidentAssignments.of(Map.of(LOW, AssignmentState.IGNORE)), id -> true));
        assertEquals(Optional.empty(), WorkAssignmentResolver.noCandidate(LOW, FacilityWorkPolicy.EMPTY,
            List.of(LOW), id -> ResidentAssignments.EMPTY, id -> true));
    }

    @Test
    public void dedicatedSettingParsesAndRejectsInvalidValues() {
        assertEquals(1, WorkAssignmentSettings.defaults().dedicatedResidentLimit());
        JsonObject empty = JsonParser.parseString("{}").getAsJsonObject();
        assertEquals(1, WorkAssignmentSettings.parse("empty", empty).dedicatedResidentLimit());
        assertEquals(0, WorkAssignmentSettings.parse("zero",
            JsonParser.parseString("{\"dedicated_resident_limit\":0}").getAsJsonObject())
            .dedicatedResidentLimit());
        assertEquals(3, WorkAssignmentSettings.parse("three",
            JsonParser.parseString("{\"dedicated_resident_limit\":3}").getAsJsonObject())
            .dedicatedResidentLimit());
        assertThrows(IllegalArgumentException.class, () -> WorkAssignmentSettings.parse("negative",
            JsonParser.parseString("{\"dedicated_resident_limit\":-1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> WorkAssignmentSettings.parse("fraction",
            JsonParser.parseString("{\"dedicated_resident_limit\":1.5}").getAsJsonObject()));
    }

    @Test
    public void savedFacilityPoliciesAreSparseAndTolerantOfDirtyEntries() {
        UUID facility = UUID.randomUUID();
        UUID removed = UUID.randomUUID();
        FacilityWorkPolicy policy = FacilityWorkPolicy.of(Set.of(LOW), Set.of(), Set.of(HIGH));
        FacilityWorkPolicy removedPolicy = FacilityWorkPolicy.of(Set.of(), Set.of(OTHER), Set.of());
        FacilityWorkPolicies store = new FacilityWorkPolicies(Map.of(facility, policy, removed, removedPolicy));
        CompoundTag saved = store.save();
        CompoundTag facilities = saved.getCompound("facilities");
        assertTrue(facilities.contains(facility.toString()));
        assertTrue(facilities.contains(removed.toString()));
        CompoundTag entry = facilities.getCompound(facility.toString());
        assertEquals(2, entry.getAllKeys().size());
        assertFalse(entry.contains("blacklist"));

        FacilityWorkPolicies restored = FacilityWorkPolicies.from(saved);
        assertEquals(policy, restored.forFacility(facility));
        assertEquals(removedPolicy, restored.forFacility(removed));
        assertEquals(FacilityWorkPolicy.EMPTY, restored.forFacility(OTHER));
        assertTrue(FacilityWorkPolicies.from(new CompoundTag()).isEmpty());

        CompoundTag dirty = saved.copy();
        dirty.getCompound("facilities").putString("not-a-uuid", "x");
        dirty.getCompound("facilities").getCompound(facility.toString()).putString("ignored", "x");
        dirty.getCompound("facilities").getCompound(facility.toString()).getCompound("whitelist")
            .putBoolean("not-a-uuid", true);
        FacilityWorkPolicies tolerant = FacilityWorkPolicies.from(dirty);
        assertEquals(policy, tolerant.forFacility(facility));
        assertEquals(removedPolicy, tolerant.forFacility(removed));
        assertFalse(new FacilityWorkPolicies(Map.of()).save().contains("facilities"));
    }

    // Acceptance 17: the schedule is a time gate outside the resolver, so every state keeps the admission
    // result it had.
    @Test
    public void everyStateKeepsItsAdmissionResult() {
        assertEquals(4, AssignmentState.values().length);
        assertEquals(AssignmentState.NORMAL, AssignmentState.DEFAULT);
        for (AssignmentState state : AssignmentState.values()) {
            ResidentAssignments assignments = ResidentAssignments.of(Map.of(LOW, state));
            assertEquals("state " + state.key() + " on its own facility",
                state == AssignmentState.IGNORE, WorkAssignmentResolver.refuses(assignments, Optional.of(LOW)));
            assertEquals("state " + state.key() + " on a facility it was never given",
                state == AssignmentState.EXCLUSIVE,
                WorkAssignmentResolver.refuses(assignments, Optional.of(HIGH)));
        }
        ResidentAssignments exclusive = ResidentAssignments.of(Map.of(LOW, AssignmentState.EXCLUSIVE));
        assertEquals(Optional.of(LOW), exclusive.exclusive());
        assertTrue(WorkAssignmentResolver.refuses(exclusive, Optional.empty()));
        assertEquals(1, WorkAssignmentSettings.defaults().dedicatedResidentLimit());
        assertEquals(1, WorkAssignmentSettings.defaults().priorityTierSteps());
    }

    @Test
    public void exclusiveBindingComesOnlyFromResidentExclusiveState() {
        assertEquals(Optional.empty(), ExclusiveBinding.of(LOW, ResidentAssignments.EMPTY));
        assertEquals(Optional.empty(),
            ExclusiveBinding.of(LOW, ResidentAssignments.of(Map.of(HIGH, AssignmentState.PRIORITY))));
        assertEquals(Optional.of(new ExclusiveBinding(LOW, HIGH)),
            ExclusiveBinding.of(LOW, ResidentAssignments.of(Map.of(HIGH, AssignmentState.EXCLUSIVE))));
    }
}
