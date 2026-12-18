package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.output.api.FacilityOutput;
import io.github.izakyl.folkways.core.output.api.OutputBatch;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.util.RandomSource;

/**
 * One automatic mine production cycle settled through M21: the data-pack profile rolls its entries and counts,
 * size and facility effects adjust counts, the facility level supplies the baseline bonus and premium chance, the
 * premium roll marks quality, and the per-cycle cap trims the batch. No byproducts are added and nothing is
 * materialized from broken ore blocks.
 */
final class MineProduction {

    private MineProduction() {
    }

    static Optional<OutputBatch> settle(UUID zone, int grade, int cycleIndex, double sizeFactor, int maxUnits,
            long seed) {
        WorkContext context = new WorkContext(zone, MineContent.ID, Optional.empty(),
            Optional.of(MineContent.WORK), new OutputCycle(Math.max(0, cycleIndex)), Optional.empty(),
            Optional.empty());
        List<OutputModifier> modifiers = new ArrayList<>(
            FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, grade));
        if (Math.abs(sizeFactor - 1.0D) > 1.0E-9D) {
            modifiers.add(OutputModifier.multiply(MineContent.MODIFIER_SOURCE, OutputModifier.Target.COUNT,
                Math.max(0.0D, sizeFactor), OutputModifier.Scope.facility(MineContent.ID)));
        }
        RandomSource random = RandomSource.create(seed);
        Optional<OutputBatch> settled = FacilityOutput.settle(FacilityOutputs.MINE, context, modifiers, random);
        if (settled.isEmpty()) {
            return Optional.empty();
        }
        OutputBatch batch = settled.get();
        QualityRoll roll = QualityRoll.forFacility(context.premiumChanceContext(), grade,
            FacilityEffects.premiumChanceModifiers());
        batch = batch.roll(roll, random);
        int cap = Math.max(0, Math.min(maxUnits, io.github.izakyl.folkways.core.output.api.OutputProfile.MAX_COUNT));
        if (batch.totalUnits() > cap) {
            batch = new OutputBatch(batch.context(), batch.units().subList(0, cap));
        }
        return Optional.of(batch);
    }
}
