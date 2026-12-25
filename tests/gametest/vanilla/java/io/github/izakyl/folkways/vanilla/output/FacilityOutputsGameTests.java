package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.PremiumChance;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FacilityOutputsGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityOutputsGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityLevelsScaleMainOutputAndPremiumBaseline(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6A13L);
        for (int facilityLevel = 0; facilityLevel <= 2; facilityLevel++) {
            List<ItemStack> settled = FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility),
                facilityLevel, FarmingContent.HARVESTING, List.of(new ItemStack(Items.WHEAT, 10)));
            int total = settled.stream().mapToInt(ItemStack::getCount).sum();
            int expected = facilityLevel == 0 ? 10 : facilityLevel == 1 ? 11 : 12;
            helper.assertValueEqual(total, expected,
                "level " + facilityLevel + " applies the configured main output bonus");
            WorkContext context = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
                Optional.of(FarmingContent.HARVESTING), new OutputCycle(1));
            double chance = QualityRoll.forFacility(context.premiumChanceContext(), facilityLevel, List.of()).chance();
            helper.assertTrue(Math.abs(chance - PremiumChance.DEFAULT_LEVEL_BASELINES.get(facilityLevel)) < 1.0E-9D,
                "level " + facilityLevel + " uses its configured premium baseline: " + chance);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void explicitRollSettlesProducedStacksAndKeepsComponents(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6A11L);
        ItemStack wheat = new ItemStack(Items.WHEAT, 5);
        wheat.set(DataComponents.CUSTOM_NAME, Component.literal("named wheat"));
        ItemStack logs = new ItemStack(Items.OAK_LOG, 2);
        logs.set(DataComponents.CUSTOM_NAME, Component.literal("named log"));
        QualityRoll roll = QualityRoll.of(1.0D, item -> item == Items.WHEAT);
        List<ItemStack> settled = FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility),
            FarmingContent.HARVESTING, List.of(wheat, logs), roll, RandomSource.create(7L));
        helper.assertTrue(settled.size() == 2, "five wheat and two logs settle to one stack each: " + settled);
        ItemStack settledWheat = settled.get(0);
        helper.assertTrue(settledWheat.is(Items.WHEAT) && settledWheat.getCount() == 5,
            "wheat keeps its item and count");
        helper.assertTrue(QualityApi.is(settledWheat, QualityDefinitions.PREMIUM_ID),
            "the explicit roll makes eligible wheat premium");
        helper.assertValueEqual(settledWheat.get(DataComponents.CUSTOM_NAME), Component.literal("named wheat"),
            "settling keeps the custom name component");
        ItemStack settledLogs = settled.get(1);
        helper.assertTrue(settledLogs.is(Items.OAK_LOG) && settledLogs.getCount() == 2,
            "logs keep their item and count");
        helper.assertTrue(QualityApi.id(settledLogs).isEmpty(), "ineligible logs stay ordinary even at 100%");
        helper.assertValueEqual(settledLogs.get(DataComponents.CUSTOM_NAME), Component.literal("named log"),
            "settling keeps the log custom name component");

        ItemStack lot = new ItemStack(Items.WHEAT, 65);
        lot.set(DataComponents.CUSTOM_NAME, Component.literal("wheat lot"));
        List<ItemStack> split = FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility),
            FarmingContent.HARVESTING, List.of(lot), roll, RandomSource.create(11L));
        helper.assertTrue(split.size() == 2 && split.get(0).getCount() == 64 && split.get(1).getCount() == 1,
            "a settled stack splits at the item max stack size: " + split);
        helper.assertTrue(split.stream().allMatch(stack -> QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)
            && Component.literal("wheat lot").equals(stack.get(DataComponents.CUSTOM_NAME))),
            "every split piece keeps quality and components");

        WorkContext context = FacilityOutputs.context(level, FacilityOutputs.FARM, Optional.of(facility),
            FarmingContent.HARVESTING);
        helper.assertValueEqual(context.facility(), facility, "the context carries the facility id");
        helper.assertValueEqual(context.facilityType(), FarmingContent.PLOT, "farm output uses the farm type");
        helper.assertValueEqual(context.work(), Optional.of(FarmingContent.HARVESTING),
            "the work activity is kept");
        helper.assertTrue(context.area().isEmpty(), "no subarea is set yet");
        helper.assertValueEqual(context.cycle(), new OutputCycle(Math.max(0L, level.getGameTime())),
            "the cycle follows server game time");
        helper.assertValueEqual(FacilityOutputs.context(level, FacilityOutputs.PASTURE, Optional.empty(),
            PastureContent.MILKING).facility(), FacilityOutputs.UNATTACHED,
            "missing facility ids settle under the unattached id");
        helper.assertValueEqual(FacilityOutputs.PASTURE.facilityType(), PastureContent.PASTURE, "pasture type");
        helper.assertValueEqual(FacilityOutputs.APIARY.facilityType(), PastureContent.APIARY, "apiary type");
        helper.assertValueEqual(FacilityOutputs.FISHERY.facilityType(), FishingContent.FISHERY, "fishery type");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void halfChanceSplitSurvivesContainersAndSave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6A12L);
        List<ItemStack> settled = FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(facility),
            PastureContent.GLEANING, List.of(new ItemStack(Items.EGG, 20)), QualityRoll.of(0.5D),
            RandomSource.create(20261217L));
        int total = settled.stream().mapToInt(ItemStack::getCount).sum();
        int premium = settled.stream().filter(stack -> QualityApi.is(stack, QualityDefinitions.PREMIUM_ID))
            .mapToInt(ItemStack::getCount).sum();
        int ordinary = total - premium;
        helper.assertTrue(total == 20, "rolling keeps all twenty eggs: " + total);
        helper.assertTrue(premium > 0 && ordinary > 0, "a 50% roll over twenty eggs makes both qualities");
        helper.assertTrue(settled.stream().allMatch(stack -> stack.is(Items.EGG)),
            "settlement keeps the item entry");
        helper.assertTrue(settled.size() >= 2, "ordinary and premium eggs are separate stacks");

        BlockPos chestLocal = new BlockPos(1, 1, 1);
        helper.setBlock(chestLocal, Blocks.CHEST);
        BlockPos chestPos = helper.absolutePos(chestLocal);
        Container chest = Containers.at(level, chestPos).orElseThrow();
        BlockPos hopperLocal = new BlockPos(3, 1, 1);
        helper.setBlock(hopperLocal, Blocks.HOPPER);
        Container hopper = Containers.at(level, helper.absolutePos(hopperLocal)).orElseThrow();
        for (ItemStack stack : settled) {
            helper.assertTrue(Containers.insert(chest, stack.copy()).isEmpty(),
                "chest takes the settled egg stack");
            helper.assertTrue(Containers.insert(hopper, stack.copy()).isEmpty(),
                "hopper takes the settled egg stack");
        }
        assertStoredEggs(helper, chest, total, premium);
        assertStoredEggs(helper, hopper, total, premium);

        var registries = level.registryAccess();
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            Tag saved = stack.save(registries);
            ItemStack loaded = ItemStack.parse(registries, saved).orElseThrow();
            helper.assertTrue(loaded.getCount() == stack.getCount(), "saved stack keeps its count");
            helper.assertTrue(QualityApi.id(loaded).equals(QualityApi.id(stack)),
                "saved stack keeps its quality");
            helper.assertTrue(ItemStack.isSameItemSameComponents(loaded, stack),
                "saved stack keeps its components");
        }
        helper.succeed();
    }

    private static void assertStoredEggs(GameTestHelper helper, Container container, int total, int premium) {
        int eggs = 0;
        int premiumEggs = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            helper.assertTrue(stack.is(Items.EGG), "only eggs reach the container: " + stack);
            eggs += stack.getCount();
            if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                premiumEggs += stack.getCount();
            } else {
                helper.assertTrue(QualityApi.id(stack).isEmpty(), "ordinary eggs carry no quality");
            }
        }
        helper.assertValueEqual(eggs, total, "stored eggs equal the settled total");
        helper.assertValueEqual(premiumEggs, premium, "stored premium eggs equal the roll tally");
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void playerBreaksCreativeBreaksAndGivenItemsStayOrdinary(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos crop = ground.above();
        level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(crop, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        helper.assertTrue(level.destroyBlock(crop, true), "a player breaking a crop removes and drops it");
        List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(crop).inflate(1.5),
            item -> item.isAlive() && !item.getItem().isEmpty());
        helper.assertFalse(drops.isEmpty(), "the manual break actually drops items");
        for (ItemEntity drop : drops) {
            helper.assertTrue(QualityApi.id(drop.getItem()).isEmpty(),
                "a player own block break never rolls facility quality: " + drop.getItem());
        }

        BlockPos creativePos = helper.absolutePos(new BlockPos(4, 2, 2));
        level.setBlockAndUpdate(creativePos, Blocks.OAK_LOG.defaultBlockState());
        Player creative = helper.makeMockPlayer(GameType.CREATIVE);
        helper.assertTrue(creative.isCreative(), "mock player is in creative mode");
        if (creative instanceof ServerPlayer serverPlayer) {
            serverPlayer.gameMode.destroyBlock(creativePos);
        } else {
            level.destroyBlock(creativePos, false);
        }
        helper.assertTrue(level.getBlockState(creativePos).isAir(), "creative break removes the block");
        helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(creativePos).inflate(1.5),
            item -> item.isAlive() && item.getItem().is(Items.OAK_LOG)).isEmpty(),
            "creative break leaves no log drops to carry quality");

        Player survival = helper.makeMockPlayer(GameType.SURVIVAL);
        survival.getInventory().add(new ItemStack(Items.WHEAT, 3));
        helper.assertTrue(QualityApi.id(new ItemStack(Items.WHEAT, 5)).isEmpty(),
            "a newly created stack is ordinary");
        for (int slot = 0; slot < survival.getInventory().getContainerSize(); slot++) {
            ItemStack stack = survival.getInventory().getItem(slot);
            if (!stack.isEmpty()) {
                helper.assertTrue(QualityApi.id(stack).isEmpty(), "a given item starts ordinary: " + stack);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void farmProfileEffectsApplyThroughPublishedSourceWithoutDoublingLevel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6B20L);
        BuildingProfile profile = BuildingProfiles.required(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm"));
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("crop_cells", 9, 9)
            .metric("canopy_ratio", 0.0D, 9)
            .metric("bee_hives", 2)
            .metric("flower_cells", 1)
            .metric("hydration_ratio", 0.8D, 9)
            .metric("irrigation_coverage", 0.85D, 9)
            .metric("compost_bins", 2)
            .build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, BuildingInput.builder(1).self(self)
            .mechanisms(List.of("M01", "M03", "M16", "M21")).build());
        helper.assertValueEqual(evaluation.style().matched().orElseThrow(), "garden",
            "nine open crops with hives match the garden style");
        helper.assertValueEqual(evaluation.entry("bee_pollination").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "the area bee node is active once M03 is available");
        helper.assertTrue(evaluation.entry("water_fertilizer").isEmpty(),
            "the retired style node is no longer part of the farm profile");
        helper.assertTrue(evaluation.contributions().stream()
                .noneMatch(contribution -> contribution.layer() == BuildingEvaluation.Layer.STYLE),
            "style nodes wait for their own subarea metrics and contribute no area effects");
        helper.assertValueEqual(evaluation.contributions().size(), 1,
            "only bee pollination contributes at grade one: " + evaluation.contributions());
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FacilityEffects.source(FacilityEffectSource.of(facility, FarmingContent.PLOT, evaluation));
            UUID levelOnly = new UUID(0L, 0x6B21L);
            int onlyLevel = sum(FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(levelOnly), 1,
                FarmingContent.HARVESTING, List.of(new ItemStack(Items.WHEAT, 10))));
            helper.assertValueEqual(onlyLevel, 11, "raising the level alone gives the configured +10%");

            int onlyEntry = sum(FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility), 0,
                FarmingContent.HARVESTING, List.of(new ItemStack(Items.WHEAT, 10))));
            helper.assertValueEqual(onlyEntry, 10,
                "the published craft and not-ready nodes leave the main output count unchanged at level 0");

            int both = sum(FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility), 1,
                FarmingContent.HARVESTING, List.of(new ItemStack(Items.WHEAT, 10))));
            helper.assertValueEqual(both, 11,
                "level one plus the published evaluation still applies the level bonus once");

            WorkContext context = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
                Optional.of(FarmingContent.HARVESTING), new OutputCycle(1));
            double levelZeroChance = QualityRoll.forFacility(context.premiumChanceContext(), 0,
                FacilityEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(levelZeroChance
                    - (PremiumChance.DEFAULT_LEVEL_BASELINES.get(0) + 0.05D)) < 1.0E-9D,
                "level 0 keeps its baseline and adds the published bee premium chance: " + levelZeroChance);
            double levelOneChance = QualityRoll.forFacility(context.premiumChanceContext(), 1,
                FacilityEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(levelOneChance
                    - (PremiumChance.DEFAULT_LEVEL_BASELINES.get(1) + 0.05D)) < 1.0E-9D,
                "level 1 adds its own baseline once plus the bee premium chance: " + levelOneChance);
        } finally {
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }


    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void parcelScopedFarmEffectsOnlyReachTheirParcelWithoutLevelDoubleCount(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6B30L);
        BuildingProfile profile = BuildingProfiles.required(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w14_scope"));
        BuildingMetrics self = BuildingMetrics.builder().metric("crop_cells", 9, 9).build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, BuildingInput.builder(0).self(self)
            .mechanisms(List.of("M03", "M16", "M21")).build());
        helper.assertValueEqual(evaluation.contributions().size(), 2,
            "both parcel-scoped entries contribute for the fixture: " + evaluation.contributions());
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FacilityEffects.source(FacilityEffectSource.of(facility, FarmingContent.PLOT, evaluation));
            List<ItemStack> east = FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility), 0,
                FarmingContent.HARVESTING, Optional.of("folkways_core:crop_plot"), Optional.of("east"),
                List.of(new ItemStack(Items.WHEAT, 10)));
            helper.assertValueEqual(sum(east), 11, "east parcel receives its +10% main output effect");
            List<ItemStack> west = FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility), 0,
                FarmingContent.HARVESTING, Optional.of("folkways_core:crop_plot"), Optional.of("west"),
                List.of(new ItemStack(Items.WHEAT, 10)));
            helper.assertValueEqual(sum(west), 10, "west parcel does not receive east's effect");
            List<ItemStack> westLevel = FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility), 1,
                FarmingContent.HARVESTING, Optional.of("folkways_core:crop_plot"), Optional.of("west"),
                List.of(new ItemStack(Items.WHEAT, 10)));
            helper.assertValueEqual(sum(westLevel), 11,
                "level one alone adds its configured +10% for a parcel without its own effect");
            WorkContext eastContext = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
                Optional.of(FarmingContent.HARVESTING), new OutputCycle(1),
                Optional.of("folkways_core:crop_plot"), Optional.of("east"));
            WorkContext westContext = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
                Optional.of(FarmingContent.HARVESTING), new OutputCycle(1),
                Optional.of("folkways_core:crop_plot"), Optional.of("west"));
            double eastChance = QualityRoll.forFacility(eastContext.premiumChanceContext(), 0,
                FacilityEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(eastChance - (PremiumChance.DEFAULT_LEVEL_BASELINES.get(0) + 0.05D)) < 1.0E-9D,
                "east parcel gets the parcel-scoped premium chance: " + eastChance);
            double westChance = QualityRoll.forFacility(westContext.premiumChanceContext(), 0,
                FacilityEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(westChance - PremiumChance.DEFAULT_LEVEL_BASELINES.get(0)) < 1.0E-9D,
                "west parcel keeps only its baseline premium chance: " + westChance);
        } finally {
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }

    private static int sum(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).sum();
    }
}
