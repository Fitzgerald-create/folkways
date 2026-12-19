package io.github.izakyl.folkways.core.leisure.api;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * Read-only reservation for a future leisure service or dining offering (M34 P3). A provider names the leisure
 * family it belongs to and answers whether that family offers the service at a venue. It models no consumption, no
 * stock, no ordering, no menu or price, no currency, no staff, no customer and no tick behaviour; it owns no saved
 * data and nothing is registered at startup. The bundled registry stays empty, so no placeholder or fake offering
 * exists until a later module explicitly registers one.
 */
public interface LeisureService {

    /** The leisure venue family this service belongs to. */
    ResourceLocation family();

    /** Translation key of the service name. */
    String name();

    /** Whether the family currently offers this service at the given venue. */
    boolean offered(UUID venue);
}
