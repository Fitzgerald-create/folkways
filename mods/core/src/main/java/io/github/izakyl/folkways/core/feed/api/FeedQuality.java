package io.github.izakyl.folkways.core.feed.api;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityTags;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;

/** The quality of the feed a pen actually used. Premium feed stays an ordinary feed stack with a quality component. */
public enum FeedQuality {
    ORDINARY,
    PREMIUM;

    public boolean premium() {
        return this == PREMIUM;
    }

    /**
     * Reads the feed quality a stack counts as: ordinary unless it is eligible premium feed carrying a registered
     * quality whose feed guarantee applies to animal products.
     */
    public static FeedQuality of(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(QualityTags.PREMIUM_FEED)) {
            return ORDINARY;
        }
        return QualityApi.get(stack).filter(definition -> definition.feed().guaranteesAnimalProduct()).isPresent()
            ? PREMIUM : ORDINARY;
    }

    public String serialized() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<FeedQuality> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(value.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
