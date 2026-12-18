package io.github.izakyl.folkways.vanilla.venue;

import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Registering;
import net.neoforged.bus.api.IEventBus;

public final class VenuePlugin {

    private VenuePlugin() {
    }

    public static void install(IEventBus modBus) {
        modBus.addListener(Declaring.class, VenueContent::declare);
        modBus.addListener(Registering.class, VenueContent::enroll);
    }
}
