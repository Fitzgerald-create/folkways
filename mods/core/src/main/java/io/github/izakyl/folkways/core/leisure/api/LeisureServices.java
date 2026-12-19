package io.github.izakyl.folkways.core.leisure.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * Registry for the read-only future leisure service/dining interface (M34 P3). It ships with no provider, loads no
 * data file and runs nothing on startup or on a tick; it only stores providers that a later module explicitly
 * registers, keyed by their leisure family. Registering a service adds no block, item, entity, container, saved field
 * or gameplay behaviour.
 */
public final class LeisureServices {

    private static Map<ResourceLocation, LeisureService> services = Map.of();

    private LeisureServices() {
    }

    /** Registers one service provider for its family; a second provider for the same family is rejected. */
    public static synchronized void register(LeisureService service) {
        Objects.requireNonNull(service, "service");
        ResourceLocation family = Objects.requireNonNull(service.family(), "family");
        String name = service.name();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("leisure service " + family + " needs a name");
        }
        if (services.containsKey(family)) {
            throw new IllegalArgumentException("leisure service " + family + " is already registered");
        }
        Map<ResourceLocation, LeisureService> next = new LinkedHashMap<>(services);
        next.put(family, service);
        services = Collections.unmodifiableMap(next);
    }

    /** The registered service of one leisure family, empty when no module provides one. */
    public static Optional<LeisureService> of(ResourceLocation family) {
        Objects.requireNonNull(family, "family");
        return Optional.ofNullable(services.get(family));
    }

    /** Every registered service by family, empty by default. */
    public static Map<ResourceLocation, LeisureService> all() {
        return services;
    }

    /** Forgets every registered service; meant for tests. */
    public static synchronized void clear() {
        services = Map.of();
    }
}
