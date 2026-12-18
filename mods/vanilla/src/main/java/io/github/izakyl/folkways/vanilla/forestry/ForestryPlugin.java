package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Registering;
import net.neoforged.bus.api.IEventBus;

public final class ForestryPlugin {

    private ForestryPlugin() {
    }

    public static void install(IEventBus modBus) {
        ForestryStyles.installSource();
        modBus.addListener(Declaring.class, ForestryContent::declare);
        modBus.addListener(Registering.class, ForestryContent::enroll);
    }
}
