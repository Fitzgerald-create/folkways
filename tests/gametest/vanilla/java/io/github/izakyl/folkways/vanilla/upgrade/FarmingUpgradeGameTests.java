package io.github.izakyl.folkways.vanilla.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.DataVersion;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import io.github.izakyl.folkways.core.base.persist.upgrade.Upgrades;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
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
        helper.assertValueEqual(DataVersion.CURRENT, 39, "shed premium seeds raise the data version to thirty-nine");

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
        helper.assertValueEqual(plans.getInt("format"), 3, "the plan store reaches format three by the latest upgrade");
        helper.assertTrue(plans.getList("plans", Tag.TAG_COMPOUND).isEmpty(), "no plans are invented");
        helper.assertTrue(plans.getList("rotations", Tag.TAG_COMPOUND).isEmpty(), "no rotations are invented");
        helper.assertValueEqual(firstFarming.getInt("made_marker"), 42, "existing farming state is preserved");

        CompoundTag secondPlans = upgraded.getCompound(1).getCompound("keeps").getCompound(FARMING)
            .getCompound("plans");
        helper.assertValueEqual(secondPlans.getInt("format"), 3,
            "a farm that already has plans is carried to format three");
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

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void v36FarmTraitsAreWrittenOnceAndKeepOtherState(GameTestHelper helper) {
        CompoundTag keeps1 = new CompoundTag();
        CompoundTag farm1 = new CompoundTag();
        CompoundTag made = new CompoundTag();
        made.putInt("marker", 11);
        farm1.put("made", made);
        CompoundTag plans = new CompoundTag();
        plans.putInt("format", 1);
        farm1.put("plans", plans);
        keeps1.put(FARMING, farm1);

        CompoundTag keeps2 = new CompoundTag();
        CompoundTag farm2 = new CompoundTag();
        CompoundTag existing = new CompoundTag();
        existing.putInt("format", 1);
        existing.putInt("marker", 5);
        farm2.put("traits", existing);
        keeps2.put(FARMING, farm2);

        CompoundTag keeps3 = new CompoundTag();
        CompoundTag other = new CompoundTag();
        other.putInt("x", 2);
        keeps3.put("folkways_vanilla:other", other);

        ListTag colonies = new ListTag();
        colonies.add(colony(keeps1));
        colonies.add(colony(keeps2));
        colonies.add(colony(keeps3));
        CompoundTag raw = new CompoundTag();
        raw.put("colonies", colonies);

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 35);
        ListTag upgraded = raw.getList("colonies", Tag.TAG_COMPOUND);
        CompoundTag first = upgraded.getCompound(0).getCompound("keeps").getCompound(FARMING);
        helper.assertTrue(first.contains("traits", Tag.TAG_COMPOUND),
            "an existing farm gains an empty trait store at V36");
        CompoundTag traits = first.getCompound("traits");
        helper.assertValueEqual(traits.getInt("format"), 1, "the trait store carries format one");
        CompoundTag area = traits.getCompound("area");
        helper.assertTrue(area.getLong("grow_day") == 0L && area.getInt("grow_streak") == 0
                && area.getLong("first_day") == -1L && !area.getBoolean("first_done"),
            "the area counters start at zero: " + area);
        helper.assertTrue(traits.getList("subareas", Tag.TAG_COMPOUND).isEmpty(),
            "no subarea records are invented");
        helper.assertTrue(first.contains("made", Tag.TAG_COMPOUND)
                && first.getCompound("made").getInt("marker") == 11,
            "the existing made state is preserved");
        helper.assertTrue(first.contains("plans", Tag.TAG_COMPOUND)
                && first.getCompound("plans").getInt("format") == 3,
            "the existing crop plans are preserved and reach format three");

        CompoundTag second = upgraded.getCompound(1).getCompound("keeps").getCompound(FARMING);
        helper.assertTrue(second.getCompound("traits").equals(existing),
            "a farm that already has traits keeps them untouched");
        helper.assertFalse(upgraded.getCompound(2).getCompound("keeps").contains(FARMING),
            "colonies without farming gain nothing");

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 35);
        CompoundTag again = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0)
            .getCompound("keeps").getCompound(FARMING).getCompound("traits");
        helper.assertTrue(traits.equals(again), "running the v36 step again changes nothing");
        helper.succeed();
    }

    private static CompoundTag planEntry(UUID zone, String parcel, String kind, List<String> crops, Boolean prefer,
            int format) {
        CompoundTag plan = new CompoundTag();
        plan.putInt("format", format);
        plan.putString("kind", kind);
        ListTag list = new ListTag();
        for (String crop : crops) {
            list.add(net.minecraft.nbt.StringTag.valueOf(crop));
        }
        plan.put("crops", list);
        plan.putInt("rotation_group", 0);
        plan.putString("trigger", "HARVEST");
        plan.putInt("period", 1);
        if (prefer != null) {
            plan.putBoolean("prefer_premium", prefer);
        }
        CompoundTag entry = new CompoundTag();
        entry.putUUID("zone", zone);
        entry.putString("parcel", parcel);
        entry.put("plan", plan);
        return entry;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void v37CropPlanModesRetireNurseryDeduplicateAndAreIdempotent(GameTestHelper helper) {
        UUID zone = UUID.fromString("00000000-0000-0000-0000-000000000037");
        ListTag entries = new ListTag();
        entries.add(planEntry(zone, "a", "Nursery", List.of("minecraft:carrots"), null, 1));
        entries.add(planEntry(zone, "b", "mix_stripes", List.of("minecraft:wheat", "minecraft:carrots"), null, 1));
        entries.add(planEntry(zone, "a", "single", List.of("minecraft:wheat"), true, 1));
        entries.add(planEntry(zone, "c", "nursery", List.of("minecraft:potatoes"), null, 1));
        CompoundTag rotation = new CompoundTag();
        rotation.putUUID("zone", zone);
        rotation.putInt("group", 5);
        rotation.putInt("cycle", 2);
        rotation.putInt("progress", 1);
        rotation.putLong("day", 1234L);
        ListTag rotations = new ListTag();
        rotations.add(rotation);
        CompoundTag plans = new CompoundTag();
        plans.putInt("format", 1);
        plans.put("plans", entries);
        plans.put("rotations", rotations);
        CompoundTag farm1 = new CompoundTag();
        farm1.putInt("made_marker", 9);
        farm1.put("plans", plans);
        CompoundTag keeps1 = new CompoundTag();
        keeps1.put(FARMING, farm1);

        CompoundTag farm2 = new CompoundTag();
        farm2.putInt("made_marker", 3);
        CompoundTag keeps2 = new CompoundTag();
        keeps2.put(FARMING, farm2);

        CompoundTag other = new CompoundTag();
        other.putInt("x", 4);
        CompoundTag keeps3 = new CompoundTag();
        keeps3.put("folkways_vanilla:other", other);

        ListTag colonies = new ListTag();
        colonies.add(colony(keeps1));
        colonies.add(colony(keeps2));
        colonies.add(colony(keeps3));
        CompoundTag raw = new CompoundTag();
        raw.put("colonies", colonies);

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 36);
        ListTag upgraded = raw.getList("colonies", Tag.TAG_COMPOUND);
        CompoundTag upgradedFarm = upgraded.getCompound(0).getCompound("keeps").getCompound(FARMING);
        helper.assertValueEqual(upgradedFarm.getInt("made_marker"), 9, "other farming state is kept");
        CompoundTag upgradedPlans = upgradedFarm.getCompound("plans");
        helper.assertValueEqual(upgradedPlans.getInt("format"), 3, "the plan store is format three");
        ListTag migrated = upgradedPlans.getList("plans", Tag.TAG_COMPOUND);
        helper.assertValueEqual(migrated.size(), 3, "duplicate zone/parcel entries collapse to one keeping the last");
        CompoundTag keptA = migrated.getCompound(0);
        helper.assertValueEqual(keptA.getString("parcel"), "a", "the first parcel keeps its position");
        CompoundTag planA = keptA.getCompound("plan");
        helper.assertValueEqual(planA.getString("kind"), "single", "the duplicate's last single plan wins");
        helper.assertTrue(planA.getBoolean("prefer_premium"), "the kept plan preserves its premium-first flag");
        helper.assertValueEqual(planA.getInt("format"), 3, "each migrated plan is format three");
        helper.assertFalse(planA.contains("period"), "the migrated plan no longer carries the old single period");
        helper.assertTrue(planA.getList("periods", Tag.TAG_INT).isEmpty(),
            "a non-rotation plan records no per-step periods");
        helper.assertValueEqual(planA.getList("crops", Tag.TAG_STRING).getString(0), "minecraft:wheat",
            "the duplicate keeps the last plan's crop");
        CompoundTag keptB = migrated.getCompound(1);
        helper.assertValueEqual(keptB.getString("parcel"), "b", "the second parcel stays");
        CompoundTag planB = keptB.getCompound("plan");
        helper.assertValueEqual(planB.getString("kind"), "mix_stripes", "other modes are not rewritten");
        helper.assertFalse(planB.getBoolean("prefer_premium"), "a plan without the flag gains premium-first off");
        helper.assertValueEqual(planB.getInt("format"), 3, "the stripe plan is format three");
        helper.assertTrue(planB.getList("periods", Tag.TAG_INT).isEmpty(),
            "the stripe plan records no per-step periods");
        CompoundTag keptC = migrated.getCompound(2);
        helper.assertValueEqual(keptC.getString("parcel"), "c", "the third parcel stays");
        CompoundTag planC = keptC.getCompound("plan");
        helper.assertValueEqual(planC.getString("kind"), "single", "a nursery plan becomes a single crop");
        helper.assertValueEqual(planC.getList("crops", Tag.TAG_STRING).getString(0), "minecraft:potatoes",
            "the retired nursery keeps its one crop");
        helper.assertFalse(planC.getBoolean("prefer_premium"), "the migrated single gains premium-first off");
        helper.assertValueEqual(planC.getInt("format"), 3, "the migrated single is format three");
        helper.assertTrue(planC.getList("periods", Tag.TAG_INT).isEmpty(),
            "the migrated single records no per-step periods");
        helper.assertTrue(upgradedPlans.getList("rotations", Tag.TAG_COMPOUND).getCompound(0).equals(rotation),
            "rotation progress is kept as it stands");
        helper.assertFalse(upgraded.getCompound(1).getCompound("keeps").getCompound(FARMING).contains("plans"),
            "a farm without plans gains none");
        helper.assertTrue(upgraded.getCompound(2).getCompound("keeps").getCompound("folkways_vanilla:other")
                .getInt("x") == 4, "other keeps stay intact");

        CompoundTag once = raw.copy();
        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 36);
        helper.assertTrue(raw.equals(once), "running the v37 step again changes nothing");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void v38CropPlanPeriodsSpreadOldPeriodsAndAreIdempotent(GameTestHelper helper) {
        UUID zone = UUID.fromString("00000000-0000-0000-0000-000000000038");
        CompoundTag rotationPlan = new CompoundTag();
        rotationPlan.putInt("format", 2);
        rotationPlan.putString("kind", "rotation");
        ListTag crops = new ListTag();
        crops.add(net.minecraft.nbt.StringTag.valueOf("minecraft:wheat"));
        crops.add(net.minecraft.nbt.StringTag.valueOf("minecraft:carrots"));
        crops.add(net.minecraft.nbt.StringTag.valueOf("folkways_core:fallow"));
        rotationPlan.put("crops", crops);
        rotationPlan.putInt("rotation_group", 3);
        rotationPlan.putString("trigger", "DAYS");
        rotationPlan.putInt("period", 4);
        rotationPlan.putBoolean("prefer_premium", false);
        CompoundTag rotationEntry = new CompoundTag();
        rotationEntry.putUUID("zone", zone);
        rotationEntry.putString("parcel", "r");
        rotationEntry.put("plan", rotationPlan);
        CompoundTag singlePlan = CropPlan.single(ResourceLocation.withDefaultNamespace("wheat")).save();
        singlePlan.putInt("format", 2);
        singlePlan.remove("periods");
        singlePlan.putInt("period", 1);
        CompoundTag singleEntry = new CompoundTag();
        singleEntry.putUUID("zone", zone);
        singleEntry.putString("parcel", "s");
        singleEntry.put("plan", singlePlan);
        ListTag entries = new ListTag();
        entries.add(rotationEntry);
        entries.add(singleEntry);
        CompoundTag plans = new CompoundTag();
        plans.putInt("format", 2);
        plans.put("plans", entries);
        plans.put("rotations", new ListTag());
        CompoundTag farm = new CompoundTag();
        farm.put("plans", plans);
        CompoundTag keeps = new CompoundTag();
        keeps.put(FARMING, farm);
        ListTag colonies = new ListTag();
        colonies.add(colony(keeps));
        CompoundTag raw = new CompoundTag();
        raw.put("colonies", colonies);

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 37);
        CompoundTag upgradedPlans = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0)
            .getCompound("keeps").getCompound(FARMING).getCompound("plans");
        helper.assertValueEqual(upgradedPlans.getInt("format"), 3, "the plan store reaches format three at V38");
        ListTag migrated = upgradedPlans.getList("plans", Tag.TAG_COMPOUND);
        CompoundTag rotated = migrated.getCompound(0).getCompound("plan");
        helper.assertValueEqual(rotated.getInt("format"), 3, "the rotation plan is format three");
        helper.assertFalse(rotated.contains("period"), "the old single period is removed");
        ListTag periods = rotated.getList("periods", Tag.TAG_INT);
        helper.assertValueEqual(periods.size(), 3, "one period is written per rotation step");
        for (int index = 0; index < periods.size(); index++) {
            helper.assertValueEqual(((net.minecraft.nbt.IntTag) periods.get(index)).getAsInt(), 4,
                "every old rotation step keeps the old period");
        }
        CompoundTag single = migrated.getCompound(1).getCompound("plan");
        helper.assertValueEqual(single.getInt("format"), 3, "the single plan is format three");
        helper.assertFalse(single.contains("period"), "the single plan removes the old single period");
        helper.assertTrue(single.getList("periods", Tag.TAG_INT).isEmpty(),
            "a non-rotation plan gets no per-step periods");

        CompoundTag once = raw.copy();
        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 36);
        helper.assertTrue(raw.equals(once), "re-running the older steps over format three changes nothing");
        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 37);
        helper.assertTrue(raw.equals(once), "running the v38 step again changes nothing");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void v39ShedPremiumSeedsCountersAndKeepsItemsIdempotently(GameTestHelper helper) {
        CompoundTag subarea = new CompoundTag();
        subarea.putString("id", "shed");
        subarea.putLong("created_day", 12L);
        subarea.putInt("warm_streak", 3);
        subarea.putBoolean("warm_earned", true);
        subarea.putLong("first_day", 14L);
        subarea.putBoolean("first_done", true);
        subarea.putLong("seed_day", 16L);
        subarea.putInt("seed_count", 2);
        ListTag subareas = new ListTag();
        subareas.add(subarea);
        CompoundTag traits = new CompoundTag();
        traits.putInt("format", 1);
        traits.put("subareas", subareas);
        CompoundTag farming = new CompoundTag();
        farming.put("traits", traits);
        CompoundTag keeps = new CompoundTag();
        keeps.put(FARMING, farming);
        CompoundTag stack = new CompoundTag();
        stack.putString("id", "minecraft:wheat_seeds");
        CompoundTag components = new CompoundTag();
        components.putString("folkways_core:quality", "folkways_core:premium");
        stack.put("components", components);
        stack.putString("marker", "keep");
        CompoundTag items = new CompoundTag();
        items.put("stack", stack);
        keeps.put("folkways_vanilla:inventory", items);
        ListTag colonies = new ListTag();
        colonies.add(colony(keeps));
        CompoundTag raw = new CompoundTag();
        raw.put("colonies", colonies);
        CompoundTag stackBefore = stack.copy();

        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 38);
        CompoundTag upgraded = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0)
            .getCompound("keeps").getCompound(FARMING).getCompound("traits");
        ListTag upgradedSubareas = upgraded.getList("subareas", Tag.TAG_COMPOUND);
        helper.assertValueEqual(upgradedSubareas.size(), 1, "the existing subarea record stays one");
        CompoundTag record = upgradedSubareas.getCompound(0);
        helper.assertValueEqual(record.getString("id"), "shed", "the subarea keeps its id");
        helper.assertValueEqual(record.getLong("created_day"), 12L, "existing day counters survive");
        helper.assertValueEqual(record.getInt("warm_streak"), 3, "the warm streak survives");
        helper.assertTrue(record.getBoolean("warm_earned"), "the warm buffer flag survives");
        helper.assertValueEqual(record.getLong("seed_day"), 16L, "the extra seed day survives");
        helper.assertValueEqual(record.getInt("seed_count"), 2, "the extra seed count survives");
        helper.assertValueEqual(record.getLong("shed_day"), -1L, "the shed day starts unset");
        helper.assertValueEqual(record.getInt("shed_count"), 0, "the shed count starts at zero");
        CompoundTag kept = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0)
            .getCompound("keeps").getCompound("folkways_vanilla:inventory").getCompound("stack");
        helper.assertTrue(kept.equals(stackBefore),
            "the upgrade leaves stored items and their quality components untouched: " + kept);

        CompoundTag once = raw.copy();
        Upgrades.upgrade(Surface.COLONY_REGISTRY, raw, 38);
        helper.assertTrue(raw.equals(once), "running the v39 step again changes nothing");

        CompoundTag empty = new CompoundTag();
        ListTag bare = new ListTag();
        bare.add(colony(new CompoundTag()));
        empty.put("colonies", bare);
        CompoundTag bareOnce = empty.copy();
        Upgrades.upgrade(Surface.COLONY_REGISTRY, empty, 38);
        helper.assertTrue(empty.equals(bareOnce), "a colony without farm traits is untouched");
        helper.succeed();
    }
}

