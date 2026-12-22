package io.github.izakyl.folkways.core.parcel.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.facility.api.control.Value;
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
import org.junit.Test;

public final class SubareaKindConfigsTest {

    private static final ResourceLocation FULL_ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "full");

    private static final String FULL = """
        {
          "schema_version": 1,
          "parent_facility": "folkways_test:parent",
          "parent_category": "folkways_core:production",
          "label": "folkways.subarea.test.full",
          "icon": "minecraft:carrot",
          "role": "folkways_core:crop_plot",
          "settings": {"speed": 2.5, "enabled": true, "mode": "fast"},
          "area_rule": {"min_cells": 4, "max_cells": 95, "auto_split": true},
          "rectangle_only": true,
          "build": {
            "structure": "folkways_test:frame",
            "parameters": {"height": "5"}
          },
          "current_style": {
            "profile": "folkways_test:farm",
            "metrics": ["canopy_ratio", "crop_cells"],
            "style": "greenhouse"
          }
        }
        """;

    private static final String MINIMAL = """
        {
          "parent_facility": "folkways_test:facility",
          "label": "folkways.subarea.test.minimal"
        }
        """;

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static List<ResourceLocation> ids(List<SubareaKindConfig> states) {
        return states.stream().map(SubareaKindConfig::id).toList();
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
    public void parsesAFullState() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/subarea_kind/full.json", FULL);
        SubareaKindConfigs.reload(manager(files));

        assertTrue("a valid file reports no diagnostics", SubareaKindConfigs.diagnostics().isEmpty());
        assertEquals(1, SubareaKindConfigs.all().size());
        SubareaKindConfig config = SubareaKindConfigs.of(FULL_ID).orElseThrow();
        assertEquals(FULL_ID, config.id());
        assertEquals(Optional.of(id("folkways_test", "parent")), config.parentFacility());
        assertEquals(Optional.of(id("folkways_core", "production")), config.parentCategory());
        assertEquals("folkways.subarea.test.full", config.label());
        assertEquals(Optional.of(ResourceLocation.withDefaultNamespace("carrot")), config.icon());
        assertEquals(Optional.of(ParcelRoles.CROP_PLOT), config.role());
        assertEquals(3, config.settings().size());
        assertEquals(new Value.Bool(true), config.settings().get("enabled"));
        assertEquals(new Value.Real(2.5D), config.settings().get("speed"));
        assertEquals(new Value.Text("fast"), config.settings().get("mode"));
        assertEquals(new SubareaKindConfig.AreaRule(4, 95, true), config.areaRule());
        assertTrue("rectangle_only is read from the data pack", config.rectangleOnly());
        SubareaKindConfig.Build build = config.build().orElseThrow();
        assertEquals(id("folkways_test", "frame"), build.structure());
        assertEquals(Map.of("height", "5"), build.parameters());
        SubareaKindConfig.CurrentStyle style = config.currentStyle();
        assertEquals(Optional.of(id("folkways_test", "farm")), style.profile());
        assertEquals(List.of("canopy_ratio", "crop_cells"), style.metrics());
        assertEquals(Optional.of("greenhouse"), style.style());
    }

    @Test
    public void appliesDefaultsWhenOptionalFieldsAreAbsent() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/subarea_kind/minimal.json", MINIMAL);
        SubareaKindConfigs.reload(manager(files));

        assertTrue(SubareaKindConfigs.diagnostics().isEmpty());
        SubareaKindConfig config = SubareaKindConfigs.of(id("folkways_test", "minimal")).orElseThrow();
        assertEquals(Optional.of(id("folkways_test", "facility")), config.parentFacility());
        assertTrue(config.parentCategory().isEmpty());
        assertEquals("folkways.subarea.test.minimal", config.label());
        assertTrue(config.icon().isEmpty());
        assertTrue(config.role().isEmpty());
        assertTrue(config.settings().isEmpty());
        assertEquals(SubareaKindConfig.AreaRule.ANY, config.areaRule());
        assertFalse("a state without rectangle_only takes any shape", config.rectangleOnly());
        assertTrue(config.build().isEmpty());
        assertEquals(SubareaKindConfig.CurrentStyle.NONE, config.currentStyle());
        assertTrue(config.currentStyle().style().isEmpty());
    }

    @Test
    public void invalidFilesAreLeftOutAndReportedWhileOthersLoad() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/subarea_kind/good.json", MINIMAL);
        files.put("folkways_test:folkways/subarea_kind/unknown_key.json", """
            {"parent_facility": "folkways_test:facility", "label": "folkways.subarea.test.bad",
             "unexpected": true}
            """);
        files.put("folkways_test:folkways/subarea_kind/missing_label.json", """
            {"parent_facility": "folkways_test:facility"}
            """);
        files.put("folkways_test:folkways/subarea_kind/no_parent.json", """
            {"label": "folkways.subarea.test.orphan"}
            """);
        SubareaKindConfigs.reload(manager(files));

        assertEquals(1, SubareaKindConfigs.all().size());
        assertTrue(SubareaKindConfigs.of(id("folkways_test", "good")).isPresent());
        assertTrue(SubareaKindConfigs.of(id("folkways_test", "unknown_key")).isEmpty());
        assertTrue(SubareaKindConfigs.of(id("folkways_test", "missing_label")).isEmpty());
        assertTrue(SubareaKindConfigs.of(id("folkways_test", "no_parent")).isEmpty());

        List<SubareaKindConfigs.Diagnostic> diagnostics = SubareaKindConfigs.diagnostics();
        assertEquals(3, diagnostics.size());
        assertTrue("every rejected file is an invalid_state diagnostic",
            diagnostics.stream().allMatch(item -> item.code().equals("invalid_state")));
        assertTrue(diagnostics.stream().anyMatch(item -> item.message().contains("unknown key 'unexpected'")));
        assertTrue(diagnostics.stream().anyMatch(item -> item.message().contains("'label'")));
        assertTrue(diagnostics.stream().anyMatch(item -> item.message().contains("names neither")));
        assertTrue(diagnostics.stream().anyMatch(item -> item.source().endsWith("unknown_key.json")));
    }

    @Test
    public void currentStyleRejectsABlankOrNonStringExpectedStyle() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/subarea_kind/blank_style.json", """
            {"parent_facility": "folkways_test:facility", "label": "folkways.subarea.test.blank",
             "current_style": {"profile": "folkways_test:farm", "style": "  "}}
            """);
        files.put("folkways_test:folkways/subarea_kind/number_style.json", """
            {"parent_facility": "folkways_test:facility", "label": "folkways.subarea.test.number",
             "current_style": {"profile": "folkways_test:farm", "style": 5}}
            """);
        SubareaKindConfigs.reload(manager(files));

        assertTrue(SubareaKindConfigs.all().isEmpty());
        List<SubareaKindConfigs.Diagnostic> diagnostics = SubareaKindConfigs.diagnostics();
        assertEquals(2, diagnostics.size());
        assertTrue(diagnostics.stream().allMatch(item -> item.code().equals("invalid_state")));
        assertTrue(diagnostics.stream().anyMatch(item -> item.message().contains("style is blank")));
        assertTrue(diagnostics.stream().anyMatch(item -> item.message().contains("style is not a string")));
    }

    @Test
    public void candidatesPreferTheFacilityThenFallBackToTheCategory() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("folkways_test:folkways/subarea_kind/own_b.json", """
            {"parent_facility": "folkways_test:facility", "label": "folkways.subarea.test.own_b"}
            """);
        files.put("folkways_test:folkways/subarea_kind/own_a.json", """
            {"parent_facility": "folkways_test:facility", "label": "folkways.subarea.test.own_a"}
            """);
        files.put("folkways_test:folkways/subarea_kind/cat_b.json", """
            {"parent_category": "folkways_test:category", "label": "folkways.subarea.test.cat_b"}
            """);
        files.put("folkways_test:folkways/subarea_kind/cat_a.json", """
            {"parent_category": "folkways_test:category", "label": "folkways.subarea.test.cat_a"}
            """);
        SubareaKindConfigs.reload(manager(files));

        ResourceLocation facility = id("folkways_test", "facility");
        ResourceLocation category = id("folkways_test", "category");
        List<ResourceLocation> own = List.of(id("folkways_test", "own_a"), id("folkways_test", "own_b"));
        List<ResourceLocation> inherited = List.of(id("folkways_test", "cat_a"), id("folkways_test", "cat_b"));

        assertEquals("a facility's own states win and are ordered by id",
            own, ids(SubareaKindConfigs.candidates(facility, category)));
        assertEquals("a facility with no states of its own inherits its category's",
            inherited, ids(SubareaKindConfigs.candidates(id("folkways_test", "other_facility"), category)));
        assertEquals("a facility with its own states does not merge its category's",
            own, ids(SubareaKindConfigs.candidates(facility, id("folkways_test", "other_category"))));
        assertTrue("a parent no file speaks of has no states",
            SubareaKindConfigs.candidates(id("folkways_test", "other_facility"),
                id("folkways_test", "other_category")).isEmpty());
        assertTrue("no farm states are hardcoded for an unrelated facility",
            SubareaKindConfigs.candidates(id("folkways_vanilla", "farm"),
                id("folkways_core", "production")).isEmpty());
    }

    @Test
    public void areaRuleBoundsAndUnboundedZero() {
        SubareaKindConfig.AreaRule unbounded = new SubareaKindConfig.AreaRule(0, 0, true);
        assertFalse(unbounded.bounded());
        assertTrue(unbounded.allows(0));
        assertTrue(unbounded.allows(100000));
        assertFalse(unbounded.needsSplit(100000));
        assertEquals(SubareaKindConfig.AreaRule.ANY, new SubareaKindConfig.AreaRule(0, 0, false));

        SubareaKindConfig.AreaRule garden = new SubareaKindConfig.AreaRule(0, 95, true);
        assertTrue(garden.bounded());
        assertTrue(garden.allows(95));
        assertFalse(garden.allows(96));
        assertFalse(garden.needsSplit(95));
        assertTrue(garden.needsSplit(96));

        SubareaKindConfig.AreaRule field = new SubareaKindConfig.AreaRule(96, 0, false);
        assertFalse(field.bounded());
        assertFalse(field.allows(95));
        assertTrue(field.allows(96));
        assertFalse(field.needsSplit(500));

        assertThrows(IllegalArgumentException.class, () -> new SubareaKindConfig.AreaRule(-1, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new SubareaKindConfig.AreaRule(0, -1, false));
    }
}
