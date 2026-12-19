package io.github.izakyl.folkways.core.leisure.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.ScenerySettings;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
import io.github.izakyl.folkways.core.venue.api.VenueFamilies;
import io.github.izakyl.folkways.core.venue.api.VenueScenerySources;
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

public final class LeisureVenueFamilyTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final BlockPos ANCHOR = new BlockPos(4, 64, 8);
    private static final ResourceLocation RESTAURANT_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant");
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
        LeisureField.clear();
        SceneryField.clear();
        LeisureFamilies.reload(manager(Map.of()));
        VenueFamilies.reload(manager(Map.of()));
        LeisureSettings.reload(manager(Map.of()));
        ScenerySettings.reload(manager(Map.of()));
    }

    private static String restaurantJson(ResourceLocation id, boolean scenerySource) {
        return """
            {
              "schema_version": 1,
              "family": "%s",
              "implemented": true,
              "name": "test.leisure.restaurant",
              "tags": ["test:dining"],
              "scenery_source": %s,
              "scan_margin": 0,
              "evidence": [
                {"id": "seats", "name": "test.evidence.seats", "kind": "block",
                 "match": ["minecraft:oak_stairs"], "at_least": 1, "weight": 1.0, "required": true},
                {"id": "kitchen", "name": "test.evidence.kitchen", "kind": "block",
                 "match": ["minecraft:smoker"], "at_least": 1, "weight": 2.0, "required": false}
              ]
            }
            """.formatted(id, scenerySource);
    }

    private static String reservedJson(ResourceLocation id) {
        return """
            {"schema_version": 1, "family": "%s", "implemented": false, "name": "test.leisure.reserved"}
            """.formatted(id);
    }

    private static LeisureVenueFamily parse(ResourceLocation id, String text) {
        return LeisureFamilies.parse(id, JsonParser.parseString(text).getAsJsonObject());
    }

    @Test
    public void familiesReloadFromDataAndReservedSlotsAreNeverRecognized() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/restaurant.json", restaurantJson(RESTAURANT_ID, false));
        files.put("folkways_test:folkways/leisure/theatre.json", reservedJson(RESERVED_ID));
        LeisureFamilies.reload(manager(files));

        assertEquals(2, LeisureFamilies.all().size());
        assertTrue(LeisureFamilies.diagnostics().isEmpty());
        LeisureVenueFamily restaurant = LeisureFamilies.required(RESTAURANT_ID);
        assertTrue(restaurant.implemented());
        assertFalse(restaurant.scenerySource());
        assertEquals(Set.of(ResourceLocation.fromNamespaceAndPath("test", "dining")), restaurant.tags());
        assertEquals(2, restaurant.evidence().size());
        assertTrue(restaurant.rule("seats").orElseThrow().required());

        LeisureVenueFamily reserved = LeisureFamilies.required(RESERVED_ID);
        assertFalse(reserved.implemented());
        assertTrue(reserved.evidence().isEmpty());
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(reserved, Map.of("seats", 99));
        assertFalse(evaluation.recognized());
        assertEquals(0.0D, evaluation.score(), 0.0D);

        for (ResourceLocation production : PRODUCTION) {
            assertTrue("production facility is not a leisure family: " + production,
                LeisureFamilies.of(production).isEmpty());
        }
        assertTrue(VenueFamilies.of(RESTAURANT_ID).isEmpty());
    }

    @Test
    public void evaluationRequiresRequiredEvidenceAndScoresOnlyRecognizedVenues() {
        LeisureVenueFamily family = parse(RESTAURANT_ID, restaurantJson(RESTAURANT_ID, false));
        LeisureEvaluation missing = LeisureEvaluation.evaluate(family, Map.of("kitchen", 3));
        assertFalse(missing.recognized());
        assertEquals(0.0D, missing.score(), 0.0D);
        assertEquals(List.of("seats"), missing.missingRequired().stream()
            .map(evidence -> evidence.rule().id()).toList());

        LeisureEvaluation empty = LeisureEvaluation.evaluate(family, Map.of());
        assertFalse(empty.recognized());
        assertEquals(0, empty.evidence().getFirst().count());

        LeisureEvaluation recognized = LeisureEvaluation.evaluate(family, Map.of("seats", 1, "kitchen", 1));
        assertTrue(recognized.recognized());
        assertEquals(3.0D, recognized.score(), 0.0D);
        assertTrue(recognized.missingRequired().isEmpty());
    }

    @Test
    public void configRejectsExclusiveStyleModelsGradesAndMalformedEvidence() {
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "%s", "implemented": true, "name": "test", "styles": []}
            """.formatted(RESTAURANT_ID)));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "%s", "implemented": true, "name": "test", "craft_slots": 2}
            """.formatted(RESTAURANT_ID)));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "%s", "implemented": true, "name": "test", "tier": 1}
            """.formatted(RESTAURANT_ID)));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "%s", "implemented": true, "name": "test",
             "scenery_source": "yes"}
            """.formatted(RESTAURANT_ID)));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "%s", "implemented": true, "name": "test",
             "evidence": [{"id": "seats", "name": "n", "kind": "block",
                           "match": ["minecraft:oak_stairs"], "at_least": 1, "weight": 1.0}]}
            """.formatted(RESTAURANT_ID)));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "folkways_test:other", "implemented": false, "name": "test"}
            """));
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, """
            {"schema_version": 1, "family": "%s", "implemented": false, "name": "test",
             "evidence": [{"id": "seats", "name": "n", "kind": "block",
                           "match": ["minecraft:oak_stairs"], "at_least": 1, "weight": 1.0, "required": true}]}
            """.formatted(RESTAURANT_ID)));
        assertTrue(parse(RESTAURANT_ID, restaurantJson(RESTAURANT_ID, true)).scenerySource());
    }

    @Test
    public void invalidLeisureFileIsSkippedWhileValidFamilyStillLoads() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/restaurant.json", restaurantJson(RESTAURANT_ID, false));
        files.put("folkways_test:folkways/leisure/broken.json", "{\"schema_version\": 1, \"family\": \"bad\"}");
        LeisureFamilies.reload(manager(files));
        assertEquals(Set.of(RESTAURANT_ID), LeisureFamilies.all().keySet());
        assertEquals(1, LeisureFamilies.diagnostics().size());
        assertEquals("invalid_leisure_family", LeisureFamilies.diagnostics().getFirst().code());
    }

    @Test
    public void leisureSourceNeverAddsSceneryAndExplicitSceneryPublishesOnce() {
        LeisureVenueFamily family = parse(RESTAURANT_ID, restaurantJson(RESTAURANT_ID, false));
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family, Map.of("seats", 1, "kitchen", 1));
        UUID venue = UUID.randomUUID();
        ResourceLocation venueSourceId = LeisureVenueSources.sourceId(RESTAURANT_ID, venue);
        assertTrue(LeisureField.source(venueSourceId).isEmpty());

        LeisureSource first = LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, evaluation);
        assertNotNull(first);
        assertEquals(RESTAURANT_ID, first.family());
        assertEquals(family.tags(), first.tags());
        assertEquals(1, LeisureField.sources().size());
        assertEquals(3.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertTrue("leisure publication is not scenery", SceneryField.sources().isEmpty());
        assertEquals(0.0D, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);

        // Republishing the same venue id replaces its one source instead of adding a second contribution.
        LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, evaluation);
        assertEquals(1, LeisureField.sources().size());
        assertEquals(3.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);

        // Only an explicit scenery registration adds a separate M30 source, with its own stable id and clamped score.
        ScenerySource explicit = VenueScenerySources.publish(family.id(), family.tags(), venue, OVERWORLD, ANCHOR,
            evaluation.score());
        assertNotNull(explicit);
        assertEquals(RESTAURANT_ID, explicit.family());
        assertEquals(1, SceneryField.sources().size());
        double cap = FacilityEffects.settings().sceneryCap();
        double expected = Math.min(3.0D, cap) / cap * ScenerySettings.current().displayScale();
        assertEquals(expected, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(3.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(1, LeisureField.sources().size());

        VenueScenerySources.publish(family.id(), family.tags(), venue, OVERWORLD, ANCHOR, evaluation.score());
        assertEquals(1, SceneryField.sources().size());
        assertEquals(expected, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);

        LeisureEvaluation unrecognized = LeisureEvaluation.evaluate(family, Map.of("kitchen", 1));
        assertNull(LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, unrecognized));
        assertTrue(LeisureField.sources().isEmpty());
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
