package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.quality.api.QualityTags;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;

/**
 * The experimental shed's shared machinery: whether a subarea's {@code experimental_shed} trait is active, the daily
 * premium seed quota kept in the farm trait state, the seed allow-list tag and the slower growth inside an active
 * shed. It builds no outputs and decides no crop shape: the two crop paths construct their own premium outputs.
 */
final class FarmShed {

    /** The trait node whose ACTIVE state makes a subarea an experimental shed. */
    static final String NODE = "experimental_shed";

    /** The subarea kind an experimental shed is built on. */
    static final net.minecraft.resources.ResourceLocation KIND =
        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.shed");

    private FarmShed() {
    }

    /** Whether a published subarea evaluation carries the active experimental shed trait. */
    static boolean active(BuildingEvaluation evaluation) {
        return evaluation != null && evaluation.entry(NODE)
            .map(entry -> entry.status() == BuildingEvaluation.EntryStatus.ACTIVE).orElse(false);
    }

    /** Whether this chore's own subarea is an active experimental shed. */
    static boolean active(ServerLevel level, FarmNode.Chore chore) {
        if (chore.facility().isEmpty() || !chore.hasParcel()) {
            return false;
        }
        return FacilityEffects.subareaEvaluation(chore.facility().get(), FarmingContent.PLOT, chore.parcelId())
            .map(FarmShed::active).orElse(false);
    }

    /** Whether a block position stands inside a subarea whose experimental shed trait is active. */
    static boolean activeAt(ServerLevel level, BlockPos pos) {
        for (int below = 0; below <= 4; below++) {
            BlockPos at = pos.below(below);
            if (at.getY() < level.getMinBuildHeight()) {
                break;
            }
            Optional<FarmPresence.Site> site = FarmPresence.siteAt(level, at);
            if (site.isPresent()) {
                return FacilityEffects.subareaEvaluation(site.get().facility(), FarmingContent.PLOT,
                        site.get().parcelId()).map(FarmShed::active).orElse(false);
            }
        }
        return false;
    }

    /** Whether the crop's seed item belongs to the premium seed allow-list tag. */
    static boolean allows(Crop crop) {
        return crop.seed() != Items.AIR && new ItemStack(crop.seed()).is(QualityTags.PREMIUM_SEED);
    }

    /** Whether the shed's premium seed production is enabled by configuration. */
    static boolean enabled() {
        return FolkwaysConfig.shedPremiumSeedDailyCap() > 0;
    }

    /** Whether a harvest by this chore takes the shed's premium seed branch. */
    static boolean produces(ServerLevel level, FarmNode.Chore chore, Crop crop) {
        return enabled() && allows(crop) && active(level, chore);
    }

    static long today(ServerLevel level) {
        return level.getDayTime() / 24000L;
    }

    static Optional<FarmTraitState> state(ServerLevel level, FarmNode.Chore chore) {
        return chore.facility().flatMap(id -> FarmPresence.traitsFor(level, id));
    }

    /** The portions this subarea may still yield today. */
    static int remaining(ServerLevel level, FarmNode.Chore chore) {
        int cap = Math.max(0, FolkwaysConfig.shedPremiumSeedDailyCap());
        if (cap <= 0 || !chore.hasParcel()) {
            return 0;
        }
        long today = today(level);
        return state(level, chore).map(found -> cap - found.shedUsed(chore.parcelId(), today))
            .orElse(0);
    }

    /** Takes up to the wanted portions from this subarea's daily quota, returning how many were granted. */
    static int take(ServerLevel level, FarmNode.Chore chore, int wanted) {
        int cap = Math.max(0, FolkwaysConfig.shedPremiumSeedDailyCap());
        if (wanted <= 0 || cap <= 0 || !chore.hasParcel()) {
            return 0;
        }
        long today = today(level);
        return state(level, chore)
            .map(found -> found.takeShedSeeds(chore.parcelId(), today, wanted, cap)).orElse(0);
    }

    /** Slows random growth inside an active shed: with probability 1 - multiplier the growth does not happen. */
    static void preGrow(CropGrowEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        double multiplier = Math.clamp(FolkwaysConfig.shedGrowthMultiplier(), 0.1D, 1.0D);
        if (multiplier >= 1.0D) {
            return;
        }
        if (!activeAt(level, event.getPos())) {
            return;
        }
        if (level.random.nextDouble() >= multiplier) {
            event.setResult(CropGrowEvent.Pre.Result.DO_NOT_GROW);
        }
    }
}
