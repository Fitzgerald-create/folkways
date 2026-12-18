package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/** A forester's walk through the stand: a visible look over the standing and felled ground, without producing. */
final class InspectStandNode extends ForestryNode {

    InspectStandNode(Chore chore) {
        super(ForestryNode.declare(chore, Workload.Once.of(
                ForestryContent.ticksFor(ForestryContent.CELL_TICKS, 1.0D), ForestryContent::haste))
            .focus(chore.job().cell().above())
            .doing(ForestryContent.INSPECTING).done(), chore);
    }

    @Override
    Outcome work(ServerLevel level, Worker who, ForestryJob job) {
        BlockPos base = job.cell().above();
        if (!level.isLoaded(base)) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        return new Outcome.Done(List.of(survey(base)), List.of(),
            Optional.of(new Xp(ForestryContent.trade(), 1)));
    }

    private static WorkNoise survey(BlockPos at) {
        BlockPos cell = at.immutable();
        return (level, emitter) -> {
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, cell.getX() + 0.5D, cell.getY() + 0.5D,
                cell.getZ() + 0.5D, 4, 0.45D, 0.45D, 0.45D, 0.0D);
            level.playSound(null, cell, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.AMBIENT, 0.35F, 1.25F);
        };
    }
}
