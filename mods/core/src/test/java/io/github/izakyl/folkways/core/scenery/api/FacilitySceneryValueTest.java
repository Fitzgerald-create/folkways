package io.github.izakyl.folkways.core.scenery.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingFixture;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.After;
import org.junit.Test;

public final class FacilitySceneryValueTest {

    private static final String MIXED_LAYERS = """
        {
          "facility": "folkways_test:farm",
          "styles": [
            {"id": "field", "when": {"metric": "flag", "at_least": 1},
             "effects": [{"stat": "folkways_core:scenery", "add": 1.0}]}
          ],
          "modes": [
            {"id": "shaft", "when": {"metric": "flag", "at_least": 1},
             "effects": [{"stat": "folkways_core:scenery", "add": 0.5}]}
          ],
          "nodes": [
            {"id": "scenic", "style": "field",
             "effects": [{"stat": "folkways_core:scenery", "add": 2.0}]},
            {"id": "understory", "mode": "shaft",
             "effects": [{"stat": "folkways_core:scenery", "add": 1.5}]}
          ],
          "craft": [
            {"id": "lamp_shadow", "when": {"metric": "flag", "at_least": 1},
             "effects": [{"stat": "folkways_core:scenery", "add": 3.0}]}
          ],
          "beauty": [
            {"id": "flower_hedge", "when": {"metric": "flag", "at_least": 1}, "scenery": 4.0,
             "effects": [{"stat": "folkways_core:scenery", "add": 4.0}]}
          ]
        }
        """;

    @After
    public void reset() {
        FacilityMetricField.clear();
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    @Test
    public void everyActiveSceneryLayerCountsOnceAndThePartsAddUpToThePublishedTotal() {
        BuildingEvaluation evaluation = BuildingFixture.evaluation(MIXED_LAYERS);
        FacilitySceneryValue.Reading reading = FacilitySceneryValue.of(evaluation);

        assertEquals(12.0D, FacilityScenerySources.ownScenery(evaluation), 1.0E-9D);
        assertEquals(FacilityScenerySources.ownScenery(evaluation), reading.total(), 0.0D);
        assertEquals(reading.total(), reading.sum(), 0.0D);
        assertEquals(6, reading.sources().size());
        assertEquals(1.0D, reading.points("field"), 1.0E-9D);
        assertEquals(0.5D, reading.points("shaft"), 1.0E-9D);
        assertEquals(2.0D, reading.points("scenic"), 1.0E-9D);
        assertEquals(1.5D, reading.points("understory"), 1.0E-9D);
        assertEquals(3.0D, reading.points("lamp_shadow"), 1.0E-9D);
        assertEquals(4.0D, reading.points("flower_hedge"), 1.0E-9D);
        assertEquals(0.0D, reading.points("absent"), 0.0D);

        // A beauty-only breakdown would stop at 4.0 and under-count the node, craft and root contributions.
        assertEquals(4.0D, evaluation.scenery(), 1.0E-9D);
    }

    @Test
    public void withoutAnySceneryKeyTheBeautyAttributeStandsInAsTheOnlySource() {
        BuildingEvaluation evaluation = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:forestry",
              "beauty_slots": 2,
              "styles": [{"id": "stand", "when": {"metric": "flag", "at_least": 1}}],
              "beauty": [
                {"id": "layered", "when": {"metric": "flag", "at_least": 1}, "scenery": 2.5,
                 "effects": [{"stat": "folkways_core:primary_output_count", "add": 0.05}]},
                {"id": "understory", "when": {"metric": "flag", "at_least": 1}, "scenery": 1.5}
              ]
            }
            """);
        FacilitySceneryValue.Reading reading = FacilitySceneryValue.of(evaluation);

        assertEquals(4.0D, reading.total(), 1.0E-9D);
        assertEquals(reading.total(), reading.sum(), 0.0D);
        assertEquals(2, reading.sources().size());
        assertEquals(2.5D, reading.points("layered"), 1.0E-9D);
        assertEquals(1.5D, reading.points("understory"), 1.0E-9D);
    }

    @Test
    public void inactiveEntriesContributeNothingAndTheReadingIsZeroWithoutSources() {
        BuildingEvaluation evaluation = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:mine",
              "styles": [{"id": "shaft", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "deep", "style": "shaft", "when": {"metric": "missing", "at_least": 1},
                 "effects": [{"stat": "folkways_core:scenery", "add": 5.0}]}
              ],
              "craft": [
                {"id": "drill", "when": {"metric": "flag", "at_least": 1}, "min_grade": 2,
                 "effects": [{"stat": "folkways_core:scenery", "add": 7.0}]}
              ],
              "beauty": [
                {"id": "lamp", "when": {"metric": "missing", "at_least": 1}, "scenery": 9.0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 9.0}]}
              ]
            }
            """);
        FacilitySceneryValue.Reading reading = FacilitySceneryValue.of(evaluation);

