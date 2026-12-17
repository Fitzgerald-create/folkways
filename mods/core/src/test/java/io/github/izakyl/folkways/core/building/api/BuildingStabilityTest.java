package io.github.izakyl.folkways.core.building.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BuildingStabilityTest {

    private static final BuildingProfile PROFILE = BuildingTestSupport.profile("""
        {
          "facility": "folkways_test:facility",
          "styles": [
            {"id": "a", "when": {"metric": "x", "equals": 1}},
            {"id": "b", "when": {"metric": "x", "equals": 2}}
          ]
        }
        """);

    private static BuildingEvaluation evaluation(double x) {
        BuildingMetrics metrics = BuildingMetrics.builder().metric("x", x).build();
        return BuildingEvaluator.evaluate(PROFILE, BuildingInput.builder(0).self(metrics).build());
    }

    @Test
    public void confirmsTheFirstSampleImmediately() {
        BuildingStability stability = new BuildingStability(2);
        BuildingEvaluation first = evaluation(1);
        assertSame(first, stability.accept(first));
        assertTrue(stability.confirmed());
        assertSame(first, stability.current().orElseThrow());
        assertEquals(0, stability.pendingCount());
    }

    @Test
    public void refreshesTheConfirmedEvaluationWhileTheAxisIsUnchanged() {
        BuildingStability stability = new BuildingStability(2);
        BuildingEvaluation first = evaluation(1);
        BuildingEvaluation second = evaluation(1);
        stability.accept(first);
        assertSame(second, stability.accept(second));
        assertSame(second, stability.current().orElseThrow());
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, stability.current().orElseThrow().style().status());
    }

    @Test
    public void waitsForConsecutiveSamplesBeforeSwitchingAxes() {
        BuildingStability stability = new BuildingStability(2);
        BuildingEvaluation first = evaluation(1);
        BuildingEvaluation candidate = evaluation(2);
        stability.accept(first);
        assertSame(first, stability.accept(candidate));
        assertEquals(1, stability.pendingCount());
        assertSame(first, stability.current().orElseThrow());
        assertSame(candidate, stability.accept(candidate));
        assertEquals(0, stability.pendingCount());
        assertEquals("b", stability.current().orElseThrow().style().matched().orElseThrow());
    }

    @Test
    public void alternatingSamplesNeverSwitch() {
        BuildingStability stability = new BuildingStability(2);
        BuildingEvaluation start = evaluation(1);
        stability.accept(start);
        BuildingEvaluation confirmed = start;
        for (int round = 0; round < 4; round++) {
            BuildingEvaluation other = evaluation(2);
            assertSame(confirmed, stability.accept(other));
            BuildingEvaluation back = evaluation(1);
            assertSame(back, stability.accept(back));
            confirmed = back;
        }
        assertEquals("a", stability.current().orElseThrow().style().matched().orElseThrow());
        assertEquals(0, stability.pendingCount());
    }

    @Test
    public void aDifferentPendingCandidateRestartsTheWindow() {
        BuildingStability stability = new BuildingStability(3);
        BuildingEvaluation start = evaluation(1);
        stability.accept(start);
        stability.accept(evaluation(2));
        assertEquals(1, stability.pendingCount());
        BuildingEvaluation undetermined = evaluation(3);
        assertSame(start, stability.accept(undetermined));
        assertEquals(1, stability.pendingCount());
        assertSame(start, stability.accept(evaluation(2)));
        assertEquals(1, stability.pendingCount());
        assertSame(start, stability.current().orElseThrow());
    }

    @Test
    public void oneSampleSwitchesImmediatelyAndResetClearsState() {
        BuildingStability immediate = new BuildingStability(1);
        immediate.accept(evaluation(1));
        BuildingEvaluation second = evaluation(2);
        assertSame(second, immediate.accept(second));
        assertEquals("b", immediate.current().orElseThrow().style().matched().orElseThrow());

        immediate.reset();
        assertFalse(immediate.confirmed());
        assertTrue(immediate.current().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new BuildingStability(0));
        assertThrows(IllegalArgumentException.class, () -> new BuildingStability(-2));
    }
}
