package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.UUID;

/** The approach animal phase of moving one animal to a pen. */
final class ApproachAnimalNode extends AnimalMoveNode {

    ApproachAnimalNode(PasturePresence presence, TransferState task, WorldPos site, UUID facility) {
        super(presence, task, Phase.APPROACH_ANIMAL, site, facility);
    }
}
