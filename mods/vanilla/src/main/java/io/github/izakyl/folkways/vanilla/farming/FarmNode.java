package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.work.support.WorkerTopics;
import io.github.izakyl.folkways.core.work.api.LaborRefusal;
import io.github.izakyl.folkways.core.facility.api.Facilities;
import io.github.izakyl.folkways.core.resident.api.RefusalKind;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Readiness;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

abstract class FarmNode implements Node {

    // One cell's work, done from anywhere in reach of it; the parcel role and id scope its effects.
    record Chore(UUID id, Crop crop, Job job, FieldChores tending, Optional<UUID> facility, String parcelRole,
            String parcelId) {

        Chore {
            facility = facility == null ? Optional.empty() : facility;
            parcelRole = parcelRole == null ? "" : parcelRole;
            parcelId = parcelId == null ? "" : parcelId;
        }

        Chore(UUID id, Crop crop, Job job, FieldChores tending, Optional<UUID> facility) {
            this(id, crop, job, tending, facility, job.parcelRole(), job.parcelId());
        }

        Chore(UUID id, Crop crop, Job job, FieldChores tending) {
            this(id, crop, job, tending, Optional.empty(), job.parcelRole(), job.parcelId());
        }

        boolean hasParcel() {
            return !parcelRole.isEmpty() && !parcelId.isEmpty();
        }
    }

    private final NodeSpec spec;
    private final Chore chore;

    FarmNode(NodeSpec spec, Chore chore) {
        this.spec = spec;
        this.chore = chore;
    }

    static NodeSpec.Builder declare(Chore chore, Workload workload) {
        Job job = chore.job();
        Workload timed = FarmTraitEffects.reduced(workload, chore.facility(), FarmingContent.PLOT,
            chore.parcelRole(), chore.parcelId());
        NodeSpec.Builder builder = NodeSpec.of(chore.id(), FarmingContent.ID, new WorkSite.AtBlock(job.ground()),
                job.footings(), timed)
            .vocation(FarmingContent.trade())
            .gesture(WorkGesture.SWING)
            .focus(job.cell());
        chore.facility().ifPresent(builder::facility);
        return builder;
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
        if (!chore.tending().permits(chore)) return Optional.of(FarmRefusal.GROUND_TAKEN);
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
        if (!chore.tending().permits(chore)) return refuse(FarmRefusal.GROUND_TAKEN);
        List<ItemStack> supplied = who.supplied();
        Job job = chore.job();
        Outcome done = java.util.stream.Stream.concat(job.cells().stream(), job.canopy().stream())
            .anyMatch(cell -> Facilities.protectedAt(level, cell))
            ? Outcome.failed(LaborRefusal.PROTECTED_FACILITY) : work(level, who, job);
        PastDay made = chore.tending().made();
        if (done instanceof Outcome.Done finished) {
            // The work gesture can aim at fruit in the canopy; its yield and costs belong to the plot cell.
            WorldPos plot = job.ground().at(job.cell());
            made.record(plot, finished.made(), level.getGameTime());
            if (this instanceof HarvestNode || this instanceof FellNode) {
                String kind = this instanceof FellNode ? "felled" : "harvest";
                WorkerTopics.items(level, who, ResourceLocation.fromNamespaceAndPath("folkways_vanilla", kind),
                    job.ground(), finished.made());
            }
            made.spent(plot, spentOf(supplied, finished.unused()), level.getGameTime());
        }
        return done;
    }

    // What the core handed over and the work did not hand back: the seed a sowing put in the ground.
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

    // The farm's main output is settled through M21 before it goes back to the core, keeping its entries and counts.
    final List<ItemStack> mainOutput(ServerLevel level, OutputSource source, List<ItemStack> produced) {
        if (chore.hasParcel()) {
            return FacilityOutputs.settle(level, source, chore.facility(), chore.job().cell(), spec.doing(),
                Optional.of(chore.parcelRole()), Optional.of(chore.parcelId()), produced);
        }
        return FacilityOutputs.settle(level, source, chore.facility(), chore.job().cell(), spec.doing(), produced);
    }

    abstract Outcome work(ServerLevel level, Worker who, Job job);

    final Outcome refuse(FarmRefusal why) {
        return Outcome.failed(why);
    }
}
