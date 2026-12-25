package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.DataVersion;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import io.github.izakyl.folkways.core.base.persist.upgrade.Upgrades;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmingUpgradeGameTests {

    private static final String FARMING = "folkways_vanilla:farming";

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmingUpgradeGameTests.class);
    }

    private static CompoundTag colony(CompoundTag keeps) {
        CompoundTag colony = new CompoundTag();
        colony.put("keeps", keeps);
        return colony;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void v10SeedsCropPlansForExistingFarmsAndIsIdempotent(GameTestHelper helper) {
        helper.assertValueEqual(DataVersion.CURRENT, 35, "schedule-derived fatigue and the upstream migrations raise the data version to thirty-five");

        CompoundTag keeps1 = new CompoundTag();
        CompoundTag farm1 = new CompoundTag();
        farm1.putInt("made_marker", 42);
        keeps1.put(FARMING, farm1);
        CompoundTag keeps2 = new CompoundTag();
        CompoundTag farm2 = new CompoundTag();
        CompoundTag existingPlans = new CompoundTag();
        existingPlans.putInt("format", 99);
        existingPlans.putInt("marker", 7);
        farm2.put("plans", existingPlans);
        keeps2.put(FARMING, farm2);
        CompoundTag keeps3 = new CompoundTag();
        CompoundTag other = new CompoundTag();
        other.putInt("x", 1);
        keeps3.put("folkways_vanilla:other", other);

        ListTag colonies = new ListTag();
        colonies.add(colony(keeps1));
        colonies.add(colony(keeps2));
        colonies.add(colony(keeps3));
        CompoundTag raw = new CompoundTag();
        raw.put("colonies", colonies);

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 9);
        ListTag upgraded = raw.getList("colonies", Tag.TAG_COMPOUND);
        CompoundTag firstFarming = upgraded.getCompound(0).getCompound("keeps").getCompound(FARMING);
        helper.assertTrue(firstFarming.contains("plans", Tag.TAG_COMPOUND),
            "an existing farm gains an empty crop-plan store");
        CompoundTag plans = firstFarming.getCompound("plans");
        helper.assertValueEqual(plans.getInt("format"), 1, "the plan store carries format one");
        helper.assertTrue(plans.getList("plans", Tag.TAG_COMPOUND).isEmpty(), "no plans are invented");
        helper.assertTrue(plans.getList("rotations", Tag.TAG_COMPOUND).isEmpty(), "no rotations are invented");
        helper.assertValueEqual(firstFarming.getInt("made_marker"), 42, "existing farming state is preserved");

        CompoundTag secondPlans = upgraded.getCompound(1).getCompound("keeps").getCompound(FARMING)
            .getCompound("plans");
        helper.assertValueEqual(secondPlans.getInt("format"), 99, "a farm that already has plans keeps them");
        helper.assertValueEqual(secondPlans.getInt("marker"), 7, "existing plan entries are untouched");
        CompoundTag thirdKeeps = upgraded.getCompound(2).getCompound("keeps");
        helper.assertFalse(thirdKeeps.contains(FARMING), "colonies without farming gain nothing");
        helper.assertTrue(thirdKeeps.contains("folkways_vanilla:other"), "other keeps stay intact");

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 9);
        CompoundTag again = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0).getCompound("keeps")
            .getCompound(FARMING).getCompound("plans");
        helper.assertTrue(plans.equals(again), "running the v10 step again changes nothing");
        helper.succeed();
    }
}
