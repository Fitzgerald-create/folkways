package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.UUID;

/** The move to pen phase of moving one animal to a pen. */
final class MoveToPenNode extends AnimalMoveNode {

    MoveToPenNode(PasturePresence presence, TransferState task, WorldPos site, UUID facility) {
        super(presence, task, Phase.MOVE_TO_PEN, site, facility);
    }
}
