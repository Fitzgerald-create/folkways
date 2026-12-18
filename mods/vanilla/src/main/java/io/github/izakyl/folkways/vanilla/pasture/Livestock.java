package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedProfiles;
import io.github.izakyl.folkways.core.feed.api.FeedTags;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;

record Livestock(ResourceLocation type, Optional<Item> lays) {

    static final Livestock COW = of(EntityType.COW);

    static final List<Livestock> ALL = List.of(
        COW,
        of(EntityType.SHEEP),
        of(EntityType.PIG),
        of(EntityType.CHICKEN, net.minecraft.world.item.Items.EGG),
        // Kept to draw carts: residents do not tame them, so a pen starts from horses a player tamed; foals bred here
        // are born tame.
        of(EntityType.HORSE));

    static Optional<Livestock> named(ResourceLocation type) {
        for (Livestock kind : ALL) {
            if (kind.type.equals(type)) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }

    static List<ResourceLocation> types() {
        return ALL.stream().map(Livestock::type).toList();
    }

    // Feed comes from the data-driven DietProfile and item tags; Java holds no per-species item list.
    ItemSpec feed() {
        return FeedProfiles.dietFor(type)
            .flatMap(DietProfile::primaryFeed)
            .orElseGet(() -> ItemSpec.of(FeedTags.ANIMAL_FEED));
    }

    private static Livestock of(EntityType<?> type) {
        return new Livestock(BuiltInRegistries.ENTITY_TYPE.getKey(type), Optional.empty());
    }

    private static Livestock of(EntityType<?> type, Item lays) {
        return new Livestock(BuiltInRegistries.ENTITY_TYPE.getKey(type), Optional.of(lays));
    }
}
