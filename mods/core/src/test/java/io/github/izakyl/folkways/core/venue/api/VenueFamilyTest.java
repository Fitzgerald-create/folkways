package io.github.izakyl.folkways.core.venue.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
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

public final class VenueFamilyTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final BlockPos ANCHOR = new BlockPos(4, 64, 8);
    private static final ResourceLocation ZOO_ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "zoo");
    private static final ResourceLocation MUSEUM_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "museum");
    private static final List<ResourceLocation> PRODUCTION = List.of(
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mine"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fish"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forestry"));

    @After
    public void reset() {
        FacilityMetricField.clear();
        VenueFamilies.reload(manager(Map.of()));
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    private static String zooJson(ResourceLocation id) {
        return """
            {
              "schema_version": 1,
              "family": "%s",
              "implemented": true,
              "name": "test.venue.zoo",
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

    private static String reservedJson(ResourceLocation id) {
        return """
            {"schema_version": 1, "family": "%s", "implemented": false, "name": "test.venue.reserved"}
            """.formatted(id);
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static VenueFamily parse(ResourceLocation id, String text) {
        return VenueFamilies.parse(id, json(text));
    }

    @Test
    public void venueFamiliesReloadFromDataAndReservedSlotsAreNeverRecognized() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/venue/zoo.json", zooJson(ZOO_ID));
        files.put("folkways_test:folkways/venue/museum.json", reservedJson(MUSEUM_ID));
        VenueFamilies.reload(manager(files));

        assertEquals(2, VenueFamilies.all().size());
        assertTrue(VenueFamilies.diagnostics().isEmpty());
        VenueFamily zoo = VenueFamilies.required(ZOO_ID);
        assertTrue(zoo.implemented());
        assertEquals(Set.of(ResourceLocation.fromNamespaceAndPath("test", "animal")), zoo.tags());
        assertEquals(2, zoo.evidence().size());
        assertTrue(zoo.rule("animals").orElseThrow().required());

        VenueFamily museum = VenueFamilies.required(MUSEUM_ID);
        assertFalse(museum.implemented());
        assertTrue(museum.evidence().isEmpty());
        VenueEvaluation reserved = VenueEvaluation.evaluate(museum, Map.of("animals", 99));
        assertFalse(reserved.recognized());
        assertEquals(0.0D, reserved.score(), 0.0D);

        for (ResourceLocation production : PRODUCTION) {
            assertTrue("production facility is not a venue family: " + production,
                VenueFamilies.of(production).isEmpty());
        }
    }

    @Test
    public void venueEvaluationRequiresRequiredEvidenceAndScoresOnlyRecognizedVenues() {
        VenueFamily zoo = parse(ZOO_ID, zooJson(ZOO_ID));
        VenueEvaluation missing = VenueEvaluation.evaluate(zoo, Map.of("plants", 3));
        assertFalse(missing.recognized());
        assertEquals(0.0D, missing.score(), 0.0D);
        assertEquals(List.of("animals"), missing.missingRequired().stream()
            .map(evidence -> evidence.rule().id()).toList());

        VenueEvaluation empty = VenueEvaluation.evaluate(zoo, Map.of());
        assertFalse(empty.recognized());
        assertEquals(0, empty.evidence().getFirst().count());

        VenueEvaluation recognized = VenueEvaluation.evaluate(zoo, Map.of("animals", 1, "plants", 2));
        assertTrue(recognized.recognized());
        assertEquals(3.0D, recognized.score(), 0.0D);
        assertTrue(recognized.missingRequired().isEmpty());
    }

    @Test
    public void venueConfigRejectsBuildingStyleModelsAndMalformedEvidence() {
        String styles = """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true,
             "name": "test", "styles": []}
            """;
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, styles));
        assertThrows(IllegalArgumentException.class, () -> parse(ZOO_ID, """
            {"schema_version": 1, "family": "folkways_test:zoo", "implemented": true, "name": "test",
             "craft_slots": 2}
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
    }

    @Test
    public void invalidVenueFileIsSkippedWhileValidFamilyStillLoads() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/venue/zoo.json", zooJson(ZOO_ID));
        files.put("folkways_test:folkways/venue/broken.json", "{\"schema_version\": 1, \"family\": \"bad\"}");
        VenueFamilies.reload(manager(files));
        assertEquals(Set.of(ZOO_ID), VenueFamilies.all().keySet());
        assertEquals(1, VenueFamilies.diagnostics().size());
        assertEquals("invalid_venue_family", VenueFamilies.diagnostics().getFirst().code());
    }

    @Test
    public void venueSourceRegistersExplicitlyOnceAndNeverMergesWithProductionSource() {
        VenueFamily zoo = parse(ZOO_ID, zooJson(ZOO_ID));
        VenueEvaluation recognized = VenueEvaluation.evaluate(zoo, Map.of("animals", 1, "plants", 1));
        UUID venue = UUID.randomUUID();
        ResourceLocation zooSourceId = VenueScenerySources.sourceId(ZOO_ID, venue);
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, zooSourceId).isEmpty());
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, zooSourceId).isEmpty());

        // Zoo evidence has no scenery traits: its base evidence score now goes only to LEISURE.
        FacilityMetricSource first = VenueScenerySources.publish(zoo, venue, OVERWORLD, ANCHOR, recognized);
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

        // Republishing the same venue id replaces its source instead of adding a second contribution.
        VenueScenerySources.publish(zoo, venue, OVERWORLD, ANCHOR, recognized);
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

        VenueEvaluation unrecognized = VenueEvaluation.evaluate(zoo, Map.of("plants", 1));
        VenueScenerySources.publish(zoo, venue, OVERWORLD, ANCHOR, unrecognized);
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, zooSourceId).isEmpty());
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, zooSourceId).isEmpty());
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, productionId).isPresent());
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
