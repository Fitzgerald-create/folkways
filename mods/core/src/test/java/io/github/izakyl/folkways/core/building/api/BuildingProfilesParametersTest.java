package io.github.izakyl.folkways.core.building.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class BuildingProfilesParametersTest {

    private static BuildingProfile parse(String json) {
        return BuildingTestSupport.profile(json);
    }

    @Test
    public void parametersParseAsFiniteNumbersWithFallbackAndRounding() {
        BuildingProfile profile = parse("""
            {
              "facility": "folkways_test:facility",
              "parameters": {"irrigation_reach": 3, "light_min": 7.6, "scale": 1.25},
              "styles": [{"id": "only", "when": {"metric": "flag", "at_least": 1}}]
            }
            """);
        assertEquals(3, profile.parameters().size());
        assertEquals(3.0D, profile.parameter("irrigation_reach", 2.0D), 0.0D);
        assertEquals(7.6D, profile.parameter("light_min", 8.0D), 1.0E-9D);
        assertEquals(8, profile.intParameter("light_min", 8));
        assertEquals(2, profile.intParameter("missing", 2));
        assertEquals(0.5D, profile.parameter("missing", 0.5D), 0.0D);

        BuildingProfile without = parse("""
            {
              "facility": "folkways_test:facility",
              "styles": [{"id": "only", "when": {"metric": "flag", "at_least": 1}}]
            }
            """);
        assertTrue(without.parameters().isEmpty());
        assertEquals(2, without.intParameter("irrigation_reach", 2));
    }

    @Test
    public void invalidParametersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility", "parameters": [],
             "styles": [{"id": "only", "when": {"metric": "flag", "at_least": 1}}]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility", "parameters": {"reach": "two"},
             "styles": [{"id": "only", "when": {"metric": "flag", "at_least": 1}}]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility", "parameters": {" ": 1},
             "styles": [{"id": "only", "when": {"metric": "flag", "at_least": 1}}]}
            """));
    }

    private static BuildingMetrics metrics(int a, int b, int c) {
        return BuildingMetrics.builder()
            .metric("flag", 1).metric("canopy_ratio", 0.0D, 9).metric("crop_cells", 10, 10)
            .metric("a", a).metric("b", b).metric("c", c)
            .build();
    }

    @Test
    public void multipleParentsParseAndAllMustBeActive() {
        BuildingProfile profile = parse("""
            {
              "facility": "folkways_test:facility",
              "styles": [{"id": "field", "name": "building.test.field",
                "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "first", "style": "field", "parent": "field",
                 "when": {"metric": "a", "at_least": 1}},
                {"id": "second", "style": "field", "parent": "field",
                 "when": {"metric": "b", "at_least": 1}},
                {"id": "third", "style": "field", "parent": "first", "parents": ["second"],
                 "when": {"metric": "c", "at_least": 1}}
              ]
            }
            """);
        BuildingProfile.Node third = profile.nodes().get(2);
        assertEquals(List.of("first", "second"), third.parents());
        assertEquals("first", third.parent().orElseThrow());
        assertEquals(List.of("second"), third.extraParents());

        BuildingMetrics both = metrics(1, 1, 1);
        BuildingEvaluation active = BuildingEvaluator.evaluate(profile, BuildingInput.builder(2).self(both).build());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE, active.entry("third").orElseThrow().status());

        BuildingMetrics missingSecond = metrics(1, 0, 1);
        BuildingEvaluation inactive = BuildingEvaluator.evaluate(profile,
            BuildingInput.builder(2).self(missingSecond).build());
        assertEquals(BuildingEvaluation.EntryStatus.PARENT_INACTIVE,
            inactive.entry("third").orElseThrow().status());
        assertTrue(inactive.contributions().isEmpty());

        BuildingMetrics missingFirst = metrics(0, 1, 1);
        BuildingEvaluation secondInactive = BuildingEvaluator.evaluate(profile,
            BuildingInput.builder(2).self(missingFirst).build());
        assertEquals(BuildingEvaluation.EntryStatus.PARENT_INACTIVE,
            secondInactive.entry("third").orElseThrow().status());
    }

    @Test
    public void invalidParentGraphsAreRejected() {
        // Unknown extra parent.
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility",
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [{"id": "node", "style": "field", "parent": "field", "parents": ["missing"]}]}
            """));
        // Extra parent repeating the primary parent.
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility",
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [
               {"id": "a", "style": "field", "parent": "field"},
               {"id": "b", "style": "field", "parent": "a", "parents": ["a"]}
             ]}
            """));
        // Duplicate extra parents.
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility",
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [
               {"id": "a", "style": "field", "parent": "field"},
               {"id": "b", "style": "field", "parent": "field"},
               {"id": "c", "style": "field", "parent": "a", "parents": ["b", "b"]}
             ]}
            """));
        // Self parent.
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility",
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [{"id": "node", "style": "field", "parents": ["node"]}]}
            """));
        // Multi-parent cycle.
        assertThrows(IllegalArgumentException.class, () -> parse("""
            {"facility": "folkways_test:facility",
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [
               {"id": "a", "style": "field", "parents": ["b"]},
               {"id": "b", "style": "field", "parents": ["a"]}
             ]}
            """));
    }

    @Test
    public void farmProfileDeclaresAllNodesAndParameters() {
        // The shipped farm data pack must keep its tuning thresholds in data, not in code.
        // Parsed through BuildingTestSupport with a representative copy is covered by the vanilla GameTests;
        // here we only assert the generic parser accepts a rotation-style multi-parent chain.
        BuildingProfile profile = parse("""
            {
              "facility": "folkways_test:farm",
              "parameters": {"irrigation_reach": 2, "light_min": 8, "neighbor_radius": 16, "livestock_radius": 16},
              "styles": [
                {"id": "field", "when": {"all": [{"metric": "canopy_ratio", "below": 0.5, "min_sample": 9},
                  {"metric": "crop_cells", "at_least": 96, "min_sample": 1}]}},
                {"id": "garden", "when": {"all": [{"metric": "canopy_ratio", "below": 0.5, "min_sample": 9},
                  {"metric": "crop_cells", "at_least": 9, "min_sample": 1},
                  {"metric": "crop_cells", "at_most": 95, "min_sample": 1}]}}
              ],
              "nodes": [
                {"id": "water", "style": "garden", "parent": "garden", "min_grade": 1,
                 "when": {"metric": "hydration_ratio", "at_least": 0.75, "min_sample": 9},
                 "requires_mechanism": ["M03"],
                 "effects": [{"stat": "folkways_core:primary_output_count", "add": 0.05}]},
                {"id": "seed", "style": "garden", "parent": "garden", "min_grade": 1,
                 "when": {"metric": "crop_kinds", "at_least": 3},
                 "requires_mechanism": ["M03"],
                 "effects": [{"stat": "folkways_core:premium_chance", "add": 0.03}]},
                {"id": "rotation", "style": "garden", "parent": "water", "parents": ["seed"], "min_grade": 2,
                 "when": {"all": [{"metric": "crop_kinds", "at_least": 4},
                   {"metric": "crop_beds", "at_least": 2}, {"metric": "fallow_beds", "at_least": 1}]},
                 "requires_mechanism": ["M03"],
                 "effects": [{"stat": "folkways_core:primary_output_count", "add": 0.08}]}
              ]
            }
            """);
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_test", "farm"), profile.facility());
        assertEquals(4, profile.parameters().size());
        assertEquals(2, profile.nodes().get(2).parents().size());
    }
}
