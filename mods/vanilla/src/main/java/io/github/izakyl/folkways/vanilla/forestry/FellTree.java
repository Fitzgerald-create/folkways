package io.github.izakyl.folkways.vanilla.forestry;

import net.minecraft.resources.ResourceLocation;

/** The M11 felling node: the W22 LoggingNode under its M11 name, cutting one tree chosen by the plan. */
class FellTree extends LoggingNode {

    FellTree(ForestryNode.Chore chore) {
        super(chore);
    }

    FellTree(ForestryNode.Chore chore, ResourceLocation doing) {
        super(chore, doing);
    }
}
