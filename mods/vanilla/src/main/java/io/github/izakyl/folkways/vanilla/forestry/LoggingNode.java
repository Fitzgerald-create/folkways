package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.facility.api.Facilities;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.work.api.Amount;
import io.github.izakyl.folkways.core.work.api.LaborRefusal;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.ToolNeed;
import io.github.izakyl.folkways.core.work.api.ToolUse;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.core.work.support.BreakingProgress;
import io.github.izakyl.folkways.core.work.support.Leaves;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.farming.Felling;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.ItemAbilities;

/** Felling one selected tree: logs are the sole main output and are settled through M21, then stowed. */
class LoggingNode extends ForestryNode {

    private static final int CANOPY_KINDS = 5;
    private static final ToolNeed AXE = new ToolNeed.Ability(ItemAbilities.AXE_DIG);
    private static final ItemSpec LOGS = ItemSpec.of(ItemTags.LOGS);

    LoggingNode(Chore chore) {
        this(chore, ForestryContent.LOGGING);
    }

    LoggingNode(Chore chore, ResourceLocation doing) {
        super(ForestryNode.declare(chore, Workload.Once.of(
                ForestryContent.ticksFor(ForestryContent.LOG_TICKS_PER_LOG, chore.job().cells().size()
                    + chore.job().canopy().size()
                        * (double) ForestryContent.LOG_TICKS_PER_LEAF / ForestryContent.LOG_TICKS_PER_LOG),
                FarmingContent::haste))
            .tools(ToolUse.preferred(AXE)).gesture(BreakingProgress.MINING)
            .focus(chore.job().cells().getFirst())
            .leaves(leaves(chore)).doing(doing).done(), chore);
    }

    private static List<Amount> leaves(Chore chore) {
        List<Amount> left = new ArrayList<>(List.of(new Amount(LOGS, chore.job().cells().size())));
        left.addAll(Leaves.room(Math.min(CANOPY_KINDS, chore.job().canopy().size())));
        return left;
    }

    @Override
    Outcome work(ServerLevel level, Worker who, ForestryJob tree) {
        List<ItemStack> logDrops = new ArrayList<>();
        List<WorkNoise> heard = new ArrayList<>();
        Set<Block> voiced = new HashSet<>();
        if (java.util.stream.Stream.concat(tree.cells().stream(), tree.canopy().stream())
                .anyMatch(cell -> Facilities.protectedAt(level, cell))) {
            return Outcome.failed(LaborRefusal.PROTECTED_FACILITY);
        }
        for (BlockPos vine : tree.canopy()) {
            if (!level.isLoaded(vine)) {
                continue;
            }
            BlockState state = level.getBlockState(vine);
            if (!Felling.attachment(state)) {
                continue;
            }
            takeLogs(level, who, AXE, vine, state, logDrops);
            shed(heard, voiced, vine, state);
        }
        int cut = 0;
        for (BlockPos cell : tree.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            BlockState state = level.getBlockState(cell);
            if (!state.is(BlockTags.LOGS)) {
                continue;
            }
            ResourceLocation log = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            if (!ForestryTrees.matches(tree.species(), log)) {
                continue;
            }
            takeLogs(level, who, AXE, cell, state, logDrops);
            shed(heard, voiced, cell, state);
            cut++;
        }
        for (BlockPos leaf : tree.canopy()) {
            if (!level.isLoaded(leaf)) {
                continue;
            }
            BlockState state = level.getBlockState(leaf);
            if (!Felling.leaf(state)) {
                continue;
            }
            takeLogs(level, who, AXE, leaf, state, logDrops);
            shed(heard, voiced, leaf, state);
        }
        if (cut == 0 && logDrops.isEmpty()) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        List<ItemStack> settled = mainOutput(level, FacilityOutputs.FORESTRY, mergeProduced(logDrops));
        List<ItemStack> left = stow(level, tree, settled);
        return new Outcome.Done(List.copyOf(heard), left, Optional.of(new Xp(ForestryContent.trade(), Math.max(1, cut))));
    }

    // Leaves and attached growth shed their foliage without becoming secondary products; only logs are output.
    private static void takeLogs(ServerLevel level, Worker who, ToolNeed axe, BlockPos cell, BlockState state,
            List<ItemStack> logDrops) {
        List<ItemStack> drops = ForestryTrees.take(level, who.body(), cell, state, who.held(axe));
        for (ItemStack stack : drops) {
            if (!stack.isEmpty() && stack.is(ItemTags.LOGS)) {
                logDrops.add(stack);
            }
        }
    }

    // Each settled log goes into the facility's existing storage blocks when it has any; what does not fit returns
    // to the worker's pack, which keeps the no-storage path working.
    private static List<ItemStack> stow(ServerLevel level, ForestryJob tree, List<ItemStack> settled) {
        if (tree.stores().isEmpty()) {
            return List.copyOf(settled);
        }
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack stack : settled) {
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack copy = stack.copy();
            ForestryStore.deposit(level, tree.stores(), copy);
            if (!copy.isEmpty()) {
                left.add(copy);
            }
        }
        return List.copyOf(left);
    }

    private static void shed(List<WorkNoise> heard, Set<Block> voiced, BlockPos cell, BlockState state) {
        heard.add(WorkNoise.crumbs(cell, state));
        if (voiced.add(state.getBlock())) {
            heard.add(WorkNoise.crack(cell, state));
        }
    }
}
