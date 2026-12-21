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

public final class LeisureFamilyTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final BlockPos ANCHOR = new BlockPos(4, 64, 8);
    private static final ResourceLocation ZOO_ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "zoo");
    private static final ResourceLocation RESTAURANT_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant");
    private static final ResourceLocation MUSEUM_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "museum");
    private static final ResourceLocation RESERVED_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "theatre");
    private static final List<ResourceLocation> PRODUCTION = List.of(
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mine"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fish"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forestry"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "cookery"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "tavern"));

    @After
    public void reset() {
        FacilityMetricField.clear();
        LeisureFamilies.reload(manager(Map.of()));
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    private static String zooJson(ResourceLocation id) {
        return """
            {
              "schema_version": 1,
              "family": "%s",
              "implemented": true,
              "name": "test.zoo",
              "tags": ["test:animal"],
              "scan_margin": 0,
              "evidence": [
                {"id": "animals", "name": "test.evidence.animals", "kind": "entity",
                 "match": ["minecraft:cow"], "at_least": 1, "weight": 1.0, "required": true},
                {"id": "plants", "name": "test.evidence.plants", "kind": "block",
                 "match": ["minecraft:oak_leaves"], "at_least": 1, "weight": 2.0, "required": false}
              ]
            }
            """.formatted(id);
    }

    private static String restaurantJson(ResourceLocation id) {
        return """
            {
              "schema_version": 1,
              "family": "%s",
              "implemented": true,
              "name": "test.leisure.restaurant",
              "tags": ["test:dining"],
              "scan_margin": 0,
              "evidence": [
                {"id": "seats", "name": "test.evidence.seats", "kind": "block",
                 "match": ["minecraft:oak_stairs"], "at_least": 1, "weight": 1.0, "required": true},
                {"id": "kitchen", "name": "test.evidence.kitchen", "kind": "block",
                 "match": ["minecraft:smoker"], "at_least": 1, "weight": 2.0, "required": false}
              ]
            }
            """.formatted(id);
    }

    private static String reservedJson(ResourceLocation id) {
        return """
            {"schema_version": 1, "family": "%s", "implemented": false, "name": "test.leisure.reserved"}
            """.formatted(id);
    }

    private static LeisureFamily parse(ResourceLocation id, String text) {
        return LeisureFamilies.parse(id, JsonParser.parseString(text).getAsJsonObject());
    }

    @Test
    public void leisureFamiliesReloadFromOneFolderAndReservedSlotsAreNeverRecognized() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/zoo.json", zooJson(ZOO_ID));
        files.put("folkways_test:folkways/leisure/museum.json", reservedJson(MUSEUM_ID));
        files.put("folkways_test:folkways/leisure/restaurant.json", restaurantJson(RESTAURANT_ID));
        files.put("folkways_test:folkways/venue/old.json", zooJson(ResourceLocation.fromNamespaceAndPath(
            "folkways_test", "old")));
        LeisureFamilies.reload(manager(files));

        assertEquals(Set.of(ZOO_ID, MUSEUM_ID, RESTAURANT_ID), LeisureFamilies.all().keySet());
        assertTrue(LeisureFamilies.diagnostics().isEmpty());
        LeisureFamily zoo = LeisureFamilies.required(ZOO_ID);
        assertTrue(zoo.implemented());
        assertEquals(Set.of(ResourceLocation.fromNamespaceAndPath("test", "animal")), zoo.tags());
        assertEquals(2, zoo.evidence().size());
        assertTrue(zoo.rule("animals").orElseThrow().required());

        LeisureFamily reserved = LeisureFamilies.required(MUSEUM_ID);
        assertFalse(reserved.implemented());
        assertTrue(reserved.evidence().isEmpty());
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(reserved, Map.of("animals", 99));
        assertFalse(evaluation.recognized());
        assertEquals(0.0D, evaluation.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(0.0D, evaluation.score(FacilityMetric.SCENERY), 0.0D);

        for (ResourceLocation production : PRODUCTION) {
            assertTrue("production facility is not a leisure family: " + production,
                LeisureFamilies.of(production).isEmpty());
        }
    }

    @Test
    public void evaluationRequiresRequiredEvidenceAndSplitsBaseEvidenceFromScenery() {
        LeisureFamily zoo = parse(ZOO_ID, zooJson(ZOO_ID));
        LeisureEvaluation missing = LeisureEvaluation.evaluate(zoo, Map.of("plants", 3));
        assertFalse(missing.recognized());
        assertEquals(0.0D, missing.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(0.0D, missing.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(List.of("animals"), missing.missingRequired().stream()
            .map(evidence -> evidence.rule().id()).toList());

        LeisureEvaluation empty = LeisureEvaluation.evaluate(zoo, Map.of());
        assertFalse(empty.recognized());
        assertEquals(0, empty.evidence().getFirst().count());

        LeisureEvaluation recognized = LeisureEvaluation.evaluate(zoo, Map.of("animals", 1, "plants", 2));
        assertTrue(recognized.recognized());
        assertEquals(3.0D, recognized.evidenceScore(), 0.0D);
        assertEquals(3.0D, recognized.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(0.0D, recognized.score(FacilityMetric.SCENERY), 0.0D);
        assertTrue(recognized.missingRequired().isEmpty());
    }

    @Test
    public void leisureConfigRejectsScenerySourceStyleModelsGradesAndMalformedEvidence() {
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "styles": []}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "craft_slots": 2}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "tier": 1}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "folkways_test:restaurant", "implemented": true, "name": "test",
             "scenery_source": true}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "folkways_test:restaurant", "implemented": true, "name": "test",
             "scenery_source": "yes"}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"], "at_least": 1}]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0}]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:other", "implemented": false, "name": "test"}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": false, "name": "test",
             "evidence": [{"id": "a", "name": "n", "kind": "entity", "match": ["minecraft:cow"],
                           "at_least": 1, "weight": 1.0, "required": true}]}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "folkways_test:restaurant", "implemented": true, "name": "test",
             "evidence": []}
            """));
    }

    @Test
    public void invalidLeisureFileIsSkippedWhileValidFamilyStillLoads() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/zoo.json", zooJson(ZOO_ID));
        files.put("folkways_test:folkways/leisure/broken.json", "{\"schema_version\": 1, \"family\": \"bad\"}");
        LeisureFamilies.reload(manager(files));
        assertEquals(Set.of(ZOO_ID), LeisureFamilies.all().keySet());
        assertEquals(1, LeisureFamilies.diagnostics().size());
        assertEquals("invalid_leisure_family", LeisureFamilies.diagnostics().getFirst().code());
    }

    @Test
    public void leisureSourceRegistersExplicitlyOnceAndNeverMergesWithProductionSource() {
        LeisureFamily zoo = parse(ZOO_ID, zooJson(ZOO_ID));
        LeisureEvaluation recognized = LeisureEvaluation.evaluate(zoo, Map.of("animals", 1, "plants", 1));
        UUID venue = UUID.randomUUID();
        ResourceLocation zooSourceId = LeisureSources.sourceId(ZOO_ID, venue);
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, zooSourceId).isEmpty());
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, zooSourceId).isEmpty());

        // Zoo evidence has no scenery traits: its base evidence score goes only to LEISURE.
        FacilityMetricSource first = LeisureSources.publish(zoo, venue, OVERWORLD, ANCHOR, recognized);
        assertNotNull(first);
        assertEquals(ZOO_ID, first.family());
        assertEquals(zoo.tags(), first.tags());
        assertEquals(3.0D, first.score(FacilityMetric.LEISURE), 1.0E-9D);
        assertEquals(0.0D, first.score(FacilityMetric.SCENERY), 1.0E-9D);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
        double leisureCap = FacilityMetricSettings.current().ceiling(FacilityMetric.LEISURE);
        double expectedLeisure = Math.min(3.0D, leisureCap) / leisureCap
            * FacilityMetricSettings.current().displayScale();
        assertEquals(expectedLeisure, FacilityMetricField.local(FacilityMetric.LEISURE, OVERWORLD, ANCHOR).display(),
            1.0E-9D);
        assertEquals(0.0D, FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR).display(), 1.0E-9D);

        // Republishing the same facility id replaces its source instead of adding a second contribution.
        LeisureSources.publish(zoo, venue, OVERWORLD, ANCHOR, recognized);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(expectedLeisure, FacilityMetricField.local(FacilityMetric.LEISURE, OVERWORLD, ANCHOR).display(),
            1.0E-9D);

        // A production facility source with its own family and id is a separate explicit SCENERY source.
        ResourceLocation farm = PRODUCTION.getFirst();
        ResourceLocation productionId = FacilityMetricSource.facilityId(farm, venue);
        FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(productionId, farm, Set.of(),
            FacilityMetric.SCENERY, 1.0D, OVERWORLD, ANCHOR));
        assertEquals(2, FacilityMetricField.sources(FacilityMetric.LEISURE).size()
            + FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, zooSourceId).isPresent());
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, productionId).isPresent());
        double sceneryCap = FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY);
        double expectedScenery = Math.min(1.0D, sceneryCap) / sceneryCap
            * FacilityMetricSettings.current().displayScale();
        assertEquals(expectedScenery, FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR).display(),
            1.0E-9D);

        LeisureEvaluation unrecognized = LeisureEvaluation.evaluate(zoo, Map.of("plants", 1));
        assertNull(LeisureSources.publish(zoo, venue, OVERWORLD, ANCHOR, unrecognized));
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, zooSourceId).isEmpty());
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, zooSourceId).isEmpty());
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, productionId).isPresent());
    }

    @Test
    public void sameIdKeepsLeisureAndSceneryIndependentPerMetric() {
        LeisureFamily family = parse(RESTAURANT_ID, restaurantJson(RESTAURANT_ID));
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family, Map.of("seats", 1, "kitchen", 1));
        UUID venue = UUID.randomUUID();
        ResourceLocation sourceId = LeisureSources.sourceId(RESTAURANT_ID, venue);

        assertNotNull(LeisureSources.publish(family, venue, OVERWORLD, ANCHOR, evaluation));
        assertEquals(3.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).orElseThrow()
            .score(FacilityMetric.LEISURE), 0.0D);
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty());

        double sceneryCap = FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY);
        double expectedScenery = Math.min(4.0D, sceneryCap) / sceneryCap
            * FacilityMetricSettings.current().displayScale();
        FacilityMetricSource explicit = LeisureSources.publish(family.id(), family.tags(), venue, OVERWORLD,
            ANCHOR, Map.of(FacilityMetric.SCENERY, 4.0D));
        assertNotNull(explicit);
        assertEquals(4.0D, explicit.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(3.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).orElseThrow()
            .score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(expectedScenery, FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR).display(),
            1.0E-9D);

        // Clearing one metric leaves the other untouched.
        LeisureSources.publish(family.id(), family.tags(), venue, OVERWORLD, ANCHOR,
            Map.of(FacilityMetric.SCENERY, 0.0D));
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, sourceId).isEmpty());
        assertEquals(3.0D, FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).orElseThrow()
            .score(FacilityMetric.LEISURE), 0.0D);
        LeisureSources.remove(RESTAURANT_ID, venue);
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, sourceId).isEmpty());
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
