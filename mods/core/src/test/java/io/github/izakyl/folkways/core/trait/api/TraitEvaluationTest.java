package io.github.izakyl.folkways.core.trait.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public final class TraitEvaluationTest {

    private static TraitCondition.AtLeast atLeast(String metric, double target) {
        return new TraitCondition.AtLeast(metric, "test.metric." + metric, target);
    }

    private static TraitLevel level(int tier, TraitCondition condition, double scenery) {
        return new TraitLevel(tier, "test.trait.tier_" + tier, condition, Map.of(TraitEffects.SCENERY, scenery));
    }

    private static TraitLine line(String id, boolean stack, TraitLevel... levels) {
        return new TraitLine(id, "test.line." + id, stack, List.of(levels));
    }

    @Test
    public void multipleLinesUnlockTogetherAndTieredLineKeepsOnlyHighestUnlocked() {
        TraitLine ecosystem = line("ecosystem", false,
            level(1, atLeast("fish", 1), 1.0D),
            level(2, atLeast("fish", 2), 3.0D),
            level(3, atLeast("fish", 3), 7.0D));
        TraitLine coral = line("coral_reef", false, level(1, atLeast("coral", 1), 2.0D));

        TraitEvaluation evaluation = TraitEvaluation.evaluate(List.of(ecosystem, coral),
            Map.of("fish", 2.0D, "coral", 1.0D));

        // Both trait lines unlock together, never as an exclusive choice.
        assertEquals(4, evaluation.statuses().size());
        assertEquals(3, evaluation.unlocked().size());
        assertEquals(2, evaluation.active().size());

        List<TraitStatus> tiers = evaluation.line("ecosystem");
        assertTrue(tiers.get(0).unlocked());
        assertFalse(tiers.get(0).active());
        assertTrue(tiers.get(1).unlocked());
        assertTrue(tiers.get(1).active());
        assertFalse(tiers.get(2).unlocked());
        assertEquals(2.0D, tiers.get(2).requirements().getFirst().current(), 0.0D);
        assertEquals(3.0D, tiers.get(2).requirements().getFirst().target(), 0.0D);
        assertEquals("fish", tiers.get(2).missing().getFirst().metric());

        assertTrue(evaluation.line("coral_reef").getFirst().unlocked());
        assertTrue(evaluation.line("coral_reef").getFirst().active());
        assertEquals(3.0D + 2.0D, evaluation.effect(TraitEffects.SCENERY), 0.0D);
    }

    @Test
    public void stackedLineAddsEveryUnlockedTierOnlyWhenDataEnablesIt() {
        TraitLine stacked = line("ecosystem", true,
            level(1, atLeast("fish", 1), 1.0D),
            level(2, atLeast("fish", 2), 3.0D),
            level(3, atLeast("fish", 3), 7.0D));
        TraitEvaluation evaluation = TraitEvaluation.evaluate(List.of(stacked), Map.of("fish", 2.0D));
        assertTrue(evaluation.line("ecosystem").get(0).active());
        assertTrue(evaluation.line("ecosystem").get(1).active());
        assertFalse(evaluation.line("ecosystem").get(2).active());
        assertEquals(4.0D, evaluation.effect(TraitEffects.SCENERY), 0.0D);
    }

    @Test
    public void allAndAnyConditionsExposeRequirementsCurrentTargetAndMissing() {
        TraitCondition all = new TraitCondition.All(List.of(atLeast("plants", 1), atLeast("water", 2)));
        TraitConditionCheck failed = all.check(Map.of("plants", 1.0D, "water", 1.0D));
        assertFalse(failed.satisfied());
        assertEquals(2, failed.requirements().size());
        assertEquals(1, failed.requirements().get(0).current(), 0.0D);
        assertEquals(1.0D, failed.requirements().get(1).current(), 0.0D);
        assertEquals(2.0D, failed.requirements().get(1).target(), 0.0D);
        assertEquals(1, failed.missing().size());
        assertEquals("water", failed.missing().getFirst().metric());

        TraitCondition any = new TraitCondition.Any(List.of(atLeast("lights", 1), atLeast("coral", 1)));
        TraitConditionCheck passed = any.check(Map.of("lights", 1.0D));
        assertTrue(passed.satisfied());
        assertTrue(passed.missing().isEmpty());
        assertEquals(2, passed.requirements().size());
        assertEquals(0.0D, passed.requirements().get(1).current(), 0.0D);
    }

    @Test
    public void traitCodecParsesReloadableDataAndDefaultsStackOff() {
        String text = """
            [
              {
                "id": "ecosystem",
                "name": "test.trait.ecosystem",
                "levels": [
                  {"tier": 1, "name": "test.trait.ecosystem_1",
                   "condition": {"metric": "fish", "name": "test.metric.fish", "at_least": 1},
                   "effects": {"scenery": 1.5}},
                  {"tier": 2, "name": "test.trait.ecosystem_2",
                   "condition": {"all": [{"metric": "fish", "name": "test.metric.fish", "at_least": 2},
                                         {"metric": "water", "name": "test.metric.water", "at_least": 2}]}}
                ]
              },
              {
                "id": "coral_reef",
                "name": "test.trait.coral_reef",
                "stack": true,
                "levels": [
                  {"tier": 1, "name": "test.trait.coral_reef_1",
                   "condition": {"metric": "coral", "name": "test.metric.coral", "at_least": 1},
                   "effects": {"scenery": 2}}
                ]
              }
            ]
            """;
        List<TraitLine> lines = TraitCodec.parseLines(JsonParser.parseString(text), "traits");
        assertEquals(2, lines.size());
        assertFalse(lines.get(0).stack());
        assertTrue(lines.get(1).stack());
        assertEquals(1.5D, lines.get(0).levels().getFirst().effect(TraitEffects.SCENERY), 0.0D);
        assertEquals(0.0D, lines.get(0).levels().get(1).effect(TraitEffects.SCENERY), 0.0D);
        assertEquals(2, lines.get(0).levels().get(1).condition().check(Map.of("fish", 2.0D, "water", 1.0D))
            .requirements().size());
    }

    @Test
    public void traitCodecRejectsUnknownKeysAndMalformedData() {
        assertThrows(IllegalArgumentException.class, () -> TraitCodec.parseLines(JsonParser.parseString("""
            [{"id": "a", "name": "n", "stack": false, "min_grade": 0,
              "levels": [{"tier": 1, "name": "l",
                          "condition": {"metric": "m", "name": "c", "at_least": 1}}]}]
            """), "traits"));
        assertThrows(IllegalArgumentException.class, () -> TraitCodec.parseLines(JsonParser.parseString("""
            [{"id": "a", "name": "n",
              "levels": [{"tier": 1, "name": "l",
                          "condition": {"metric": "m", "name": "c", "at_least": -1}}]}]
            """), "traits"));
        assertThrows(IllegalArgumentException.class, () -> TraitCodec.parseLines(JsonParser.parseString("""
            [{"id": "a", "name": "n",
              "levels": [{"tier": 1, "name": "l",
                          "condition": {"metric": "m", "name": "c", "at_least": 1}},
                         {"tier": 1, "name": "l2",
                          "condition": {"metric": "m", "name": "c", "at_least": 2}}]}]
            """), "traits"));
        assertThrows(IllegalArgumentException.class, () -> TraitCodec.parseLines(JsonParser.parseString("""
            [{"id": "a", "name": "n",
              "levels": [{"tier": 1, "name": "l",
                          "condition": {"metric": "m", "name": "c", "at_least": 1}}]},
             {"id": "a", "name": "n2",
              "levels": [{"tier": 1, "name": "l",
                          "condition": {"metric": "m", "name": "c", "at_least": 1}}]}]
            """), "traits"));
        assertThrows(IllegalArgumentException.class, () -> TraitCodec.parseLines(JsonParser.parseString("""
            [{"id": "a", "name": "n",
              "levels": [{"tier": 1, "name": "l",
                          "condition": {"all": [{"metric": "m", "name": "c", "at_least": 1}], "any": []}}]}]
            """), "traits"));
        assertThrows(IllegalArgumentException.class, () -> TraitCodec.parseLines(JsonParser.parseString("""
            [{"id": "a", "name": "n",
              "levels": [{"tier": 1, "name": "l",
                          "condition": {"metric": "m", "name": "c", "at_least": 1},
                          "effects": {"scenery": 1}, "grade": 2}]}]
            """), "traits"));
    }
}
