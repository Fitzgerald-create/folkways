package io.github.izakyl.folkways.core.house.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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

public final class HouseGeneratorSettingsTest {

    @After
    public void reset() {
        HouseGeneratorSettings.reload(manager(Map.of()));
    }

    @Test
    public void defaultsAreTheConservativeBaselineCatalog() {
        HouseGeneratorSettings defaults = HouseGeneratorSettings.defaults();
        assertEquals("timber", defaults.style());
        assertEquals(HouseGeneratorSettings.SLOTS, List.copyOf(defaults.units().keySet()));
        for (String slot : HouseGeneratorSettings.SLOTS) {
            for (String unit : HouseGeneratorSettings.SUPPORTED_UNITS.get(slot)) {
                int expected = unit.equals(HouseGeneratorSettings.BASELINE_UNITS.get(slot)) ? 1 : 0;
                assertEquals(slot + "." + unit, expected, defaults.weight(slot, unit));
            }
        }
        assertEquals(1, defaults.weight("roof", "gable"));
        assertEquals(0, defaults.weight("roof", "hip"));
        assertEquals(0, defaults.weight("wing", "left"));
        assertEquals(0, defaults.weight("porch", "canopy"));
        assertEquals(0, defaults.weight("facade", "trimmed"));
        assertEquals(0, defaults.weight("detail", "chimney"));
        assertEquals(0, defaults.weight("missing", "gable"));
        assertEquals(HouseGeneratorSettings.defaults(), HouseGeneratorSettings.current());
        assertEquals(List.of("timber", "jp", "med", "hui", "nordic", "desert", "tropical"),
            HouseGeneratorSettings.styles());
        for (String style : HouseGeneratorSettings.styles()) {
            assertTrue(HouseGeneratorSettings.supportsStyle(style));
            HouseGeneratorSettings each = HouseGeneratorSettings.currentFor(style);
            assertEquals(style, each.style());
            assertEquals(1, each.weight("roof", "gable"));
            assertEquals(0, each.weight("roof", "hip"));
            assertEquals(1, each.weight("detail", "none"));
        }
        assertFalse(HouseGeneratorSettings.supportsStyle("byzantine"));
        assertThrows(IllegalArgumentException.class, () -> HouseGeneratorSettings.currentFor("byzantine"));
    }

    @Test
    public void parseReadsTheDataUnitsAndWeights() {
        HouseGeneratorSettings parsed = HouseGeneratorSettings.parse("test", json("""
            {
              "schema_version": 1,
              "style": "timber",
              "units": {
                "roof": [{"id": "gable", "weight": 2}, {"id": "hip", "weight": 3}],
                "wing": [{"id": "none", "weight": 1}, {"id": "left", "weight": 2}, {"id": "right", "weight": 1}],
                "porch": [{"id": "none", "weight": 1}, {"id": "canopy", "weight": 1}],
                "facade": [{"id": "plain", "weight": 1}, {"id": "trimmed", "weight": 4}],
                "detail": [{"id": "none", "weight": 1}, {"id": "chimney", "weight": 1}]
              }
            }
            """));
        assertEquals(2, parsed.weight("roof", "gable"));
        assertEquals(3, parsed.weight("roof", "hip"));
        assertEquals(0, parsed.weight("roof", "flat"));
        assertEquals(1, parsed.weight("wing", "none"));
        assertEquals(4, parsed.weight("facade", "trimmed"));
        assertEquals(1, parsed.weight("detail", "chimney"));
        assertEquals("timber", parsed.style());
    }

