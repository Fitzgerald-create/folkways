package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.UUID;

/** The release animal phase of moving one animal to a pen. */
final class ReleaseAnimalNode extends AnimalMoveNode {

    ReleaseAnimalNode(PasturePresence presence, TransferState task, WorldPos site, UUID facility) {
        super(presence, task, Phase.RELEASE_ANIMAL, site, facility);
    }
}
