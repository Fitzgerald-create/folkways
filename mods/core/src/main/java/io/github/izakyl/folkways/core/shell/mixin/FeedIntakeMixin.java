package io.github.izakyl.folkways.core.shell.mixin;

import io.github.izakyl.folkways.core.feed.api.FeedIntake;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Guards item-handler capabilities at facility feed storage so automation can only insert feed. */
@Mixin(value = BlockCapability.class, remap = false)
public abstract class FeedIntakeMixin {

    @Inject(method = "getCapability", at = @At("RETURN"), cancellable = true, remap = false)
    private void folkways$guardFeedIntake(Level level, BlockPos pos, BlockState state, BlockEntity blockEntity,
            Object context, CallbackInfoReturnable<Object> cir) {
        Object value = cir.getReturnValue();
        if (!(value instanceof IItemHandler handler) || !(level instanceof ServerLevel server)
                || (Object) this != Capabilities.ItemHandler.BLOCK) {
            return;
        }
        IItemHandler guarded = FeedIntake.guard(server, pos, handler);
        if (guarded != handler) {
            cir.setReturnValue(guarded);
        }
    }
}
