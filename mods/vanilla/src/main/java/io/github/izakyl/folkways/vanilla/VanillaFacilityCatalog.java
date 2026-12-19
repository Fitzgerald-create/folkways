package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;

/**
 * Registers the facility kinds the vanilla module already owns as production facilities for the Operations facilities
 * filter. This adds no facility, block, item, entity or data file; it only names existing delegation ids in a
 * category, so the filter stays empty for kinds no module has registered.
 */
final class VanillaFacilityCatalog {

    private VanillaFacilityCatalog() {
    }

    static void install() {
        for (var kind : new net.minecraft.resources.ResourceLocation[] {
                FarmingContent.PLOT, PastureContent.PASTURE, PastureContent.APIARY, MineContent.ID,
                FishingContent.FISHERY, ForestryContent.FORESTRY}) {
            FacilityCatalog.register(kind, FacilityCatalog.Category.PRODUCTION);
        }
    }
}
