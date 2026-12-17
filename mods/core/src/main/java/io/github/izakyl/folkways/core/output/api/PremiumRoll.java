package io.github.izakyl.folkways.core.output.api;

import io.github.izakyl.folkways.core.quality.api.QualityId;
import java.util.Optional;
import net.minecraft.util.RandomSource;

/**
 * Extension point for deciding a settled unit's quality before delivery. W4 exposes only the hook: the default
 * keeps every unit ordinary and the quality roll itself plugs in here. Returning empty keeps the unit ordinary.
 */
@FunctionalInterface
public interface PremiumRoll {

    PremiumRoll NONE = (index, unit, random) -> Optional.empty();

    Optional<QualityId> quality(int index, OutputBatch.Unit unit, RandomSource random);
}
