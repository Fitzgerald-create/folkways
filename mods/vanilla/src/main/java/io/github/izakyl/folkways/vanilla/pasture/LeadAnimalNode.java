package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.UUID;

/** The lead animal phase of moving one animal to a pen. */
final class LeadAnimalNode extends AnimalMoveNode {

    LeadAnimalNode(PasturePresence presence, TransferState task, WorldPos site, UUID facility) {
        super(presence, task, Phase.LEAD_ANIMAL, site, facility);
    }
}
