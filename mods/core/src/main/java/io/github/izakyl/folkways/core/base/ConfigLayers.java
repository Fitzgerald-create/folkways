package io.github.izakyl.folkways.core.base;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Layers the config files of one folder over one another, key by key, in the order they are read.
 *
 * <p>A data-pack author who ships a second {@code config.json} for a folder means to change the fields they wrote,
 * not to throw away every field an earlier file wrote. So a later file wins only where it names a key: every key it
 * leaves out keeps what the files before it wrote, and a key no file names at all still takes the default the
 * parser gives it. Objects are layered key by key to their leaves, so a later {@code ceilings} that names one
 * metric leaves the other metrics of an earlier file standing; an array and every other value are replaced whole,
 * as a list of ids or a slot's weights is meant to be.</p>
 *
 * <p>The result is a new object: neither argument is changed, so a file that turns out to be invalid can be
 * dropped without touching what was layered before it.</p>
 */
public final class ConfigLayers {

    private ConfigLayers() {
    }

    /** What {@code layer} writes over {@code base}, key by key; neither object is changed. */
    public static JsonObject over(JsonObject base, JsonObject layer) {
        JsonObject layered = new JsonObject();
        for (var entry : base.entrySet()) {
            layered.add(entry.getKey(), entry.getValue());
        }
        for (var entry : layer.entrySet()) {
            JsonElement written = entry.getValue();
            JsonElement under = layered.get(entry.getKey());
            if (written.isJsonObject() && under != null && under.isJsonObject()) {
                layered.add(entry.getKey(), over(under.getAsJsonObject(), written.getAsJsonObject()));
            } else {
                layered.add(entry.getKey(), written);
            }
        }
        return layered;
    }
}
