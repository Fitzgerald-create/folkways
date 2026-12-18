package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import io.github.izakyl.folkways.core.work.api.Amount;
import io.github.izakyl.folkways.core.work.api.Need;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class MilkNode extends AnimalNode {

    private final Herd herd;

    MilkNode(WorkSite at, Stances stances, UUID cow, Herd herd) {
        this(at, stances, cow, herd, Optional.empty(), 1.0D);
    }

    MilkNode(WorkSite at, Stances stances, UUID cow, Herd herd, Optional<UUID> facility) {
        this(at, stances, cow, herd, facility, 1.0D);
    }

    MilkNode(WorkSite at, Stances stances, UUID cow, Herd herd, Optional<UUID> facility, double feedFactor) {
        this(at, stances, cow, herd, facility, feedFactor, QualityFeedRule.inactive());
    }

    MilkNode(WorkSite at, Stances stances, UUID cow, Herd herd, Optional<UUID> facility, double feedFactor,
            QualityFeedRule qualityRule) {
        super(declare(at, stances, facility), cow, herd.made(), facility, feedFactor, qualityRule);
        this.herd = herd;
    }

    private static NodeSpec declare(WorkSite at, Stances stances, Optional<UUID> facility) {
        NodeSpec.Builder builder = NodeSpec.of(UUID.randomUUID(), PastureContent.ID, at, stances,
                Workload.Once.of(MilkHost.LABOR_TICKS, PastureContent::haste))
            .needs(new Need(MilkHost.BUCKET, 1))
            .gives(new Amount(MilkHost.MILK, 1))
            .vocation(PastureContent.trade())
            .gesture(WorkGesture.SWING)
            .focus(at.cell())
            .doing(PastureContent.MILKING);
        facility.ifPresent(builder::facility);
        return builder.done();
    }

    @Override
    Outcome work(ServerLevel level, Worker who, Animal beast) {
        if (beast.isBaby()) {
            return refuse(PastureRefusal.NOTHING_TO_TAKE);
        }
        herd.milked(animal(), level.getGameTime());
        return new Outcome.Done(List.of(PastureNoise.MILKED),
            mainOutput(level, FacilityOutputs.PASTURE, List.of(new ItemStack(Items.MILK_BUCKET))),
            Optional.of(new Xp(PastureContent.trade(), 1)));
    }
}
