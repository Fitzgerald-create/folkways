package io.github.izakyl.folkways.core.feed.api;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/** Item and block tags and identities shared by the feed profiles, grazing stock, ledgers and output settlement. */
public final class FeedTags {

    public static final String NAMESPACE = "folkways_vanilla";

    public static final TagKey<Item> ANIMAL_FEED = tag("animal_feed");
    public static final TagKey<Item> FORAGE = tag("animal_feed/forage");
    public static final TagKey<Item> GRAIN = tag("animal_feed/grain");
    public static final TagKey<Item> VEGETABLE = tag("animal_feed/vegetable");
    public static final TagKey<Item> TREAT = tag("animal_feed/treat");

    /** Blocks inside a grazing parcel that hold forage; the tag alone decides what can be grazed. */
    public static final TagKey<Block> GRAZEABLE = TagKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath(NAMESPACE, "grazeable"));

    /** The modifier source used when a pen's main output is reduced by a feed shortfall. */
    public static final ResourceLocation SHORTAGE_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "feed_shortage");

    private FeedTags() {
    }

    private static TagKey<Item> tag(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(NAMESPACE, path));
    }
}
