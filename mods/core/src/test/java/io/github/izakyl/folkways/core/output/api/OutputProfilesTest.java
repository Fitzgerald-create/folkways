package io.github.izakyl.folkways.core.output.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

public final class OutputProfilesTest {

    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest");

    @BeforeClass
    public static void bootstrap() {
        OutputTestSupport.bootstrap();
    }

    private static OutputProfile parse(String json) {
        return OutputProfiles.parse(ID, OutputTestSupport.json(json));
    }

    private static void rejects(String json) {
        assertThrows("should reject " + json, IllegalArgumentException.class, () -> parse(json));
    }

    @Test
    public void parsesAFullProfile() {
        OutputProfile profile = parse("""
            {
              "rolls": 3,
              "high_tier_chance": 0.25,
              "entries": [
                {"item": "minecraft:wheat", "weight": 4, "count": {"min": 2, "max": 5}},
                {"item": "minecraft:carrot", "count": 2},
                {"item": "minecraft:golden_apple", "weight": 1, "high_tier": true}
              ]
            }
            """);
        assertEquals(ID, profile.id());
        assertEquals(3, profile.rolls());
        assertEquals(0.25D, profile.highTierChance(), 0.0D);
        assertEquals(3, profile.entries().size());
        OutputProfile.Entry wheat = profile.entries().get(0);
        assertEquals(Items.WHEAT, wheat.item());
        assertEquals(4, wheat.weight());
        assertEquals(2, wheat.minCount());
        assertEquals(5, wheat.maxCount());
        assertFalse(wheat.highTier());
        OutputProfile.Entry carrot = profile.entries().get(1);
        assertEquals(Items.CARROT, carrot.item());
        assertEquals(1, carrot.weight());
        assertEquals(2, carrot.minCount());
        assertEquals(2, carrot.maxCount());
        assertFalse(carrot.highTier());
        OutputProfile.Entry golden = profile.entries().get(2);
        assertEquals(Items.GOLDEN_APPLE, golden.item());
        assertEquals(1, golden.minCount());
        assertEquals(1, golden.maxCount());
        assertTrue(golden.highTier());
    }

