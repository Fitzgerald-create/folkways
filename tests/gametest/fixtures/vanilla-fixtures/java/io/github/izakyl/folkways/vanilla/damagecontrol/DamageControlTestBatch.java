package io.github.izakyl.folkways.vanilla.damagecontrol;

import io.github.izakyl.folkways.core.testing.SharedStateGuard;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

/**
 * Shared batches predate the game-wide damage control switch, so they run with damage control on.
 * The switch's own tests each run in a batch of their own at the disabled default; batches run one
 * after another, so the shared batch setting never overlaps them.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
public final class DamageControlTestBatch {

    private DamageControlTestBatch() {
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(DamageControlTestBatch.class);
    }

    @BeforeBatch(batch = "defaultBatch")
    public static void enableForSharedBatch(ServerLevel level) {
        FolkwaysVanillaConfig.setDamageControlDisabled(false);
    }

    @AfterBatch(batch = "defaultBatch")
    public static void restoreAfterSharedBatch(ServerLevel level) {
        FolkwaysVanillaConfig.setDamageControlDisabled(true);
        SharedStateGuard.check(level, "defaultBatch");
    }

    @BeforeBatch(batch = "damage_control_setting_default")
    public static void beforeDefaultSettingTest(ServerLevel level) {
        FolkwaysVanillaConfig.setDamageControlDisabled(true);
    }

    @AfterBatch(batch = "damage_control_setting_default")
    public static void afterDefaultSettingTest(ServerLevel level) {
        FolkwaysVanillaConfig.setDamageControlDisabled(true);
        SharedStateGuard.check(level, "damage_control_setting_default");
    }

    @BeforeBatch(batch = "damage_control_setting_switch")
    public static void beforeSwitchTest(ServerLevel level) {
        FolkwaysVanillaConfig.setDamageControlDisabled(true);
    }

    @AfterBatch(batch = "damage_control_setting_switch")
    public static void afterSwitchTest(ServerLevel level) {
        FolkwaysVanillaConfig.setDamageControlDisabled(true);
        SharedStateGuard.check(level, "damage_control_setting_switch");
    }
}
