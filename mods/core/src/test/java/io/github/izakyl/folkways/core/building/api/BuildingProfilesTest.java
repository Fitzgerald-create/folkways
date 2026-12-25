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

public final class BuildingProfilesTest {

    private static final String MINIMAL = """
        {
          "facility": "folkways_test:facility",
          "styles": [
            {"id": "first", "name": "building.test.first",
             "when": {"all": [{"metric": "canopy", "at_most": 0.49}]}},
            {"id": "second", "name": "building.test.second",
             "when": {"all": [{"metric": "canopy", "at_least": 0.5}]}}
          ]
        }
        """;

    private static BuildingProfile parse(String json) {
        return BuildingTestSupport.profile(json);
    }

    private static void rejects(String json) {
        assertThrows("should reject " + json, IllegalArgumentException.class, () -> parse(json));
    }

    @Test
    public void parsesAFullProfile() {
        BuildingProfile profile = parse("""
            {
              "facility": "folkways_test:facility",
              "variant": "crop",
              "schema_version": 1,
              "craft_slots": 3,
              "beauty_slots": 2,
              "styles": [
                {"id": "field", "name": "building.test.field",
                 "when": {"all": [
                   {"metric": "canopy", "at_most": 0.49},
                   {"metric": "crop_cells", "at_least": 96, "min_sample": 16}
                 ]}}
              ],
              "modes": [
                {"id": "openpit", "name": "building.test.openpit",
                 "when": {"any": [{"metric": "open_sky", "at_least": 0.6}]}}
              ],
              "nodes": [
                {"id": "contiguous", "name": "building.test.contiguous", "style": "field", "parent": "field",
                 "min_grade": 1,
                 "when": {"none": [{"metric": "broken_edge", "at_least": 1}]},
                 "requires_mechanism": ["M04", "M05"],
                 "effects": [
                   {"stat": "folkways_test:primary_output", "add": 0.05},
                   {"stat": "folkways_test:premium_chance", "multiply": 1.1,
                    "scope": {"type": "parcel", "role": "crop_plot"}}
                 ]},
                {"id": "shaft_cap", "mode": "openpit", "parent": "openpit",
                 "when": {"metric": "depth", "above": 2, "scope": "self"}}
              ],
              "craft": [
                {"id": "beekeeping", "when": {"metric": "beehives", "at_least": 1}, "min_grade": 1,
                 "effects": [{"stat": "folkways_test:primary_output", "add": 0.04,
                              "scope": {"type": "cell", "covered": true}}]}
              ],
              "beauty": [
                {"id": "hedge", "when": {"metric": "flowers", "at_least": 4}, "scenery": 2.5,
                 "effects": [{"stat": "folkways_test:scenery", "add": 2.5,
                              "scope": {"type": "entity", "role": "pen"}}]}
              ]
            }
            """);
        assertEquals(BuildingTestSupport.ID, profile.id());
        assertEquals(ResourceLocation.parse("folkways_test:facility"), profile.facility());
        assertEquals("crop", profile.variant().orElseThrow());
        assertEquals(1, profile.schemaVersion());
        assertEquals(3, profile.craftSlots());
        assertEquals(2, profile.beautySlots());
        assertEquals(1, profile.styles().size());
        assertEquals(1, profile.modes().size());
        assertEquals(2, profile.nodes().size());
        assertEquals(1, profile.craft().size());
        assertEquals(1, profile.beauty().size());

        BuildingProfile.Root field = profile.styles().get(0);
        assertEquals("field", field.id());
        assertEquals("building.test.field", field.name().orElseThrow());
        BuildingCondition.All when = (BuildingCondition.All) field.when();
        assertEquals(2, when.conditions().size());
        BuildingCondition.Compare canopy = (BuildingCondition.Compare) when.conditions().get(0);
        assertEquals("canopy", canopy.metric());
        assertEquals(BuildingCondition.ConditionScope.SELF, canopy.scope());
        assertEquals(BuildingCondition.Operator.AT_MOST, canopy.operator());
        assertEquals(0.49D, canopy.value(), 0.0D);
        assertEquals(0, canopy.minSample());
        BuildingCondition.Compare crop = (BuildingCondition.Compare) when.conditions().get(1);
        assertEquals(16, crop.minSample());

        BuildingCondition.Any modeWhen = (BuildingCondition.Any) profile.modes().get(0).when();
        assertEquals(1, modeWhen.conditions().size());

        BuildingProfile.Node contiguous = profile.nodes().get(0);
        assertEquals(BuildingProfile.Node.Layer.STYLE, contiguous.layer());
        assertEquals("field", contiguous.axisId());
        assertEquals("field", contiguous.parent().orElseThrow());
        assertEquals(1, contiguous.minGrade());
        assertEquals(List.of("M04", "M05"), contiguous.requiresMechanism());
        assertEquals(2, contiguous.effects().size());
        BuildingEffect first = contiguous.effects().get(0);
        assertEquals(ResourceLocation.parse("folkways_test:primary_output"), first.stat());
        assertEquals(BuildingEffect.Operation.ADD, first.operation());
        assertEquals(0.05D, first.value(), 0.0D);
        assertTrue(first.scope() instanceof EffectScope.Facility);
        BuildingEffect second = contiguous.effects().get(1);
        assertEquals(BuildingEffect.Operation.MULTIPLY, second.operation());
        assertEquals(0.1D, second.value() - 1.0D, 1e-9D);
        EffectScope.Parcel parcel = (EffectScope.Parcel) second.scope();
        assertEquals("crop_plot", parcel.role().orElseThrow());
        assertTrue(parcel.id().isEmpty());

        BuildingProfile.Node shaftCap = profile.nodes().get(1);
        assertEquals(BuildingProfile.Node.Layer.MODE, shaftCap.layer());
        assertEquals("openpit", shaftCap.axisId());
        BuildingCondition.Compare depth = (BuildingCondition.Compare) shaftCap.condition();
        assertEquals(BuildingCondition.Operator.ABOVE, depth.operator());
        assertEquals(2.0D, depth.value(), 0.0D);

        BuildingProfile.Craft craft = profile.craft().get(0);
        assertEquals("beekeeping", craft.id());
        assertEquals(1, craft.minGrade());
        EffectScope.Cell cell = (EffectScope.Cell) craft.effects().get(0).scope();
        assertEquals(Boolean.TRUE, cell.covered().orElseThrow());

        BuildingProfile.Beauty beauty = profile.beauty().get(0);
        assertEquals("hedge", beauty.id());
        assertEquals(2.5D, beauty.scenery(), 0.0D);
        EffectScope.Entity entity = (EffectScope.Entity) beauty.effects().get(0).scope();
        assertEquals("pen", entity.role().orElseThrow());
    }