    @Test
    public void acceptsSchemaVersionOneOnly() {
        OutputProfile profile = parse("""
            {"schema_version": 1, "entries": [{"item": "minecraft:wheat"}]}
            """);
        assertEquals(1, profile.rolls());
        rejects("{\"schema_version\": 2, \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"schema_version\": \"1\", \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
    }

    @Test
    public void appliesDefaultsWhenOptionalFieldsAreAbsent() {
        OutputProfile profile = parse("{\"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        assertEquals(1, profile.rolls());
        assertEquals(0.0D, profile.highTierChance(), 0.0D);
        OutputProfile.Entry entry = profile.entries().get(0);
        assertEquals(1, entry.weight());
        assertEquals(1, entry.minCount());
        assertEquals(1, entry.maxCount());
        assertFalse(entry.highTier());
    }

    @Test
    public void rejectsInvalidProfiles() {
        rejects("{}");
        rejects("{\"entries\": []}");
        rejects("{\"entries\": {}}");
        rejects("{\"entries\": [1]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\"}], \"extra\": 1}");
        rejects("{\"rolls\": 0, \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"rolls\": 65, \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"rolls\": 1.5, \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"rolls\": true, \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"high_tier_chance\": -0.1, \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"high_tier_chance\": 1.1, \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"high_tier_chance\": \"0.2\", \"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        rejects("{\"entries\": [{\"weight\": 1}]}");
        rejects("{\"entries\": [{\"item\": \"not a valid id!\"}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:not_an_item\"}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:air\"}]}");
        rejects("{\"entries\": [{\"item\": 5}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"weight\": 0}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"weight\": 1.5}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"weight\": \"2\"}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"high_tier\": \"yes\"}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"bogus\": 1}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": -1}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": 65537}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": 1.5}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": true}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": {\"min\": 3, \"max\": 2}}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": {\"min\": 1}}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": {\"min\": 1, \"max\": 2, \"x\": 1}}]}");
        rejects("{\"entries\": [{\"item\": \"minecraft:wheat\", \"count\": [1, 2]}]}");
    }

    @Test
    public void mapsResourceFilesToProfileIds() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest"),
            OutputProfiles.idOf(ResourceLocation.fromNamespaceAndPath("folkways_test",
                "folkways/output/harvest.json")));
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_test", "nested/harvest"),
            OutputProfiles.idOf(ResourceLocation.fromNamespaceAndPath("folkways_test",
                "folkways/output/nested/harvest.json")));
        assertThrows(IllegalArgumentException.class,
            () -> OutputProfiles.idOf(ResourceLocation.parse("folkways_test:other/harvest.json")));
        assertThrows(IllegalArgumentException.class,
            () -> OutputProfiles.idOf(ResourceLocation.parse("folkways_test:folkways/output/harvest.txt")));
        assertThrows(IllegalArgumentException.class,
            () -> OutputProfiles.idOf(ResourceLocation.parse("folkways_test:folkways/output/.json")));
    }

    @Test
    public void reloadLoadsReplacesAndSkipsInvalidFiles() {
        Map<String, String> first = new LinkedHashMap<>();
        first.put("folkways_test:folkways/output/harvest.json", """
            {"rolls": 2, "entries": [{"item": "minecraft:wheat", "count": {"min": 1, "max": 2}}]}
            """);
        first.put("folkways_test:folkways/output/other.json",
            "{\"entries\": [{\"item\": \"minecraft:carrot\"}]}");
        first.put("folkways_test:folkways/output/broken.json",
            "{\"entries\": []}");
        first.put("folkways_test:folkways/output/unreadable.json", "{");
        first.put("folkways_test:folkways/output/ignored.txt",
            "{\"entries\": [{\"item\": \"minecraft:wheat\"}]}");
        OutputProfiles.reload(OutputTestSupport.manager(first));
        assertEquals(2, OutputProfiles.all().size());
        assertEquals(2, OutputProfiles.diagnostics().size());
        assertTrue(OutputProfiles.diagnostics().stream().anyMatch(item ->
            item.source().endsWith("broken.json") && item.code().equals("invalid_profile")));
        assertTrue(OutputProfiles.diagnostics().stream().anyMatch(item ->
            item.source().endsWith("unreadable.json") && item.code().equals("invalid_profile")));
        assertTrue(OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest")).isPresent());
        assertEquals(2, OutputProfiles.required(ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest"))
            .rolls());
        assertTrue(OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "other")).isPresent());
        assertTrue(OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "broken")).isEmpty());
        assertTrue(OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "unreadable")).isEmpty());
        assertThrows(IllegalArgumentException.class,
            () -> OutputProfiles.required(ResourceLocation.fromNamespaceAndPath("folkways_test", "missing")));

        Map<String, String> second = new LinkedHashMap<>();
        second.put("folkways_test:folkways/output/harvest.json", """
            {"rolls": 5, "high_tier_chance": 0.5,
             "entries": [{"item": "minecraft:golden_apple", "high_tier": true}]}
            """);
        OutputProfiles.reload(OutputTestSupport.manager(second));
        assertEquals(1, OutputProfiles.all().size());
        assertTrue(OutputProfiles.diagnostics().isEmpty());
        OutputProfile harvest = OutputProfiles.required(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest"));
        assertEquals(5, harvest.rolls());
        assertEquals(0.5D, harvest.highTierChance(), 0.0D);
        assertEquals(Items.GOLDEN_APPLE, harvest.entries().get(0).item());
        assertTrue(OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "other")).isEmpty());

        OutputProfiles.reload(OutputTestSupport.manager(Map.of()));
        assertTrue(OutputProfiles.all().isEmpty());
        assertTrue(OutputProfiles.diagnostics().isEmpty());
        assertTrue(OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest")).isEmpty());
        assertFalse(OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest"))
            .isPresent());
        assertEquals(Optional.empty(), OutputProfiles.of(ResourceLocation.fromNamespaceAndPath("folkways_test",
            "harvest")));
    }
}
