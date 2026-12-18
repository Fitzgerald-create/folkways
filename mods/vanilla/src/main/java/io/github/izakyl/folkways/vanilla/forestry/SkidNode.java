package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

class SkidNode extends ForestryNode {

    SkidNode(Chore chore) {
        super(ForestryNode.declare(chore, Workload.Once.of(
                ForestryContent.ticksFor(ForestryContent.CELL_TICKS, chore.job().cells().size()),
                FarmingContent::haste))
            .doing(ForestryContent.SKIDDING).done(), chore);
    }

    @Override
    Outcome work(ServerLevel level, Worker who, ForestryJob job) {
        BlockPos at = job.cells().getFirst();
        if (!level.isLoaded(at)) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        List<ItemEntity> found = level.getEntitiesOfClass(ItemEntity.class, new AABB(at),
            entity -> entity.isAlive() && !entity.isRemoved() && entity.getItem().is(ItemTags.LOGS));
        if (found.isEmpty()) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        ItemEntity entity = found.getFirst();
        ItemStack stack = entity.getItem().copy();
        entity.discard();
        ItemStack left = stack.copy();
        ForestryStore.deposit(level, job.stores(), left);
        List<ItemStack> made = left.isEmpty() ? List.of() : List.of(left);
        int handled = Math.max(1, stack.getCount());
        return new Outcome.Done(List.of(WorkNoise.stowed()), made,
            Optional.of(new Xp(ForestryContent.trade(), handled)));
    }
}
