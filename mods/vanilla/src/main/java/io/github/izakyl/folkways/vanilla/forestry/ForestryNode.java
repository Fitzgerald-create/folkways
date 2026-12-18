package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.facility.api.Facilities;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.resident.api.RefusalKind;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.LaborRefusal;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Readiness;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

abstract class ForestryNode implements Node {

    record Chore(UUID id, ForestryJob job, ForestryChores tending, Optional<UUID> facility) {

        Chore {
            facility = facility == null ? Optional.empty() : facility;
        }

        Chore(UUID id, ForestryJob job, ForestryChores tending) {
            this(id, job, tending, Optional.of(job.zone()));
        }

        boolean hasParcel() {
            return job.hasParcel();
        }
    }

    private final NodeSpec spec;
    private final Chore chore;

    ForestryNode(NodeSpec spec, Chore chore) {
        this.spec = spec;
        this.chore = chore;
    }

    static NodeSpec.Builder declare(Chore chore, Workload workload) {
        ForestryJob job = chore.job();
        NodeSpec.Builder builder = NodeSpec.of(chore.id(), ForestryContent.ID, new WorkSite.AtBlock(job.ground()),
                job.footings(), workload)
            .vocation(ForestryContent.trade())
            .gesture(WorkGesture.SWING)
            .focus(job.cell())
            .facility(job.zone());
        chore.facility().ifPresent(builder::facility);
        return builder;
    }

    final Chore chore() {
        return chore;
    }

    @Override
    public final NodeSpec spec() {
        return spec;
    }

    @Override
    public final Optional<RefusalKind> planned(ServerLevel level) {
        return planned(level, why -> { });
    }

    @Override
    public final Optional<RefusalKind> planned(ServerLevel level, Consumer<RefusalKind> fail) {
        if (!chore.tending().permits(chore)) {
            return Optional.of(FarmRefusal.GROUND_TAKEN);
        }
        chore.tending().planned(chore, fail);
        return Optional.empty();
    }

    @Override
    public final void ended(ServerLevel level, Ending how) {
        chore.tending().ended(chore, how);
    }

    @Override
    public final Readiness readiness(ServerLevel level) {
        return Readiness.of(level.isLoaded(chore.job().cell()));
    }

    @Override
    public final Outcome commit(ServerLevel level, Worker who) {
        if (!chore.tending().permits(chore)) {
            return refuse(FarmRefusal.GROUND_TAKEN);
        }
        ForestryJob job = chore.job();
        Outcome done = java.util.stream.Stream.concat(job.cells().stream(), job.canopy().stream())
            .anyMatch(cell -> Facilities.protectedAt(level, cell))
            ? Outcome.failed(LaborRefusal.PROTECTED_FACILITY) : work(level, who, job);
        PastDay made = chore.tending().made();
        if (done instanceof Outcome.Done finished) {
            WorldPos plot = job.ground().at(job.cell());
            made.record(plot, finished.made(), level.getGameTime());
            made.spent(plot, spentOf(who.supplied(), finished.unused()), level.getGameTime());
        }
        return done;
    }

    private static List<ItemStack> spentOf(List<ItemStack> supplied, List<ItemStack> unused) {
        List<ItemStack> spent = new ArrayList<>(supplied.size());
        supplied.forEach(stack -> spent.add(stack.copy()));
        for (ItemStack back : unused) {
            int left = back.getCount();
            for (ItemStack stack : spent) {
                if (left <= 0) {
                    break;
                }
                if (ItemStack.isSameItemSameComponents(stack, back)) {
                    int taken = Math.min(left, stack.getCount());
                    stack.shrink(taken);
                    left -= taken;
                }
            }
        }
        return spent;
    }

    final List<ItemStack> mainOutput(ServerLevel level, OutputSource source, List<ItemStack> produced) {
        ForestryJob job = chore.job();
        Optional<UUID> facility = Optional.of(job.zone());
        if (job.hasParcel()) {
            return FacilityOutputs.settle(level, source, facility, job.cell(), spec.doing(),
                Optional.of(job.parcelRole()), Optional.of(job.parcelId()), produced);
        }
        return FacilityOutputs.settle(level, source, facility, job.cell(), spec.doing(), produced);
    }

    // Merges identical produced stacks into one before M21 settlement so an output-count bonus applies to the
    // whole batch instead of rounding away on one-log stacks.
    static List<ItemStack> mergeProduced(List<ItemStack> produced) {
        List<ItemStack> merged = new ArrayList<>();
        for (ItemStack stack : produced) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ItemStack match = null;
            for (ItemStack held : merged) {
                if (ItemStack.isSameItemSameComponents(held, stack)) {
                    match = held;
                    break;
                }
            }
            if (match == null) {
                merged.add(stack.copy());
            } else {
                match.grow(stack.getCount());
            }
        }
        return List.copyOf(merged);
    }

    // Plants the job's target sapling on every cell it names, using one supplied sapling per planted cell.
    final Outcome plant(ServerLevel level, Worker who, ForestryJob job) {
        ItemSpec seedSpec = ItemSpec.of(ForestryTrees.canonical(job.species()));
        List<ItemStack> seeds = who.supplied().stream().map(ItemStack::copy)
            .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        List<WorkNoise> heard = new ArrayList<>();
        if (!level.isLoaded(job.cell()) || !ForestryTrees.canPlant(level, job.cell(), job.species())) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        boolean barren = false;
        for (BlockPos ground : job.cells()) {
            BlockPos base = ground.above();
            if (!level.isLoaded(base)) {
                barren = true;
                continue;
            }
            if (!ForestryTrees.canPlant(level, ground, job.species())) {
                barren = true;
                continue;
            }
            ItemStack seed = seeds.stream().filter(stack -> !stack.isEmpty() && Goods.matches(stack, seedSpec))
                .findFirst().orElse(ItemStack.EMPTY);
            if (seed.isEmpty() || !ForestryTrees.place(level, ground, job.species())) {
                barren = true;
                continue;
            }
            seed.shrink(1);
            heard.add(WorkNoise.placed(base, level.getBlockState(base)));
        }
        if (heard.isEmpty()) {
            return barren ? refuse(FarmRefusal.NOTHING_TO_WORK)
                : new Outcome.Done(List.of(), List.of(), Optional.empty(), who.supplied());
        }
        return new Outcome.Done(List.copyOf(heard), List.of(),
            Optional.of(new Xp(ForestryContent.trade(), heard.size())),
            seeds.stream().filter(stack -> !stack.isEmpty()).toList());
    }

    abstract Outcome work(ServerLevel level, Worker who, ForestryJob job);

    final Outcome refuse(FarmRefusal why) {
        return Outcome.failed(why);
    }
}