        assertEquals(0.0D, FacilityScenerySources.ownScenery(evaluation), 0.0D);
        assertEquals(0.0D, reading.total(), 0.0D);
        assertEquals(0.0D, reading.sum(), 0.0D);
        assertTrue(reading.sources().isEmpty());
    }

    @Test
    public void aConfiguredCeilingScalesEveryPartSoThePartsStillAddUpToTheTotal() {
        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json",
            "{\"ceilings\": {\"scenery\": 2.0}}")));
        BuildingEvaluation evaluation = BuildingFixture.evaluation(MIXED_LAYERS);
        FacilitySceneryValue.Reading reading = FacilitySceneryValue.of(evaluation);

        assertEquals(2.0D, FacilityScenerySources.ownScenery(evaluation), 1.0E-9D);
        assertEquals(2.0D, reading.total(), 1.0E-9D);
        assertEquals(reading.total(), reading.sum(), 0.0D);
        assertEquals(6, reading.sources().size());
        assertEquals(2.0D / 12.0D, reading.points("field"), 1.0E-9D);
        assertEquals(2.0D / 12.0D * 4.0D, reading.points("flower_hedge"), 1.0E-9D);
    }

    @Test
    public void aClampedTotalScalesItsPartsAndRoundingNeverBreaksTheSum() {
        FacilitySceneryValue.Reading scaled =
            FacilitySceneryValue.of(1.0D, Map.of("a", 1.0D, "b", 1.0D, "c", 1.0D));
        assertEquals(1.0D, scaled.total(), 0.0D);
        assertEquals(scaled.total(), scaled.sum(), 0.0D);
        assertEquals(3, scaled.sources().size());

        FacilitySceneryValue.Reading thirds =
            FacilitySceneryValue.of(0.3D, Map.of("a", 0.1D, "b", 0.1D, "c", 0.1D));
        assertEquals(0.3D, thirds.total(), 0.0D);
        assertEquals(thirds.total(), thirds.sum(), 0.0D);

        FacilitySceneryValue.Reading zero = FacilitySceneryValue.of(0.0D, Map.of("a", 1.0D));
        assertEquals(0.0D, zero.total(), 0.0D);
        assertTrue(zero.sources().isEmpty());

        FacilitySceneryValue.Reading negative = FacilitySceneryValue.of(-4.0D, Map.of("a", 1.0D));
        assertEquals(0.0D, negative.total(), 0.0D);
        assertTrue(negative.sources().isEmpty());

        FacilitySceneryValue.Reading silent = FacilitySceneryValue.of(5.0D, Map.of());
        assertEquals(5.0D, silent.total(), 0.0D);
        assertTrue(silent.sources().isEmpty());
    }

    @Test
    public void aSourceMustBeNamedFiniteAndNonNegative() {
        assertThrows(IllegalArgumentException.class, () -> new FacilitySceneryValue.Source("a", -1.0D));
        assertThrows(IllegalArgumentException.class, () -> new FacilitySceneryValue.Source("a", Double.NaN));
        assertThrows(NullPointerException.class, () -> new FacilitySceneryValue.Source(null, 1.0D));
        assertThrows(IllegalArgumentException.class, () -> new FacilitySceneryValue.Reading(-1.0D, List.of()));
        assertThrows(NullPointerException.class, () -> FacilitySceneryValue.of((BuildingEvaluation) null));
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
