package io.github.izakyl.folkways.core.scenery.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingFixture;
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

public final class FacilityScenerySourcesTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final BlockPos ANCHOR = new BlockPos(2, 64, 6);
    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation PASTURE = ResourceLocation.fromNamespaceAndPath("folkways_test", "pasture");

    @After
    public void reset() {
        FacilityMetricField.clear();
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    @Test
    public void buildingEvaluationPublishesOneAggregatedSourceEqualToItsOwnScenery() {
        BuildingEvaluation bothBeauty = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "beauty_slots": 2,
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "beauty": [
                {"id": "farmhouse", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.0}], "scenery": 1.0},
                {"id": "flower_hedge", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.0}], "scenery": 1.0}
              ]
            }
            """);
        assertEquals(2.0D, FacilityScenerySources.ownScenery(bothBeauty), 1.0E-9D);
        UUID facility = UUID.randomUUID();
        FacilityMetricSource published = FacilityScenerySources.publish(FARM, facility, OVERWORLD, ANCHOR, bothBeauty);
        assertNotNull(published);
        ResourceLocation id = FacilityMetricSource.facilityId(FARM, facility);
        assertEquals(id, published.id());
        assertEquals(FARM, published.family());
        assertTrue(published.tags().isEmpty());
        assertEquals(2.0D, published.score(FacilityMetric.SCENERY), 1.0E-9D);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());

        // Publishing again replaces the same source instead of adding a second facility contribution.
        FacilityScenerySources.publish(FARM, facility, OVERWORLD, ANCHOR, bothBeauty);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
    }

    @Test
    public void facilityWithoutDecorEvaluatesToZeroAndRegistersNoSource() {
        BuildingEvaluation bare = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:pasture",
              "styles": [{"id": "pen", "when": {"metric": "flag", "at_least": 1}}],
              "beauty": [
                {"id": "shed", "min_grade": 0,
                 "when": {"metric": "missing", "at_least": 1},
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.0}], "scenery": 1.0}
              ]
            }
            """);
        assertEquals(0.0D, FacilityScenerySources.ownScenery(bare), 1.0E-9D);
        UUID facility = UUID.randomUUID();
        assertNull(FacilityScenerySources.publish(PASTURE, facility, OVERWORLD, ANCHOR, bare));
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());

        BuildingEvaluation decorated = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:pasture",
              "styles": [{"id": "pen", "when": {"metric": "flag", "at_least": 1}}],
              "beauty": [
                {"id": "shed", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.0}], "scenery": 1.0}
              ]
            }
            """);
        assertNotNull(FacilityScenerySources.publish(PASTURE, facility, OVERWORLD, ANCHOR, decorated));
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());

        // Losing the decoration removes the facility's source rather than publishing a zero source.
        assertNull(FacilityScenerySources.publish(PASTURE, facility, OVERWORLD, ANCHOR, bare));
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY,
            FacilityMetricSource.facilityId(PASTURE, facility)).isEmpty());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
    }

    @Test
    public void scalarPublishClampsRemovesAndNeverTouchesLeisureOrOtherFamilies() {
        UUID facility = UUID.randomUUID();
        ResourceLocation id = FacilityMetricSource.facilityId(FARM, facility);
        FacilityMetricField.register(FacilityMetric.LEISURE,
            new FacilityMetricSource(id, FARM, Set.of(), FacilityMetric.LEISURE, 3.0D, OVERWORLD, ANCHOR));
        Set<ResourceLocation> tags = Set.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "dining"));
        double cap = FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY);

        FacilityMetricSource clamped = FacilityScenerySources.publish(FARM, tags, facility, OVERWORLD, ANCHOR,
            150.0D);
        assertNotNull(clamped);
        assertEquals(cap, clamped.score(FacilityMetric.SCENERY), 1.0E-9D);
        assertEquals(tags, clamped.tags());
        assertEquals(3.0D, FacilityMetricField.source(FacilityMetric.LEISURE, id).orElseThrow()
            .score(FacilityMetric.LEISURE), 1.0E-9D);
        assertEquals(Set.of(FacilityMetric.LEISURE),
            FacilityMetricField.source(FacilityMetric.LEISURE, id).orElseThrow().scores().keySet());

        // Two facility instances of different families stay separate sources.
        UUID other = UUID.randomUUID();
        assertNotNull(FacilityScenerySources.publish(PASTURE, Set.of(), other, OVERWORLD, ANCHOR, 1.0D));
        assertEquals(2, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        FacilityScenerySources.remove(FARM, facility);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(PASTURE, FacilityMetricField.sources(FacilityMetric.SCENERY).getFirst().family());

        // A zero or negative value only clears SCENERY for that id and leaves LEISURE untouched.
        assertNull(FacilityScenerySources.publish(PASTURE, Set.of(), other, OVERWORLD, ANCHOR, 0.0D));
        assertNull(FacilityScenerySources.publish(PASTURE, Set.of(), other, OVERWORLD, ANCHOR, -2.0D));
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, id).isPresent());

        // clearFamily removes every SCENERY source of one family only.
        assertNotNull(FacilityScenerySources.publish(FARM, Set.of(), facility, OVERWORLD, ANCHOR, 1.0D));
        assertNotNull(FacilityScenerySources.publish(FARM, Set.of(), UUID.randomUUID(), OVERWORLD, ANCHOR, 1.0D));
        assertNotNull(FacilityScenerySources.publish(PASTURE, Set.of(), other, OVERWORLD, ANCHOR, 1.0D));
        FacilityScenerySources.clearFamily(FARM);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(PASTURE, FacilityMetricField.sources(FacilityMetric.SCENERY).getFirst().family());
        assertTrue(FacilityMetricField.source(FacilityMetric.LEISURE, id).isPresent());
    }

    @Test
    public void cellOverloadUsesCentreAndIgnoresEmptyCells() {
        BuildingEvaluation decorated = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "beauty": [
                {"id": "farmhouse", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.0}], "scenery": 1.0}
              ]
            }
            """);
        UUID facility = UUID.randomUUID();
        assertNull(FacilityScenerySources.publish(FARM, facility, OVERWORLD, List.of(), decorated));
        List<BlockPos> cells = List.of(new BlockPos(0, 64, 0), new BlockPos(4, 66, 6));
        FacilityMetricSource published = FacilityScenerySources.publish(FARM, facility, OVERWORLD, cells, decorated);
        assertNotNull(published);
        assertEquals(new BlockPos(2, 65, 3), published.anchor());
        assertEquals(1.0D, published.score(FacilityMetric.SCENERY), 1.0E-9D);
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
