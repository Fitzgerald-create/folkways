package io.github.izakyl.folkways.core.testing;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Takes the shared state's baseline on the first server tick, before any test body has run. */
@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.GAME)
public final class SharedStateWatch {

    private SharedStateWatch() {
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Pre event) {
        if (SharedState.unbegun()) {
            SharedState.begin(event.getServer());
        }
    }
}
