package io.github.izakyl.folkways.vanilla;

import com.google.gson.JsonObject;
import io.github.izakyl.folkways.core.colony.api.Colony;
import java.lang.reflect.Method;
import net.minecraft.server.level.ServerPlayer;

/**
 * W90 test probe: calls the package-private district desk answers the client tool asks for, so the tests read
 * exactly what the tool receives without a network round trip.
 */
final class W90DeskProbe {

    private static final String DESK = "io.github.izakyl.folkways.core.build.district.DistrictDesk";

    private W90DeskProbe() {
    }

    static JsonObject nearby(ServerPlayer player, Colony colony) {
        return call("nearby", new Class<?>[]{ServerPlayer.class, Colony.class}, new Object[]{player, colony});
    }

    static JsonObject subareaStates(ServerPlayer player, Colony colony, JsonObject body) {
        return call("subareaStates", new Class<?>[]{ServerPlayer.class, Colony.class, JsonObject.class},
            new Object[]{player, colony, body});
    }

    static JsonObject subareaState(ServerPlayer player, Colony colony, JsonObject body) {
        return call("subareaState", new Class<?>[]{ServerPlayer.class, Colony.class, JsonObject.class},
            new Object[]{player, colony, body});
    }

    static JsonObject subareaTraits(ServerPlayer player, Colony colony, JsonObject body) {
        return call("subareaTraits", new Class<?>[]{ServerPlayer.class, Colony.class, JsonObject.class},
            new Object[]{player, colony, body});
    }

    private static JsonObject call(String name, Class<?>[] types, Object[] arguments) {
        try {
            Class<?> desk = Class.forName(DESK);
            Method method = desk.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return (JsonObject) method.invoke(null, arguments);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("the district desk probe could not call " + name, failure);
        }
    }
}
