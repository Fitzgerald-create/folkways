package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Registering;
import net.neoforged.bus.api.IEventBus;

public final class LeisurePlugin {

    private LeisurePlugin() {
    }

    public static void install(IEventBus modBus) {
        modBus.addListener(Declaring.class, LeisureContent::declare);
        modBus.addListener(Registering.class, LeisureContent::enroll);
    }
}
