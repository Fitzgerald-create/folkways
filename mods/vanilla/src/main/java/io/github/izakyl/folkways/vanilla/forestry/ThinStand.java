package io.github.izakyl.folkways.vanilla.forestry;

import net.minecraft.resources.ResourceLocation;

/** The M11 thinning node: removes only the trees the thinning plan allows while keeping the retained stand. */
final class ThinStand extends FellTree {

    ThinStand(ForestryNode.Chore chore) {
        super(chore, ForestryContent.THINNING);
    }
}
