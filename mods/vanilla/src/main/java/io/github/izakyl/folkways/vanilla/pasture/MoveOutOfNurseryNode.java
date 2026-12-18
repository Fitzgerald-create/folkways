package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.UUID;

/** The move out of nursery phase of moving one animal to a pen. */
final class MoveOutOfNurseryNode extends AnimalMoveNode {

    MoveOutOfNurseryNode(PasturePresence presence, TransferState task, WorldPos site, UUID facility) {
        super(presence, task, Phase.MOVE_OUT_OF_NURSERY, site, facility);
    }
}
