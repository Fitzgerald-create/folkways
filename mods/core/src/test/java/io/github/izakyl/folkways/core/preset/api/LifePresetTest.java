package io.github.izakyl.folkways.core.preset.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import org.junit.After;
import org.junit.Test;

public final class LifePresetTest {

    @After
    public void backToTheShippedTier() {
        LifePreset.select(LifePreset.DEFAULT);
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    public void aGameThatNeverChoseOneRunsOnLife() {
        assertEquals(LifePreset.LIFE, LifePreset.DEFAULT);
        assertEquals(LifePreset.LIFE, LifePreset.current());
    }

    @Test
    public void quietTakesEveryFieldTheTierDecidesBackToZero() {
        LifePreset.select(LifePreset.QUIET);
        assertEquals(0.0D, StreetCrowdSettings.defaults().baseDensity(), 0.0D);
        assertEquals(0.0D, StreetCrowdSettings.defaults().sceneryWeight(), 0.0D);
        assertEquals(0.0D, FacilityMetricSettings.defaults().localRadius(), 0.0D);
        assertFalse(LifePreset.current().sceneryMood().enabled());
        assertEquals(0.0D, LifePreset.current().sceneryMood().strength(), 0.0D);
        assertFalse(LifePreset.current().leisureMood().enabled());
        assertEquals(0.0D, LifePreset.current().leisureMood().strength(), 0.0D);
    }

    @Test
    public void lifeIsLowAndBustlingCarriesMore() {
        LifePreset.select(LifePreset.LIFE);
        double life = StreetCrowdSettings.defaults().baseDensity();
        double lifeWeight = StreetCrowdSettings.defaults().sceneryWeight();
        assertTrue("the life tier stays under the density one walker needs: " + life,
            life > 0.0D && life < 0.5D);
        assertEquals(100.0D, lifeWeight, 0.0D);
        assertEquals(16.0D, FacilityMetricSettings.defaults().localRadius(), 0.0D);
        assertTrue(LifePreset.current().sceneryMood().enabled()
            && LifePreset.current().sceneryMood().strength() > 0.0D);
        assertTrue(LifePreset.current().leisureMood().enabled()
            && LifePreset.current().leisureMood().strength() > 0.0D);
        assertTrue("leisure stays the milder of the two", LifePreset.current().leisureMood().strength()
            < LifePreset.current().sceneryMood().strength());

        LifePreset.select(LifePreset.BUSTLING);
        assertTrue("bustling carries more walkers", StreetCrowdSettings.defaults().baseDensity() > life);
        assertEquals(100.0D, StreetCrowdSettings.defaults().sceneryWeight(), 0.0D);
        assertEquals(16.0D, FacilityMetricSettings.defaults().localRadius(), 0.0D);
    }

    @Test
    public void aFieldAConfigFileNamesAlwaysWinsOverTheTier() {
        LifePreset.select(LifePreset.QUIET);
        StreetCrowdSettings crowd = StreetCrowdSettings.parse("test", json("{\"base_density\": 0.8}"));
        assertEquals(0.8D, crowd.baseDensity(), 0.0D);
        assertEquals("the field the file leaves out follows the tier", 0.0D, crowd.sceneryWeight(), 0.0D);
        FacilityMetricSettings metric = FacilityMetricSettings.parse("test", json("{\"local_radius\": 4.0}"));
        assertEquals(4.0D, metric.localRadius(), 0.0D);

        LifePreset.select(LifePreset.BUSTLING);
        assertEquals(0.8D, StreetCrowdSettings.parse("test", json("{\"base_density\": 0.8}")).baseDensity(), 0.0D);
        assertEquals(4.0D, FacilityMetricSettings.parse("test", json("{\"local_radius\": 4.0}")).localRadius(),
            0.0D);
    }

    @Test
    public void goingBackToQuietLeavesNothingOfTheOtherTiersBehind() {
        StreetCrowdSettings before = StreetCrowdSettings.defaults();
        FacilityMetricSettings radiusBefore = FacilityMetricSettings.defaults();
        LifePreset.select(LifePreset.BUSTLING);
        assertFalse(StreetCrowdSettings.defaults().equals(before));
        LifePreset.select(LifePreset.QUIET);
        StreetCrowdSettings quiet = StreetCrowdSettings.defaults();
        assertEquals(0.0D, quiet.baseDensity(), 0.0D);
        assertEquals(0.0D, quiet.sceneryWeight(), 0.0D);
        assertEquals(0.0D, FacilityMetricSettings.defaults().localRadius(), 0.0D);
        LifePreset.select(LifePreset.LIFE);
        assertEquals(before, StreetCrowdSettings.defaults());
        assertEquals(radiusBefore, FacilityMetricSettings.defaults());
    }

    @Test
    public void everyTierHasItsOwnIdAndIsFoundByIt() {
        for (LifePreset preset : LifePreset.values()) {
            assertEquals(preset, LifePreset.of(preset.id()).orElseThrow());
            assertTrue(preset.translationKey().startsWith("folkways.settings.life_preset."));
        }
        assertTrue(LifePreset.of(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("other", "life"))
            .isEmpty());
    }
}
