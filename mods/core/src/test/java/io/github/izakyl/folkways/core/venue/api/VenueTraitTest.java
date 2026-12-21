package io.github.izakyl.folkways.core.venue.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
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

public final class VenueTraitTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final BlockPos ANCHOR = new BlockPos(4, 64, 8);
    private static final ResourceLocation ZOO_ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "zoo");
    private static final ResourceLocation MUSEUM_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "museum");

    @After
    public void reset() {
        FacilityMetricField.clear();
        VenueFamilies.reload(manager(Map.of()));
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static VenueFamily parse(ResourceLocation id, String text) {
        return VenueFamilies.parse(id, json(text));
    }

    private static String zooWithTraits() {
        return """
            {
              "schema_version": 1,
              "family": "folkways_test:zoo",
              "implemented": true,
              "name": "test.venue.zoo",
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

    private static String reservedWithTraits() {
        return """
            {
              "schema_version": 1,
              "family": "folkways_test:museum",
              "implemented": false,
              "name": "test.venue.museum",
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
    public void venueTraitsReloadFromDataAndAddActiveLevelsTogether() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/venue/zoo.json", zooWithTraits());
        VenueFamilies.reload(manager(files));
        assertTrue(VenueFamilies.diagnostics().isEmpty());
        VenueFamily zoo = VenueFamilies.required(ZOO_ID);
        assertEquals(2, zoo.traits().size());
        assertEquals(2, zoo.trait("ecosystem").orElseThrow().levels().size());

        VenueEvaluation twoAnimals = VenueEvaluation.evaluate(zoo, Map.of("animals", 2));
        assertTrue(twoAnimals.recognized());
        // animals evidence 1 + ecosystem highest tier only (2) = 3; lower tier is unlocked but not counted.
        assertEquals(3.0D, twoAnimals.score(), 0.0D);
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

        VenueEvaluation withCoral = VenueEvaluation.evaluate(zoo, Map.of("animals", 2, "coral", 1));
        // animals 1 + coral 1 + ecosystem tier 2 (2) + coral_reef (4) = 8.
        assertEquals(8.0D, withCoral.score(), 0.0D);
        assertEquals(2, withCoral.traits().active().size());
        assertTrue(withCoral.traits().active().stream().anyMatch(status -> status.lineId().equals("ecosystem")));
        assertTrue(withCoral.traits().active().stream().anyMatch(status -> status.lineId().equals("coral_reef")));
    }

    @Test
    public void unimplementedFamilyWithTraitDataIsNeverRecognizedOrEvaluated() {
        VenueFamily museum = parse(MUSEUM_ID, reservedWithTraits());
        assertFalse(museum.implemented());
        assertEquals(1, museum.traits().size());
        VenueEvaluation evaluation = VenueEvaluation.evaluate(museum, Map.of("exhibits", 99));
        assertFalse(evaluation.recognized());
        assertEquals(0.0D, evaluation.score(), 0.0D);
        assertTrue(evaluation.traits().statuses().isEmpty());
        assertTrue(evaluation.evidence().isEmpty());
        UUID venue = UUID.randomUUID();
        assertNull(VenueScenerySources.publish(museum, venue, OVERWORLD, ANCHOR, evaluation));
        assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
    }

    @Test
    public void venueConfigRejectsW9SlotsGradesTierRoutesAndMalformedTraits() {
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
        files.put("folkways_test:folkways/venue/zoo.json", zooWithTraits());
        files.put("folkways_test:folkways/venue/broken.json", """
            {"schema_version": 1, "family": "folkways_test:broken", "implemented": false, "name": "broken",
             "traits": [{"id": "line", "name": "n", "levels": []}]}
            """);
        VenueFamilies.reload(manager(files));
        assertEquals(Set.of(ZOO_ID), VenueFamilies.all().keySet());
        assertEquals(1, VenueFamilies.diagnostics().size());
        assertEquals("invalid_venue_family", VenueFamilies.diagnostics().getFirst().code());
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
