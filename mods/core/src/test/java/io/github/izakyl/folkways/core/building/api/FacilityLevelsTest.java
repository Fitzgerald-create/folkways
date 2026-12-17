package io.github.izakyl.folkways.core.building.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import java.util.List;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.Test;

public final class FacilityLevelsTest {

    @Test
    public void defaultTierMappingCoversZeroThroughFour() {
        assertEquals(0, FacilityLevels.levelForTier(0));
        assertEquals(0, FacilityLevels.levelForTier(1));
        assertEquals(1, FacilityLevels.levelForTier(2));
        assertEquals(1, FacilityLevels.levelForTier(3));
        assertEquals(2, FacilityLevels.levelForTier(4));
        assertEquals(0, FacilityLevels.levelForTier(-1));
        assertEquals(2, FacilityLevels.levelForTier(9));
        assertEquals(FacilityLevels.DEFAULT_TIER_LEVELS, FolkwaysConfig.facilityTierLevels());
    }

    @Test
    public void customTierMappingIsHonouredAndValidated() {
        List<Integer> custom = List.of(0, 1, 2, 2, 2);
        assertEquals(0, FacilityLevels.levelForTier(0, custom));
        assertEquals(1, FacilityLevels.levelForTier(1, custom));
        assertEquals(2, FacilityLevels.levelForTier(2, custom));
        assertEquals(2, FacilityLevels.levelForTier(9, custom));
        assertEquals(1, FacilityLevels.levelForTier(2, List.of()));
        assertThrows(IllegalArgumentException.class, () -> FacilityLevels.levelForTier(0, List.of(0, 3)));
        assertThrows(IllegalArgumentException.class, () -> FacilityLevels.levelForTier(0, List.of(-1)));
    }

    @Test
    public void defaultOutputBonusesFollowLevels() {
        assertEquals(0.0D, FacilityLevels.outputBonus(0), 1e-9D);
        assertEquals(0.10D, FacilityLevels.outputBonus(1), 1e-9D);
        assertEquals(0.20D, FacilityLevels.outputBonus(2), 1e-9D);
        assertEquals(0.0D, FacilityLevels.outputBonus(-1), 1e-9D);
        assertEquals(0.20D, FacilityLevels.outputBonus(8), 1e-9D);
        assertEquals(FacilityLevels.DEFAULT_OUTPUT_BONUSES, FolkwaysConfig.facilityLevelOutputBonuses());
        List<Double> custom = List.of(0.0D, 0.05D, 0.15D);
        assertEquals(0.05D, FacilityLevels.outputBonus(1, custom), 1e-9D);
        assertEquals(0.15D, FacilityLevels.outputBonus(2, custom), 1e-9D);
        assertThrows(IllegalArgumentException.class, () -> FacilityLevels.outputBonus(1, List.of(0.0D, 1.5D)));
    }

    @Test
    public void titlesCarryTheLevelNumberAndName() {
        for (int level = 0; level <= FacilityLevels.MAX_LEVEL; level++) {
            assertEquals("folkways.level." + level,
                ((TranslatableContents) FacilityLevels.title(level).getContents()).getKey());
        }
        assertEquals(FacilityLevels.MAX_LEVEL, FacilityLevels.clamp(9));
        assertEquals(FacilityLevels.MIN_LEVEL, FacilityLevels.clamp(-1));
    }
}
