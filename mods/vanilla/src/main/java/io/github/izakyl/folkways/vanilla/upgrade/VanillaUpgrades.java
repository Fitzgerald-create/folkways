package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Upgrades;

public final class VanillaUpgrades {
    private VanillaUpgrades() {
    }

    public static void register() {
        V3_Namespaces.register();
        Upgrades.part("vanilla/innate_traits", new V7_InnateTraits());
        Upgrades.part("vanilla/mood_memories", new V7_MoodMemories());
        Upgrades.part("vanilla/equipment", new V4_EquipmentProfiles());
        // After core/facilities, which writes the facility parameters this adds to.
        Upgrades.part("vanilla/compost_settings", new V5_CompostSettings());
        Upgrades.part("vanilla/plot_seed_reserves", new V8_PlotSeedReserves());
        Upgrades.part("vanilla/seed_grassland", new V8_SeedGrassland());
        Upgrades.part("vanilla/farming_plans", new V10_CropPlans());
        Upgrades.part("vanilla/farm_traits", new V36_FarmTraits());
        Upgrades.part("vanilla/crop_plan_modes", new V37_CropPlanModes());
        Upgrades.part("vanilla/crop_plan_periods", new V38_CropPlanPeriods());
        Upgrades.part("vanilla/shed_premium_seeds", new V39_ShedPremiumSeeds());
        Upgrades.part("vanilla/farm_events", new V40_FarmEvents());
        Upgrades.part("vanilla/resident_shifts", new V32_ResidentShifts());
        Upgrades.part("vanilla/schedule_fatigue", new V33_ScheduleFatigue());
    }
}
