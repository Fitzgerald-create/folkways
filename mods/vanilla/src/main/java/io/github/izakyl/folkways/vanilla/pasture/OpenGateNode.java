package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.UUID;

/** The open gate phase of moving one animal to a pen. */
final class OpenGateNode extends AnimalMoveNode {

    OpenGateNode(PasturePresence presence, TransferState task, WorldPos site, UUID facility) {
        super(presence, task, Phase.OPEN_GATE, site, facility);
    }
}
