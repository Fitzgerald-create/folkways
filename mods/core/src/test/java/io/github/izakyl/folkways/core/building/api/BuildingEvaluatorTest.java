package io.github.izakyl.folkways.core.building.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class BuildingEvaluatorTest {

    private static BuildingInput input(int grade, BuildingMetrics self) {
        return BuildingInput.builder(grade).self(self).build();
    }

    private static BuildingInput input(int grade, BuildingMetrics self, BuildingMetrics linked,
            String... mechanisms) {
        return BuildingInput.builder(grade).self(self).linked(linked).mechanisms(List.of(mechanisms)).build();
    }

    private static List<String> stats(BuildingEvaluation evaluation, EffectContext context) {
        return evaluation.effects(context).stream().map(item -> item.effect().stat().toString()).toList();
    }

    @Test
    public void undeterminedStyleHasNoMainlineEffects() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [
                {"id": "field", "when": {"all": [
                  {"metric": "canopy", "at_most": 0.49},
                  {"metric": "crop_cells", "at_least": 96, "min_sample": 16}
                ]}},
                {"id": "garden", "when": {"all": [
                  {"metric": "canopy", "at_most": 0.49},
                  {"metric": "crop_cells", "at_least": 9, "min_sample": 16},
                  {"metric": "crop_cells", "at_most": 95}
                ]}},
                {"id": "greenhouse", "when": {"all": [
                  {"metric": "canopy", "at_least": 0.5},
                  {"metric": "crop_cells", "at_least": 9, "min_sample": 16}
                ]}}
              ],
              "nodes": [
                {"id": "contiguous", "style": "field",
                 "effects": [{"stat": "folkways_test:primary_output", "add": 0.05}]}
              ]
            }
            """);
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("canopy", 0.2, 20)
            .metric("crop_cells", 4, 20)
            .build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, input(1, self));
        assertEquals(BuildingEvaluation.AxisStatus.UNDETERMINED, evaluation.style().status());
        assertTrue(evaluation.style().matched().isEmpty());
        assertTrue(evaluation.style().candidates().isEmpty());
        assertTrue(evaluation.mode().isEmpty());
        assertEquals(BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            evaluation.entry("contiguous").orElseThrow().status());
        assertTrue(evaluation.contributions().isEmpty());
        assertTrue(stats(evaluation, EffectContext.facility()).isEmpty());
        assertTrue(evaluation.diagnostics().stream().anyMatch(item -> item.code().equals("condition_not_met")));
    }

    @Test
    public void matchedStyleActivatesNodesAndEffects() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [
                {"id": "field", "when": {"all": [
                  {"metric": "canopy", "at_most": 0.49},
                  {"metric": "crop_cells", "at_least": 96, "min_sample": 16}
                ]}},
                {"id": "greenhouse", "when": {"all": [
                  {"metric": "canopy", "at_least": 0.5},
                  {"metric": "crop_cells", "at_least": 9, "min_sample": 16}
                ]}}
              ],
              "nodes": [
                {"id": "contiguous", "style": "field", "min_grade": 1,
                 "when": {"metric": "contiguous_cells", "at_least": 96, "min_sample": 16},
                 "effects": [{"stat": "folkways_test:primary_output", "add": 0.05}]}
              ]
            }
            """);
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("canopy", 0.2, 20)
            .metric("crop_cells", 100, 20)
            .metric("contiguous_cells", 100, 20)
            .build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, input(1, self));
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, evaluation.style().status());
        assertEquals("field", evaluation.style().matched().orElseThrow());
        assertEquals(List.of("field"), evaluation.style().candidates());
        BuildingEvaluation.EntryResult node = evaluation.entry("contiguous").orElseThrow();
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, node.status());
        assertEquals(1, evaluation.contributions().size());
        assertEquals("contiguous", evaluation.contributions().get(0).sourceId());
        assertEquals(List.of("folkways_test:primary_output"), stats(evaluation, EffectContext.facility()));
        assertTrue(evaluation.diagnostics().stream().noneMatch(item ->
            item.code().equals("unknown_metric") || item.code().equals("insufficient_sample")));
    }

    @Test
    public void multipleMatchingRootsAreAConflictWithoutEffects() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [
                {"id": "field", "when": {"metric": "canopy", "at_most": 0.6}},
                {"id": "greenhouse", "when": {"metric": "canopy", "at_least": 0.4}}
              ],
              "nodes": [
                {"id": "field_node", "style": "field",
                 "effects": [{"stat": "folkways_test:field", "add": 0.1}]},
                {"id": "house_node", "style": "greenhouse",
                 "effects": [{"stat": "folkways_test:house", "add": 0.1}]}
              ]
            }
            """);
        BuildingMetrics self = BuildingMetrics.builder().metric("canopy", 0.5).build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, input(1, self));
        assertEquals(BuildingEvaluation.AxisStatus.CONFLICT, evaluation.style().status());
        assertTrue(evaluation.style().matched().isEmpty());
        assertEquals(List.of("field", "greenhouse"), evaluation.style().candidates());
        assertEquals(BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            evaluation.entry("field_node").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            evaluation.entry("house_node").orElseThrow().status());
        assertTrue(evaluation.contributions().isEmpty());
        assertTrue(evaluation.diagnostics().stream().anyMatch(item -> item.code().equals("style_conflict")
            && item.message().contains("field") && item.message().contains("greenhouse")));
    }

    @Test
    public void modeAxisEvaluatesIndependentlyOfStyle() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:mine",
              "styles": [
                {"id": "wood", "when": {"metric": "wood_ratio", "at_least": 0.6}},
                {"id": "motor", "when": {"metric": "mech_ratio", "at_least": 0.6}}
              ],
              "modes": [
                {"id": "shaft", "when": {"metric": "open_sky", "at_most": 0.4}},
                {"id": "openpit", "when": {"metric": "open_sky", "at_least": 0.6}}
              ],
              "nodes": [
                {"id": "wood_node", "style": "wood",
                 "effects": [{"stat": "folkways_test:wood", "add": 1}]},
                {"id": "motor_node", "style": "motor",
                 "effects": [{"stat": "folkways_test:motor", "add": 1}]},
                {"id": "shaft_node", "mode": "shaft",
                 "effects": [{"stat": "folkways_test:shaft", "add": 1}]},
                {"id": "openpit_node", "mode": "openpit",
                 "effects": [{"stat": "folkways_test:openpit", "add": 1}]}
              ]
            }
            """);
        BuildingEvaluation woodShaft = BuildingEvaluator.evaluate(profile, input(0, BuildingMetrics.builder()
            .metric("wood_ratio", 0.8).metric("mech_ratio", 0.0).metric("open_sky", 0.1).build()));
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, woodShaft.style().status());
        assertEquals("wood", woodShaft.style().matched().orElseThrow());
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, woodShaft.mode().orElseThrow().status());
        assertEquals("shaft", woodShaft.mode().orElseThrow().matched().orElseThrow());
        assertEquals(List.of("wood_node", "shaft_node"), activeContributions(woodShaft));

        BuildingEvaluation motorOpenpit = BuildingEvaluator.evaluate(profile, input(0, BuildingMetrics.builder()
            .metric("wood_ratio", 0.0).metric("mech_ratio", 0.8).metric("open_sky", 0.9).build()));
        assertEquals("motor", motorOpenpit.style().matched().orElseThrow());
        assertEquals("openpit", motorOpenpit.mode().orElseThrow().matched().orElseThrow());
        assertEquals(List.of("motor_node", "openpit_node"), activeContributions(motorOpenpit));

        BuildingEvaluation styleConflict = BuildingEvaluator.evaluate(profile, input(0, BuildingMetrics.builder()
            .metric("wood_ratio", 0.8).metric("mech_ratio", 0.8).metric("open_sky", 0.1).build()));
        assertEquals(BuildingEvaluation.AxisStatus.CONFLICT, styleConflict.style().status());
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, styleConflict.mode().orElseThrow().status());
        assertEquals("shaft", styleConflict.mode().orElseThrow().matched().orElseThrow());
        assertEquals(BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            styleConflict.entry("wood_node").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            styleConflict.entry("shaft_node").orElseThrow().status());
        assertEquals(List.of("shaft_node"), activeContributions(styleConflict));

        BuildingEvaluation modeUndetermined = BuildingEvaluator.evaluate(profile, input(0, BuildingMetrics.builder()
            .metric("wood_ratio", 0.8).metric("mech_ratio", 0.0).metric("open_sky", 0.5).build()));
        assertEquals("wood", modeUndetermined.style().matched().orElseThrow());
        assertEquals(BuildingEvaluation.AxisStatus.UNDETERMINED, modeUndetermined.mode().orElseThrow().status());
        assertTrue(modeUndetermined.mode().orElseThrow().matched().isEmpty());
        assertEquals(BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            modeUndetermined.entry("shaft_node").orElseThrow().status());
        assertEquals(List.of("wood_node"), activeContributions(modeUndetermined));

        BuildingProfile withoutModes = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "only", "when": {"metric": "flag", "at_least": 1}}]
            }
            """);
        BuildingEvaluation noMode = BuildingEvaluator.evaluate(withoutModes,
            input(0, BuildingMetrics.builder().metric("flag", 1).build()));
        assertTrue(noMode.mode().isEmpty());
    }

    @Test
    public void conflictingModeDoesNotBlockStyle() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:mine",
              "styles": [{"id": "wood", "when": {"metric": "wood_ratio", "at_least": 0.6}}],
              "modes": [
                {"id": "shaft", "when": {"metric": "open_sky", "at_most": 0.6}},
                {"id": "openpit", "when": {"metric": "open_sky", "at_least": 0.4}}
              ],
              "nodes": [
                {"id": "wood_node", "style": "wood",
                 "effects": [{"stat": "folkways_test:wood", "add": 1}]},
                {"id": "shaft_node", "mode": "shaft",
                 "effects": [{"stat": "folkways_test:shaft", "add": 1}]}
              ]
            }
            """);
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, input(0, BuildingMetrics.builder()
            .metric("wood_ratio", 0.8).metric("open_sky", 0.5).build()));
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, evaluation.style().status());
        assertEquals(BuildingEvaluation.AxisStatus.CONFLICT, evaluation.mode().orElseThrow().status());
        assertTrue(evaluation.mode().orElseThrow().matched().isEmpty());
        assertEquals(List.of("shaft", "openpit"), evaluation.mode().orElseThrow().candidates());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            evaluation.entry("wood_node").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            evaluation.entry("shaft_node").orElseThrow().status());
        assertEquals(List.of("wood_node"), activeContributions(evaluation));
        assertTrue(evaluation.diagnostics().stream().anyMatch(item -> item.code().equals("mode_conflict")));
    }

    private static List<String> activeContributions(BuildingEvaluation evaluation) {
        return evaluation.contributions().stream().map(BuildingEvaluation.Contribution::sourceId).toList();
    }

    @Test
    public void parentNodesAndGradeThresholdsGateEffects() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "root", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "base", "style": "root",
                 "effects": [{"stat": "folkways_test:base", "add": 1}]},
                {"id": "child", "style": "root", "parent": "root", "min_grade": 1,
                 "when": {"metric": "child_ready", "at_least": 1},
                 "effects": [{"stat": "folkways_test:child", "add": 1}]},
                {"id": "grandchild", "style": "root", "parent": "child", "min_grade": 2,
                 "effects": [{"stat": "folkways_test:grandchild", "add": 1}]}
              ]
            }
            """);

        BuildingMetrics ready = BuildingMetrics.builder().metric("flag", 1).metric("child_ready", 1).build();
        BuildingEvaluation grade0 = BuildingEvaluator.evaluate(profile, input(0, ready));
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, grade0.entry("base").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            grade0.entry("child").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            grade0.entry("grandchild").orElseThrow().status());
        assertEquals(List.of("base"), activeContributions(grade0));

        BuildingEvaluation grade1 = BuildingEvaluator.evaluate(profile, input(1, ready));
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, grade1.entry("child").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            grade1.entry("grandchild").orElseThrow().status());
        assertEquals(List.of("base", "child"), activeContributions(grade1));

        BuildingEvaluation grade2 = BuildingEvaluator.evaluate(profile, input(2, ready));
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, grade2.entry("grandchild").orElseThrow().status());
        assertEquals(List.of("base", "child", "grandchild"), activeContributions(grade2));

        BuildingMetrics notReady = BuildingMetrics.builder().metric("flag", 1).metric("child_ready", 0).build();
        BuildingEvaluation blocked = BuildingEvaluator.evaluate(profile, input(2, notReady));
        assertEquals(BuildingEvaluation.EntryStatus.UNSATISFIED,
            blocked.entry("child").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.PARENT_INACTIVE,
            blocked.entry("grandchild").orElseThrow().status());
        assertTrue(blocked.entry("grandchild").orElseThrow().effects().isEmpty());
        assertEquals(List.of("base"), activeContributions(blocked));
    }

    @Test
    public void craftAndBeautyLimitsAreConfigurable() {
        String profileJson = """
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "root", "when": {"metric": "flag", "at_least": 1}}],
              "craft": [
                {"id": "c1", "when": {"metric": "open", "at_least": 1},
                 "effects": [{"stat": "folkways_test:c1", "add": 1}]},
                {"id": "c2", "when": {"metric": "open", "at_least": 1},
                 "effects": [{"stat": "folkways_test:c2", "add": 1}]},
                {"id": "c3", "when": {"metric": "open", "at_least": 1},
                 "effects": [{"stat": "folkways_test:c3", "add": 1}]}
              ],
              "beauty": [
                {"id": "b1", "when": {"metric": "open", "at_least": 1}, "scenery": 1.5,
                 "effects": [{"stat": "folkways_test:b1", "add": 1}]},
                {"id": "b2", "when": {"metric": "open", "at_least": 1}, "scenery": 2.5,
                 "effects": [{"stat": "folkways_test:b2", "add": 1}]}
              ]
            }
            """;
        BuildingMetrics self = BuildingMetrics.builder().metric("flag", 1).metric("open", 1).build();
        BuildingProfile defaults = BuildingTestSupport.profile(profileJson);
        assertEquals(2, defaults.craftSlots());
        assertEquals(1, defaults.beautySlots());
        BuildingEvaluation capped = BuildingEvaluator.evaluate(defaults, input(0, self));
        assertEquals(List.of("c1", "c2"), capped.activeCraft());
        assertEquals(List.of("b1"), capped.activeBeauty());
        assertEquals(BuildingEvaluation.EntryStatus.OVER_LIMIT, capped.entry("c3").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.OVER_LIMIT, capped.entry("b2").orElseThrow().status());
        assertTrue(capped.entry("c3").orElseThrow().effects().isEmpty());
        assertTrue(capped.entry("b2").orElseThrow().effects().isEmpty());
        assertEquals(1.5D, capped.scenery(), 0.0D);
        assertEquals(List.of("c1", "c2", "b1"), activeContributions(capped));
        assertTrue(capped.diagnostics().stream().anyMatch(item -> item.code().equals("limit_exceeded")
            && item.entryId().equals("c3")));
        assertTrue(capped.diagnostics().stream().anyMatch(item -> item.code().equals("limit_exceeded")
            && item.entryId().equals("b2")));

        BuildingProfile roomy = BuildingTestSupport.profile(profileJson.replace(
            "\"facility\": \"folkways_test:farm\",",
            "\"facility\": \"folkways_test:farm\", \"craft_slots\": 3, \"beauty_slots\": 2,"));
        assertEquals(3, roomy.craftSlots());
        assertEquals(2, roomy.beautySlots());
        BuildingEvaluation all = BuildingEvaluator.evaluate(roomy, input(0, self));
        assertEquals(List.of("c1", "c2", "c3"), all.activeCraft());
        assertEquals(List.of("b1", "b2"), all.activeBeauty());
        assertEquals(4.0D, all.scenery(), 0.0D);
        assertEquals(List.of("c1", "c2", "c3", "b1", "b2"), activeContributions(all));

        BuildingProfile none = BuildingTestSupport.profile(profileJson.replace(
            "\"facility\": \"folkways_test:farm\",",
            "\"facility\": \"folkways_test:farm\", \"craft_slots\": 0,"));
        BuildingEvaluation noCraft = BuildingEvaluator.evaluate(none, input(0, self));
        assertTrue(noCraft.activeCraft().isEmpty());
        assertEquals(BuildingEvaluation.EntryStatus.OVER_LIMIT, noCraft.entry("c1").orElseThrow().status());
    }

    @Test
    public void missingConditionsUnknownMetricsAndSamplesAreDiagnosed() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "craft_slots": 10,
              "styles": [{"id": "root", "when": {"metric": "ghost", "at_least": 1}}],
              "craft": [
                {"id": "unknown", "when": {"metric": "ghost", "at_least": 1}},
                {"id": "none_unknown", "when": {"none": [{"metric": "ghost", "at_least": 1}]}},
                {"id": "sample_short", "when": {"metric": "canopy", "at_most": 0.49, "min_sample": 16}},
                {"id": "sample_ok", "when": {"metric": "canopy_ok", "at_most": 0.49, "min_sample": 16}},
                {"id": "none_fails", "when": {"none": [{"metric": "canopy", "at_least": 0}]}},
                {"id": "any_ok", "when": {"any": [{"metric": "cap", "below": 0},
                                                  {"metric": "canopy", "at_least": 0}]}},
                {"id": "any_unknown", "when": {"any": [{"metric": "ghost2", "at_least": 1},
                                                       {"metric": "cap", "below": 0}]}},
                {"id": "all_unknown", "when": {"all": [{"metric": "canopy", "at_least": 0},
                                                       {"metric": "ghost3", "at_least": 1}]}}
              ]
            }
            """);
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("canopy", 0.2, 4)
            .metric("canopy_ok", 0.2, 16)
            .metric("cap", 1.0)
            .build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, input(0, self));
        assertEquals(BuildingEvaluation.AxisStatus.UNDETERMINED, evaluation.style().status());
        assertTrue(evaluation.style().matched().isEmpty());

        assertFailure(evaluation, "unknown", "unknown_metric");
        assertFailure(evaluation, "none_unknown", "unknown_metric");
        assertFailure(evaluation, "sample_short", "insufficient_sample");
        assertFailure(evaluation, "none_fails", "condition_not_met");
        assertFailure(evaluation, "any_unknown", "unknown_metric");
        assertFailure(evaluation, "all_unknown", "unknown_metric");
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, evaluation.entry("sample_ok").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, evaluation.entry("any_ok").orElseThrow().status());
        assertEquals(List.of("sample_ok", "any_ok"), evaluation.activeCraft());

        assertTrue(evaluation.diagnostics().stream().anyMatch(item -> item.code().equals("unknown_metric")
            && item.entryId().equals("unknown") && item.message().contains("ghost")));
        assertTrue(evaluation.diagnostics().stream().anyMatch(item -> item.code().equals("insufficient_sample")
            && item.entryId().equals("sample_short") && item.message().contains("16")));
        assertTrue(evaluation.entry("unknown").orElseThrow().failures().stream()
            .anyMatch(failure -> failure.metric().equals("ghost")
                && failure.reason().equals("unknown_metric")));
    }

    private static void assertFailure(BuildingEvaluation evaluation, String id, String reason) {
        BuildingEvaluation.EntryResult entry = evaluation.entry(id).orElseThrow();
        assertEquals(BuildingEvaluation.EntryStatus.UNSATISFIED, entry.status());
        assertTrue("expected " + reason + " on " + id,
            entry.failures().stream().anyMatch(failure -> failure.reason().equals(reason)));
    }

    @Test
    public void linkedScopeReadsLinkedMetricsAndSupportsScopeInheritance() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [
                {"id": "linked", "when": {"all": [{"scope": "linked", "metric": "bees", "at_least": 2}]}},
                {"id": "own", "when": {"metric": "bees", "at_least": 10}}
              ],
              "craft": [
                {"id": "mixed", "when": {"scope": "linked", "all": [
                  {"metric": "bees", "at_least": 2},
                  {"metric": "flag", "at_least": 1, "scope": "self"}
                ]}}
              ]
            }
            """);
        BuildingMetrics self = BuildingMetrics.builder().metric("bees", 0).metric("flag", 1).build();
        BuildingMetrics linked = BuildingMetrics.builder().metric("bees", 3).build();
        BuildingEvaluation linkedMatches = BuildingEvaluator.evaluate(profile, input(0, self, linked, "M04"));
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, linkedMatches.style().status());
        assertEquals("linked", linkedMatches.style().matched().orElseThrow());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            linkedMatches.entry("mixed").orElseThrow().status());
        assertEquals(List.of("mixed"), linkedMatches.activeCraft());

        BuildingMetrics ownOnly = BuildingMetrics.builder().metric("bees", 10).metric("flag", 0).build();
        BuildingEvaluation selfMatches = BuildingEvaluator.evaluate(profile,
            input(0, ownOnly, BuildingMetrics.empty(), "M04"));
        assertEquals("own", selfMatches.style().matched().orElseThrow());
        assertEquals(BuildingEvaluation.EntryStatus.UNSATISFIED,
            selfMatches.entry("mixed").orElseThrow().status());
        assertTrue(selfMatches.entry("mixed").orElseThrow().failures().stream()
            .anyMatch(failure -> failure.reason().equals("unknown_metric") && failure.scope().equals("linked")));
    }

    @Test
    public void requiresMechanismReportsNotReadyWithoutApplyingEffects() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:pasture",
              "styles": [{"id": "root", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "needs", "style": "root",
                 "when": {"metric": "ready", "at_least": 1},
                 "requires_mechanism": ["M04", "M05"],
                 "effects": [{"stat": "folkways_test:needs", "add": 0.05}]},
                {"id": "false_need", "style": "root",
                 "when": {"metric": "ready", "at_least": 999},
                 "requires_mechanism": ["M99"],
                 "effects": [{"stat": "folkways_test:never", "add": 0.05}]}
              ],
              "craft": [
                {"id": "c_need", "when": {"metric": "flag", "at_least": 1},
                 "requires_mechanism": ["M04", "M05"],
                 "effects": [{"stat": "folkways_test:c_need", "add": 0.02}]}
              ],
              "beauty": [
                {"id": "b_need", "when": {"metric": "flag", "at_least": 1},
                 "requires_mechanism": ["M05"], "scenery": 3.0,
                 "effects": [{"stat": "folkways_test:b_need", "add": 1.0}]}
              ]
            }
            """);
        BuildingMetrics self = BuildingMetrics.builder().metric("flag", 1).metric("ready", 1).build();
        BuildingEvaluation partial = BuildingEvaluator.evaluate(profile, input(0, self, BuildingMetrics.empty(),
            "M04"));
        assertEquals(BuildingEvaluation.EntryStatus.UNSATISFIED,
            partial.entry("false_need").orElseThrow().status());
        BuildingEvaluation.EntryResult needs = partial.entry("needs").orElseThrow();
        assertEquals(BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, needs.status());
        assertEquals(List.of("M05"), needs.missingMechanisms());
        assertTrue(needs.effects().isEmpty());
        assertEquals(BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY,
            partial.entry("c_need").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY,
            partial.entry("b_need").orElseThrow().status());
        assertTrue(partial.activeCraft().isEmpty());
        assertTrue(partial.activeBeauty().isEmpty());
        assertEquals(0.0D, partial.scenery(), 0.0D);
        assertTrue(partial.contributions().isEmpty());
        assertTrue(stats(partial, EffectContext.facility()).isEmpty());
        assertTrue(partial.diagnostics().stream().anyMatch(item -> item.code().equals("missing_mechanism")
            && item.entryId().equals("needs") && item.message().contains("M05")));

        BuildingEvaluation ready = BuildingEvaluator.evaluate(profile, input(0, self, BuildingMetrics.empty(),
            "M04", "M05"));
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, ready.entry("needs").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, ready.entry("c_need").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, ready.entry("b_need").orElseThrow().status());
        assertEquals(3.0D, ready.scenery(), 0.0D);
        assertEquals(List.of("needs", "c_need", "b_need"), activeContributions(ready));
        assertTrue(stats(ready, EffectContext.facility()).contains("folkways_test:needs"));
    }

    @Test
    public void effectScopesDoNotLeakAcrossContexts() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {
              "facility": "folkways_test:farm",
              "craft_slots": 4,
              "styles": [{"id": "root", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "facility_node", "style": "root",
                 "effects": [{"stat": "folkways_test:fac", "add": 1}]},
                {"id": "entity_node", "style": "root",
                 "effects": [{"stat": "folkways_test:ent", "add": 1,
                              "scope": {"type": "entity", "role": "pen"}}]},
                {"id": "work_node", "style": "root",
                 "effects": [{"stat": "folkways_test:wrk", "add": 1,
                              "scope": {"type": "work", "id": "harvest"}}]},
                {"id": "parcel_both_node", "style": "root",
                 "effects": [{"stat": "folkways_test:pb", "add": 1,
                              "scope": {"type": "parcel", "role": "pen", "id": "north"}}]}
              ],
              "craft": [
                {"id": "parcel_craft", "when": {"metric": "flag", "at_least": 1},
                 "effects": [{"stat": "folkways_test:pen", "add": 1,
                              "scope": {"type": "parcel", "role": "pen"}}]}
              ],
              "beauty": [
                {"id": "cell_beauty", "when": {"metric": "flag", "at_least": 1}, "scenery": 1.0,
                 "effects": [{"stat": "folkways_test:cell", "add": 1,
                              "scope": {"type": "cell", "predicate": "covered", "covered": true}}]}
              ]
            }
            """);
        BuildingMetrics self = BuildingMetrics.builder().metric("flag", 1).build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, input(0, self));
        assertEquals(6, evaluation.contributions().size());
        assertEquals(List.of("folkways_test:fac"), stats(evaluation, EffectContext.facility()));

        EffectContext penRole = EffectContext.builder().parcelRole("pen").build();
        assertEquals(List.of("folkways_test:fac", "folkways_test:pen"), stats(evaluation, penRole));

        EffectContext northParcel = EffectContext.builder().parcelRole("pen").parcelId("north").build();
        assertEquals(List.of("folkways_test:fac", "folkways_test:pb", "folkways_test:pen"),
            stats(evaluation, northParcel));

        EffectContext otherParcel = EffectContext.builder().parcelRole("cow").parcelId("north").build();
        assertEquals(List.of("folkways_test:fac"), stats(evaluation, otherParcel));

        EffectContext coveredCell = EffectContext.builder().cellPredicate("covered").covered(true).build();
        assertEquals(List.of("folkways_test:fac", "folkways_test:cell"), stats(evaluation, coveredCell));

        EffectContext openCell = EffectContext.builder().cellPredicate("covered").covered(false).build();
        assertEquals(List.of("folkways_test:fac"), stats(evaluation, openCell));

        EffectContext entityContext = EffectContext.builder().entityParcelRole("pen").build();
        assertEquals(List.of("folkways_test:fac", "folkways_test:ent"), stats(evaluation, entityContext));

        EffectContext workContext = EffectContext.builder().work("harvest").build();
        assertEquals(List.of("folkways_test:fac", "folkways_test:wrk"), stats(evaluation, workContext));
        assertEquals(List.of("folkways_test:fac"),
            stats(evaluation, EffectContext.builder().work("plant").build()));

        EffectContext everything = EffectContext.builder()
            .parcelRole("pen").parcelId("north")
            .cellPredicate("covered").covered(true)
            .entityParcelRole("pen")
            .work("harvest").build();
        List<String> all = stats(evaluation, everything);
        assertEquals(6, all.size());
        assertTrue(all.containsAll(List.of("folkways_test:fac", "folkways_test:pen", "folkways_test:pb",
            "folkways_test:cell", "folkways_test:ent", "folkways_test:wrk")));
    }

    @Test
    public void reloadChangesTheProfileUsedForEvaluation() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("folkways_test", "reload_farm");
        Map<String, String> first = new LinkedHashMap<>();
        first.put("folkways_test:folkways/building/reload_farm.json", """
            {"facility": "folkways_test:farm",
             "styles": [{"id": "old", "when": {"metric": "x", "at_least": 1}}]}
            """);
        BuildingProfiles.reload(BuildingTestSupport.manager(first));
        BuildingEvaluation before = BuildingEvaluator.evaluate(BuildingProfiles.required(id),
            input(0, BuildingMetrics.builder().metric("x", 1).build()));
        assertEquals("old", before.style().matched().orElseThrow());

        Map<String, String> second = new LinkedHashMap<>();
        second.put("folkways_test:folkways/building/reload_farm.json", """
            {"facility": "folkways_test:farm",
             "styles": [{"id": "new", "when": {"metric": "x", "at_least": 2}}]}
            """);
        BuildingProfiles.reload(BuildingTestSupport.manager(second));
        BuildingEvaluation low = BuildingEvaluator.evaluate(BuildingProfiles.required(id),
            input(0, BuildingMetrics.builder().metric("x", 1).build()));
        assertEquals(BuildingEvaluation.AxisStatus.UNDETERMINED, low.style().status());
        BuildingEvaluation high = BuildingEvaluator.evaluate(BuildingProfiles.required(id),
            input(0, BuildingMetrics.builder().metric("x", 2).build()));
        assertEquals("new", high.style().matched().orElseThrow());
        assertThrows(IllegalArgumentException.class,
            () -> BuildingProfiles.required(ResourceLocation.fromNamespaceAndPath("folkways_test", "missing")));
    }
}
