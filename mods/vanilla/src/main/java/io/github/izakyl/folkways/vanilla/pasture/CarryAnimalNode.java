package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.UUID;

/** The carry animal phase of moving one animal to a pen. */
final class CarryAnimalNode extends AnimalMoveNode {

    CarryAnimalNode(PasturePresence presence, TransferState task, WorldPos site, UUID facility) {
        super(presence, task, Phase.CARRY_ANIMAL, site, facility);
    }
}