    @Test
    public void appliesDefaultsWhenOptionalFieldsAreAbsent() {
        BuildingProfile profile = parse(MINIMAL);
        assertTrue(profile.variant().isEmpty());
        assertEquals(1, profile.schemaVersion());
        assertTrue(profile.chains().isEmpty());
        assertEquals(2, profile.craftSlots());
        assertEquals(1, profile.beautySlots());
        assertEquals(BuildingProfile.DEFAULT_STABLE_SAMPLES, profile.sampling().stableSamples());
        assertEquals(BuildingProfile.DEFAULT_PROBE_REACH, profile.sampling().probeReach());
        assertEquals(BuildingProfile.DEFAULT_COVER_HEIGHT, profile.sampling().coverHeight());
        assertTrue(profile.modes().isEmpty());
        assertTrue(profile.nodes().isEmpty());
        assertTrue(profile.craft().isEmpty());
        assertTrue(profile.beauty().isEmpty());
    }

    @Test
    public void parsesSamplingSettingsAndRejectsInvalidOnes() {
        BuildingProfile configured = parse("""
            {
              "facility": "folkways_test:facility",
              "sampling": {"stable_samples": 3, "probe_reach": 6, "cover_height": 20},
              "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]
            }
            """);
        assertEquals(3, configured.sampling().stableSamples());
        assertEquals(6, configured.sampling().probeReach());
        assertEquals(20, configured.sampling().coverHeight());
        BuildingProfile partial = parse("""
            {
              "facility": "folkways_test:facility",
              "sampling": {"probe_reach": 0},
              "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]
            }
            """);
        assertEquals(BuildingProfile.DEFAULT_STABLE_SAMPLES, partial.sampling().stableSamples());
        assertEquals(0, partial.sampling().probeReach());
        assertEquals(BuildingProfile.DEFAULT_COVER_HEIGHT, partial.sampling().coverHeight());
        rejects("""
            {"facility": "folkways_test:facility", "sampling": 2,
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"stable_samples": 0},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"stable_samples": 65},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"stable_samples": 1.5},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"probe_reach": -1},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"probe_reach": 65},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"cover_height": -1},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"cover_height": 257},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:facility", "sampling": {"unknown": 1},
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}]}
            """);
    }