    @Test
    public void omittedFieldsKeepTheConservativeDefaults() {
        HouseGeneratorSettings parsed = HouseGeneratorSettings.parse("test", json("""
            {"schema_version": 1, "units": {"roof": [{"id": "hip", "weight": 1}]}}
            """));
        assertEquals(0, parsed.weight("roof", "gable"));
        assertEquals(1, parsed.weight("roof", "hip"));
        assertEquals(1, parsed.weight("wing", "none"));
        assertEquals(1, parsed.weight("detail", "none"));
        assertEquals(0, parsed.weight("detail", "chimney"));
        HouseGeneratorSettings empty = HouseGeneratorSettings.parse("test", json("{\"schema_version\": 1}"));
        assertEquals(HouseGeneratorSettings.defaults(), empty);
    }

    @Test
    public void parseRejectsUnknownOrUnsafeValues() {
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"wat\": 1}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"schema_version\": 2}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"style\": \"byzantine\"}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"styles\": {\"byzantine\": {}}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"styles\": []}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"styles\": {\"med\": 1}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"styles\": {\"med\": {\"roof\": 2}}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"styles\": {\"med\": {\"units\": {\"tower\": []}}}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json("{\"units\": {\"roof\": []}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"units\": {\"roof\": [{\"id\": \"gable\", \"weight\": 1}], \"tower\": []}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"units\": {\"roof\": [{\"id\": \"spire\", \"weight\": 1}]}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"units\": {\"roof\": [{\"id\": \"gable\", \"weight\": 1},"
                    + " {\"id\": \"gable\", \"weight\": 2}]}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"units\": {\"roof\": [{\"id\": \"gable\", \"weight\": -1}]}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"units\": {\"roof\": [{\"id\": \"gable\", \"weight\": 1.5}]}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"units\": {\"roof\": [{\"id\": \"gable\"}]}}")));
        assertThrows(IllegalArgumentException.class,
            () -> HouseGeneratorSettings.parse("test", json(
                "{\"units\": {\"roof\": [{\"id\": \"gable\", \"weight\": 1, \"x\": 2}]}}")));
    }

    @Test
    public void reloadReplacesSettingsAndFallsBackOnInvalidFiles() {
        HouseGeneratorSettings.reload(manager(Map.of("folkways_test:folkways/house_generator/config.json", """
            {
              "schema_version": 1,
              "units": {
                "roof": [{"id": "gable", "weight": 1}, {"id": "hip", "weight": 1}],
                "detail": [{"id": "none", "weight": 1}, {"id": "chimney", "weight": 1}]
              }
            }
            """)));
        assertTrue(HouseGeneratorSettings.diagnostics().isEmpty());
        assertEquals(1, HouseGeneratorSettings.current().weight("roof", "hip"));
        assertEquals(1, HouseGeneratorSettings.current().weight("detail", "chimney"));

        HouseGeneratorSettings.reload(manager(Map.of("folkways_test:folkways/house_generator/config.json",
            "{\"schema_version\": 1, \"unknown_key\": 1}")));
        assertEquals(1, HouseGeneratorSettings.diagnostics().size());
        assertEquals("invalid_house_generator_config", HouseGeneratorSettings.diagnostics().get(0).code());
        assertEquals(HouseGeneratorSettings.defaults(), HouseGeneratorSettings.current());
    }

    @Test
    public void overridesFingerprintAndForcedSelection() {
        HouseGeneratorSettings defaults = HouseGeneratorSettings.defaults();
        HouseGeneratorSettings overridden = defaults.overridden(
            Map.of("roof", "hip", "wing", "bogus", "tower", "left"));
        assertEquals(0, overridden.weight("roof", "gable"));
        assertEquals(1, overridden.weight("roof", "hip"));
        assertEquals(0, overridden.weight("roof", "flat"));
        assertEquals(1, overridden.weight("wing", "none"));
        assertEquals(1, defaults.weight("roof", "gable"));
        assertEquals(0, defaults.weight("roof", "hip"));
        assertEquals(64, defaults.fingerprint().length());
        assertEquals(defaults.fingerprint(), HouseGeneratorSettings.defaults().fingerprint());
        assertNotEquals(defaults.fingerprint(), overridden.fingerprint());

        Map<String, String> full = Map.of("roof", "hip", "wing", "left", "porch", "canopy",
            "facade", "trimmed", "detail", "chimney");
        Optional<HouseGeneratorSettings> forced = HouseGeneratorSettings.forced("timber", full);
        assertTrue(forced.isPresent());
        assertEquals(1, forced.get().weight("roof", "hip"));
        assertEquals(0, forced.get().weight("roof", "gable"));
        assertEquals(1, forced.get().weight("wing", "left"));
        assertEquals(1, forced.get().weight("porch", "canopy"));
        assertEquals(1, forced.get().weight("facade", "trimmed"));
        assertEquals(1, forced.get().weight("detail", "chimney"));
        assertEquals(forced.get().fingerprint(), defaults.overridden(full).fingerprint());
        assertTrue(HouseGeneratorSettings.forced("med", full).isPresent());
        assertEquals("med", HouseGeneratorSettings.forced("med", full).get().style());
        assertFalse(HouseGeneratorSettings.forced("byzantine", full).isPresent());
        assertFalse(HouseGeneratorSettings.forced("timber", Map.of("roof", "hip")).isPresent());
        assertFalse(HouseGeneratorSettings.forced("timber", Map.of("roof", "spire", "wing", "left",
            "porch", "canopy", "facade", "trimmed", "detail", "chimney")).isPresent());

        HouseGeneratorSettings weighted = HouseGeneratorSettings.parse("test", json("""
            {"schema_version": 1, "units": {"roof": [{"id": "gable", "weight": 3},
                {"id": "hip", "weight": 2}]}}
            """));
        HouseGeneratorSettings pressed = weighted.overridden(Map.of("roof", "hip"));
        assertEquals(0, pressed.weight("roof", "gable"));
        assertEquals(1, pressed.weight("roof", "hip"));
        assertEquals(0, pressed.weight("roof", "flat"));
        assertNotEquals(weighted.fingerprint(), pressed.fingerprint());
    }

    @Test
    public void stylesWhitelistAndConfigAreExtensible() {
        HouseGeneratorSettings med = HouseGeneratorSettings.parse("test", json("{\"style\": \"med\"}"));
        assertEquals("med", med.style());
        assertEquals(1, med.weight("roof", "gable"));
        assertEquals(0, med.weight("roof", "hip"));

        HouseGeneratorSettings.reload(manager(Map.of("folkways_test:folkways/house_generator/config.json", """
            {
              "schema_version": 1,
              "style": "jp",
              "units": {"roof": [{"id": "hip", "weight": 3}]},
              "styles": {
                "med": {"units": {"roof": [{"id": "flat", "weight": 1}]}},
                "nordic": {}
              }
            }
            """)));
        assertTrue(HouseGeneratorSettings.diagnostics().isEmpty());
        assertEquals("jp", HouseGeneratorSettings.current().style());
        assertEquals(3, HouseGeneratorSettings.current().weight("roof", "hip"));
        assertEquals(0, HouseGeneratorSettings.current().weight("roof", "gable"));
        assertEquals("med", HouseGeneratorSettings.currentFor("med").style());
        assertEquals(1, HouseGeneratorSettings.currentFor("med").weight("roof", "flat"));
        assertEquals(0, HouseGeneratorSettings.currentFor("med").weight("roof", "hip"));
        assertEquals("nordic", HouseGeneratorSettings.currentFor("nordic").style());
        assertEquals(3, HouseGeneratorSettings.currentFor("nordic").weight("roof", "hip"));
        assertEquals("timber", HouseGeneratorSettings.currentFor("timber").style());
        assertEquals(3, HouseGeneratorSettings.currentFor("timber").weight("roof", "hip"));
        assertEquals(1, HouseGeneratorSettings.currentFor("timber").weight("detail", "none"));
        assertNotEquals(HouseGeneratorSettings.currentFor("med").fingerprint(),
            HouseGeneratorSettings.currentFor("timber").fingerprint());
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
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
