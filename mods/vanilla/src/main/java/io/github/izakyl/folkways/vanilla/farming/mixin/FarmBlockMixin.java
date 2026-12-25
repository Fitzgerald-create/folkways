package io.github.izakyl.folkways.vanilla.farming.mixin;

import io.github.izakyl.folkways.vanilla.farming.FarmSoilMoisture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Listens to farmland's natural moisture drop and lets farm trait subareas skip it. */
@Mixin(FarmBlock.class)
public abstract class FarmBlockMixin {

    @Redirect(
        method = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;"
                + "Lnet/minecraft/world/level/block/state/BlockState;I)Z",
            ordinal = 0),
        require = 1)
    private boolean folkways$traitMoistureDecay(ServerLevel level, BlockPos pos, BlockState next, int flags) {
        BlockState current = level.getBlockState(pos);
        if (current.getBlock() instanceof FarmBlock && next.getBlock() instanceof FarmBlock
            && current.hasProperty(FarmBlock.MOISTURE) && next.hasProperty(FarmBlock.MOISTURE)
            && next.getValue(FarmBlock.MOISTURE) < current.getValue(FarmBlock.MOISTURE)
            && FarmSoilMoisture.skipDecay(level, pos)) {
            return false;
        }
        return level.setBlock(pos, next, flags);
    }
}
