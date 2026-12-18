package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.facility.api.Facilities;
import io.github.izakyl.folkways.core.work.api.LaborRefusal;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeSpecies;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Clears one understory plant from a stand cell without yielding any secondary product. */
final class TidyUnderstory extends ForestryNode {

    TidyUnderstory(Chore chore) {
        super(ForestryNode.declare(chore, Workload.Once.of(
                ForestryContent.ticksFor(ForestryContent.CELL_TICKS, 1.0D), FarmingContent::haste))
            .focus(chore.job().cell().above())
            .doing(ForestryContent.TIDYING).done(), chore);
    }

    @Override
    Outcome work(ServerLevel level, Worker who, ForestryJob job) {
        BlockPos base = job.cell().above();
        if (!level.isLoaded(base)) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        if (Facilities.protectedAt(level, base)) {
            return Outcome.failed(LaborRefusal.PROTECTED_FACILITY);
        }
        BlockState state = level.getBlockState(base);
        if (!TreeSpecies.isUnderstory(state)) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        level.removeBlock(base, false);
        return new Outcome.Done(List.of(WorkNoise.broke(base, state)), List.of(),
            Optional.of(new Xp(ForestryContent.trade(), 1)));
    }
}
