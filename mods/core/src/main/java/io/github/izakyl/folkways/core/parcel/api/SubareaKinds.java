package io.github.izakyl.folkways.core.parcel.api;

import net.minecraft.resources.ResourceLocation;

/** Built-in subarea kinds: metadata beside a parcel's role, not a replacement for it. */
public final class SubareaKinds {

    public static final ResourceLocation FIELD = id("field");
    public static final ResourceLocation GARDEN = id("garden");
    public static final ResourceLocation SHED = id("shed");
    public static final ResourceLocation STORAGE = id("storage");

    private SubareaKinds() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ParcelRoles.NAMESPACE, path);
    }
}
