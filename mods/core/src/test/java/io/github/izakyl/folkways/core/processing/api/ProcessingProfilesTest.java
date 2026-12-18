package io.github.izakyl.folkways.core.processing.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.BeforeClass;
import org.junit.Test;

public final class ProcessingProfilesTest {

    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "smelt");

    @BeforeClass
    public static void bootstrap() {
        LoadingModList.of(List.of(), List.of(), List.of(), new ArrayList<>(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void reloadLoadsSkipsAndClearsDiagnostics() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/processing/smelt.json", """
            {
              "schema_version": 1,
              "facility": "folkways_vanilla:mine",
              "work": "folkways_vanilla:smelting",
              "name": "folkways.processing.work.mine_smelting",
              "station_tag": "folkways_vanilla:building/mine/smelt_station",
              "stores_min": 1,
              "recipes": [
                {"id": "smelt_iron", "inputs": [{"item": "minecraft:raw_iron", "count": 1}],
                 "time_ticks": 100, "output": {"item": "minecraft:iron_ingot", "count": 1}}
              ]
            }
            """);
        files.put("folkways_test:folkways/processing/unsupported.json",
            "{\"schema_version\": 2, \"facility\": \"a:b\"}");
        files.put("folkways_test:folkways/processing/unreadable.json", "{");
        ProcessingProfiles.reload(manager(files));
        assertEquals(1, ProcessingProfiles.all().size());
        assertTrue(ProcessingProfiles.of(ID).isPresent());
        assertEquals(2, ProcessingProfiles.diagnostics().size());
        assertTrue(ProcessingProfiles.diagnostics().stream().allMatch(item ->
            item.code().equals("invalid_processing")));
        assertTrue(ProcessingProfiles.diagnostics().stream().anyMatch(item ->
            item.source().endsWith("unsupported.json")));

        ProcessingProfiles.reload(manager(Map.of()));
        assertTrue(ProcessingProfiles.all().isEmpty());
        assertTrue(ProcessingProfiles.diagnostics().isEmpty());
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
