package io.github.izakyl.folkways.vanilla.forestry;

/** The M11 renewal node: plants a felled site according to the StandPlan's regeneration method and pattern. */
final class ReplenishStand extends RenewalNode {

    ReplenishStand(ForestryNode.Chore chore) {
        super(chore);
    }
}
