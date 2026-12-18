package io.github.izakyl.folkways.core.feed.api;

import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** One ingredient selector in a diet profile: an item id or a `#namespace:tag` item tag. */
public final class FeedSelector {

    private static final Pattern VALID_ID = Pattern.compile("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+");

    private final String raw;
    private final Optional<TagKey<Item>> tag;
    private final Optional<ResourceLocation> item;

    private FeedSelector(String raw, Optional<TagKey<Item>> tag, Optional<ResourceLocation> item) {
        this.raw = raw;
        this.tag = tag;
        this.item = item;
    }

    public static FeedSelector parse(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("feed selector must not be blank");
        }
        String value = text.trim();
        boolean tagged = value.startsWith("#");
        String idText = tagged ? value.substring(1) : value;
        if (!VALID_ID.matcher(idText).matches()) {
            throw new IllegalArgumentException("invalid feed selector " + text);
        }
        ResourceLocation id = ResourceLocation.tryParse(idText);
        if (id == null) {
            throw new IllegalArgumentException("invalid feed selector " + text);
        }
        return tagged
            ? new FeedSelector(value, Optional.of(TagKey.create(Registries.ITEM, id)), Optional.empty())
            : new FeedSelector(value, Optional.empty(), Optional.of(id));
    }

    public String raw() {
        return raw;
    }

    public boolean isTag() {
        return tag.isPresent();
    }

    public Optional<TagKey<Item>> tag() {
        return tag;
    }

    public Optional<ResourceLocation> item() {
        return item;
    }

    public boolean matches(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (tag.isPresent()) {
            return stack.is(tag.get());
        }
        return item.isPresent() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(item.get());
    }

    public ItemSpec spec() {
        return tag.map(ItemSpec::of).orElseGet(() -> ItemSpec.of(item.orElseThrow()));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof FeedSelector selector && raw.equals(selector.raw);
    }

    @Override
    public int hashCode() {
        return Objects.hash(raw);
    }

    @Override
    public String toString() {
        return raw;
    }
}
