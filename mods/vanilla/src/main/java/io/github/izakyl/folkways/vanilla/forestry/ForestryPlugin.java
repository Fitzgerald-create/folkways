package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeSpecies;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

public final class ForestryPlugin {

    private ForestryPlugin() {
    }

    public static void install(IEventBus modBus) {
        ForestryStyles.installSource();
        NeoForge.EVENT_BUS.addListener(AddReloadListenerEvent.class, event ->
            event.addListener((ResourceManagerReloadListener) TreeSpecies::reload));
        modBus.addListener(Declaring.class, ForestryContent::declare);
        modBus.addListener(Registering.class, ForestryContent::enroll);
        if (FMLEnvironment.dist.isClient()) {
            modBus.addListener(ForestryScene::declare);
        }
    }
}
