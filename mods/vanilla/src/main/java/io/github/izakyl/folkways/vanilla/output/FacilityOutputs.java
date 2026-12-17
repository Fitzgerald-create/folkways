package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.output.api.FacilityOutput;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

/**
 * The native facilities' main output settlement: their items come from the world (a harvest, an animal product, a
 * catch), so each produced stack is materialized into the M21 output batch instead of being drawn from a profile.
 * Every facility starts at level 0 (the 0.5% baseline) until W12 maps levels, and no premium-chance modifiers are
 * passed until W11 aggregates building effects.
 */
public final class FacilityOutputs {

    public static final int LEVEL_BEFORE_W12 = 0;

    public static final UUID UNATTACHED = new UUID(0L, 0L);

    public static final OutputSource FARM = new NativeSource(FarmingContent.PLOT);
    public static final OutputSource PASTURE = new NativeSource(PastureContent.PASTURE);
    public static final OutputSource APIARY = new NativeSource(PastureContent.APIARY);
    public static final OutputSource FISHERY = new NativeSource(FishingContent.FISHERY);

    private FacilityOutputs() {
    }

    private record NativeSource(ResourceLocation facilityType) implements OutputSource {

        @Override
        public Optional<ResourceLocation> profile(WorkContext context) {
            return Optional.empty();
        }
    }

    /** Settles produced stacks through count modifiers (none yet) and the facility's per-unit quality roll. */
    public static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            ResourceLocation work, List<ItemStack> produced) {
        WorkContext context = context(level, source, facility, work);
        QualityRoll roll = QualityRoll.forFacility(context.premiumChanceContext(), LEVEL_BEFORE_W12, List.of());
        return FacilityOutput.settleProduced(source, context, List.of(), produced, roll, level.random);
    }

    static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            ResourceLocation work, List<ItemStack> produced, QualityRoll roll, RandomSource random) {
        return FacilityOutput.settleProduced(source, context(level, source, facility, work), List.of(), produced,
            roll, random);
    }

    static WorkContext context(ServerLevel level, OutputSource source, Optional<UUID> facility,
            ResourceLocation work) {
        return new WorkContext(facility.orElse(UNATTACHED), source.facilityType(), Optional.empty(),
            Optional.ofNullable(work), new OutputCycle(Math.max(0L, level.getGameTime())));
    }
}
