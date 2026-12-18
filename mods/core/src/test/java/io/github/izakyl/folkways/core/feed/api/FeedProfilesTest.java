package io.github.izakyl.folkways.core.feed.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public final class FeedProfilesTest {

    private static final ResourceLocation COW = ResourceLocation.withDefaultNamespace("cow");
    private static final ResourceLocation PIG = ResourceLocation.withDefaultNamespace("pig");
    private static final ResourceLocation SHEEP = ResourceLocation.withDefaultNamespace("sheep");

    @BeforeClass
    public static void bootstrap() {
        FeedTestSupport.bootstrap();
    }

    @AfterClass
    public static void reset() {
        FeedProfiles.reload(FeedTestSupport.manager(Map.of()));
    }

    private static DietProfile parseDiet(String json) {
        return FeedProfiles.parseDiet(ResourceLocation.fromNamespaceAndPath("folkways_test", "cow"),
            FeedTestSupport.json(json));
    }

    private static FeedConfig parseConfig(String json) {
        return FeedProfiles.parseConfig("folkways_test:config.json", FeedTestSupport.json(json));
    }

    private static void rejectsDiet(String json) {
        assertThrows("should reject " + json, IllegalArgumentException.class, () -> parseDiet(json));
    }

    private static void rejectsConfig(String json) {
        assertThrows("should reject " + json, IllegalArgumentException.class, () -> parseConfig(json));
    }

    @Test
    public void parsesDataDrivenDietProfiles() {
        DietProfile cow = parseDiet("""
            {"schema_version": 1, "animal": "minecraft:cow",
             "feeds": ["minecraft:wheat", "#folkways_vanilla:animal_feed/grain"], "daily_demand": 4.5}
            """);
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_test", "cow"), cow.id());
        assertEquals(Optional.of(COW), cow.animal());
        assertFalse(cow.fallback());
        assertEquals(4.5D, cow.dailyDemand(), 1.0E-9D);
        assertEquals(2, cow.feeds().size());
        assertEquals("minecraft:wheat", cow.primaryFeed().orElseThrow().describe());
        assertTrue(cow.accepts(new ItemStack(Items.WHEAT)));
        assertFalse(cow.accepts(new ItemStack(Items.CARROT)));

        DietProfile fallback = FeedProfiles.parseDiet(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "default"), FeedTestSupport.json("""
                {"fallback": true, "feeds": ["#folkways_vanilla:animal_feed"], "daily_demand": 2.0}
                """));
        assertTrue(fallback.fallback());
        assertTrue(fallback.animal().isEmpty());
        assertEquals(2.0D, fallback.dailyDemand(), 1.0E-9D);
    }

    @Test
    public void rejectsInvalidDietProfiles() {
        rejectsDiet("{}");
        rejectsDiet("{\"schema_version\": 2, \"animal\": \"minecraft:cow\", \"feeds\": [\"minecraft:wheat\"], \"daily_demand\": 1}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"feeds\": [\"minecraft:wheat\"], \"daily_demand\": 1, \"extra\": 1}");
        rejectsDiet("{\"fallback\": true, \"animal\": \"minecraft:cow\", \"feeds\": [\"minecraft:wheat\"], \"daily_demand\": 1}");
        rejectsDiet("{\"feeds\": [\"minecraft:wheat\"], \"daily_demand\": 1}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"daily_demand\": 1}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"feeds\": [], \"daily_demand\": 1}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"feeds\": [\"\"], \"daily_demand\": 1}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"feeds\": [\"#\"], \"daily_demand\": 1}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"feeds\": [\"minecraft:wheat\"], \"daily_demand\": 0}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"feeds\": [\"minecraft:wheat\"], \"daily_demand\": -1}");
        rejectsDiet("{\"animal\": \"minecraft:cow\", \"feeds\": [\"minecraft:wheat\"], \"daily_demand\": \"4\"}");
    }

    @Test
    public void parsesAndValidatesTheDeliveryConfig() {
        FeedConfig config = parseConfig("""
            {"schema_version": 1, "shortage_output_floor": 0.4,
             "delivery_coefficients": [
               {"min_grazing_cells_per_head": 0.0, "coefficient": 1.0},
               {"min_grazing_cells_per_head": 3.0, "coefficient": 0.6}
             ]}
            """);
        assertEquals(0.4D, config.shortageOutputFloor(), 1.0E-9D);
        assertEquals(1.0D, config.deliveryCoefficient(2.9D), 1.0E-9D);
        assertEquals(0.6D, config.deliveryCoefficient(3.0D), 1.0E-9D);

        rejectsConfig("{}");
        rejectsConfig("{\"shortage_output_floor\": 0.25}");
        rejectsConfig("{\"delivery_coefficients\": [], \"shortage_output_floor\": 0.25}");
        rejectsConfig("{\"delivery_coefficients\": [{\"min_grazing_cells_per_head\": 0, \"coefficient\": 1.0}], \"shortage_output_floor\": 0.25, \"extra\": 1}");
        rejectsConfig("{\"delivery_coefficients\": [{\"min_grazing_cells_per_head\": 0, \"coefficient\": 0.5}, {\"min_grazing_cells_per_head\": 2, \"coefficient\": 0.75}], \"shortage_output_floor\": 0.25}");
        rejectsConfig("{\"delivery_coefficients\": [{\"min_grazing_cells_per_head\": 1, \"coefficient\": 1.0}], \"shortage_output_floor\": 0.25}");
        rejectsConfig("{\"delivery_coefficients\": [{\"min_grazing_cells_per_head\": 0, \"coefficient\": 1.0}], \"shortage_output_floor\": 1.5}");
    }

    @Test
    public void reloadsProfilesAndConfigFromDataPacks() {
        Map<String, String> first = Map.of(
            "folkways_test:folkways/feed/config.json", """
                {"schema_version": 1, "shortage_output_floor": 0.5,
                 "delivery_coefficients": [
                   {"min_grazing_cells_per_head": 0.0, "coefficient": 1.0},
                   {"min_grazing_cells_per_head": 5.0, "coefficient": 0.5}
                 ]}
                """,
            "folkways_test:folkways/feed/cow.json", """
                {"animal": "minecraft:cow", "feeds": ["minecraft:wheat"], "daily_demand": 6.5}
                """,
            "folkways_test:folkways/feed/pig.json", """
                {"animal": "minecraft:pig", "feeds": ["minecraft:carrot"], "daily_demand": 2.0}
                """,
            "folkways_test:folkways/feed/default.json", """
                {"fallback": true, "feeds": ["minecraft:wheat"], "daily_demand": 1.5}
                """,
            "folkways_test:folkways/feed/bad.json", """
                {"animal": "minecraft:sheep", "daily_demand": 3.0}
                """);
        FeedProfiles.reload(FeedTestSupport.manager(first));
        assertEquals(0.5D, FeedProfiles.config().shortageOutputFloor(), 1.0E-9D);
        assertEquals(0.5D, FeedProfiles.config().deliveryCoefficient(10, 2), 1.0E-9D);
        assertEquals(6.5D, FeedProfiles.dietFor(COW).orElseThrow().dailyDemand(), 1.0E-9D);
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_test", "cow"),
            FeedProfiles.profile(ResourceLocation.fromNamespaceAndPath("folkways_test", "cow")).orElseThrow().id());
        assertEquals(2.0D, FeedProfiles.dietFor(PIG).orElseThrow().dailyDemand(), 1.0E-9D);
        assertTrue(FeedProfiles.profile(ResourceLocation.fromNamespaceAndPath("folkways_test", "bad")).isEmpty());
        assertTrue(FeedProfiles.dietFor(SHEEP).isPresent());
        assertTrue(FeedProfiles.dietFor(SHEEP).orElseThrow().fallback());
        assertEquals(1.5D, FeedProfiles.dietFor(SHEEP).orElseThrow().dailyDemand(), 1.0E-9D);
        assertTrue(FeedProfiles.fallback().isPresent());
        assertEquals(1, FeedProfiles.diagnostics().size());
        assertEquals("invalid_feed", FeedProfiles.diagnostics().getFirst().code());
        assertTrue(FeedProfiles.diagnostics().getFirst().source().endsWith("bad.json"));

        Map<String, String> second = Map.of(
            "folkways_test:folkways/feed/config.json", """
                {"delivery_coefficients": [{"min_grazing_cells_per_head": 0.0, "coefficient": 1.0}],
                 "shortage_output_floor": 0.1}
                """,
            "folkways_test:folkways/feed/cow.json", """
                {"animal": "minecraft:cow", "feeds": ["minecraft:hay_block"], "daily_demand": 9.0}
                """);
        FeedProfiles.reload(FeedTestSupport.manager(second));
        assertEquals(0.1D, FeedProfiles.config().shortageOutputFloor(), 1.0E-9D);
        assertEquals(9.0D, FeedProfiles.dietFor(COW).orElseThrow().dailyDemand(), 1.0E-9D);
        assertTrue(FeedProfiles.dietFor(PIG).isEmpty());
        assertTrue(FeedProfiles.fallback().isEmpty());
        assertTrue(FeedProfiles.diagnostics().isEmpty());
    }

    @Test
    public void missingConfigFallsBackToDefaults() {
        FeedProfiles.reload(FeedTestSupport.manager(Map.of(
            "folkways_test:folkways/feed/cow.json",
            "{\"animal\": \"minecraft:cow\", \"feeds\": [\"minecraft:wheat\"], \"daily_demand\": 4.0}")));
        assertEquals(FeedConfig.DEFAULT, FeedProfiles.config());
        assertTrue(FeedProfiles.dietFor(COW).isPresent());
    }

    @Test
    public void dietProfileValidatesItsOwnArguments() {
        assertThrows(IllegalArgumentException.class, () -> new DietProfile(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "bad"), Optional.of(COW), false, List.of(), 1.0D));
        assertThrows(IllegalArgumentException.class, () -> new DietProfile(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "bad"), Optional.of(COW), false,
            List.of(FeedSelector.parse("minecraft:wheat")), 0.0D));
        assertThrows(IllegalArgumentException.class, () -> new DietProfile(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "bad"), Optional.of(COW), true,
            List.of(FeedSelector.parse("minecraft:wheat")), 1.0D));
    }
}
