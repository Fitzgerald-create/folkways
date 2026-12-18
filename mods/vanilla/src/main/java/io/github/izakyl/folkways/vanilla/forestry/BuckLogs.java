package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/** Trims and bucks loose logs at a felled site into the facility's main log output. */
final class BuckLogs extends ForestryNode {

    BuckLogs(Chore chore) {
        super(ForestryNode.declare(chore, Workload.Once.of(
                ForestryContent.ticksFor(ForestryContent.CELL_TICKS, Math.max(1, chore.job().cells().size())),
                FarmingContent::haste))
            .focus(chore.job().cell())
            .doing(ForestryContent.BUCKING).done(), chore);
    }

    @Override
    Outcome work(ServerLevel level, Worker who, ForestryJob job) {
        BlockPos at = job.cells().getFirst();
        if (!level.isLoaded(at)) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        AABB area = new AABB(at).inflate(1.5D);
        List<ItemEntity> found = level.getEntitiesOfClass(ItemEntity.class, area,
            entity -> entity.isAlive() && !entity.isRemoved() && entity.getItem().is(ItemTags.LOGS));
        if (found.isEmpty()) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        List<ItemStack> bucked = new ArrayList<>();
        for (ItemEntity entity : found) {
            bucked.add(entity.getItem().copy());
            entity.discard();
        }
        List<ItemStack> settled = mainOutput(level, FacilityOutputs.FORESTRY, mergeProduced(bucked));
        int count = settled.stream().mapToInt(ItemStack::getCount).sum();
        return new Outcome.Done(List.of(WorkNoise.stowed()), settled,
            Optional.of(new Xp(ForestryContent.trade(), Math.max(1, count))));
    }
}
