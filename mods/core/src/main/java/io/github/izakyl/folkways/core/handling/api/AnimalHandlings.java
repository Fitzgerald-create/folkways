package io.github.izakyl.folkways.core.handling.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * Registry of {@link AnimalHandling} capabilities: exact entity types may register their own handling, with a
 * default handling for any other animal. Modules call this from their content declaration.
 */
public final class AnimalHandlings {

    private static final Map<EntityType<?>, AnimalHandling> BY_TYPE = new LinkedHashMap<>();

    private static volatile AnimalHandling fallback;

    private AnimalHandlings() {
    }

    public static synchronized void register(EntityType<?> type, AnimalHandling handling) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(handling, "handling");
        AnimalHandling previous = BY_TYPE.putIfAbsent(type, handling);
        if (previous != null && previous != handling) {
            throw new IllegalStateException(type + " already has animal handling " + previous);
        }
    }

    public static synchronized void registerDefault(AnimalHandling handling) {
        Objects.requireNonNull(handling, "handling");
        fallback = handling;
    }

    public static Optional<AnimalHandling> find(Entity animal) {
        if (animal == null) {
            return Optional.empty();
        }
        return find(animal.getType());
    }

    public static synchronized Optional<AnimalHandling> find(EntityType<?> type) {
        AnimalHandling own = BY_TYPE.get(type);
        if (own != null) {
            return Optional.of(own);
        }
        return Optional.ofNullable(fallback);
    }

    /** The handling for an animal, or a handling that refuses every animal when none is registered. */
    public static AnimalHandling of(Entity animal) {
        return find(animal).orElse(NONE);
    }

    public static final AnimalHandling NONE = new AnimalHandling() {

        @Override
        public HandlingMode mode(Entity animal) {
            return HandlingMode.NONE;
        }

        @Override
        public double size(Entity animal) {
            return Double.POSITIVE_INFINITY;
        }

        @Override
        public double carryLimit() {
            return 0.0D;
        }
    };
}
