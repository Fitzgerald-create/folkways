package io.github.izakyl.folkways.core.quality.api;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * The item tags that scope quality. Their default members live with the vanilla content they describe;
 * data packs and other mods extend them the same way.
 */
public final class QualityTags {

    /** Items that may come out with a quality. */
    public static final TagKey<Item> PREMIUM_ELIGIBLE = tag("premium_eligible");

    /** Items checked as ingredients when a recipe passes quality to its output. */
    public static final TagKey<Item> PREMIUM_INGREDIENT = tag("premium_ingredient");

    /** Foods that gain the quality's food bonus when eaten. */
    public static final TagKey<Item> PREMIUM_FOOD = tag("premium_food");

    /** Items a pen accepts as feed that may carry a quality. */
    public static final TagKey<Item> PREMIUM_FEED = tag("premium_feed");

    /** Seed items that may come out premium, and the shed may produce as premium seeds. */
    public static final TagKey<Item> PREMIUM_SEED = tag("premium_seed");

    private QualityTags() {
    }

    private static TagKey<Item> tag(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path));
    }
}
