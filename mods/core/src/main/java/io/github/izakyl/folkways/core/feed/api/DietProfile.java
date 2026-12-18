package io.github.izakyl.folkways.core.feed.api;

import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** A species' daily feed demand and the feed selectors it accepts. */
public record DietProfile(ResourceLocation id, Optional<ResourceLocation> animal, boolean fallback,
                          List<FeedSelector> feeds, double dailyDemand) {

    public DietProfile {
        Objects.requireNonNull(id, "id");
        animal = animal == null ? Optional.empty() : animal;
        feeds = List.copyOf(Objects.requireNonNull(feeds, "feeds"));
        if (feeds.isEmpty()) {
            throw new IllegalArgumentException("diet profile " + id + " needs at least one feed selector");
        }
        if (!Double.isFinite(dailyDemand) || dailyDemand <= 0.0D) {
            throw new IllegalArgumentException("diet profile " + id + " needs a positive daily demand");
        }
        if (fallback && animal.isPresent()) {
            throw new IllegalArgumentException("diet profile " + id + " cannot be both a fallback and an animal diet");
        }
        if (!fallback && animal.isEmpty()) {
            throw new IllegalArgumentException("diet profile " + id + " needs an animal or fallback true");
        }
    }

    public boolean accepts(ItemStack stack) {
        return feeds.stream().anyMatch(selector -> selector.matches(stack));
    }

    public Optional<ItemSpec> primaryFeed() {
        return feeds.isEmpty() ? Optional.empty() : Optional.of(feeds.getFirst().spec());
    }

    public boolean isFor(ResourceLocation type) {
        return animal.map(type::equals).orElse(false);
    }
}
