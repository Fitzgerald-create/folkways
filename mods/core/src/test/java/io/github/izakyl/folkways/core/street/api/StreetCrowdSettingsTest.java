package io.github.izakyl.folkways.core.street.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import com.google.gson.JsonParser;
import org.junit.Test;

public final class StreetCrowdSettingsTest {

    @Test
    public void defaultsAreTheShippedLifeTier() {
        StreetCrowdSettings settings = StreetCrowdSettings.defaults(LifePreset.LIFE);
        assertEquals(0.4D, settings.baseDensity(), 0.0D);
        assertEquals(0.0D, settings.minDensity(), 0.0D);
        assertEquals(1.0D, settings.maxDensity(), 0.0D);
        assertEquals(100.0D, settings.sceneryWeight(), 0.0D);
        assertEquals(0.0D, settings.footfallWeight(), 0.0D);
        assertEquals(16, settings.segmentLength());
        assertEquals(0.5D, settings.reducedRatio(), 0.0D);
        assertEquals(1, settings.scenerySamples());
        assertTrue(settings.footfallEnabled());
        assertEquals(0.0D, settings.footfallRadius(), 0.0D);
        assertEquals(1.0D, settings.footfallCap(), 0.0D);
        assertEquals(0.0D, settings.widthBonus(), 0.0D);
        assertTrue(settings.tierBonus().isEmpty());
        assertFalse(settings.environmentEnabled());
        assertEquals(1.0D, settings.dayRatio(), 0.0D);
        assertEquals(1.0D, settings.nightRatio(), 0.0D);
        assertEquals(1.0D, settings.rainRatio(), 0.0D);
        assertEquals(1.0D, settings.snowRatio(), 0.0D);
        assertEquals(256, settings.maxSegments());
        assertEquals(128, settings.maxWalkers());
        assertEquals(64.0D, settings.renderDistance(), 0.0D);
        assertEquals(1.0D, settings.densityFactor(1.0D, "road"), 0.0D);
        assertEquals(1.0D, settings.densityFactor(8.0D, "avenue"), 0.0D);
    }

    @Test
    public void parseAcceptsPartialFilesAndKeepsConservativeDefaults() {
        JsonObject json = JsonParser.parseString("""
            {"base_density": 0.8, "segment_length": 12, "tier_bonus": {"avenue": 0.25},
             "scenery_weight": 0.5, "footfall_weight": 0.25, "width_bonus": 0.1}
            """).getAsJsonObject();
        StreetCrowdSettings settings = StreetCrowdSettings.parse("test", json);
        assertEquals(0.8D, settings.baseDensity(), 0.0D);
        assertEquals(12, settings.segmentLength());
        assertEquals(0.25D, settings.tierBonus().get("avenue"), 0.0D);
        assertEquals(0.5D, settings.sceneryWeight(), 0.0D);
        assertEquals(0.25D, settings.footfallWeight(), 0.0D);
        assertEquals(0.1D, settings.widthBonus(), 0.0D);
        assertEquals(1.0D + 0.1D * 2.0D + 0.25D, settings.densityFactor(3.0D, "avenue"), 0.0D);
        assertEquals(1.0D + 0.1D * 2.0D, settings.densityFactor(3.0D, "road"), 0.0D);
        assertEquals(0.5D, settings.reducedRatio(), 0.0D);
        assertFalse(settings.environmentEnabled());
        assertEquals(256, settings.maxSegments());
        assertEquals(128, settings.maxWalkers());
        assertEquals(64.0D, settings.renderDistance(), 0.0D);
    }

    @Test
    public void parseEmptyObjectEqualsDefaults() {
        assertEquals(StreetCrowdSettings.defaults(), StreetCrowdSettings.parse("empty", new JsonObject()));
    }

    @Test
    public void parseRejectsUnknownKeysOutOfRangeValuesAndBadTypes() {
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("unknown", JsonParser.parseString("{\"seed\": 1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("short", JsonParser.parseString("{\"segment_length\": 7}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("long", JsonParser.parseString("{\"segment_length\": 17}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("ratio", JsonParser.parseString("{\"reduced_ratio\": 1.5}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("bounds", JsonParser.parseString("{\"min_density\": 0.8, \"max_density\": 0.5}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("fraction", JsonParser.parseString("{\"max_segments\": 2.5}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("type", JsonParser.parseString("{\"base_density\": true}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("schema", JsonParser.parseString("{\"schema_version\": 2}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("negative", JsonParser.parseString("{\"scenery_weight\": -1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("cap", JsonParser.parseString("{\"footfall_cap\": 0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> StreetCrowdSettings.parse("tier", JsonParser.parseString("{\"tier_bonus\": {\"\": 1}}").getAsJsonObject()));
    }

    @Test
    public void policyParsesTokensNullsAndNamespacedForms() {
        assertEquals(StreetCrowdPolicy.NORMAL, StreetCrowdPolicy.parse("normal").orElseThrow());
        assertEquals(StreetCrowdPolicy.REDUCED, StreetCrowdPolicy.parse(" REDUCED ").orElseThrow());
        assertEquals(StreetCrowdPolicy.NONE, StreetCrowdPolicy.parse("folkways_core:none").orElseThrow());
        assertTrue(StreetCrowdPolicy.parse(null).isEmpty());
        assertTrue(StreetCrowdPolicy.parse("unknown").isEmpty());
        assertEquals("normal", StreetCrowdPolicy.NORMAL.token());
        assertEquals("folkways.street.policy.none", StreetCrowdPolicy.NONE.translationKey());
    }
}
