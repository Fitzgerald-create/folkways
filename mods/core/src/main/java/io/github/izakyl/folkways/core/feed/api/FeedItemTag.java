package io.github.izakyl.folkways.core.feed.api;

import net.minecraft.world.item.ItemStack;

/** Item-tag matching for feed filters, quality and automation gates. */
public final class FeedItemTag {

    private FeedItemTag() {
    }

    public static boolean isFeed(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.is(FeedTags.ANIMAL_FEED);
    }

    public static boolean matches(ItemStack stack, FeedSelector selector) {
        return selector != null && selector.matches(stack);
    }

    public static FeedQuality quality(ItemStack stack) {
        return FeedQuality.of(stack);
    }
}
