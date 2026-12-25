package io.github.izakyl.folkways.core.building.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSettings;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.building.effect.api.FacilitySubareaEvaluations;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class BuildingTraitFrameworkTest {

    private static final String CHAINED = """
        {
          "facility": "folkways_test:farm",
          "schema_version": 2,
          "craft_slots": 0,
          "beauty_slots": 0,
          "styles": [
            {"id": "field", "when": {"metric": "flag", "at_least": 1}},
            {"id": "garden", "when": {"metric": "flag", "at_least": 2}},
            {"id": "greenhouse", "when": {"metric": "flag", "at_least": 3}}
          ],
          "chains": [
            {"id": "area_water", "panel": "area", "steps": ["area_one", "area_two"]},
            {"id": "field_chain", "panel": "field", "steps": ["field_one", "field_two"]}
          ],
          "nodes": [
            {"id": "area_one", "layer": "area",
             "effects": [
               {"stat": "folkways_core:primary_output_count", "add": 0.06},
               {"stat": "folkways_core:premium_chance", "add": 0.03,
                "scope": {"subarea_style": "greenhouse"}}
             ]},
            {"id": "area_two", "layer": "area", "parent": "area_one", "min_grade": 1,
             "when": {"metric": "second", "at_least": 1}},
            {"id": "field_one", "style": "field", "parent": "field",
             "effects": [{"stat": "folkways_core:scenery", "add": 1}]},
            {"id": "field_two", "style": "field", "parent": "field_one",
             "when": {"metric": "second", "at_least": 1}}
          ],
          "craft": [
            {"id": "c1", "when": {"metric": "flag", "at_least": 1}},
            {"id": "c2", "when": {"metric": "flag", "at_least": 1}},
            {"id": "c3", "when": {"metric": "flag", "at_least": 1}}
          ],
          "beauty": [
            {"id": "b1", "scenery": 1.0},
            {"id": "b2", "scenery": 1.0}
          ]
        }
        """;

    private static BuildingInput input(int grade, BuildingMetrics self) {
        return BuildingInput.builder(grade).self(self).build();
    }

    private static BuildingEvaluation evaluate(BuildingProfile profile, int grade, BuildingMetrics self) {
        return BuildingEvaluator.evaluate(profile, input(grade, self));
    }

    private static void rejects(String json) {
        assertThrows("should reject " + json, IllegalArgumentException.class,
            () -> BuildingTestSupport.profile(json));
    }

    private static String chainedWith(String chains, String nodes) {
        return """
            {
              "facility": "folkways_test:farm",
              "schema_version": 2,
              "styles": [
                {"id": "field", "when": {"metric": "flag", "at_least": 1}},
                {"id": "garden", "when": {"metric": "flag", "at_least": 2}}
              ],
              "chains": [%s],
              "nodes": [%s]
            }
            """.formatted(chains, nodes);
    }

    @Test
    public void parsesSchemaTwoChainsAreaNodesAndSubareaScope() {
        BuildingProfile profile = BuildingTestSupport.profile(CHAINED);
        assertEquals(2, profile.schemaVersion());
        assertEquals(0, profile.craftSlots());
        assertEquals(0, profile.beautySlots());
        assertEquals(2, profile.chains().size());
        BuildingProfile.Chain water = profile.chains().get(0);
        assertEquals("area_water", water.id());
        assertEquals("area", water.panel());
        assertEquals(List.of("area_one", "area_two"), water.steps());
        assertEquals(2, water.tierOf("area_two"));
        assertEquals(0, water.tierOf("missing"));
        assertEquals("field_chain", profile.chainOf("field_two").orElseThrow().id());

        BuildingProfile.Node area = profile.node("area_one").orElseThrow();
        assertEquals(BuildingProfile.Node.Layer.AREA, area.layer());
        assertEquals("", area.axisId());
        assertTrue(area.parent().isEmpty());
        assertEquals(BuildingEffect.Operation.ADD, area.effects().get(0).operation());
        EffectScope.SubareaStyle scoped = (EffectScope.SubareaStyle) area.effects().get(1).scope();
        assertEquals("greenhouse", scoped.style());
        assertTrue(scoped.matches(EffectContext.builder().subareaStyle("greenhouse").build()));
        assertFalse(scoped.matches(EffectContext.builder().subareaStyle("garden").build()));
        assertFalse(scoped.matches(EffectContext.facility()));

        BuildingProfile.Node second = profile.node("area_two").orElseThrow();
        assertEquals("area_one", second.parent().orElseThrow());
        assertEquals(1, second.minGrade());
    }

    @Test
    public void schemaOneStillParsesWithOldSemantics() {
        BuildingProfile profile = BuildingTestSupport.profile("""
            {"facility": "folkways_test:farm", "schema_version": 1,
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "field"}]}
            """);
        assertEquals(1, profile.schemaVersion());
        assertTrue(profile.chains().isEmpty());
        assertEquals(BuildingProfile.DEFAULT_CRAFT_SLOTS, profile.craftSlots());
        assertEquals(BuildingProfile.DEFAULT_BEAUTY_SLOTS, profile.beautySlots());
    }

    @Test
    public void rejectsInvalidChainsAndAreaNodes() {
        String goodNode = "{\"id\": \"a1\", \"layer\": \"area\"}";
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"missing\"]}", goodNode));
        rejects(chainedWith(
            "{\"id\": \"c1\", \"panel\": \"area\", \"steps\": [\"a1\"]},"
                + "{\"id\": \"c2\", \"panel\": \"area\", \"steps\": [\"a1\"]}",
            goodNode));
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": []}", goodNode));
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"a1\", \"a2\", \"a3\", \"a4\", \"a5\", \"a6\"]}",
            "{\"id\": \"a1\", \"layer\": \"area\"}, {\"id\": \"a2\", \"layer\": \"area\"},"
                + "{\"id\": \"a3\", \"layer\": \"area\"}, {\"id\": \"a4\", \"layer\": \"area\"},"
                + "{\"id\": \"a5\", \"layer\": \"area\"}, {\"id\": \"a6\", \"layer\": \"area\"}"));
        // area panel cannot list a STYLE node
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"s1\"]}",
            "{\"id\": \"s1\", \"style\": \"field\", \"parent\": \"field\"}"));
        // style panel cannot list an AREA node
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"field\", \"steps\": [\"a1\"]}", goodNode));
        // style panel cannot list a node of another style
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"field\", \"steps\": [\"g1\"]}",
            "{\"id\": \"g1\", \"style\": \"garden\", \"parent\": \"garden\"}"));
        // steps must chain by parent
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"a1\", \"a2\"]}",
            goodNode + ", {\"id\": \"a2\", \"layer\": \"area\"}"));
        // first area step must not declare a parent
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"a1\", \"a2\"]}",
            "{\"id\": \"a1\", \"layer\": \"area\", \"parent\": \"a0\"}, {\"id\": \"a0\", \"layer\": \"area\"},"
                + "{\"id\": \"a2\", \"layer\": \"area\", \"parent\": \"a1\"}"));
        // first style step must have the style root as parent
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"field\", \"steps\": [\"s1\"]}",
            "{\"id\": \"s1\", \"style\": \"field\"}"));
        // duplicate chain id
        rejects(chainedWith(
            "{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"a1\"]},"
                + "{\"id\": \"c\", \"panel\": \"field\", \"steps\": [\"s1\"]}",
            goodNode + ", {\"id\": \"s1\", \"style\": \"field\", \"parent\": \"field\"}"));
        // unknown panel
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"mine\", \"steps\": [\"a1\"]}", goodNode));
        // unknown chain field
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"a1\"], \"extra\": 1}", goodNode));
        // AREA node declaring a style
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"a1\"]}",
            "{\"id\": \"a1\", \"layer\": \"area\", \"style\": \"field\"}"));
        // unknown layer
        rejects(chainedWith("{\"id\": \"c\", \"panel\": \"area\", \"steps\": [\"a1\"]}",
            "{\"id\": \"a1\", \"layer\": \"roof\"}"));
        // layer area and chains are schema 2 only
        rejects("""
            {"facility": "folkways_test:f", "schema_version": 1,
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "chains": [{"id": "c", "panel": "area", "steps": ["a1"]}],
             "nodes": [{"id": "a1", "layer": "area"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "schema_version": 1,
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [{"id": "a1", "layer": "area"}]}
            """);
        // subarea_style scope takes no other fields
        rejects("""
            {"facility": "folkways_test:f", "schema_version": 2,
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "nodes": [{"id": "a1", "layer": "area",
                        "effects": [{"stat": "folkways_core:premium_chance", "add": 0.03,
                                     "scope": {"subarea_style": "greenhouse", "type": "facility"}}]}]}
            """);
    }

    @Test
    public void areaNodesIgnoreTheStyleAxisAndChainThroughParents() {
        BuildingProfile profile = BuildingTestSupport.profile(CHAINED);
        BuildingEvaluation undetermined = evaluate(profile, 0,
            BuildingMetrics.builder().metric("flag", 0).build());
        assertEquals(BuildingEvaluation.AxisStatus.UNDETERMINED, undetermined.style().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            undetermined.entry("area_one").orElseThrow().status());
        assertEquals(BuildingEvaluation.Layer.AREA,
            undetermined.entry("area_one").orElseThrow().layer());
        // grade is checked before the parent chain, so the grade-1 step reports GRADE_TOO_LOW first
        assertEquals(BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            undetermined.entry("area_two").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.AXIS_UNMATCHED,
            undetermined.entry("field_one").orElseThrow().status());
        assertTrue(undetermined.contributions().stream()
            .anyMatch(c -> c.sourceId().equals("area_one") && c.layer() == BuildingEvaluation.Layer.AREA));
        assertFalse(undetermined.contributions().stream().anyMatch(c -> c.sourceId().equals("area_two")));

        BuildingEvaluation grown = evaluate(profile, 1,
            BuildingMetrics.builder().metric("flag", 1).metric("second", 1).build());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            grown.entry("area_two").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            grown.entry("field_one").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            grown.entry("field_two").orElseThrow().status());
        // low tier effects keep contributing alongside the later tier
        assertTrue(grown.contributions().stream().anyMatch(c -> c.sourceId().equals("area_one")));
        assertTrue(grown.contributions().stream().anyMatch(c -> c.sourceId().equals("area_two") == false
            && c.sourceId().equals("area_one")));

        BuildingEvaluation lowGrade = evaluate(profile, 0,
            BuildingMetrics.builder().metric("flag", 1).metric("second", 1).build());
        assertEquals(BuildingEvaluation.EntryStatus.GRADE_TOO_LOW,
            lowGrade.entry("area_two").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            lowGrade.entry("area_one").orElseThrow().status());

        BuildingProfile gated = BuildingTestSupport.profile("""
            {"facility": "folkways_test:farm", "schema_version": 2,
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "chains": [{"id": "c", "panel": "area", "steps": ["a_root", "a_child"]}],
             "nodes": [
               {"id": "a_root", "layer": "area", "when": {"metric": "flag", "at_least": 1}},
               {"id": "a_child", "layer": "area", "parent": "a_root"}
             ]}
            """);
        BuildingEvaluation broken = evaluate(gated, 0, BuildingMetrics.builder().metric("flag", 0).build());
        assertEquals(BuildingEvaluation.EntryStatus.UNSATISFIED,
            broken.entry("a_root").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.PARENT_INACTIVE,
            broken.entry("a_child").orElseThrow().status());
        BuildingEvaluation unbroken = evaluate(gated, 0, BuildingMetrics.builder().metric("flag", 1).build());
        assertEquals(BuildingEvaluation.EntryStatus.ACTIVE,
            unbroken.entry("a_child").orElseThrow().status());
    }

    @Test
    public void zeroSlotsMeanUnlimitedOnlyInSchemaTwo() {
        BuildingProfile schemaTwo = BuildingTestSupport.profile(CHAINED);
        BuildingEvaluation unlimited = evaluate(schemaTwo, 0,
            BuildingMetrics.builder().metric("flag", 1).build());
        assertEquals(List.of("c1", "c2", "c3"), unlimited.activeCraft());
        assertEquals(List.of("b1", "b2"), unlimited.activeBeauty());
        assertTrue(unlimited.entries().stream()
            .noneMatch(e -> e.status() == BuildingEvaluation.EntryStatus.OVER_LIMIT));
        assertTrue(unlimited.diagnostics().stream().noneMatch(d -> d.code().equals("limit_exceeded")));

        BuildingProfile schemaOne = BuildingTestSupport.profile("""
            {"facility": "folkways_test:farm", "schema_version": 1, "craft_slots": 0, "beauty_slots": 0,
             "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
             "craft": [{"id": "c1"}, {"id": "c2"}],
             "beauty": [{"id": "b1", "scenery": 1.0}]}
            """);
        BuildingEvaluation limited = evaluate(schemaOne, 0,
            BuildingMetrics.builder().metric("flag", 1).build());
        assertTrue(limited.activeCraft().isEmpty());
        assertTrue(limited.activeBeauty().isEmpty());
        assertEquals(BuildingEvaluation.EntryStatus.OVER_LIMIT,
            limited.entry("c1").orElseThrow().status());
        assertEquals(BuildingEvaluation.EntryStatus.OVER_LIMIT,
            limited.entry("b1").orElseThrow().status());
    }

    @Test
    public void evaluateSubareaOnlyEvaluatesStyleNodes() {
        BuildingProfile profile = BuildingTestSupport.profile(CHAINED);
        BuildingInput subarea = BuildingInput.builder(1)
            .self(BuildingMetrics.builder().metric("flag", 1).metric("second", 1).build()).build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluateSubarea(profile, subarea);
        assertEquals(BuildingEvaluation.AxisStatus.MATCHED, evaluation.style().status());
        assertEquals("field", evaluation.style().matched().orElseThrow());
        assertTrue(evaluation.mode().isEmpty());
        assertEquals(List.of("field_one", "field_two"),
            evaluation.entries().stream().map(BuildingEvaluation.EntryResult::id).toList());
        assertTrue(evaluation.entry("area_one").isEmpty());
        assertTrue(evaluation.entry("c1").isEmpty());
        assertTrue(evaluation.entry("b1").isEmpty());
        assertTrue(evaluation.activeCraft().isEmpty());
        assertTrue(evaluation.activeBeauty().isEmpty());
        assertEquals(0.0D, evaluation.scenery(), 0.0D);
        assertEquals(List.of("field_one"),
            evaluation.contributions().stream().map(BuildingEvaluation.Contribution::sourceId).toList());
        assertTrue(evaluation.contributions().stream()
            .allMatch(c -> c.layer() == BuildingEvaluation.Layer.STYLE));
    }

    @Test
    public void newEffectKeysAreRegisteredWithTheirKinds() {
        Map<ResourceLocation, FacilityEffectKey.Kind> expected = new LinkedHashMap<>();
        expected.put(FacilityEffectKeys.WORK_TIME_REDUCTION, FacilityEffectKey.Kind.BONUS);
        expected.put(FacilityEffectKeys.WORKER_MOOD, FacilityEffectKey.Kind.POINTS);
        expected.put(FacilityEffectKeys.EXTRA_SEED, FacilityEffectKey.Kind.POINTS);
        expected.put(FacilityEffectKeys.FIRST_HARVEST_DEPOSIT, FacilityEffectKey.Kind.POINTS);
        expected.put(FacilityEffectKeys.MOISTURE_DECAY_REDUCTION, FacilityEffectKey.Kind.BONUS);
        expected.put(FacilityEffectKeys.IRRIGATION_REACH, FacilityEffectKey.Kind.POINTS);
        expected.put(FacilityEffectKeys.ROAD_CROWD, FacilityEffectKey.Kind.BONUS);
        expected.put(FacilityEffectKeys.ROAD_SCENERY, FacilityEffectKey.Kind.POINTS);
        expected.forEach((id, kind) -> {
            assertTrue(FacilityEffectKeys.isRegistered(id));
            assertEquals(kind, FacilityEffectKeys.require(id).kind());
            assertEquals("folkways_core", id.getNamespace());
        });
        FacilityEffectKeys.validate(FacilityEffectKeys.WORK_TIME_REDUCTION, BuildingEffect.Operation.ADD, 0.15D);
        FacilityEffectKeys.validate(FacilityEffectKeys.EXTRA_SEED, BuildingEffect.Operation.ADD, 1.0D);
        assertThrows(IllegalArgumentException.class,
            () -> FacilityEffectKeys.validate(FacilityEffectKeys.EXTRA_SEED, BuildingEffect.Operation.MULTIPLY, 1.5D));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityEffectKeys.validate(FacilityEffectKeys.WORKER_MOOD, BuildingEffect.Operation.MULTIPLY, 1.5D));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityEffectKeys.validate(FacilityEffectKeys.ROAD_SCENERY, BuildingEffect.Operation.MULTIPLY, 2.0D));
    }

    @Test
    public void customCapsExtendFacilityEffectSettings() {
        FacilityEffectSettings defaults = FacilityEffectSettings.defaults();
        assertEquals(Double.POSITIVE_INFINITY, defaults.capFor(FacilityEffectKeys.require(FacilityEffectKeys.WORK_TIME_REDUCTION)), 0.0D);
        FacilityEffectSettings capped = new FacilityEffectSettings(0.40D, 0.10D, 0.10D, 100.0D,
            Map.of(FacilityEffectKeys.WORK_TIME_REDUCTION, 0.50D, FacilityEffectKeys.EXTRA_SEED, 2.0D));
        assertEquals(0.50D, capped.capFor(FacilityEffectKeys.require(FacilityEffectKeys.WORK_TIME_REDUCTION)), 1e-9D);
        assertEquals(2.0D, capped.capFor(FacilityEffectKeys.require(FacilityEffectKeys.EXTRA_SEED)), 1e-9D);
        assertEquals(0.40D, capped.capFor(FacilityEffectKeys.require(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT)), 1e-9D);
        assertThrows(IllegalArgumentException.class,
            () -> new FacilityEffectSettings(0.40D, 0.10D, 0.10D, 100.0D, Map.of(FacilityEffectKeys.EXTRA_SEED, -1.0D)));
        assertThrows(IllegalArgumentException.class,
            () -> new FacilityEffectSettings(0.40D, 0.10D, 0.10D, 100.0D, Map.of(FacilityEffectKeys.EXTRA_SEED, Double.NaN)));
    }

    @Test
    public void subareaStyleScopeAndCombinedQueriesSumBeforeCapping() {
        BuildingProfile profile = BuildingTestSupport.profile(CHAINED);
        BuildingEvaluation evaluation = evaluate(profile, 0,
            BuildingMetrics.builder().metric("flag", 1).build());
        EffectContext greenhouse = EffectContext.builder().subareaStyle("greenhouse").build();
        EffectContext garden = EffectContext.builder().subareaStyle("garden").build();
        FacilityEffectSettings settings = FacilityEffectSettings.defaults();
        assertEquals(0.03D, FacilityEffects.query(evaluation, greenhouse, settings).premiumChanceBonus(), 1e-9D);
        assertEquals(0.0D, FacilityEffects.query(evaluation, garden, settings).premiumChanceBonus(), 1e-9D);
        assertEquals(0.0D, FacilityEffects.query(evaluation, EffectContext.facility(), settings)
            .premiumChanceBonus(), 1e-9D);

        // area and subarea contributions of the same key add up, then clamp once at +10pp
        List<BuildingEvaluation.Contribution> combined = new java.util.ArrayList<>(evaluation.contributions());
        BuildingEffect premium = new BuildingEffect(FacilityEffectKeys.PREMIUM_CHANCE,
            BuildingEffect.Operation.ADD, 0.08D, EffectScope.facility());
        combined.add(new BuildingEvaluation.Contribution("subarea_node", BuildingEvaluation.Layer.STYLE, premium));
        BuildingEffect more = new BuildingEffect(FacilityEffectKeys.PREMIUM_CHANCE,
            BuildingEffect.Operation.ADD, 0.05D, EffectScope.facility());
        combined.add(new BuildingEvaluation.Contribution("area_node", BuildingEvaluation.Layer.AREA, more));
        FacilityEffectLedger ledger = FacilityEffects.query(combined, EffectContext.facility(), settings, 0);
        assertTrue(ledger.capped(FacilityEffectKeys.PREMIUM_CHANCE));
        assertEquals(0.10D, ledger.premiumChanceBonus(), 1e-9D);

        // a level baseline is added ahead of the contributions
        FacilityEffectLedger atLevel = FacilityEffects.query(evaluation.contributions(),
            EffectContext.facility(), settings, 2);
        // level 2 baseline +0.20 plus the area node's +0.06
        assertEquals(0.26D, atLevel.primaryOutputBonus(), 1e-9D);
    }

    @Test
    public void subareaEvaluationsPublishByFacilityAndParcel() {
        BuildingProfile profile = BuildingTestSupport.profile(CHAINED);
        BuildingEvaluation evaluation = BuildingEvaluator.evaluateSubarea(profile,
            input(1, BuildingMetrics.builder().metric("flag", 1).metric("second", 1).build()));
        UUID facility = new UUID(11L, 23L);
        ResourceLocation type = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
        assertTrue(FacilitySubareaEvaluations.get(facility, type).isEmpty());
        FacilitySubareaEvaluations.replace(facility, type, Map.of("p1", evaluation));
        assertEquals(Optional.of(evaluation), FacilitySubareaEvaluations.find(facility, type, "p1"));
        assertTrue(FacilitySubareaEvaluations.find(facility, type, "missing").isEmpty());
        FacilitySubareaEvaluations.replace(facility, type, Map.of());
        assertTrue(FacilitySubareaEvaluations.get(facility, type).isEmpty());
        FacilitySubareaEvaluations.reset();

        FacilityEffectSource source = FacilityEffectSource.of(facility, type, evaluation);
        assertTrue(source.subareaEvaluations(facility, type).isEmpty());
        assertEquals(Optional.of(evaluation), source.evaluation(facility, type));
    }
}
