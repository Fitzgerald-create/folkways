package io.github.izakyl.folkways.core.leisure.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.Level;
import org.junit.After;
import org.junit.Test;

public final class LeisureTraitTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final BlockPos ANCHOR = new BlockPos(4, 64, 8);
    private static final ResourceLocation ZOO_ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "zoo");
    private static final ResourceLocation MUSEUM_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "museum");
    private static final ResourceLocation RESTAURANT_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant");

    @After
    public void reset() {
        FacilityMetricField.clear();
        LeisureFamilies.reload(manager(Map.of()));
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    private static LeisureFamily parse(ResourceLocation id, String text) {
        return LeisureFamilies.parse(id, JsonParser.parseString(text).getAsJsonObject());
    }

    private static String zooWithTraits() {
        return """
            {
              "schema_version": 1,
              "family": "folkways_test:zoo",
              "implemented": true,
              "name": "test.zoo",
              "tags": ["test:animal"],
              "scan_margin": 0,
              "evidence": [
                {"id": "animals", "name": "test.evidence.animals", "kind": "entity",
                 "match": ["minecraft:cow"], "at_least": 1, "weight": 1.0, "required": true},
                {"id": "coral", "name": "test.evidence.coral", "kind": "block",
                 "match": ["minecraft:tube_coral_block"], "at_least": 1, "weight": 1.0, "required": false}
              ],
              "traits": [
                {
                  "id": "ecosystem",
                  "name": "test.trait.ecosystem",
                  "stack": false,
                  "levels": [
                    {"tier": 1, "name": "test.trait.ecosystem_1",
                     "condition": {"metric": "animals", "name": "test.metric.animals", "at_least": 1},
                     "effects": {"scenery": 1}},
                    {"tier": 2, "name": "test.trait.ecosystem_2",
                     "condition": {"metric": "animals", "name": "test.metric.animals", "at_least": 2},
                     "effects": {"scenery": 2}}
                  ]
                },
                {
                  "id": "coral_reef",
                  "name": "test.trait.coral_reef",
                  "levels": [
                    {"tier": 1, "name": "test.trait.coral_reef_1",
                     "condition": {"metric": "coral", "name": "test.metric.coral", "at_least": 1},
                     "effects": {"scenery": 4}}
                  ]
                }
              ]
            }
            """;
    }

    private static String traitedRestaurantJson() {
        return """
            {
              "schema_version": 1,
              "family": "folkways_test:restaurant",
              "implemented": true,
              "name": "test.leisure.restaurant",
              "tags": ["test:dining"],
              "scan_margin": 0,
              "evidence": [
                {"id": "seats", "name": "test.evidence.seats", "kind": "block",
                 "match": ["minecraft:oak_stairs"], "at_least": 1, "weight": 1.0, "required": true},
                {"id": "kitchen", "name": "test.evidence.kitchen", "kind": "block",
                 "match": ["minecraft:smoker"], "at_least": 1, "weight": 2.0, "required": false}
              ],
              "traits": [
                {
                  "id": "scale",
                  "name": "test.trait.scale",
                  "stack": false,
                  "levels": [
                    {"tier": 1, "name": "test.trait.scale_1",
                     "condition": {"metric": "seats", "name": "test.evidence.seats", "at_least": 1},
                     "effects": {"leisure": 1}},
                    {"tier": 2, "name": "test.trait.scale_2",
                     "condition": {"metric": "seats", "name": "test.evidence.seats", "at_least": 2},
                     "effects": {"leisure": 1}},
                    {"tier": 3, "name": "test.trait.scale_3",
                     "condition": {"metric": "seats", "name": "test.evidence.seats", "at_least": 3},
                     "effects": {"leisure": 1}}
                  ]
                },
                {
                  "id": "kitchen_side",
                  "name": "test.trait.kitchen_side",
                  "stack": true,
                  "levels": [
                    {"tier": 1, "name": "test.trait.kitchen_side_1",
                     "condition": {"metric": "kitchen", "name": "test.evidence.kitchen", "at_least": 1},
                     "effects": {"leisure": 1}},
                    {"tier": 2, "name": "test.trait.kitchen_side_2",
                     "condition": {"metric": "kitchen", "name": "test.evidence.kitchen", "at_least": 2},
                     "effects": {"leisure": 2}}
                  ]
                },
                {
                  "id": "welcoming",
                  "name": "test.trait.welcoming",
                  "stack": false,
                  "levels": [
                    {"tier": 1, "name": "test.trait.welcoming_1",
                     "condition": {"any": [
                       {"metric": "seats", "name": "test.evidence.seats", "at_least": 1},
                       {"metric": "kitchen", "name": "test.evidence.kitchen", "at_least": 1}
                     ]},
                     "effects": {"leisure": 1, "scenery": 5}}
                  ]
                }
              ]
            }
            """;
    }

    private static String reservedWithTraits() {
        return """
            {
              "schema_version": 1,
              "family": "folkways_test:museum",
              "implemented": false,
              "name": "test.museum",
              "traits": [
                {
                  "id": "collection_system",
                  "name": "test.trait.collection_system",
                  "levels": [
                    {"tier": 1, "name": "test.trait.collection_system_1",
                     "condition": {"metric": "exhibits", "name": "test.metric.exhibits", "at_least": 1},
                     "effects": {"scenery": 5}}
                  ]
                }
              ]
            }
            """;
    }

    @Test
    public void traitLinesEvaluateTogetherWithTiersStackingAndMissingRequirements() {
        LeisureFamily family = parse(RESTAURANT_ID, traitedRestaurantJson());
        assertEquals(3, family.traits().size());
        assertEquals("scale", family.trait("scale").orElseThrow().id());
        assertFalse(family.trait("scale").orElseThrow().stack());
        assertTrue(family.trait("kitchen_side").orElseThrow().stack());

        // seats 2, kitchen 2: evidence 1 + 2 = 3; scale tier II (1), stacked kitchen tiers I+II (1+2), welcoming (1) = 5.
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family, Map.of("seats", 2, "kitchen", 2));
        assertTrue(evaluation.recognized());
        assertEquals(3.0D, evaluation.evidenceScore(), 0.0D);
        assertEquals(5.0D, evaluation.traits().effect(TraitEffects.LEISURE), 0.0D);
        assertEquals(5.0D, evaluation.traits().effect(TraitEffects.SCENERY), 0.0D);
        assertEquals(8.0D, evaluation.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(5.0D, evaluation.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(6, evaluation.traits().statuses().size());
        assertEquals(3, evaluation.traits().active().stream().map(TraitStatus::lineId).distinct().count());
        assertEquals(Set.of("scale", "kitchen_side", "welcoming"),
            evaluation.traits().active().stream().map(TraitStatus::lineId).collect(Collectors.toSet()));

        List<TraitStatus> scale = evaluation.traits().line("scale");
        assertEquals(3, scale.size());
        assertTrue(scale.get(0).unlocked() && !scale.get(0).active());
        assertTrue(scale.get(1).unlocked() && scale.get(1).active());
        assertFalse(scale.get(2).unlocked() || scale.get(2).active());
        TraitRequirement missing = scale.get(2).missing().getFirst();
        assertEquals("test.evidence.seats", missing.name());
        assertEquals(2.0D, missing.current(), 0.0D);
        assertEquals(3.0D, missing.target(), 0.0D);

        List<TraitStatus> stacked = evaluation.traits().line("kitchen_side");
        assertTrue(stacked.get(0).active() && stacked.get(1).active() && stacked.get(0).stack());
        TraitStatus welcoming = evaluation.traits().line("welcoming").getFirst();
        assertTrue(welcoming.active());
        assertTrue(welcoming.missing().isEmpty());
        assertEquals(1.0D, welcoming.effect(TraitEffects.LEISURE), 0.0D);

        // seats 1 only: scale tier I active, kitchen_side locked with current 0/target 1, welcoming active through any.
        LeisureEvaluation minimal = LeisureEvaluation.evaluate(family, Map.of("seats", 1));
        assertTrue(minimal.recognized());
        // seats evidence 1 + scale I (1) + welcoming through any (1) = 3; welcoming's scenery effect stays separate.
        assertEquals(3.0D, minimal.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(5.0D, minimal.score(FacilityMetric.SCENERY), 0.0D);
        assertTrue(minimal.traits().line("scale").getFirst().active());
        TraitStatus lockedSide = minimal.traits().line("kitchen_side").getFirst();
        assertFalse(lockedSide.unlocked() || lockedSide.active());
        assertEquals(0.0D, lockedSide.missing().getFirst().current(), 0.0D);
        assertEquals(1.0D, lockedSide.missing().getFirst().target(), 0.0D);
        assertTrue(minimal.traits().line("welcoming").getFirst().active());
    }

    @Test
    public void sceneryTraitsAddOnlyToSceneryWhileEvidenceStaysLeisure() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/zoo.json", zooWithTraits());
        LeisureFamilies.reload(manager(files));
        assertTrue(LeisureFamilies.diagnostics().isEmpty());
        LeisureFamily zoo = LeisureFamilies.required(ZOO_ID);
        assertEquals(2, zoo.traits().size());
        assertEquals(2, zoo.trait("ecosystem").orElseThrow().levels().size());

        LeisureEvaluation twoAnimals = LeisureEvaluation.evaluate(zoo, Map.of("animals", 2));
        assertTrue(twoAnimals.recognized());
        // animals evidence 1 → LEISURE; ecosystem highest tier only (2) → SCENERY; lower tier is unlocked but not counted.
        assertEquals(1.0D, twoAnimals.evidenceScore(), 0.0D);
        assertEquals(1.0D, twoAnimals.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(2.0D, twoAnimals.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(2, twoAnimals.traits().unlocked().size());
        assertEquals(1, twoAnimals.traits().active().size());
        List<TraitStatus> ecosystem = twoAnimals.traits().line("ecosystem");
        assertTrue(ecosystem.get(0).unlocked());
        assertFalse(ecosystem.get(0).active());
        assertTrue(ecosystem.get(1).active());
        TraitStatus coral = twoAnimals.traits().line("coral_reef").getFirst();
        assertFalse(coral.unlocked());
        assertEquals(0.0D, coral.requirements().getFirst().current(), 0.0D);
        assertEquals(1.0D, coral.requirements().getFirst().target(), 0.0D);
        assertEquals("coral", coral.missing().getFirst().metric());

        LeisureEvaluation withCoral = LeisureEvaluation.evaluate(zoo, Map.of("animals", 2, "coral", 1));
        // evidence animals 1 + coral 1 → LEISURE; ecosystem tier 2 (2) + coral_reef (4) → SCENERY.
        assertEquals(2.0D, withCoral.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(6.0D, withCoral.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(2, withCoral.traits().active().size());
        assertTrue(withCoral.traits().active().stream().anyMatch(status -> status.lineId().equals("ecosystem")));
        assertTrue(withCoral.traits().active().stream().anyMatch(status -> status.lineId().equals("coral_reef")));
    }

    @Test
    public void unimplementedFamilyWithTraitDataIsNeverRecognizedOrEvaluated() {
        LeisureFamily museum = parse(MUSEUM_ID, reservedWithTraits());
        assertFalse(museum.implemented());
        assertEquals(1, museum.traits().size());
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(museum, Map.of("exhibits", 99));
        assertFalse(evaluation.recognized());
        assertEquals(0.0D, evaluation.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(0.0D, evaluation.score(FacilityMetric.SCENERY), 0.0D);
        assertTrue(evaluation.traits().statuses().isEmpty());
        assertTrue(evaluation.evidence().isEmpty());
        UUID venue = UUID.randomUUID();
        assertNull(LeisureSources.publish(museum, venue, OVERWORLD, ANCHOR, evaluation));
        assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
    }

    @Test
    public void publishingScalesOnlySceneryAndUnrecognizedPublishesNothing() {
        LeisureFamily family = parse(RESTAURANT_ID, traitedRestaurantJson());
        // No required seating: traits still evaluate, but the facility is unrecognized and scores zero.
        LeisureEvaluation unrecognized = LeisureEvaluation.evaluate(family, Map.of("kitchen", 2));
        assertFalse(unrecognized.recognized());
        assertEquals(0.0D, unrecognized.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(0.0D, unrecognized.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(3, unrecognized.traits().active().size());
        UUID venue = UUID.randomUUID();
        assertNull(LeisureSources.publish(family, venue, OVERWORLD, ANCHOR, unrecognized));
        assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());

        LeisureEvaluation recognized = LeisureEvaluation.evaluate(family, Map.of("seats", 2, "kitchen", 2));
        ResourceLocation sourceId = LeisureSources.sourceId(RESTAURANT_ID, venue);
        FacilityMetricSource published = LeisureSources.publish(family, venue, OVERWORLD, ANCHOR, recognized);
        assertNotNull(published);
        assertEquals(8.0D, published.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(0.0D, published.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(5.0D, recognized.ownScenery(), 0.0D);
        // SCENERY is its own unified source, separate from the LEISURE source with the same facility id.
        assertEquals(5.0D, FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).orElseThrow()
            .score(FacilityMetric.SCENERY), 0.0D);
        double cap = FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY);
        double expectedScenery = Math.min(5.0D, cap) / cap * FacilityMetricSettings.current().displayScale();
        assertEquals(expectedScenery, FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR).display(),
            1.0E-9D);

        // The access share scales only SCENERY; LEISURE keeps its full value.
        FacilityMetricSource shared = LeisureSources.publish(family, venue, OVERWORLD, ANCHOR, recognized, 0.5D);
        assertNotNull(shared);
        assertEquals(8.0D, shared.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(0.0D, shared.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(2.5D, FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).orElseThrow()
            .score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(8.0D, FacilityMetricField.local(FacilityMetric.LEISURE, OVERWORLD, ANCHOR).display(), 1.0E-9D);
        double expectedHalf = Math.min(2.5D, cap) / cap * FacilityMetricSettings.current().displayScale();
        assertEquals(expectedHalf, FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR).display(),
            1.0E-9D);
    }

    @Test
    public void configRejectsMalformedTraitsGradesTiersAndRoutes() {
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0, "required": true}],
             "min_grade": 0}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0, "required": true}],
             "VenueTier": ["I", "II"]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0, "required": true}],
             "style_route": "coral"}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0, "required": true}],
             "traits": [{"id": "line", "name": "n", "min_grade": 0,
                         "levels": [{"tier": 1, "name": "l",
                                     "condition": {"metric": "a", "name": "c", "at_least": 1}}]}]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0, "required": true}],
             "traits": [{"id": "line", "name": "n",
                         "levels": [{"tier": 1, "name": "l",
                                     "condition": {"metric": "a", "name": "c"}}]}]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0, "required": true}],
             "traits": [{"id": "line", "name": "n",
                         "levels": [{"tier": 1, "name": "l",
                                     "condition": {"metric": "a", "name": "c", "at_least": 1}}]},
                        {"id": "line", "name": "n2",
                         "levels": [{"tier": 1, "name": "l2",
                                     "condition": {"metric": "a", "name": "c", "at_least": 1}}]}]}
            """));
    }

    @Test
    public void invalidTraitFileIsSkippedWhileValidFamilyStillLoads() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/zoo.json", zooWithTraits());
        files.put("folkways_test:folkways/leisure/broken.json", """
            {"schema_version": 1, "family": "folkways_test:broken", "implemented": false, "name": "broken",
             "traits": [{"id": "line", "name": "n", "levels": []}]}
            """);
        LeisureFamilies.reload(manager(files));
        assertEquals(Set.of(ZOO_ID), LeisureFamilies.all().keySet());
        assertEquals(1, LeisureFamilies.diagnostics().size());
        assertEquals("invalid_leisure_family", LeisureFamilies.diagnostics().getFirst().code());
    }

    private static ResourceManager manager(Map<String, String> files) {
        Map<ResourceLocation, Resource> resources = new LinkedHashMap<>();
        files.forEach((key, text) -> resources.put(ResourceLocation.parse(key), resource(text)));
        return new ResourceManager() {
            @Override
            public Set<String> getNamespaces() {
                return resources.keySet().stream().map(ResourceLocation::getNamespace).collect(Collectors.toSet());
            }

            @Override
            public List<Resource> getResourceStack(ResourceLocation location) {
                Resource found = resources.get(location);
                return found == null ? List.of() : List.of(found);
            }

            @Override
            public Map<ResourceLocation, Resource> listResources(String path, Predicate<ResourceLocation> filter) {
                String prefix = path + "/";
                Map<ResourceLocation, Resource> listed = new LinkedHashMap<>();
                resources.forEach((id, resource) -> {
                    if (id.getPath().startsWith(prefix) && filter.test(id)) {
                        listed.put(id, resource);
                    }
                });
                return listed;
            }

            @Override
            public Map<ResourceLocation, List<Resource>> listResourceStacks(String path,
                    Predicate<ResourceLocation> filter) {
                Map<ResourceLocation, List<Resource>> listed = new LinkedHashMap<>();
                listResources(path, filter).forEach((id, resource) -> listed.put(id, List.of(resource)));
                return listed;
            }

            @Override
            public Stream<PackResources> listPacks() {
                return Stream.empty();
            }

            @Override
            public Optional<Resource> getResource(ResourceLocation location) {
                return Optional.ofNullable(resources.get(location));
            }
        };
    }

    private static Resource resource(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new Resource(null, () -> new ByteArrayInputStream(bytes));
    }
}
