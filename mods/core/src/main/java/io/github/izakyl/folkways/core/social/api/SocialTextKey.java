package io.github.izakyl.folkways.core.social.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * The bridge between a translation key and the ResourceLocation carried by the existing
 * {@code ColonyTopics.Selected} structure. The first dot-separated segment becomes the namespace and the rest the path,
 * so {@code folkways.talk.topic.food.positive.1} round-trips without a new packet field.
 */
public final class SocialTextKey {

    private SocialTextKey() {
    }

    public static ResourceLocation locator(String translationKey) {
        Objects.requireNonNull(translationKey, "translationKey");
        int dot = translationKey.indexOf('.');
        if (dot <= 0 || dot == translationKey.length() - 1) {
            throw new IllegalArgumentException("social text key needs a namespace segment: " + translationKey);
        }
        return ResourceLocation.fromNamespaceAndPath(translationKey.substring(0, dot),
            translationKey.substring(dot + 1));
    }

    public static String translationKey(ResourceLocation locator) {
        Objects.requireNonNull(locator, "locator");
        return locator.getNamespace() + "." + locator.getPath();
    }
}
