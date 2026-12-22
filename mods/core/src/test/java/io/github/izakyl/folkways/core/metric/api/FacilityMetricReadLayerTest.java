package io.github.izakyl.folkways.core.metric.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingFixture;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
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

public final class FacilityMetricReadLayerTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final ResourceKey<Level> NETHER = Level.NETHER;
    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation PASTURE =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "pasture");
    private static final ResourceLocation DINING = ResourceLocation.fromNamespaceAndPath("folkways_test", "dining");
    private static final ResourceLocation DRINK = ResourceLocation.fromNamespaceAndPath("folkways_test", "drink");
    private static final BlockPos ANCHOR = new BlockPos(10, 64, 10);

    @After
    public void reset() {
        FacilityMetricField.clear();
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    private static FacilityMetricSource source(String path, ResourceLocation family, FacilityMetric metric,
            double score, BlockPos anchor) {
        return new FacilityMetricSource(ResourceLocation.fromNamespaceAndPath("folkways_test", path), family, Set.of(),
            metric, score, OVERWORLD, anchor);
    }

    private static FacilityMetricSource scores(String path, ResourceLocation family, double leisure, double scenery,
            BlockPos anchor) {
        return new FacilityMetricSource(ResourceLocation.fromNamespaceAndPath("folkways_test", path), family, Set.of(),
            Map.of(FacilityMetric.LEISURE, leisure, FacilityMetric.SCENERY, scenery), OVERWORLD, anchor);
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

    @Test
    public void sceneryKeyIsTheSingleAuthoritativeScoreAcrossScopes() {
        BuildingEvaluation evaluation = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "beauty_slots": 2,
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field", "effects": [
                  {"stat": "folkways_core:scenery", "add": 2.0,
                   "scope": {"type": "work", "id": "folkways_test:harvest"}}
                ]}
              ],
              "beauty": [
                {"id": "b1", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.0}], "scenery": 1.0},
                {"id": "b2", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.5}], "scenery": 1.5}
              ]
            }
            """);
        assertEquals(2.5D, FacilityEffects.atFacility(evaluation).scenery(), 1E-9D);
        assertEquals(2.5D, evaluation.scenery(), 1E-9D);
        assertEquals(4.5D, FacilityMetricSource.scoreOf(evaluation), 1E-9D);
    }

    @Test
    public void sceneryAttributeIsOnlyAFallbackAndNeverAddedTwice() {
        BuildingEvaluation legacy = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "beauty": [
                {"id": "legacy", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:premium_chance", "add": 0.01}],
                 "scenery": 2.5}
              ]
            }
            """);
        assertTrue(legacy.contributions().stream()
            .noneMatch(contribution -> FacilityEffectKeys.SCENERY.equals(contribution.effect().stat())));
        assertEquals(2.5D, FacilityMetricSource.scoreOf(legacy), 1E-9D);

        BuildingEvaluation keyed = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "beauty": [
                {"id": "modern", "min_grade": 0,
                 "effects": [{"stat": "folkways_core:scenery", "add": 1.0}], "scenery": 1.0}
              ]
            }
            """);
        assertEquals(1.0D, keyed.scenery(), 1E-9D);
        assertEquals(1.0D, FacilityMetricSource.scoreOf(keyed), 1E-9D);
    }

    @Test
    public void scoreIsClampedByTheConfiguredSceneryCap() {
        BuildingEvaluation large = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field", "effects": [
                  {"stat": "folkways_core:scenery", "add": 150.0}
                ]}
              ]
            }
            """);
        assertEquals(100.0D, FacilityMetricSource.scoreOf(large), 1E-9D);
        FacilityMetricField.register(FacilityMetric.SCENERY,
            new FacilityMetricSource(ResourceLocation.fromNamespaceAndPath("folkways_test", "large"), FARM, Set.of(),
                FacilityMetric.SCENERY, 150.0D, OVERWORLD, ANCHOR));
        FacilityMetricValue local = FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR);
        assertEquals(1.0D, local.value(), 1E-9D);
        assertEquals(100.0D, local.display(), 1E-9D);
    }

    @Test
    public void readingsUseExplicitSourcesAndFollowTheShippedRadius() {
        FacilityMetricField.register(FacilityMetric.SCENERY, source("farm/a", FARM, FacilityMetric.SCENERY, 3.0D,
            ANCHOR));
        FacilityMetricField.register(FacilityMetric.SCENERY, source("pasture/b", PASTURE, FacilityMetric.SCENERY,
            2.0D, ANCHOR));
        FacilityMetricValue local = FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR);
        assertEquals(0.03D, local.value(), 1E-9D);
        assertEquals(3.0D, local.display(), 1E-9D);
        assertEquals(1, local.contributions().size());
        // One block away the shipped radius keeps the strongest source at its distance weight 1 - 1/16.
        assertEquals(0.028125D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD,
            ANCHOR.offset(1, 0, 0)), 1E-9D);
        assertEquals(0.0D, FacilityMetricField.localValue(FacilityMetric.SCENERY, NETHER, ANCHOR), 1E-9D);
        FacilityMetricValue region = FacilityMetricField.region(FacilityMetric.SCENERY, OVERWORLD);
        assertEquals(0.05D, region.value(), 1E-9D);
        assertEquals(5.0D, region.display(), 1E-9D);
        assertEquals(2, region.contributions().size());
        assertEquals(0.0D, FacilityMetricField.regionValue(FacilityMetric.SCENERY, NETHER), 1E-9D);

        // A config file can always put the read layer back to its quiet tier.
        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json",
            "{\"local_radius\": 0.0}")));
        assertEquals(0.0D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD,
            ANCHOR.offset(1, 0, 0)), 1E-9D);
        assertEquals(0.03D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);
    }

    @Test
    public void ownReadingNeverTakesANeighbourInsideTheLocalRadius() {
        FacilityMetricField.register(FacilityMetric.SCENERY, source("farm/a", FARM, FacilityMetric.SCENERY, 2.0D,
            ANCHOR));
        FacilityMetricField.register(FacilityMetric.SCENERY, source("pasture/b", PASTURE, FacilityMetric.SCENERY,
            9.0D, ANCHOR.offset(2, 0, 0)));
        ResourceLocation own = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm/a");
        ResourceLocation neighbour = ResourceLocation.fromNamespaceAndPath("folkways_test", "pasture/b");
        ResourceLocation unknown = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm/missing");

        // The local reading at the anchor now follows the stronger neighbour inside the radius ...
        assertEquals(9.0D * (1.0D - 2.0D / 16.0D),
            FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD, ANCHOR) * 100.0D, 1E-9D);
        // ... while a facility's own reading stays exactly what it published.
        assertEquals(2.0D, FacilityMetricField.ownDisplay(FacilityMetric.SCENERY, own), 1E-9D);
        assertEquals(9.0D, FacilityMetricField.ownDisplay(FacilityMetric.SCENERY, neighbour), 1E-9D);
        assertEquals(0.0D, FacilityMetricField.ownDisplay(FacilityMetric.SCENERY, unknown), 1E-9D);
        assertEquals(1, FacilityMetricField.own(FacilityMetric.SCENERY, own).contributions().size());
        assertTrue(FacilityMetricField.own(FacilityMetric.SCENERY, unknown).contributions().isEmpty());
        assertEquals(0.0D, FacilityMetricField.ownDisplay(FacilityMetric.LEISURE, own), 1E-9D);
    }

    @Test
    public void sameSourceIdReplacesAndSameFamilyRepeatsDecay() {
        FacilityMetricSource first = source("farm/a", FARM, FacilityMetric.SCENERY, 3.0D, ANCHOR);
        FacilityMetricField.register(FacilityMetric.SCENERY, first);
        FacilityMetricField.register(FacilityMetric.SCENERY,
            new FacilityMetricSource(first.id(), FARM, Set.of(), FacilityMetric.SCENERY, 5.0D, OVERWORLD, ANCHOR));
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(0.05D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);

        FacilityMetricField.register(FacilityMetric.SCENERY, source("farm/b", FARM, FacilityMetric.SCENERY, 4.0D,
            ANCHOR));
        FacilityMetricValue region = FacilityMetricField.region(FacilityMetric.SCENERY, OVERWORLD);
        assertEquals(0.05D, region.value(), 1E-9D);
        assertEquals(1, region.contributions().size());
        assertEquals(5.0D, region.contributions().get(0).source().score(FacilityMetric.SCENERY), 1E-9D);
    }

    @Test
    public void reloadedConfigChangesReadingsAndInvalidatesCaches() {
        FacilityMetricField.register(FacilityMetric.SCENERY, source("farm/a", FARM, FacilityMetric.SCENERY, 6.0D,
            ANCHOR));
        FacilityMetricField.register(FacilityMetric.SCENERY, source("pasture/b", PASTURE, FacilityMetric.SCENERY,
            4.0D, ANCHOR));
        assertEquals(0.06D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);

        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json", """
            {
              "schema_version": 1,
              "local_radius": 4.0,
              "local_top_n": 2,
              "distance_exponent": 1.0,
              "repeat_decay": 0.5,
              "diversity_weight": 0.5,
              "display_scale": 100.0
            }
            """)));
        assertTrue(FacilityMetricSettings.diagnostics().isEmpty());
        FacilityMetricValue local = FacilityMetricField.local(FacilityMetric.SCENERY, OVERWORLD, ANCHOR);
        assertEquals(0.15D, local.value(), 1E-9D);
        assertEquals(15.0D, local.display(), 1E-9D);
        assertEquals(2, local.contributions().size());
        assertEquals(0.075D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD,
            ANCHOR.offset(2, 0, 0)), 1E-9D);
        assertEquals(0.15D, FacilityMetricField.regionValue(FacilityMetric.SCENERY, OVERWORLD), 1E-9D);
        assertEquals(15.0D, FacilityMetricField.regionDisplay(FacilityMetric.SCENERY, OVERWORLD), 1E-9D);

        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json",
            "{\"schema_version\": 1, \"unknown_key\": 1}")));
        assertEquals(1, FacilityMetricSettings.diagnostics().size());
        assertEquals("invalid_metric_config", FacilityMetricSettings.diagnostics().get(0).code());
        assertEquals(FacilityMetricSettings.defaults(), FacilityMetricSettings.current());
        assertEquals(0.06D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);
    }

    @Test
    public void configParsingRejectsUnknownKeysAndOutOfRangeValues() {
        assertThrows(IllegalArgumentException.class,
            () -> FacilityMetricSettings.parse("test",
                JsonParser.parseString("{\"local_radius\": -1.0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityMetricSettings.parse("test",
                JsonParser.parseString("{\"local_top_n\": 0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityMetricSettings.parse("test",
                JsonParser.parseString("{\"repeat_decay\": 1.5}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityMetricSettings.parse("test",
                JsonParser.parseString("{\"schema_version\": 2}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityMetricSettings.parse("test",
                JsonParser.parseString("{\"wat\": 1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityMetricSettings.parse("test",
                JsonParser.parseString("{\"ceilings\": {\"leisure\": 0.0}}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityMetricSettings.parse("test",
                JsonParser.parseString("{\"ceilings\": {\"wat\": 10.0}}").getAsJsonObject()));
        FacilityMetricSettings parsed = FacilityMetricSettings.parse("test",
            JsonParser.parseString("{\"local_radius\": 8.0, \"ceilings\": {\"scenery\": 25.0}}")
                .getAsJsonObject());
        assertEquals(8.0D, parsed.localRadius(), 1E-9D);
        assertEquals(FacilityMetricSettings.DEFAULT_LOCAL_TOP_N, parsed.localTopN());
        assertEquals(25.0D, parsed.ceiling(FacilityMetric.SCENERY), 1E-9D);
        assertEquals(FacilityMetricSettings.DEFAULT_LEISURE_CEILING, parsed.ceiling(FacilityMetric.LEISURE), 1E-9D);
    }

    @Test
    public void leisureAndSceneryMetricsStayIndependentUnderOneIdWithOwnCapsAndContributions() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/metric/config.json",
            "{\"local_top_n\": 2, \"ceilings\": {\"leisure\": 10.0, \"scenery\": 50.0}}");
        FacilityMetricSettings.reload(manager(files));
        FacilityMetricField.register(FacilityMetric.LEISURE, source("restaurant/a", DINING, FacilityMetric.LEISURE,
            4.0D, ANCHOR));
        assertEquals(40.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
        assertEquals(0.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(0.0D, FacilityMetricField.regionDisplay(FacilityMetric.SCENERY, OVERWORLD), 1.0E-9D);

        FacilityMetricField.register(FacilityMetric.SCENERY, source("restaurant/b", DINING, FacilityMetric.SCENERY,
            10.0D, ANCHOR));
        assertEquals(20.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(40.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());

        // The same stable id exists independently in both metrics: each has its own score, cap and contribution.
        ResourceLocation shared = ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant/shared");
        FacilityMetricField.register(FacilityMetric.LEISURE,
            new FacilityMetricSource(shared, DRINK, Set.of(), FacilityMetric.LEISURE, 3.0D, OVERWORLD, ANCHOR));
        FacilityMetricField.register(FacilityMetric.SCENERY,
            new FacilityMetricSource(shared, DRINK, Set.of(), FacilityMetric.SCENERY, 5.0D, OVERWORLD, ANCHOR));
        assertEquals(70.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(30.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(2, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(2, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(3.0D,
            FacilityMetricField.source(FacilityMetric.LEISURE, shared).orElseThrow().score(FacilityMetric.LEISURE),
            1.0E-9D);
        assertEquals(5.0D,
            FacilityMetricField.source(FacilityMetric.SCENERY, shared).orElseThrow().score(FacilityMetric.SCENERY),
            1.0E-9D);

        // Re-registering one metric replaces only that metric's entry and never overwrites the other metric.
        FacilityMetricField.register(FacilityMetric.LEISURE,
            new FacilityMetricSource(shared, DRINK, Set.of(), FacilityMetric.LEISURE, 3.0D, OVERWORLD, ANCHOR));
        assertEquals(2, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(2, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(70.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(30.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1.0E-9D);

        // Removing the source from LEISURE leaves the SCENERY entry with the same id intact.
        assertTrue(FacilityMetricField.remove(FacilityMetric.LEISURE, shared));
        assertFalse(FacilityMetricField.remove(FacilityMetric.LEISURE, shared));
        assertEquals(40.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(30.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1.0E-9D);
        assertTrue(FacilityMetricField.source(FacilityMetric.SCENERY, shared).isPresent());
    }

    @Test
    public void oneSourceCanCarryBothMetricsAndRegisterThemIndependently() {
        FacilityMetricSource both = scores("farm/both", FARM, 3.0D, 2.0D, ANCHOR);
        assertEquals(3.0D, both.score(FacilityMetric.LEISURE), 1E-9D);
        assertEquals(2.0D, both.score(FacilityMetric.SCENERY), 1E-9D);
        FacilityMetricField.register(both);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        assertEquals(3.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1E-9D);
        assertEquals(2.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);

        // Updating the LEISURE table with a different source object leaves SCENERY's entry untouched.
        FacilityMetricField.register(FacilityMetric.LEISURE,
            new FacilityMetricSource(both.id(), FARM, Set.of(), FacilityMetric.LEISURE, 5.0D, OVERWORLD, ANCHOR));
        assertEquals(5.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1E-9D);
        assertEquals(2.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);
        assertEquals(2.0D,
            FacilityMetricField.source(FacilityMetric.SCENERY, both.id()).orElseThrow().score(FacilityMetric.SCENERY),
            1E-9D);

        // withScore keeps the other metric while changing only the named one.
        FacilityMetricSource changed = both.withScore(FacilityMetric.SCENERY, 7.0D);
        assertEquals(3.0D, changed.score(FacilityMetric.LEISURE), 1E-9D);
        assertEquals(7.0D, changed.score(FacilityMetric.SCENERY), 1E-9D);
    }

    @Test
    public void registerReplacesNeverAddsAndCachesFollowChanges() {
        FacilityMetricSource first = source("restaurant/a", DINING, FacilityMetric.LEISURE, 3.0D, ANCHOR);
        FacilityMetricField.register(FacilityMetric.LEISURE, first);
        assertEquals(3.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);

        FacilityMetricField.register(FacilityMetric.LEISURE, first);
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(3.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);

        FacilityMetricField.register(FacilityMetric.LEISURE,
            source("restaurant/a", DINING, FacilityMetric.LEISURE, 5.0D, ANCHOR));
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals(5.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(5.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, OVERWORLD), 1.0E-9D);

        assertTrue(FacilityMetricField.remove(FacilityMetric.LEISURE,
            ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant/a")));
        assertFalse(FacilityMetricField.remove(FacilityMetric.LEISURE,
            ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant/a")));
        assertEquals(0.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);

        FacilityMetricField.register(FacilityMetric.LEISURE, source("restaurant/b", DINING, FacilityMetric.LEISURE,
            2.0D, ANCHOR));
        FacilityMetricField.register(FacilityMetric.LEISURE, source("drink/c", DRINK, FacilityMetric.LEISURE, 1.0D,
            ANCHOR));
        assertEquals(2, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertTrue(FacilityMetricField.removeFamily(FacilityMetric.LEISURE, DINING));
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.LEISURE).size());
        assertEquals("folkways_test:drink/c",
            FacilityMetricField.sources(FacilityMetric.LEISURE).getFirst().id().toString());
        assertEquals(0, FacilityMetricField.sourcesIn(FacilityMetric.LEISURE, NETHER).size());
    }

    @Test
    public void shippedRadiusSpreadsToNearbyBlocksAndZeroRadiusReturnsToTheQuietTier() {
        FacilityMetricField.register(FacilityMetric.LEISURE, source("restaurant/a", DINING, FacilityMetric.LEISURE,
            2.0D, ANCHOR));
        assertEquals(2.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        // One block away at the shipped radius 16 the same source keeps 1 - 1/16 of its value.
        assertEquals(1.875D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD,
            ANCHOR.offset(1, 0, 0)), 1.0E-9D);
        assertEquals(0.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD,
            ANCHOR.offset(16, 0, 0)), 1.0E-9D);

        FacilityMetricSettings defaults = FacilityMetricSettings.defaults(LifePreset.LIFE);
        assertEquals(16.0D, defaults.localRadius(), 0.0D);
        assertEquals(1, defaults.localTopN());
        assertEquals(0.0D, defaults.repeatDecay(), 0.0D);
        assertEquals(0.0D, defaults.diversityWeight(), 0.0D);
        assertEquals(100.0D, defaults.displayScale(), 0.0D);
        assertEquals(100.0D, defaults.ceiling(FacilityMetric.LEISURE), 0.0D);
        assertEquals(FacilityEffects.settings().sceneryCap(), defaults.ceiling(FacilityMetric.SCENERY), 0.0D);
        assertEquals(defaults, FacilityMetricSettings.current());

        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json", """
            {"schema_version": 1, "local_radius": 4.0, "local_top_n": 2, "distance_exponent": 1.0,
             "repeat_decay": 0.5, "diversity_weight": 0.0, "display_scale": 100.0,
             "ceilings": {"leisure": 10.0}}
            """)));
        assertTrue(FacilityMetricSettings.diagnostics().isEmpty());
        assertEquals(4.0D, FacilityMetricSettings.current().localRadius(), 0.0D);
        // Recomputed after reload: distance 2 at radius 4 gives weight 0.5, raw 1.0, ceiling 10 => display 10.
        assertEquals(10.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD,
            ANCHOR.offset(2, 0, 0)), 1.0E-9D);
        assertEquals(20.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);

        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json",
            "{\"schema_version\": 1, \"local_radius\": -1.0}")));
        assertEquals(1, FacilityMetricSettings.diagnostics().size());
        assertEquals("invalid_metric_config", FacilityMetricSettings.diagnostics().getFirst().code());
        assertEquals(defaults, FacilityMetricSettings.current());

        // A zero radius is valid and is the quiet tier: only the anchor block itself counts.
        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json",
            "{\"schema_version\": 1, \"local_radius\": 0.0}")));
        assertTrue(FacilityMetricSettings.diagnostics().isEmpty());
        assertEquals(2.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(0.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD,
            ANCHOR.offset(1, 0, 0)), 1.0E-9D);
    }

    @Test
    public void regionalIndexCountsFamiliesAndDecaysRepeats() {
        FacilityMetricField.register(FacilityMetric.LEISURE, source("restaurant/a", DINING, FacilityMetric.LEISURE,
            4.0D, ANCHOR));
        FacilityMetricField.register(FacilityMetric.LEISURE, source("restaurant/b", DINING, FacilityMetric.LEISURE,
            2.0D, ANCHOR.offset(1, 0, 0)));
        assertEquals(4.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, OVERWORLD), 1.0E-9D);
        assertEquals(1, FacilityMetricField.region(FacilityMetric.LEISURE, OVERWORLD).contributions().size());

        FacilityMetricSettings configurable = new FacilityMetricSettings(0.0D, 2, 1.0D, 0.5D, 0.0D, 100.0D,
            Map.of(FacilityMetric.LEISURE, 100.0D));
        FacilityMetricValue decayed = FacilityMetricIndex.region(FacilityMetric.LEISURE,
            FacilityMetricField.sourcesIn(FacilityMetric.LEISURE, OVERWORLD), configurable, 100.0D);
        assertEquals(5.0D, decayed.display(), 1.0E-9D);

        FacilityMetricField.register(FacilityMetric.LEISURE, source("drink/c", DRINK, FacilityMetric.LEISURE, 1.0D,
            ANCHOR.offset(2, 0, 0)));
        assertEquals(5.0D, FacilityMetricField.regionDisplay(FacilityMetric.LEISURE, OVERWORLD), 1.0E-9D);
        assertEquals(2, FacilityMetricField.region(FacilityMetric.LEISURE, OVERWORLD).contributions().size());
    }

    @Test
    public void facilityPublishesOneAggregatedSourceAndLifecycleRemovesIt() {
        UUID facility = new UUID(7L, 11L);
        BuildingEvaluation evaluation = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field", "effects": [
                  {"stat": "folkways_core:scenery", "add": 1.0}
                ]}
              ]
            }
            """);
        FacilityMetricSource published = FacilityMetricSource.facility(FARM, facility, OVERWORLD, ANCHOR,
            evaluation);
        assertEquals(FacilityMetricSource.facilityId(FARM, facility), published.id());
        assertEquals(FARM, published.family());
        assertEquals(1.0D, published.score(FacilityMetric.SCENERY), 1E-9D);
        assertEquals(0.0D, published.score(FacilityMetric.LEISURE), 1E-9D);
        FacilityMetricField.register(FacilityMetric.SCENERY, published);
        assertEquals(1.0D, FacilityMetricField.localDisplay(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);
        assertEquals(0.0D, FacilityMetricField.localDisplay(FacilityMetric.LEISURE, OVERWORLD, ANCHOR), 1E-9D);
        assertTrue(FacilityMetricField.remove(FacilityMetric.SCENERY, published.id()));
        assertFalse(FacilityMetricField.remove(FacilityMetric.SCENERY, published.id()));
        assertEquals(0.0D, FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), 1E-9D);

        FacilityMetricField.register(FacilityMetric.SCENERY, source("farm/a", FARM, FacilityMetric.SCENERY, 1.0D,
            ANCHOR));
        FacilityMetricField.register(FacilityMetric.SCENERY, source("farm/b", FARM, FacilityMetric.SCENERY, 1.0D,
            ANCHOR.offset(1, 0, 0)));
        FacilityMetricField.register(FacilityMetric.SCENERY, source("pasture/c", PASTURE, FacilityMetric.SCENERY,
            1.0D, ANCHOR));
        assertTrue(FacilityMetricField.removeFamily(FacilityMetric.SCENERY, FARM));
        assertFalse(FacilityMetricField.removeFamily(FacilityMetric.SCENERY, FARM));
        assertEquals(1, FacilityMetricField.sources(FacilityMetric.SCENERY).size());
        FacilityMetricField.clear();
        assertTrue(FacilityMetricField.sources(FacilityMetric.SCENERY).isEmpty());
    }

    @Test
    public void severalConfigFilesOfOneFolderLayerKeyByKey() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("aaa:folkways/metric/config.json", "{\"local_radius\": 4.0, \"ceilings\": {\"leisure\": 10.0}}");
        files.put("zzz:folkways/metric/config.json", "{\"local_top_n\": 2, \"ceilings\": {\"scenery\": 25.0}}");
        FacilityMetricSettings.reload(manager(files));
        assertTrue(FacilityMetricSettings.diagnostics().isEmpty());
        // The later file wins only where it names a key, so the radius the first file wrote still stands.
        assertEquals(4.0D, FacilityMetricSettings.current().localRadius(), 0.0D);
        assertEquals(2, FacilityMetricSettings.current().localTopN());
        // Objects layer down to their leaves: the later ceilings entry adds one metric and keeps the other.
        assertEquals(10.0D, FacilityMetricSettings.current().ceiling(FacilityMetric.LEISURE), 0.0D);
        assertEquals(25.0D, FacilityMetricSettings.current().ceiling(FacilityMetric.SCENERY), 0.0D);
        // A key no file names still takes the default the parser gives it.
        assertEquals(FacilityMetricSettings.DEFAULT_DISPLAY_SCALE,
            FacilityMetricSettings.current().displayScale(), 0.0D);
    }

    @Test
    public void anInvalidLaterFileIsDroppedAndKeepsWhatEarlierFilesWrote() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("aaa:folkways/metric/config.json", "{\"local_radius\": 4.0}");
        files.put("zzz:folkways/metric/config.json", "{\"local_radius\": -1.0}");
        FacilityMetricSettings.reload(manager(files));
        assertEquals(1, FacilityMetricSettings.diagnostics().size());
        assertEquals("invalid_metric_config", FacilityMetricSettings.diagnostics().getFirst().code());
        assertEquals(4.0D, FacilityMetricSettings.current().localRadius(), 0.0D);
    }
}

