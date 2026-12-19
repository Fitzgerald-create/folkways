package io.github.izakyl.folkways.vanilla.damagecontrol;

import io.github.izakyl.folkways.core.build.api.BuildingCompletion;
import io.github.izakyl.folkways.core.card.api.notice.Notice;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.front.api.ui.GameToggle;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.ui.UiRegistrations;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class DamageControlSettingGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(DamageControlSettingGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core",
        batch = "damage_control_setting_default")
    public static void damageControlIsDisabledByDefaultAndCreatesNoAutomaticZone(GameTestHelper helper) {
        FolkwaysVanillaConfig.setDamageControlDisabled(true);
        var declared = (ModConfigSpec.BooleanValue) FolkwaysVanillaConfig.SPEC.getValues()
            .get("damageControl.disabled");
        helper.assertTrue(declared.getDefault(), "the server config declares damage control off by default");
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        Cleanup.on(helper, colony::raze);
        GameToggle toggle = setting();
        helper.assertTrue(toggle.read().getAsBoolean(), "the game setting starts disabling damage control");
        helper.assertValueEqual(toggle.labelKey(), DamageControlContent.DISABLE_SETTING,
            "the game setting carries its settings page key");
        helper.assertTrue(toggle.tooltipKey().isPresent(), "the game setting explains itself");
        var at = helper.absolutePos(new BlockPos(2, 1, 2));
        level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        helper.assertValueEqual(BuildingCompletion.publish(colony, level, at, new Vec3i(1, 1, 1)),
            BuildingCompletion.Result.UNAVAILABLE, "a disabled setting leaves completed buildings unprotected");
        helper.assertTrue(ColonyFront.of(colony).zonesIn(level).isEmpty(), "no automatic zone is added");
        var zone = ColonyFront.of(colony).addZone(level, DamageControlContent.ID, Set.of(at),
            ColonySettings.empty().with("repair", new ColonySettings.Value.Flag(true))).orElseThrow();
        var presence = colony.service(DamageControlContent.ID, DamageControlPresence.class).orElseThrow();
        var refused = presence.record(zone.id(), colony.view(level));
        helper.assertValueEqual(refused.refusal().map(Notice::key).orElse(""),
            "folkways.refusal.damage_control.disabled", "a disabled setting refuses a new baseline");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core",
        batch = "damage_control_setting_switch")
    public static void switchingTheGameSettingTakesEffectWithoutReloading(GameTestHelper helper) {
        FolkwaysVanillaConfig.setDamageControlDisabled(true);
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        Cleanup.on(helper, colony::raze);
        var at = helper.absolutePos(new BlockPos(2, 1, 2));
        level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        GameToggle toggle = setting();
        toggle.write().accept(false);
        helper.assertFalse(FolkwaysVanillaConfig.damageControlDisabled(), "the setting turns damage control on");
        helper.assertFalse(toggle.read().getAsBoolean(), "the switch reports damage control enabled");
        helper.assertValueEqual(BuildingCompletion.publish(colony, level, at, new Vec3i(1, 1, 1)),
            BuildingCompletion.Result.CREATED, "an enabled setting protects a completed building");
        var presence = colony.service(DamageControlContent.ID, DamageControlPresence.class).orElseThrow();
        var cell = WorldPos.of(level, at);
        var stone = ResourceLocation.withDefaultNamespace("stone");
        helper.assertTrue(presence.restores(cell, stone), "the recorded building is protected");
        toggle.write().accept(true);
        helper.assertTrue(FolkwaysVanillaConfig.damageControlDisabled(), "the setting disables damage control");
        helper.assertTrue(toggle.read().getAsBoolean(), "the switch reports damage control disabled");
        helper.assertFalse(presence.restores(cell, stone), "protection stops at once");
        presence.tick(level.getServer());
        helper.assertTrue(presence.goals(colony.view(level)).isEmpty(), "no damage control work is offered");
        helper.assertValueEqual(BuildingCompletion.publish(colony, level, at.offset(3, 0, 0),
            new Vec3i(1, 1, 1)), BuildingCompletion.Result.UNAVAILABLE,
            "new buildings get no automatic zone while disabled");
        toggle.write().accept(false);
        presence.tick(level.getServer());
        helper.assertTrue(presence.restores(cell, stone), "switching back on restores protection");
        helper.assertValueEqual(BuildingCompletion.publish(colony, level, at.offset(3, 0, 0),
            new Vec3i(1, 1, 1)), BuildingCompletion.Result.CREATED,
            "new buildings are protected again");
        helper.succeed();
    }

    private static GameToggle setting() {
        return UiRegistrations.settings().stream()
            .filter(setting -> setting.id().equals(
                ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "disable_damage_control")))
            .findFirst().orElseThrow();
    }
}
