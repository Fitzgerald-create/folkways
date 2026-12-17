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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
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
}
