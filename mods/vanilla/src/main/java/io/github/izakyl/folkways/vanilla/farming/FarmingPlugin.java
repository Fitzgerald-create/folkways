package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.build.district.SubareaStyles;
import io.github.izakyl.folkways.core.build.district.SubareaTraits;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelCropPlans;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.street.api.StreetAdjacentBonuses;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Registering;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;

public final class FarmingPlugin {

    private FarmingPlugin() {
    }

    public static void install(IEventBus modBus) {
        FarmStyles.installSource();
        StreetAdjacentBonuses.install(FarmStreetBonus.INSTANCE);
        SubareaBuilds.register(ShedFramePlanner.STRUCTURE, new SubareaBuilds.Planner() {
            @Override
            public SubareaBuilds.Draft plan(ServerLevel level, Parcel subarea, SubareaKindConfig state,
                    String orderName) {
                return ShedFramePlanner.plan(level, subarea, state, orderName);
            }

            @Override
            public SubareaBuilds.Draft shape(ServerLevel level, Parcel subarea, SubareaKindConfig state,
                    String orderName) {
                return ShedFramePlanner.shape(level, subarea, state, orderName);
            }
        });
        SubareaStyles.register(FarmStyles.PROFILE, FarmStyles::subareaStyle);
        SubareaTraits.register(FarmingContent.PLOT, (colony, zone, parcel) -> FarmStyles.subareaTraits(zone.id(), parcel.id())
            .map(found -> new SubareaTraits.Summary(found.style(), found.traits().stream()
                .map(row -> new SubareaTraits.Row(row.chain(), row.node(), row.tier(), row.total())).toList(),
                found.locked(), found.next(),
                found.scenery().map(scenery -> new SubareaTraits.Scenery(scenery.own(), scenery.farmBonus())),
                found.effects(), found.lockedLines())));
        SubareaTraits.registerQuota(FarmingContent.PLOT, (colony, zone, parcel, level) -> {
            BuildingEvaluation evaluation = FacilityEffects.subareaEvaluation(zone.id(), FarmingContent.PLOT, parcel.id())
                .orElse(null);
            if (!FarmShed.active(evaluation)) {
                return Optional.empty();
            }
            long today = level.getDayTime() / 24000L;
            int used = colony.service(FarmingContent.ID, FarmPresence.class)
                .map(presence -> presence.shedUsed(parcel.id(), today)).orElse(0);
            return Optional.of(new SubareaTraits.Quota(used, Math.max(0, FolkwaysConfig.shedPremiumSeedDailyCap())));
        });
        ParcelCropPlans.register(FarmingContent.PLOT, FarmCropPlans.INSTANCE);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(CropCare::grown);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(FarmShed::preGrow);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            net.neoforged.neoforge.event.AddReloadListenerEvent.class, event ->
                event.addListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)
                    FarmEventConfig::reload));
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