    @Test
    public void omitsWhenAsAlwaysTrueForEntries() {
        BuildingProfile profile = parse("""
            {
              "facility": "folkways_test:facility",
              "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}}],
              "nodes": [{"id": "n", "style": "one"}],
              "craft": [{"id": "c"}],
              "beauty": [{"id": "b", "scenery": 1.0}]
            }
            """);
        assertEquals(BuildingCondition.always(), profile.nodes().get(0).condition());
        assertEquals(BuildingCondition.always(), profile.craft().get(0).when());
        assertEquals(BuildingCondition.always(), profile.beauty().get(0).when());
    }

    @Test
    public void rejectsInvalidProfiles() {
        rejects("{}");
        rejects("{\"styles\": []}");
        rejects(MINIMAL.replace("folkways_test:facility", "not an id!"));
        rejects("""
            {"facility": "folkways_test:f", "schema_version": 3,
             "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "extra": 1}
            """);
        rejects("{\"facility\": \"folkways_test:f\"}");
        rejects("{\"facility\": \"folkways_test:f\", \"styles\": []}");
        rejects("{\"facility\": \"folkways_test:f\", \"styles\": [{\"id\": \"a\", \"when\": {\"metric\": \"x\", \"at_least\": 1}}, {\"id\": \"a\", \"when\": {\"metric\": \"x\", \"at_least\": 2}}]}");
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "craft": [{"id": "a"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a"}, {"id": "n", "style": "a"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "missing"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "modes": [{"id": "m", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "mode": "missing"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "mode": "a"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "parent": "ghost"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}},
             {"id": "b", "when": {"metric": "x", "at_least": 2}}],
             "nodes": [{"id": "n", "style": "a", "parent": "other"},
                       {"id": "other", "style": "b"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "one", "style": "a", "parent": "two"},
                       {"id": "two", "style": "a", "parent": "one"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "one", "style": "a", "parent": "one"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "min_grade": 3}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "min_grade": -1}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "requires_mechanism": "M04"}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "requires_mechanism": ["M04", "M04"]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "requires_mechanism": [""]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [{"stat": "folkways_test:e", "add": 1, "x": 2}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [{"add": 1}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [{"stat": "folkways_test:e"}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [
               {"stat": "folkways_test:e", "add": 1, "multiply": 2}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [{"stat": "not an id", "add": 1}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [
               {"stat": "folkways_test:e", "add": 1, "scope": "parcel"}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [
               {"stat": "folkways_test:e", "add": 1, "scope": {"type": "parcel"}}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [
               {"stat": "folkways_test:e", "add": 1, "scope": {"type": "cell"}}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [
               {"stat": "folkways_test:e", "add": 1, "scope": {"type": "work"}}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "effects": [
               {"stat": "folkways_test:e", "add": 1, "scope": {"type": "facility", "role": "x"}}]}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "craft_slots": 17,
             "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "craft_slots": -1,
             "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "craft_slots": 1.5,
             "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "beauty_slots": 99,
             "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "beauty": [{"id": "b", "scenery": -1}]}
            """);
        rejects("""
            {"facility": "folkways_test:f", "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "craft": [{"id": "c", "scenery": 1}]}
            """);
    }

    @Test
    public void rejectsInvalidConditions() {
        rejectsCondition("{}");
        rejectsCondition("{\"all\": []}");
        rejectsCondition("{\"any\": []}");
        rejectsCondition("{\"none\": []}");
        rejectsCondition("{\"all\": [{\"metric\": \"x\", \"at_least\": 1}], \"any\": [{\"metric\": \"x\", \"at_least\": 1}]}");
        rejectsCondition("{\"all\": [{\"metric\": \"x\", \"at_least\": 1}], \"metric\": \"y\"}");
        rejectsCondition("{\"metric\": \"x\"}");
        rejectsCondition("{\"metric\": \"x\", \"at_least\": 1, \"at_most\": 2}");
        rejectsCondition("{\"metric\": \"\", \"at_least\": 1}");
        rejectsCondition("{\"metric\": 5, \"at_least\": 1}");
        rejectsCondition("{\"metric\": \"x\", \"at_least\": \"1\"}");
        rejectsCondition("{\"metric\": \"x\", \"at_least\": true}");
        rejectsCondition("{\"metric\": \"x\", \"at_least\": 1, \"scope\": \"neighbor\"}");
        rejectsCondition("{\"metric\": \"x\", \"at_least\": 1, \"min_sample\": 0}");
        rejectsCondition("{\"metric\": \"x\", \"at_least\": 1, \"min_sample\": 1.5}");
        rejectsCondition("{\"metric\": \"x\", \"above\": 1, \"unknown\": 2}");
        rejectsCondition("{\"Metric\": \"x\", \"at_least\": 1}");
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < BuildingProfiles.MAX_CONDITION_DEPTH + 1; i++) {
            deep.append("{\"all\": [");
        }
        deep.append("{\"metric\": \"x\", \"at_least\": 1}");
        for (int i = 0; i < BuildingProfiles.MAX_CONDITION_DEPTH + 1; i++) {
            deep.append("]}");
        }
        rejectsCondition(deep.toString());
        StringBuilder many = new StringBuilder("{\"all\": [");
        for (int i = 0; i < BuildingProfiles.MAX_CONDITIONS; i++) {
            if (i > 0) {
                many.append(',');
            }
            many.append("{\"metric\": \"x\", \"at_least\": ").append(i).append('}');
        }
        many.append("]}");
        rejectsCondition(many.toString());
    }

    private static void rejectsCondition(String condition) {
        rejects("""
            {"facility": "folkways_test:f",
             "styles": [{"id": "a", "when": %s}]}
            """.formatted(condition));
    }

    @Test
    public void mapsResourceFilesToProfileIds() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_test", "farm"),
            BuildingProfiles.idOf(ResourceLocation.fromNamespaceAndPath("folkways_test",
                "folkways/building/farm.json")));
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_test", "nested/farm"),
            BuildingProfiles.idOf(ResourceLocation.fromNamespaceAndPath("folkways_test",
                "folkways/building/nested/farm.json")));
        assertThrows(IllegalArgumentException.class,
            () -> BuildingProfiles.idOf(ResourceLocation.parse("folkways_test:folkways/output/farm.json")));
        assertThrows(IllegalArgumentException.class,
            () -> BuildingProfiles.idOf(ResourceLocation.parse("folkways_test:folkways/building/farm.txt")));
        assertThrows(IllegalArgumentException.class,
            () -> BuildingProfiles.idOf(ResourceLocation.parse("folkways_test:folkways/building/.json")));
    }

    @Test
    public void reloadLoadsReplacesAndReportsInvalidFiles() {
        ResourceLocation good = ResourceLocation.fromNamespaceAndPath("folkways_test", "good");
        ResourceLocation broken = ResourceLocation.fromNamespaceAndPath("folkways_test", "broken");
        ResourceLocation unknown = ResourceLocation.fromNamespaceAndPath("folkways_test", "unknown_parent");
        Map<String, String> first = new LinkedHashMap<>();
        first.put("folkways_test:folkways/building/good.json", MINIMAL);
        first.put("folkways_test:folkways/building/broken.json", "{");
        first.put("folkways_test:folkways/building/unknown_parent.json", """
            {"facility": "folkways_test:f",
             "styles": [{"id": "a", "when": {"metric": "x", "at_least": 1}}],
             "nodes": [{"id": "n", "style": "a", "parent": "missing_node"}]}
            """);
        first.put("folkways_test:folkways/building/ignored.txt", MINIMAL);
        BuildingProfiles.reload(BuildingTestSupport.manager(first));
        assertEquals(1, BuildingProfiles.all().size());
        assertTrue(BuildingProfiles.of(good).isPresent());
        assertEquals(2, BuildingProfiles.required(good).styles().size());
        assertTrue(BuildingProfiles.of(broken).isEmpty());
        assertTrue(BuildingProfiles.of(unknown).isEmpty());
        List<BuildingProfiles.Diagnostic> diagnostics = BuildingProfiles.diagnostics();
        assertEquals(2, diagnostics.size());
        assertTrue(diagnostics.stream().anyMatch(item -> item.code().equals("invalid_profile")
            && item.message().contains("missing_node")));
        assertThrows(IllegalArgumentException.class, () -> BuildingProfiles.required(broken));
        try {
            BuildingProfiles.required(ResourceLocation.fromNamespaceAndPath("folkways_test", "ghost"));
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("folkways_test:ghost"));
        }

        Map<String, String> second = new LinkedHashMap<>();
        second.put("folkways_test:folkways/building/farm.json", MINIMAL);
        BuildingProfiles.reload(BuildingTestSupport.manager(second));
        assertEquals(1, BuildingProfiles.all().size());
        assertTrue(BuildingProfiles.of(good).isEmpty());
        assertTrue(BuildingProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "farm")).isPresent());
        assertTrue(BuildingProfiles.diagnostics().isEmpty());

        BuildingProfiles.reload(BuildingTestSupport.manager(Map.of()));
        assertTrue(BuildingProfiles.all().isEmpty());
        assertTrue(BuildingProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "farm")).isEmpty());
        assertFalse(BuildingProfiles.of(good).isPresent());
    }

    @Test
    public void staticConflictCheckFindsOverlappingRootsAndAllowsExclusiveRoots() {
        BuildingProfile exclusive = parse(MINIMAL);
        assertTrue(BuildingProfiles.staticConflicts(exclusive).isEmpty());

        BuildingProfile overlapping = parse("""
            {
              "facility": "folkways_test:f",
              "styles": [
                {"id": "field", "when": {"all": [
                  {"metric": "canopy", "at_most": 0.6},
                  {"metric": "crop_cells", "at_least": 9}
                ]}},
                {"id": "greenhouse", "when": {"all": [
                  {"metric": "canopy", "at_least": 0.5},
                  {"metric": "crop_cells", "at_least": 9}
                ]}}
              ]
            }
            """);
        List<BuildingProfiles.RootConflict> conflicts = BuildingProfiles.staticConflicts(overlapping);
        assertEquals(1, conflicts.size());
        assertEquals("style", conflicts.get(0).axis());
        assertEquals("field", conflicts.get(0).first());
        assertEquals("greenhouse", conflicts.get(0).second());
        assertTrue(conflicts.get(0).message().contains("greenhouse"));

        BuildingProfile modeOverlap = parse("""
            {
              "facility": "folkways_test:f",
              "styles": [{"id": "wood", "when": {"metric": "wood_ratio", "at_least": 0.6}},
                         {"id": "motor", "when": {"metric": "wood_ratio", "at_most": 0.4}}],
              "modes": [
                {"id": "shaft", "when": {"all": [{"metric": "open_sky", "at_most": 0.5}]}},
                {"id": "openpit", "when": {"all": [{"metric": "open_sky", "at_least": 0.4}]}}
              ]
            }
            """);
        List<BuildingProfiles.RootConflict> modeConflicts = BuildingProfiles.staticConflicts(modeOverlap);
        assertEquals(1, modeConflicts.size());
        assertEquals("mode", modeConflicts.get(0).axis());
        assertEquals("shaft", modeConflicts.get(0).first());
        assertEquals("openpit", modeConflicts.get(0).second());

        BuildingProfile complexOverlap = parse("""
            {
              "facility": "folkways_test:f",
              "styles": [
                {"id": "a", "when": {"any": [{"metric": "x", "at_least": 1},
                                              {"metric": "y", "at_least": 1}]}},
                {"id": "b", "when": {"all": [{"metric": "x", "at_least": 2},
                                              {"metric": "z", "below": 3, "scope": "linked"}]}}
              ]
            }
            """);
        assertEquals(1, BuildingProfiles.staticConflicts(complexOverlap).size());

        BuildingProfile identicalNone = parse("""
            {
              "facility": "folkways_test:f",
              "styles": [
                {"id": "a", "when": {"none": [{"metric": "x", "at_least": 1}]}},
                {"id": "b", "when": {"none": [{"metric": "x", "at_least": 1}]}}
              ]
            }
            """);
        assertEquals(1, BuildingProfiles.staticConflicts(identicalNone).size());

        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/building/overlap.json", """
            {"facility": "folkways_test:f",
             "styles": [{"id": "one", "when": {"metric": "x", "at_least": 1}},
                        {"id": "two", "when": {"metric": "x", "at_least": 2}}]}
            """);
        BuildingProfiles.reload(BuildingTestSupport.manager(files));
        assertTrue(BuildingProfiles.required(ResourceLocation.fromNamespaceAndPath("folkways_test", "overlap"))
            .styles().size() == 2);
        assertTrue(BuildingProfiles.diagnostics().stream().anyMatch(item ->
            item.code().equals("static_style_conflict")
                && item.message().contains("'one'") && item.message().contains("'two'")));
    }
}
