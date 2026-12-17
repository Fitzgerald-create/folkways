package io.github.izakyl.folkways.core.output.api;

import io.github.izakyl.folkways.core.quality.api.QualityId;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.util.RandomSource;

/**
 * Extension point for deciding a settled unit's quality before delivery. The default keeps every unit ordinary;
 * {@link #of(QualityRoll)} plugs the per-unit premium roll into this hook. Returning empty keeps the unit ordinary.
 */
@FunctionalInterface
public interface PremiumRoll {

    PremiumRoll NONE = (index, unit, random) -> Optional.empty();

    Optional<QualityId> quality(int index, OutputBatch.Unit unit, RandomSource random);

    /** Adapts a per-unit {@link QualityRoll} to this hook. */
    static PremiumRoll of(QualityRoll roll) {
        Objects.requireNonNull(roll, "roll");
        return (index, unit, random) -> roll.roll(index, unit.item(), random);
    }
}
