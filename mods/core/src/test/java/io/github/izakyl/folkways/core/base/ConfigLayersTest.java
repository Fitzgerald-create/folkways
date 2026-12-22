package io.github.izakyl.folkways.core.base;

import static org.junit.Assert.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

public final class ConfigLayersTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    public void aLaterFileWinsOnlyWhereItNamesAKey() {
        JsonObject layered = ConfigLayers.over(json("{\"a\": 1, \"b\": 2}"), json("{\"b\": 3}"));
        assertEquals(1, layered.get("a").getAsInt());
        assertEquals(3, layered.get("b").getAsInt());
    }

    @Test
    public void objectsLayerDownToTheirLeaves() {
        JsonObject layered = ConfigLayers.over(json("{\"ceilings\": {\"leisure\": 10.0, \"scenery\": 50.0}}"),
            json("{\"ceilings\": {\"scenery\": 25.0}}"));
        assertEquals(10.0D, layered.getAsJsonObject("ceilings").get("leisure").getAsDouble(), 0.0D);
        assertEquals(25.0D, layered.getAsJsonObject("ceilings").get("scenery").getAsDouble(), 0.0D);
    }

    @Test
    public void anArrayIsReplacedWhole() {
        JsonObject layered = ConfigLayers.over(json("{\"tiers\": [1, 2, 3], \"nested\": {\"list\": [1, 2]}}"),
            json("{\"tiers\": [9], \"nested\": {\"list\": [7]}}"));
        assertEquals(1, layered.getAsJsonArray("tiers").size());
        assertEquals(9, layered.getAsJsonArray("tiers").get(0).getAsInt());
        assertEquals(1, layered.getAsJsonObject("nested").getAsJsonArray("list").size());
        assertEquals(7, layered.getAsJsonObject("nested").getAsJsonArray("list").get(0).getAsInt());
    }

    @Test
    public void anObjectNeverMergesIntoAValueOfAnotherKind() {
        JsonObject layered = ConfigLayers.over(json("{\"a\": 1}"), json("{\"a\": {\"b\": 2}}"));
        assertEquals(2, layered.getAsJsonObject("a").get("b").getAsInt());
    }

    @Test
    public void neitherArgumentIsChanged() {
        JsonObject base = json("{\"a\": 1, \"ceilings\": {\"leisure\": 10.0}}");
        JsonObject layer = json("{\"b\": 2, \"ceilings\": {\"scenery\": 25.0}}");
        JsonObject layered = ConfigLayers.over(base, layer);
        assertEquals(2, base.size());
        assertEquals(1, base.getAsJsonObject("ceilings").size());
        assertEquals(2, layer.size());
        assertEquals(1, layer.getAsJsonObject("ceilings").size());
        assertEquals(3, layered.size());
        assertEquals(2, layered.getAsJsonObject("ceilings").size());
    }
}
