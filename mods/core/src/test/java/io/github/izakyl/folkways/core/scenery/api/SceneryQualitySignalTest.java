package io.github.izakyl.folkways.core.scenery.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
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

public final class SceneryQualitySignalTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation PASTURE = ResourceLocation.fromNamespaceAndPath("folkways_test", "pasture");
    private static final BlockPos ANCHOR = new BlockPos(10, 64, 10);

    @After
    public void reset() {
        FacilityMetricField.clear();
        FacilityMetricSettings.reload(manager(Map.of()));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("folkways_test", path);
    }

    @Test
    public void qualitySignalIsADerivedReadOnlySnapshot() {
        FacilityMetricSource farm = new FacilityMetricSource(id("farm/a"), FARM,
            Set.of(id("theme.night"), id("theme.water")), FacilityMetric.SCENERY, 4.0D, OVERWORLD, ANCHOR);
        FacilityMetricSource pasture = new FacilityMetricSource(id("pasture/b"), PASTURE,
            Set.of(id("theme.water"), id("theme.plants")), FacilityMetric.SCENERY, 2.0D, OVERWORLD, ANCHOR.east());
        FacilityMetricSource empty = new FacilityMetricSource(id("farm/empty"), FARM, Set.of(id("theme.unused")),
            FacilityMetric.SCENERY, 0.0D, OVERWORLD, ANCHOR.west());
        FacilityMetricField.register(FacilityMetric.SCENERY, farm);
        FacilityMetricField.register(FacilityMetric.SCENERY, pasture);
        FacilityMetricField.register(FacilityMetric.SCENERY, empty);
        // A LEISURE-only source with the same family and tags never leaks into the SCENERY signal.
        FacilityMetricField.register(FacilityMetric.LEISURE, new FacilityMetricSource(id("leisure/a"), FARM,
            Set.of(id("theme.leisure")), FacilityMetric.LEISURE, 80.0D, OVERWORLD, ANCHOR));
        List<FacilityMetricSource> before = FacilityMetricField.sources(FacilityMetric.SCENERY);

        SceneryQualitySignal signal = SceneryQualitySignal.read(OVERWORLD, ANCHOR);
        assertEquals(OVERWORLD, signal.dimension());
        assertEquals(0.04D, signal.localValue(), 1E-9D);
        assertEquals(0.06D, signal.regionIndex(), 1E-9D);
        assertEquals(List.of(id("theme.night"), id("theme.plants"), id("theme.water")), signal.themes());
        assertEquals(FacilityMetricField.localValue(FacilityMetric.SCENERY, OVERWORLD, ANCHOR), signal.localValue(),
            0.0D);
        assertEquals(FacilityMetricField.regionValue(FacilityMetric.SCENERY, OVERWORLD), signal.regionIndex(), 0.0D);
        assertEquals(before, FacilityMetricField.sources(FacilityMetric.SCENERY));

        SceneryQualitySignal region = SceneryQualitySignal.region(OVERWORLD);
        assertEquals(0.0D, region.localValue(), 0.0D);
        assertEquals(0.06D, region.regionIndex(), 1E-9D);
        assertEquals(signal.themes(), region.themes());
        assertEquals(0.0D, SceneryQualitySignal.region(Level.NETHER).regionIndex(), 0.0D);
        assertEquals(before, FacilityMetricField.sources(FacilityMetric.SCENERY));
    }

    @Test
    public void qualitySignalRejectsOutOfRangeValuesAndHasNoSaveOrSettlementSurface() {
        assertThrows(IllegalArgumentException.class,
            () -> new SceneryQualitySignal.Snapshot(OVERWORLD, 1.5D, 0.0D, List.of()));
        assertThrows(IllegalArgumentException.class,
            () -> new SceneryQualitySignal.Snapshot(OVERWORLD, 0.0D, -0.1D, List.of()));
        assertThrows(NullPointerException.class,
            () -> new SceneryQualitySignal.Snapshot(OVERWORLD, 0.0D, 0.0D, null));

        List<ResourceLocation> themes = new java.util.ArrayList<>(List.of(id("theme.water")));
        SceneryQualitySignal.Snapshot snapshot = new SceneryQualitySignal.Snapshot(OVERWORLD, 0.1D, 0.2D, themes);
        themes.add(id("theme.added"));
        assertEquals(List.of(id("theme.water")), snapshot.themes());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.themes().add(id("theme.mutated")));

        for (Class<?> type : List.of(SceneryQualitySignal.class, SceneryQualitySignal.Snapshot.class)) {
            for (Method method : type.getDeclaredMethods()) {
                String name = method.getName().toLowerCase(java.util.Locale.ROOT);
                for (String forbidden : List.of("save", "load", "write", "codec", "apply", "settle", "output")) {
                    assertFalse(type.getSimpleName() + "." + method.getName() + " must stay read-only",
                        name.contains(forbidden));
                }
                assertFalse(type.getSimpleName() + "." + method.getName() + " must not expose NBT",
                    method.getReturnType().getSimpleName().equals("CompoundTag"));
            }
        }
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
