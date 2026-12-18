package io.github.izakyl.folkways.core.assignment.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Map;
import java.util.Optional;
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
}
