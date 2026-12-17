package io.github.izakyl.folkways.core.quality.api;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.front.engine.registry.FolkwaysDataComponents;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysCoreMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class QualityGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(QualityGameTests.class);
    }

    private static List<Component> tooltip(GameTestHelper helper, ItemStack stack) {
        return stack.getTooltipLines(Item.TooltipContext.of(helper.getLevel()), null, TooltipFlag.NORMAL);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void premiumQualityShowsOnTooltips(GameTestHelper helper) {
        Component premiumLine = QualityDefinitions.PREMIUM.tooltip();
        helper.assertTrue(premiumLine.getContents() instanceof TranslatableContents contents
            && contents.getKey().equals("folkways.quality.premium.tooltip"), "premium line uses its translation");
        helper.assertValueEqual(premiumLine.getString(), "Premium", "premium line in the server's default locale");

        ItemStack ordinary = new ItemStack(Items.BREAD);
        helper.assertTrue(QualityApi.get(ordinary).isEmpty(), "a stack without the component is ordinary");
        List<Component> ordinaryLines = tooltip(helper, ordinary);
        helper.assertTrue(ordinaryLines.stream().noneMatch(premiumLine::equals),
            "ordinary stacks show no quality line");
        helper.assertTrue(ordinaryLines.stream().noneMatch(line -> line.getString().contains("普通")),
            "ordinary stacks never say ordinary");

        QualityApi.set(ordinary, QualityDefinitions.PREMIUM_ID);
        helper.assertTrue(QualityApi.is(ordinary, QualityDefinitions.PREMIUM_ID), "the component reads back");
        helper.assertValueEqual(QualityApi.get(ordinary).orElseThrow(), QualityDefinitions.PREMIUM,
            "the component resolves to the premium definition");
        helper.assertTrue(tooltip(helper, ordinary).stream().anyMatch(premiumLine::equals),
            "premium stacks show the premium line");
        helper.assertTrue(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(FolkwaysDataComponents.QUALITY)
            .equals(ResourceLocation.fromNamespaceAndPath("folkways_core", "quality")),
            "the component is registered as folkways_core:quality");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void premiumQualitySurvivesCopySplitAndSave(GameTestHelper helper) {
        ItemStack stack = new ItemStack(Items.WHEAT, 5);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);

        ItemStack copy = stack.copy();
        helper.assertTrue(QualityApi.is(copy, QualityDefinitions.PREMIUM_ID), "copies keep quality");
        ItemStack split = stack.split(2);
        helper.assertValueEqual(split.getCount(), 2, "split count");
        helper.assertTrue(QualityApi.is(split, QualityDefinitions.PREMIUM_ID), "the split half keeps quality");
        helper.assertTrue(QualityApi.is(stack, QualityDefinitions.PREMIUM_ID), "the source keeps quality");

        ItemStack plain = new ItemStack(Items.WHEAT, split.getCount());
        helper.assertFalse(ItemStack.isSameItemSameComponents(plain, split),
            "ordinary and premium stacks do not merge");
        helper.assertTrue(ItemStack.isSameItemSameComponents(split, split.copy()),
            "stacks with the same quality match");

        var registries = helper.getLevel().registryAccess();
        Tag saved = stack.save(registries);
        ItemStack loaded = ItemStack.parse(registries, saved).orElseThrow();
        helper.assertTrue(QualityApi.is(loaded, QualityDefinitions.PREMIUM_ID), "saved stacks keep quality");

        QualityApi.clear(loaded);
        helper.assertTrue(QualityApi.get(loaded).isEmpty(), "clearing returns an ordinary stack");
        helper.succeed();
    }

    private static ItemStack premiumBread() {
        ItemStack stack = new ItemStack(Items.BREAD);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        return stack;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void premiumFoodRestoresMoreThanOrdinary(GameTestHelper helper) {
        var level = helper.getLevel();
        Player ordinaryPlayer = helper.makeMockPlayer(GameType.SURVIVAL);
        Player premiumPlayer = helper.makeMockPlayer(GameType.SURVIVAL);
        for (Player player : List.of(ordinaryPlayer, premiumPlayer)) {
            player.getFoodData().setFoodLevel(10);
            player.getFoodData().setSaturation(0.0F);
        }

        ItemStack ordinary = new ItemStack(Items.BREAD);
        ItemStack premium = premiumBread();
        QualityFoodBonus.Restored restored = QualityFoodBonus.of(premium, premiumPlayer).orElseThrow();
        helper.assertValueEqual(restored, new QualityFoodBonus.Restored(7, 8.0F), "premium bread bonus values");

        ordinary.finishUsingItem(level, ordinaryPlayer);
        premium.finishUsingItem(level, premiumPlayer);

        helper.assertValueEqual(ordinaryPlayer.getFoodData().getFoodLevel(), 15,
            "ordinary bread restores 5 hunger");
        helper.assertTrue(Math.abs(ordinaryPlayer.getFoodData().getSaturationLevel() - 6.0F) < 0.001F,
            "ordinary bread restores 6 saturation");
        helper.assertValueEqual(premiumPlayer.getFoodData().getFoodLevel(), 17,
            "premium bread restores 7 hunger");
        helper.assertTrue(Math.abs(premiumPlayer.getFoodData().getSaturationLevel() - 8.0F) < 0.001F,
            "premium bread restores 8 saturation");
        helper.assertValueEqual(premiumPlayer.getFoodData().getFoodLevel() - 10, restored.nutrition(),
            "premium hunger gain matches the bonus");
        helper.assertTrue(Math.abs(premiumPlayer.getFoodData().getSaturationLevel() - restored.saturation()) < 0.001F,
            "premium saturation gain matches the bonus");
        helper.assertValueEqual(ordinaryPlayer.getFoodData().getFoodLevel() - 10, 5,
            "ordinary bread still restores its base hunger");
        helper.assertTrue(ordinary.isEmpty() && premium.isEmpty(), "each bread is consumed once");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void premiumFoodKeepsSettingsCapsAndContainer(GameTestHelper helper) {
        var level = helper.getLevel();
        Player stewEater = helper.makeMockPlayer(GameType.SURVIVAL);
        stewEater.getFoodData().setFoodLevel(10);
        stewEater.getFoodData().setSaturation(0.0F);
        ItemStack stew = new ItemStack(Items.MUSHROOM_STEW);
        QualityApi.set(stew, QualityDefinitions.PREMIUM_ID);
        ItemStack bowl = stew.finishUsingItem(level, stewEater);
        helper.assertTrue(bowl.is(Items.BOWL) && bowl.getCount() == 1, "mushroom stew still returns its bowl");
        helper.assertValueEqual(stewEater.getFoodData().getFoodLevel(), 18, "stew restores 8 hunger");
        helper.assertTrue(Math.abs(stewEater.getFoodData().getSaturationLevel() - 9.0F) < 0.001F,
            "stew restores 9 saturation");

        Player fullEater = helper.makeMockPlayer(GameType.SURVIVAL);
        fullEater.getFoodData().setFoodLevel(20);
        fullEater.getFoodData().setSaturation(0.0F);
        int ordinaryDuration = new ItemStack(Items.GOLDEN_APPLE).getUseDuration(fullEater);
        ItemStack apple = new ItemStack(Items.GOLDEN_APPLE);
        QualityApi.set(apple, QualityDefinitions.PREMIUM_ID);
        helper.assertValueEqual(apple.getUseDuration(fullEater), ordinaryDuration, "eating time is unchanged");
        FoodProperties food = apple.getFoodProperties(fullEater);
        helper.assertTrue(food.canAlwaysEat(), "always-edible is unchanged");
        fullEater.removeAllEffects();
        apple.finishUsingItem(level, fullEater);
        helper.assertValueEqual(fullEater.getFoodData().getFoodLevel(), 20,
            "a full player still eats an always-edible food");
        helper.assertTrue(Math.abs(fullEater.getFoodData().getSaturationLevel() - 12.0F) < 0.001F,
            "golden apple restores 12 saturation within the food bar limit");
        helper.assertTrue(fullEater.hasEffect(MobEffects.REGENERATION) && fullEater.hasEffect(MobEffects.ABSORPTION),
            "food effects are kept");

        Player capped = helper.makeMockPlayer(GameType.SURVIVAL);
        capped.getFoodData().setFoodLevel(18);
        capped.getFoodData().setSaturation(0.0F);
        premiumBread().finishUsingItem(level, capped);
        helper.assertValueEqual(capped.getFoodData().getFoodLevel(), 20, "food level caps at 20");
        helper.assertTrue(Math.abs(capped.getFoodData().getSaturationLevel() - 8.0F) < 0.001F,
            "saturation keeps the bonus within its cap");

        Player starving = helper.makeMockPlayer(GameType.SURVIVAL);
        starving.getFoodData().setFoodLevel(0);
        starving.getFoodData().setSaturation(0.0F);
        premiumBread().finishUsingItem(level, starving);
        helper.assertValueEqual(starving.getFoodData().getFoodLevel(), 7, "starvation starts filling");
        helper.assertTrue(Math.abs(starving.getFoodData().getSaturationLevel() - 7.0F) < 0.001F,
            "saturation caps at the new food level");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void premiumFoodBonusAppliesOncePerEatenItem(GameTestHelper helper) {
        var level = helper.getLevel();
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.getFoodData().setFoodLevel(0);
        player.getFoodData().setSaturation(0.0F);
        ItemStack bread = new ItemStack(Items.BREAD, 2);
        QualityApi.set(bread, QualityDefinitions.PREMIUM_ID);
        player.setItemInHand(InteractionHand.MAIN_HAND, bread);

        player.getMainHandItem().use(level, player, InteractionHand.MAIN_HAND);
        helper.assertTrue(player.isUsingItem(), "a hotbar food starts being used");
        helper.assertTrue(QualityApi.is(player.getUseItem(), QualityDefinitions.PREMIUM_ID),
            "the stack being used keeps its quality");

        for (int eaten = 1; eaten <= 2; eaten++) {
            ItemStack copy = player.getUseItem().copy();
            ItemStack result = copy.finishUsingItem(level, player);
            player.setItemInHand(InteractionHand.MAIN_HAND, result);
            player.stopUsingItem();
            helper.assertValueEqual(player.getMainHandItem().getCount(), 2 - eaten,
                "each finish consumes one item from the hotbar stack");
            if (eaten == 1) {
                player.getMainHandItem().use(level, player, InteractionHand.MAIN_HAND);
                helper.assertTrue(player.isUsingItem(), "the next hotbar bread starts being used");
            }
        }
        helper.assertValueEqual(player.getFoodData().getFoodLevel(), 14,
            "two premium breads restore 7 hunger each, once per item");
        helper.assertTrue(Math.abs(player.getFoodData().getSaturationLevel() - 14.0F) < 0.001F,
            "two premium breads fill saturation once per item");
        helper.startSequence().thenIdle(10).thenExecute(() -> {
            helper.assertValueEqual(player.getFoodData().getFoodLevel(), 14,
                "later ticks do not apply the bonus again");
            helper.assertTrue(Math.abs(player.getFoodData().getSaturationLevel() - 14.0F) < 0.001F,
                "later ticks do not change saturation again");
        }).thenSucceed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void premiumFoodTooltipMatchesSettlement(GameTestHelper helper) {
        ItemStack bread = premiumBread();
        QualityFoodBonus.Restored restored = QualityFoodBonus.of(bread, null).orElseThrow();
        helper.assertValueEqual(restored, new QualityFoodBonus.Restored(7, 8.0F), "read-only bonus values");

        List<Component> lines = tooltip(helper, bread);
        helper.assertTrue(lines.stream().anyMatch(QualityDefinitions.PREMIUM.tooltip()::equals),
            "premium food shows the premium line");
        Component foodLine = lines.stream()
            .filter(line -> line.getContents() instanceof TranslatableContents contents
                && contents.getKey().equals("folkways.quality.food_bonus"))
            .findFirst().orElseThrow();
        helper.assertValueEqual(foodLine.getString(), "Restores 7 hunger and 8 saturation",
            "tooltip shows the final restored values");

        List<Component> ordinaryLines = tooltip(helper, new ItemStack(Items.BREAD));
        helper.assertTrue(ordinaryLines.stream().noneMatch(line -> line.getContents() instanceof TranslatableContents contents
            && contents.getKey().equals("folkways.quality.food_bonus")), "ordinary food has no bonus line");

        ItemStack wheat = new ItemStack(Items.WHEAT);
        QualityApi.set(wheat, QualityDefinitions.PREMIUM_ID);
        List<Component> wheatLines = tooltip(helper, wheat);
        helper.assertTrue(wheatLines.stream().anyMatch(QualityDefinitions.PREMIUM.tooltip()::equals),
            "premium non-food still shows its quality line");
        helper.assertTrue(wheatLines.stream().noneMatch(line -> line.getContents() instanceof TranslatableContents contents
            && contents.getKey().equals("folkways.quality.food_bonus")), "non-food has no food bonus line");

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.getFoodData().setFoodLevel(10);
        player.getFoodData().setSaturation(0.0F);
        bread.finishUsingItem(helper.getLevel(), player);
        helper.assertValueEqual(player.getFoodData().getFoodLevel() - 10, restored.nutrition(),
            "settlement restores the hunger the tooltip shows");
        helper.assertTrue(Math.abs(player.getFoodData().getSaturationLevel() - restored.saturation()) < 0.001F,
            "settlement restores the saturation the tooltip shows");
        helper.succeed();
    }
}
