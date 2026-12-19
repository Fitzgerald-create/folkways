package io.github.izakyl.folkways.core.front.api;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

public interface PathView {

    UUID id();

    ResourceLocation delegation();

    ResourceKey<Level> dimension();

    List<BlockPos> points();

    /** The route's rounded geometry; a path saved before radii existed reads as sharp corners. */
    default PathGeometryView geometry() {
        return PathGeometryView.of(points());
    }

    WorldPos at(BlockPos point);

    Settings settings();
}
