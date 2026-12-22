package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.build.district.SubareaStyles;
import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Registering;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;

public final class FarmingPlugin {

    private FarmingPlugin() {
    }

    public static void install(IEventBus modBus) {
        FarmStyles.installSource();
        SubareaBuilds.register(ShedFramePlanner.STRUCTURE, ShedFramePlanner::plan);
        SubareaStyles.register(FarmStyles.PROFILE, FarmStyles::subareaStyle);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CropCare::grown);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CropCare::loaded);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CropCare::chunkLoaded);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CropCare::unloaded);
        modBus.addListener(Declaring.class, FarmingContent::declare);
        modBus.addListener(Registering.class, FarmingContent::enroll);
        if (FMLEnvironment.dist.isClient()) {
            modBus.addListener(FarmingScene::declare);
        }
    }
}
