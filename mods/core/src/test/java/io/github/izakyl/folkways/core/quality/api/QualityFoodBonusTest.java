package io.github.izakyl.folkways.core.quality.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.front.engine.registry.FolkwaysDataComponents;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.BeforeClass;
import org.junit.Test;

public final class QualityFoodBonusTest {

    @BeforeClass
    @SuppressWarnings({"deprecation", "unchecked"})
    public static void bootstrap() {
        LoadingModList.of(List.of(), List.of(), List.of(), new ArrayList<>(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<DataComponentType<?>> components =
            (MappedRegistry<DataComponentType<?>>) (Object) BuiltInRegistries.DATA_COMPONENT_TYPE;
        components.unfreeze();
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
            ResourceLocation.fromNamespaceAndPath("folkways_core", "quality"), FolkwaysDataComponents.QUALITY);
        components.freeze();
        QualityDefinitions.install();
    }

    private static ItemStack premium(ItemStack stack) {
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        return stack;
    }

    private static FoodProperties.Builder builder(int nutrition, float saturationModifier) {
        return new FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturationModifier);
    }

    @Test
    public void premiumScalesHungerAndSaturationWithCeil() {
        QualityDefinition.Food food = QualityDefinitions.PREMIUM.food();

        // Bread: 5 hunger, saturation 5 * 0.6 * 2 = 6 -> ceil(6.25) = 7, ceil(7.5) = 8.
        assertEquals(new QualityFoodBonus.Restored(7, 8.0F),
            QualityFoodBonus.of(builder(5, 0.6F).build(), food));

        // Apple: 4 hunger, saturation 4 * 0.3 * 2 = 2.4 (a float a hair above 2.4) -> 5, ceil(3.0) = 3.
        assertEquals(new QualityFoodBonus.Restored(5, 3.0F),
            QualityFoodBonus.of(builder(4, 0.3F).build(), food));

        // Fractional saturation rounds up from the final float value.
        FoodProperties fractional = new FoodProperties(3, 1.8F, false, 1.6F, Optional.empty(), List.of());
        assertEquals(new QualityFoodBonus.Restored(4, 3.0F), QualityFoodBonus.of(fractional, food));

        // Empty values stay empty.
        FoodProperties empty = new FoodProperties(0, 0.0F, false, 1.6F, Optional.empty(), List.of());
        assertEquals(new QualityFoodBonus.Restored(0, 0.0F), QualityFoodBonus.of(empty, food));
    }

    @Test
    public void ordinaryAndNonFoodStacksGetNoBonus() {
        ItemStack ordinary = new ItemStack(Items.BREAD);
        assertTrue(QualityFoodBonus.of(ordinary, null).isEmpty());
        FoodProperties bread = ordinary.getFoodProperties(null);
        assertSame(bread, QualityFoodBonus.adjust(ordinary, bread));

        ItemStack premiumWheat = premium(new ItemStack(Items.WHEAT));
        assertTrue(QualityFoodBonus.of(premiumWheat, null).isEmpty());

        ItemStack premiumBread = premium(new ItemStack(Items.BREAD));
        assertEquals(new QualityFoodBonus.Restored(7, 8.0F),
            QualityFoodBonus.of(premiumBread, null).orElseThrow());
    }

    @Test
    public void adjustKeepsEatingBehavior() {
        FoodProperties.PossibleEffect effect = new FoodProperties.PossibleEffect(
            () -> new MobEffectInstance(MobEffects.REGENERATION, 100), 1.0F);
        FoodProperties food = new FoodProperties(6, 7.2F, true, 2.5F,
            Optional.of(new ItemStack(Items.BOWL)), List.of(effect));
        ItemStack premiumStew = premium(new ItemStack(Items.MUSHROOM_STEW));

        FoodProperties adjusted = QualityFoodBonus.adjust(premiumStew, food);

        assertEquals(8, adjusted.nutrition());
        assertEquals(9.0F, adjusted.saturation(), 0.0001F);
        assertTrue(adjusted.canAlwaysEat());
        assertEquals(2.5F, adjusted.eatSeconds(), 0.0001F);
        assertTrue(ItemStack.isSameItemSameComponents(Items.BOWL.getDefaultInstance(),
            adjusted.usingConvertsTo().orElseThrow()));
        assertEquals(food.effects(), adjusted.effects());
    }

    @Test
    public void foodDataCapsApplyAfterAdjustment() {
        FoodProperties bread = builder(5, 0.6F).build();
        FoodProperties premiumBread = QualityFoodBonus.adjust(bread, QualityDefinitions.PREMIUM.food());

        FoodData capped = new FoodData();
        capped.setFoodLevel(18);
        capped.setSaturation(0.0F);
        capped.eat(premiumBread);
        assertEquals(20, capped.getFoodLevel());
        assertEquals(8.0F, capped.getSaturationLevel(), 0.0001F);

        FoodData saturationCapped = new FoodData();
        saturationCapped.setFoodLevel(0);
        saturationCapped.setSaturation(0.0F);
        saturationCapped.eat(premiumBread);
        assertEquals(7, saturationCapped.getFoodLevel());
        assertEquals(7.0F, saturationCapped.getSaturationLevel(), 0.0001F);

        FoodProperties apple = builder(4, 0.3F).build();
        FoodProperties premiumApple = QualityFoodBonus.adjust(apple, QualityDefinitions.PREMIUM.food());
        FoodData low = new FoodData();
        low.setFoodLevel(2);
        low.setSaturation(4.5F);
        low.eat(premiumApple);
        assertEquals(7, low.getFoodLevel());
        assertEquals(7.0F, low.getSaturationLevel(), 0.0001F);
    }

    @Test
    public void fourLanguageCatalogsCarryTheFoodBonusLine() throws Exception {
        Map<String, String> lines = Map.of(
            "en_us", "Restores %s hunger and %s saturation",
            "zh_cn", "恢复 %s 点饥饿值与 %s 点饱和度",
            "zh_hk", "恢復 %s 點飢餓值與 %s 點飽和度",
            "zh_tw", "恢復 %s 點飢餓值與 %s 點飽和度");
        for (var entry : lines.entrySet()) {
            String path = "/assets/folkways_core/lang/" + entry.getKey() + ".json";
            try (InputStream stream = QualityFoodBonusTest.class.getResourceAsStream(path)) {
                assertTrue(path, stream != null);
                JsonObject language = JsonParser
                    .parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
                assertEquals(path, entry.getValue(), language.get("folkways.quality.food_bonus").getAsString());
            }
        }
    }
}
