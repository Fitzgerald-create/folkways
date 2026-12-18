package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Registering;
import net.neoforged.bus.api.IEventBus;

public final class MinePlugin {

    private MinePlugin() {
    }

    public static void install(IEventBus modBus) {
        MineStyles.installSource();
        modBus.addListener(Declaring.class, MineContent::declare);
        modBus.addListener(Registering.class, MineContent::enroll);
    }
}
