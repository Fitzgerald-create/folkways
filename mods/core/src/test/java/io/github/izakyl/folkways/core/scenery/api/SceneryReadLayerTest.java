package io.github.izakyl.folkways.core.scenery.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingFixture;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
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

public final class SceneryReadLayerTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final ResourceKey<Level> NETHER = Level.NETHER;
    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation PASTURE =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "pasture");
    private static final BlockPos ANCHOR = new BlockPos(10, 64, 10);

    @After
    public void reset() {
        SceneryField.clear();
        ScenerySettings.reload(manager(Map.of()));
    }

    private static ScenerySource source(String path, ResourceLocation family, double score, BlockPos anchor) {
        return new ScenerySource(ResourceLocation.fromNamespaceAndPath("folkways_test", path), family, Set.of(),
            score, OVERWORLD, anchor);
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
        assertEquals(4.5D, ScenerySource.scoreOf(evaluation), 1E-9D);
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
        assertEquals(2.5D, ScenerySource.scoreOf(legacy), 1E-9D);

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
        assertEquals(1.0D, ScenerySource.scoreOf(keyed), 1E-9D);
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
        assertEquals(100.0D, ScenerySource.scoreOf(large), 1E-9D);
        SceneryField.register(new ScenerySource(ResourceLocation.fromNamespaceAndPath("folkways_test", "large"), FARM,
            Set.of(), 150.0D, OVERWORLD, ANCHOR));
        SceneryValue local = SceneryField.local(OVERWORLD, ANCHOR);
        assertEquals(1.0D, local.value(), 1E-9D);
        assertEquals(100.0D, local.display(), 1E-9D);
    }

    @Test
    public void readingsUseExplicitSourcesAndDefaultToTheMostConservativeTier() {
        SceneryField.register(source("farm/a", FARM, 3.0D, ANCHOR));
        SceneryField.register(source("pasture/b", PASTURE, 2.0D, ANCHOR));
        SceneryValue local = SceneryField.local(OVERWORLD, ANCHOR);
        assertEquals(0.03D, local.value(), 1E-9D);
        assertEquals(3.0D, local.display(), 1E-9D);
        assertEquals(1, local.contributions().size());
        assertEquals(0.0D, SceneryField.localValue(OVERWORLD, ANCHOR.offset(1, 0, 0)), 1E-9D);
        assertEquals(0.0D, SceneryField.localValue(NETHER, ANCHOR), 1E-9D);
        SceneryValue region = SceneryField.region(OVERWORLD);
        assertEquals(0.05D, region.value(), 1E-9D);
        assertEquals(5.0D, region.display(), 1E-9D);
        assertEquals(2, region.contributions().size());
        assertEquals(0.0D, SceneryField.regionValue(NETHER), 1E-9D);
    }

    @Test
    public void sameSourceIdReplacesAndSameFamilyRepeatsDecay() {
        ScenerySource first = source("farm/a", FARM, 3.0D, ANCHOR);
        SceneryField.register(first);
        SceneryField.register(new ScenerySource(first.id(), FARM, Set.of(), 5.0D, OVERWORLD, ANCHOR));
        assertEquals(1, SceneryField.sources().size());
        assertEquals(0.05D, SceneryField.localValue(OVERWORLD, ANCHOR), 1E-9D);

        SceneryField.register(source("farm/b", FARM, 4.0D, ANCHOR));
        SceneryValue region = SceneryField.region(OVERWORLD);
        assertEquals(0.05D, region.value(), 1E-9D);
        assertEquals(1, region.contributions().size());
        assertEquals(5.0D, region.contributions().get(0).source().score(), 1E-9D);
    }

    @Test
    public void reloadedConfigChangesReadingsAndInvalidatesCaches() {
        SceneryField.register(source("farm/a", FARM, 6.0D, ANCHOR));
        SceneryField.register(source("pasture/b", PASTURE, 4.0D, ANCHOR));
        assertEquals(0.06D, SceneryField.localValue(OVERWORLD, ANCHOR), 1E-9D);

        ScenerySettings.reload(manager(Map.of("folkways_test:folkways/scenery/config.json", """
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
        assertTrue(ScenerySettings.diagnostics().isEmpty());
        SceneryValue local = SceneryField.local(OVERWORLD, ANCHOR);
        assertEquals(0.15D, local.value(), 1E-9D);
        assertEquals(15.0D, local.display(), 1E-9D);
        assertEquals(2, local.contributions().size());
        assertEquals(0.075D, SceneryField.localValue(OVERWORLD, ANCHOR.offset(2, 0, 0)), 1E-9D);
        assertEquals(0.15D, SceneryField.regionValue(OVERWORLD), 1E-9D);
        assertEquals(15.0D, SceneryField.regionDisplay(OVERWORLD), 1E-9D);

        ScenerySettings.reload(manager(Map.of("folkways_test:folkways/scenery/config.json",
            "{\"schema_version\": 1, \"unknown_key\": 1}")));
        assertEquals(1, ScenerySettings.diagnostics().size());
        assertEquals("invalid_scenery_config", ScenerySettings.diagnostics().get(0).code());
        assertEquals(ScenerySettings.defaults(), ScenerySettings.current());
        assertEquals(0.06D, SceneryField.localValue(OVERWORLD, ANCHOR), 1E-9D);
    }

    @Test
    public void configParsingRejectsUnknownKeysAndOutOfRangeValues() {
        assertThrows(IllegalArgumentException.class,
            () -> ScenerySettings.parse("test", JsonParser.parseString("{\"local_radius\": -1.0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> ScenerySettings.parse("test", JsonParser.parseString("{\"local_top_n\": 0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> ScenerySettings.parse("test", JsonParser.parseString("{\"repeat_decay\": 1.5}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> ScenerySettings.parse("test", JsonParser.parseString("{\"schema_version\": 2}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> ScenerySettings.parse("test", JsonParser.parseString("{\"wat\": 1}").getAsJsonObject()));
        ScenerySettings parsed = ScenerySettings.parse("test",
            JsonParser.parseString("{\"local_radius\": 8.0}").getAsJsonObject());
        assertEquals(8.0D, parsed.localRadius(), 1E-9D);
        assertEquals(ScenerySettings.DEFAULT_LOCAL_TOP_N, parsed.localTopN());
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
        ScenerySource published = ScenerySource.facility(FARM, facility, OVERWORLD, ANCHOR, evaluation);
        assertEquals(ScenerySource.facilityId(FARM, facility), published.id());
        assertEquals(FARM, published.family());
        assertEquals(1.0D, published.score(), 1E-9D);
        SceneryField.register(published);
        assertEquals(1.0D, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1E-9D);
        assertTrue(SceneryField.remove(published.id()));
        assertFalse(SceneryField.remove(published.id()));
        assertEquals(0.0D, SceneryField.localValue(OVERWORLD, ANCHOR), 1E-9D);

        SceneryField.register(source("farm/a", FARM, 1.0D, ANCHOR));
        SceneryField.register(source("farm/b", FARM, 1.0D, ANCHOR.offset(1, 0, 0)));
        SceneryField.register(source("pasture/c", PASTURE, 1.0D, ANCHOR));
        assertTrue(SceneryField.removeFamily(FARM));
        assertFalse(SceneryField.removeFamily(FARM));
        assertEquals(1, SceneryField.sources().size());
        SceneryField.clear();
        assertTrue(SceneryField.sources().isEmpty());
    }
}