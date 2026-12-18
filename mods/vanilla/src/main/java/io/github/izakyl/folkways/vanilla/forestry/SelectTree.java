package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;

/** Marks a tree chosen by the plan so residents and players can see which stem is next to be felled. */
final class SelectTree extends ForestryNode {

    SelectTree(Chore chore) {
        super(ForestryNode.declare(chore, Workload.Once.of(
                ForestryContent.ticksFor(ForestryContent.CELL_TICKS, 1.0D), FarmingContent::haste))
            .focus(chore.job().cells().getFirst())
            .doing(ForestryContent.SELECTING).done(), chore);
    }

    @Override
    Outcome work(ServerLevel level, Worker who, ForestryJob tree) {
        if (!level.isLoaded(tree.cell())) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        List<WorkNoise> heard = new ArrayList<>();
        boolean standing = false;
        for (BlockPos cell : tree.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            BlockState state = level.getBlockState(cell);
            if (!state.is(BlockTags.LOGS)) {
                continue;
            }
            standing = true;
            heard.add(mark(cell, state));
        }
        if (!standing) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        return new Outcome.Done(List.copyOf(heard), List.of(), Optional.of(new Xp(ForestryContent.trade(), 1)));
    }

    private static WorkNoise mark(BlockPos cell, BlockState state) {
        BlockPos at = cell.immutable();
        return (level, emitter) -> {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, at.getX() + 0.5D, at.getY() + 0.5D,
                at.getZ() + 0.5D, 6, 0.25D, 0.25D, 0.25D, 0.0D);
            level.playSound(null, at, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.BLOCKS, 1.0F, 1.0F);
        };
    }
}
