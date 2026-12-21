package io.github.izakyl.folkways.core.leisure.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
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
        FacilityMetricField.clear();
        LeisureFamilies.reload(manager(Map.of()));
        VenueFamilies.reload(manager(Map.of()));
        FacilityMetricSettings.reload(manager(Map.of()));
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
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, venueSourceId).isEmpty());

        FacilityMetricSource first = LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, evaluation);
        assertNotNull(first);
        assertEquals(RESTAURANT_ID, first.family());
        assertEquals(family.tags(), first.tags());
        assertEquals(3.0D, first.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(3.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertTrue("leisure publication is not scenery",
            FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
        assertEquals(0.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1.0E-9D);

        // Republishing the same venue id replaces its one source instead of adding a second contribution.
        LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, evaluation);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(3.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);

        // Only an explicit scenery registration adds a separate SCENERY entry, with its own stable id and clamped score.
        FacilityMetricSource explicit = VenueScenerySources.publish(family.id(), family.tags(), venue, OVERWORLD,
            ANCHOR, Map.of(FacilityMetric.SCENERY, evaluation.score()));
        assertNotNull(explicit);
        assertEquals(RESTAURANT_ID, explicit.family());
        assertEquals(3.0D, explicit.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        double cap = FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY);
        double expected = Math.min(3.0D, cap) / cap * FacilityMetricSettings.current().displayScale();
        assertEquals(expected, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR),
            1.0E-9D);
        assertEquals(3.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());

        VenueScenerySources.publish(family.id(), family.tags(), venue, OVERWORLD, ANCHOR,
            Map.of(FacilityMetric.SCENERY, evaluation.score()));
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(expected, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR),
            1.0E-9D);

        LeisureEvaluation unrecognized = LeisureEvaluation.evaluate(family, Map.of("kitchen", 1));
        assertNull(LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, unrecognized));
        assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
    }


    private static String traitedRestaurantJson(ResourceLocation id) {
        return """
            {
              "schema_version": 1,
              "family": "%s",
              "implemented": true,
              "name": "test.leisure.restaurant",
              "tags": ["test:dining"],
              "scenery_source": false,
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
            """.formatted(id);
    }

    @Test
    public void traitLinesEvaluateTogetherWithTiersStackingAndMissingRequirements() {
        LeisureVenueFamily family = parse(RESTAURANT_ID, traitedRestaurantJson(RESTAURANT_ID));
        assertEquals(3, family.traits().size());
        assertEquals("scale", family.trait("scale").orElseThrow().id());
        assertFalse(family.trait("scale").orElseThrow().stack());
        assertTrue(family.trait("kitchen_side").orElseThrow().stack());

        // seats 2, kitchen 2: evidence 1 + 2 = 3; scale tier II (1), stacked kitchen tiers I+II (1+2), welcoming (1) = 5.
        LeisureEvaluation evaluation = LeisureEvaluation.evaluate(family, Map.of("seats", 2, "kitchen", 2));
        assertTrue(evaluation.recognized());
        assertEquals(8.0D, evaluation.score(), 0.0D);
        assertEquals(5.0D, evaluation.traits().effect(TraitEffects.LEISURE), 0.0D);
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
        assertEquals(3.0D, minimal.score(), 0.0D);
        assertTrue(minimal.traits().line("scale").getFirst().active());
        TraitStatus lockedSide = minimal.traits().line("kitchen_side").getFirst();
        assertFalse(lockedSide.unlocked() || lockedSide.active());
        assertEquals(0.0D, lockedSide.missing().getFirst().current(), 0.0D);
        assertEquals(1.0D, lockedSide.missing().getFirst().target(), 0.0D);
        assertTrue(minimal.traits().line("welcoming").getFirst().active());
    }

    @Test
    public void unrecognizedLeisureVenuePublishesNothingAndSceneryTraitsGoToSceneryMetric() {
        LeisureVenueFamily family = parse(RESTAURANT_ID, traitedRestaurantJson(RESTAURANT_ID));
        // No required seating: traits still evaluate, but the venue is unrecognized and scores zero.
        LeisureEvaluation unrecognized = LeisureEvaluation.evaluate(family, Map.of("kitchen", 2));
        assertFalse(unrecognized.recognized());
        assertEquals(0.0D, unrecognized.score(), 0.0D);
        assertEquals(3, unrecognized.traits().active().size());
        UUID venue = UUID.randomUUID();
        assertNull(LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, unrecognized));
        assertTrue(FacilityMetricField.sources(FacilityMetric.LEISURE).isEmpty());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());

        // A trait's scenery effect goes only to SCENERY; the evaluation score and LEISURE never include it.
        LeisureEvaluation recognized = LeisureEvaluation.evaluate(family, Map.of("seats", 2, "kitchen", 2));
        assertEquals(5.0D, recognized.traits().effect(TraitEffects.LEISURE), 0.0D);
        assertEquals(5.0D, recognized.traits().effect(TraitEffects.SCENERY), 0.0D);
        assertEquals(8.0D, recognized.score(), 0.0D);
        FacilityMetricSource published = LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, recognized);
        assertNotNull(published);
        assertEquals(8.0D, published.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(5.0D, published.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(8.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        double cap = FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY);
        double expectedScenery = Math.min(5.0D, cap) / cap * FacilityMetricSettings.current().displayScale();
        assertEquals(expectedScenery, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR),
            1.0E-9D);

        // The access share scales only SCENERY; LEISURE keeps its full value.
        FacilityMetricSource shared = LeisureVenueSources.publish(family, venue, OVERWORLD, ANCHOR, recognized, 0.5D);
        assertNotNull(shared);
        assertEquals(8.0D, shared.score(FacilityMetric.LEISURE), 0.0D);
        assertEquals(2.5D, shared.score(FacilityMetric.SCENERY), 0.0D);
        assertEquals(8.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        double expectedHalf = Math.min(2.5D, cap) / cap * FacilityMetricSettings.current().displayScale();
        assertEquals(expectedHalf, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR),
            1.0E-9D);
    }

    @Test
    public void reloadSkipsMoodAndConfigFilesAndRejectsDuplicateTraitLines() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/restaurant.json", traitedRestaurantJson(RESTAURANT_ID));
        files.put("folkways_test:folkways/leisure/mood.json", """
            {"schema_version": 1, "enabled": false, "scope": "region", "strength": 0.0}
            """);
        files.put("folkways_test:folkways/leisure/config.json", "{ not a family");
        LeisureFamilies.reload(manager(files));
        assertEquals(Set.of(RESTAURANT_ID), LeisureFamilies.all().keySet());
        assertTrue(LeisureFamilies.diagnostics().isEmpty());
        assertEquals(3, LeisureFamilies.required(RESTAURANT_ID).traits().size());

        String duplicate = """
            {
              "schema_version": 1, "family": "%s", "implemented": true, "name": "test",
              "evidence": [{"id": "seats", "name": "test.evidence.seats", "kind": "block",
                            "match": ["minecraft:oak_stairs"], "at_least": 1, "weight": 1.0, "required": true}],
              "traits": [
                {"id": "repeat", "name": "test.trait.a", "levels": [
                  {"tier": 1, "name": "test.trait.a1",
                   "condition": {"metric": "seats", "name": "test.evidence.seats", "at_least": 1}}]},
                {"id": "repeat", "name": "test.trait.b", "levels": [
                  {"tier": 1, "name": "test.trait.b1",
                   "condition": {"metric": "seats", "name": "test.evidence.seats", "at_least": 1}}]}
              ]
            }
            """.formatted(RESTAURANT_ID);
        assertThrows(IllegalArgumentException.class, () -> parse(RESTAURANT_ID, duplicate));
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
