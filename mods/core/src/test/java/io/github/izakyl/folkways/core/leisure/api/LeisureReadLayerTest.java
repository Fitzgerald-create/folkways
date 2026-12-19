package io.github.izakyl.folkways.core.leisure.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.ScenerySettings;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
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
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.Level;
import org.junit.After;
import org.junit.Test;

public final class LeisureReadLayerTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final ResourceKey<Level> NETHER = Level.NETHER;
    private static final ResourceLocation DINING = ResourceLocation.fromNamespaceAndPath("folkways_test", "dining");
    private static final ResourceLocation DRINK = ResourceLocation.fromNamespaceAndPath("folkways_test", "drink");
    private static final BlockPos ANCHOR = new BlockPos(10, 64, 10);

    @After
    public void reset() {
        LeisureField.clear();
        SceneryField.clear();
        LeisureSettings.reload(manager(Map.of()));
        ScenerySettings.reload(manager(Map.of()));
    }

    private static LeisureSource leisure(String path, ResourceLocation family, double score, BlockPos anchor) {
        return new LeisureSource(ResourceLocation.fromNamespaceAndPath("folkways_test", path), family, Set.of(),
            score, OVERWORLD, anchor);
    }

    private static ScenerySource scenery(String path, ResourceLocation family, double score, BlockPos anchor) {
        return new ScenerySource(ResourceLocation.fromNamespaceAndPath("folkways_test", path), family, Set.of(),
            score, OVERWORLD, anchor);
    }

    @Test
    public void leisureAndSceneryReadLayersAreIndependent() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/leisure/config.json", "{\"local_top_n\": 2}");
        files.put("folkways_test:folkways/scenery/config.json", "{\"local_top_n\": 2}");
        LeisureSettings.reload(manager(files));
        ScenerySettings.reload(manager(files));
        LeisureField.register(leisure("restaurant/a", DINING, 4.0D, ANCHOR));
        assertEquals(4.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(1, LeisureField.sources().size());
        assertTrue(SceneryField.sources().isEmpty());
        assertEquals(0.0D, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(0.0D, SceneryField.regionDisplay(OVERWORLD), 1.0E-9D);

        SceneryField.register(scenery("restaurant/b", DINING, 2.0D, ANCHOR));
        assertEquals(2.0D, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(4.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(1, SceneryField.sources().size());
        assertEquals(1, LeisureField.sources().size());

        // The same stable venue id may be registered explicitly in both layers: each counts it once in its own value.
        ResourceLocation shared = ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant/shared");
        LeisureField.register(new LeisureSource(shared, DRINK, Set.of(), 3.0D, OVERWORLD, ANCHOR));
        SceneryField.register(new ScenerySource(shared, DRINK, Set.of(), 2.0D, OVERWORLD, ANCHOR));
        assertEquals(7.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(4.0D, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(2, LeisureField.sources().size());
        assertEquals(2, SceneryField.sources().size());

        LeisureField.register(new LeisureSource(shared, DRINK, Set.of(), 3.0D, OVERWORLD, ANCHOR));
        SceneryField.register(new ScenerySource(shared, DRINK, Set.of(), 2.0D, OVERWORLD, ANCHOR));
        assertEquals(2, LeisureField.sources().size());
        assertEquals(2, SceneryField.sources().size());
        assertEquals(7.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(4.0D, SceneryField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
    }

    @Test
    public void registerReplacesNeverAddsAndCachesFollowChanges() {
        LeisureSource first = leisure("restaurant/a", DINING, 3.0D, ANCHOR);
        LeisureField.register(first);
        assertEquals(3.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);

        // Re-registering the same stable id replaces the one source instead of adding a second contribution.
        LeisureField.register(first);
        assertEquals(1, LeisureField.sources().size());
        assertEquals(3.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);

        LeisureField.register(leisure("restaurant/a", DINING, 5.0D, ANCHOR));
        assertEquals(1, LeisureField.sources().size());
        assertEquals(5.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(5.0D, LeisureField.regionDisplay(OVERWORLD), 1.0E-9D);

        assertTrue(LeisureField.remove(ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant/a")));
        assertFalse(LeisureField.remove(ResourceLocation.fromNamespaceAndPath("folkways_test", "restaurant/a")));
        assertEquals(0.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);

        LeisureField.register(leisure("restaurant/b", DINING, 2.0D, ANCHOR));
        LeisureField.register(leisure("drink/c", DRINK, 1.0D, ANCHOR));
        assertEquals(2, LeisureField.sources().size());
        assertTrue(LeisureField.removeFamily(DINING));
        assertEquals(1, LeisureField.sources().size());
        assertEquals("folkways_test:drink/c", LeisureField.sources().getFirst().id().toString());
        assertEquals(0, LeisureField.sourcesIn(NETHER).size());
    }

    @Test
    public void localRadiusOnlyCountsTheSameAnchorByDefaultAndConfigReloads() {
        LeisureField.register(leisure("restaurant/a", DINING, 2.0D, ANCHOR));
        assertEquals(2.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);
        assertEquals(0.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR.offset(1, 0, 0)), 1.0E-9D);

        LeisureSettings defaults = LeisureSettings.defaults();
        assertEquals(0.0D, defaults.localRadius(), 0.0D);
        assertEquals(1, defaults.localTopN());
        assertEquals(0.0D, defaults.repeatDecay(), 0.0D);
        assertEquals(0.0D, defaults.diversityWeight(), 0.0D);
        assertEquals(100.0D, defaults.displayScale(), 0.0D);
        assertEquals(100.0D, defaults.ceiling(), 0.0D);
        assertEquals(defaults, LeisureSettings.current());

        LeisureSettings.reload(manager(Map.of("folkways_test:folkways/leisure/config.json", """
            {"schema_version": 1, "local_radius": 4.0, "local_top_n": 2, "distance_exponent": 1.0,
             "repeat_decay": 0.5, "diversity_weight": 0.0, "display_scale": 100.0, "ceiling": 10.0}
            """)));
        assertTrue(LeisureSettings.diagnostics().isEmpty());
        assertEquals(4.0D, LeisureSettings.current().localRadius(), 0.0D);
        // Recomputed after reload: distance 2 at radius 4 gives weight 0.5, raw 1.0, ceiling 10 => display 10.
        assertEquals(10.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR.offset(2, 0, 0)), 1.0E-9D);
        assertEquals(20.0D, LeisureField.localDisplay(OVERWORLD, ANCHOR), 1.0E-9D);

        LeisureSettings.reload(manager(Map.of("folkways_test:folkways/leisure/config.json",
            "{\"schema_version\": 1, \"local_radius\": -1.0}")));
        assertEquals(1, LeisureSettings.diagnostics().size());
        assertEquals("invalid_leisure_config", LeisureSettings.diagnostics().getFirst().code());
        assertEquals(defaults, LeisureSettings.current());
        assertThrows(IllegalArgumentException.class,
            () -> LeisureSettings.parse("test", JsonParser.parseString("{\"local_top_n\": 0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> LeisureSettings.parse("test", JsonParser.parseString("{\"ceiling\": 0.0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> LeisureSettings.parse("test", JsonParser.parseString("{\"wat\": 1}").getAsJsonObject()));
    }

    @Test
    public void regionalIndexCountsFamiliesAndDecaysRepeats() {
        LeisureField.register(leisure("restaurant/a", DINING, 4.0D, ANCHOR));
        LeisureField.register(leisure("restaurant/b", DINING, 2.0D, ANCHOR.offset(1, 0, 0)));
        assertEquals(4.0D, LeisureField.regionDisplay(OVERWORLD), 1.0E-9D);
        assertEquals(1, LeisureField.region(OVERWORLD).contributions().size());

        LeisureSettings configurable = new LeisureSettings(0.0D, 2, 1.0D, 0.5D, 0.0D, 100.0D, 100.0D);
        LeisureValue decayed = LeisureIndex.region(LeisureField.sourcesIn(OVERWORLD), configurable, 100.0D);
        assertEquals(5.0D, decayed.display(), 1.0E-9D);

        LeisureField.register(leisure("drink/c", DRINK, 1.0D, ANCHOR.offset(2, 0, 0)));
        assertEquals(5.0D, LeisureField.regionDisplay(OVERWORLD), 1.0E-9D);
        assertEquals(2, LeisureField.region(OVERWORLD).contributions().size());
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
