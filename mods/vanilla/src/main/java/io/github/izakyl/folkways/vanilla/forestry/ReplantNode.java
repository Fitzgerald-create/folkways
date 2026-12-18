package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.work.api.Need;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.List;
import net.minecraft.server.level.ServerLevel;

final class ReplantNode extends ForestryNode {

    ReplantNode(Chore chore) {
        super(ForestryNode.declare(chore, Workload.Once.of(
                ForestryContent.ticksFor(ForestryContent.CELL_TICKS, chore.job().cells().size()),
                FarmingContent::haste))
            .needs(List.of(new Need(
                ItemSpec.of(ForestryTrees.canonical(chore.job().species())), chore.job().cells().size())))
            .doing(ForestryContent.REPLANTING, ItemSpec.of(ForestryTrees.canonical(chore.job().species())))
            .done(), chore);
    }

    @Override
    Outcome work(ServerLevel level, Worker who, ForestryJob job) {
        return plant(level, who, job);
    }
}
