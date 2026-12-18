package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.plan.api.Intent;
import io.github.izakyl.folkways.core.plan.api.Produce;
import io.github.izakyl.folkways.core.plan.api.Refinement;
import io.github.izakyl.folkways.core.plan.api.Workshop;
import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import java.util.List;
import java.util.UUID;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

record MilkHost(Quarry cow, Herd herd, UUID facility, DoubleSupplier feedFactor,
                Supplier<QualityFeedRule> qualityRule) implements Workshop {

    MilkHost(Quarry cow, Herd herd, UUID facility, DoubleSupplier feedFactor) {
        this(cow, herd, facility, feedFactor, QualityFeedRule::inactive);
    }

    MilkHost {
        qualityRule = qualityRule == null ? QualityFeedRule::inactive : qualityRule;
    }

    static final ItemSpec BUCKET = ItemSpec.of(BuiltInRegistries.ITEM.getKey(Items.BUCKET));
    static final ItemSpec MILK = ItemSpec.of(BuiltInRegistries.ITEM.getKey(Items.MILK_BUCKET));

    static final int LABOR_TICKS = 20;

    @Override
    public ResourceLocation id() {
        return PastureContent.ID;
    }

    @Override
    public UUID key() {
        return cow.subject();
    }

    @Override
    public WorkSite site() {
        return cow.at();
    }

    @Override
    public List<Refinement.Change> options(Intent intent, Grown graph) {
        if (!(intent instanceof Produce produce) || !produce.wanted().admits(MILK)) {
            return List.of();
        }
        QualityFeedRule rule = qualityRule.get();
        return List.of(Refinement.Change.of(
            Grown.of(new MilkNode(cow.at(), cow.stances(), cow.subject(), herd, java.util.Optional.of(facility),
                feedFactor == null ? 1.0D : feedFactor.getAsDouble(),
                rule == null ? QualityFeedRule.inactive() : rule))));
    }
}
