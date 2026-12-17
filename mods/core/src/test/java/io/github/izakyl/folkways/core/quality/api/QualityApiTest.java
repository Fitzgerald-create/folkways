package io.github.izakyl.folkways.core.quality.api;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.front.engine.registry.FolkwaysDataComponents;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.BeforeClass;
import org.junit.Test;

public final class QualityApiTest {

    private static final Map<String, String> PREMIUM_NAMES =
        Map.of("en_us", "Premium", "zh_cn", "精品", "zh_hk", "精品", "zh_tw", "精品");

    @BeforeClass
    @SuppressWarnings({"deprecation", "unchecked"})
    public static void bootstrap() {
        // Vanilla bootstrap reads mod feature flags through FML; an empty mod list is enough for the registries here.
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

    @Test
    public void missingComponentMeansOrdinary() {
        ItemStack stack = new ItemStack(Items.BREAD, 3);
        assertFalse(stack.has(FolkwaysDataComponents.QUALITY));
        assertTrue(QualityApi.id(stack).isEmpty());
        assertTrue(QualityApi.get(stack).isEmpty());
        assertFalse(QualityApi.is(stack, QualityDefinitions.PREMIUM_ID));
    }

    @Test
    public void builtInPremiumCarriesTheDesignValues() {
        QualityDefinition premium = QualityDefinitions.PREMIUM;
        assertEquals(QualityDefinitions.PREMIUM_ID, premium.id());
        assertEquals(1.25, premium.food().hungerMultiplier(), 0);
        assertEquals(1.25, premium.food().saturationMultiplier(), 0);
        assertEquals(QualityDefinition.Rounding.CEIL, premium.food().rounding());
        assertTrue(premium.feed().guaranteesAnimalProduct());
        assertEquals(premium, QualityDefinitions.required(QualityDefinitions.PREMIUM_ID));
        assertEquals(premium, QualityDefinitions.of(QualityDefinitions.PREMIUM_ID).orElseThrow());
        assertTrue(QualityDefinitions.all().contains(premium));
        assertEquals("ceil", QualityDefinition.Rounding.CEIL.getSerializedName());
    }

    @Test
    public void unknownDefinitionsAreRejected() {
        QualityId missing = QualityId.of("folkways_core", "missing");
        assertTrue(QualityDefinitions.of(missing).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> QualityDefinitions.required(missing));
        assertThrows(IllegalStateException.class, () -> QualityDefinitions.register(QualityDefinitions.PREMIUM));
        assertThrows(IllegalArgumentException.class,
            () -> QualityApi.set(new ItemStack(Items.BREAD), missing));
    }

    @Test
    public void setAndClearOperateOnlyThroughTheComponent() {
        ItemStack stack = new ItemStack(Items.WHEAT, 4);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        assertTrue(stack.has(FolkwaysDataComponents.QUALITY));
        assertEquals(QualityDefinitions.PREMIUM, QualityApi.get(stack).orElseThrow());
        assertTrue(QualityApi.is(stack, QualityDefinitions.PREMIUM_ID));

        QualityApi.clear(stack);
        assertFalse(stack.has(FolkwaysDataComponents.QUALITY));
        assertTrue(QualityApi.get(stack).isEmpty());

        QualityApi.set(stack, QualityDefinitions.PREMIUM);
        assertTrue(QualityApi.is(stack, QualityDefinitions.PREMIUM_ID));
    }

    @Test
    public void emptyStacksCannotCarryQuality() {
        assertTrue(QualityApi.get(ItemStack.EMPTY).isEmpty());
        assertThrows(IllegalArgumentException.class,
            () -> QualityApi.set(ItemStack.EMPTY, QualityDefinitions.PREMIUM_ID));
        assertThrows(IllegalArgumentException.class, () -> QualityApi.clear(ItemStack.EMPTY));
    }

    @Test
    public void componentCodecRoundTrips() {
        DataComponentType<QualityId> type = FolkwaysDataComponents.QUALITY;
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_core", "quality"),
            BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type));

        Tag encodedValue = (Tag) type.codec().encodeStart(NbtOps.INSTANCE, QualityDefinitions.PREMIUM_ID)
            .getOrThrow();
        assertEquals(QualityDefinitions.PREMIUM_ID, type.codec().parse(NbtOps.INSTANCE, encodedValue).getOrThrow());

        DataComponentMap map = DataComponentMap.builder()
            .set(type, QualityDefinitions.PREMIUM_ID)
            .build();
        Tag encodedMap = (Tag) DataComponentMap.CODEC.encodeStart(NbtOps.INSTANCE, map).getOrThrow();
        DataComponentMap decoded = DataComponentMap.CODEC.parse(NbtOps.INSTANCE, encodedMap).getOrThrow();
        assertEquals(QualityDefinitions.PREMIUM_ID, decoded.get(type));

        ByteBuf buffer = Unpooled.buffer();
        try {
            QualityId.STREAM_CODEC.encode(buffer, QualityDefinitions.PREMIUM_ID);
            assertEquals(QualityDefinitions.PREMIUM_ID, QualityId.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    public void stackCodecRoundTripsQuality() {
        RegistryAccess access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        ItemStack stack = new ItemStack(Items.WHEAT, 5);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);

        Tag saved = stack.save(access);
        ItemStack loaded = ItemStack.parse(access, saved).orElseThrow();
        assertEquals(QualityDefinitions.PREMIUM_ID, QualityApi.id(loaded).orElseThrow());
        assertEquals(5, loaded.getCount());
    }

    @Test
    public void copyAndSplitKeepQuality() {
        ItemStack stack = new ItemStack(Items.WHEAT, 5);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);

        ItemStack copy = stack.copy();
        assertTrue(QualityApi.is(copy, QualityDefinitions.PREMIUM_ID));

        ItemStack split = stack.split(2);
        assertEquals(2, split.getCount());
        assertEquals(3, stack.getCount());
        assertTrue(QualityApi.is(split, QualityDefinitions.PREMIUM_ID));
        assertTrue(QualityApi.is(stack, QualityDefinitions.PREMIUM_ID));
    }

    @Test
    public void ordinaryAndPremiumStacksDoNotMatch() {
        ItemStack ordinary = new ItemStack(Items.WHEAT, 4);
        ItemStack premium = new ItemStack(Items.WHEAT, 4);
        QualityApi.set(premium, QualityDefinitions.PREMIUM_ID);

        assertFalse(ItemStack.isSameItemSameComponents(ordinary, premium));
        assertFalse(ItemStack.matches(ordinary, premium));
        assertTrue(ItemStack.isSameItemSameComponents(premium, premium.copy()));
    }

    @Test
    public void tooltipsShowQualityAndFoodBonusOnlyWhenPresent() {
        List<Component> ordinaryLines = new ArrayList<>();
        QualityTooltips.append(new ItemStack(Items.BREAD), ordinaryLines);
        assertTrue(ordinaryLines.isEmpty());

        ItemStack premium = new ItemStack(Items.BREAD);
        QualityApi.set(premium, QualityDefinitions.PREMIUM_ID);
        List<Component> lines = new ArrayList<>();
        QualityTooltips.append(premium, lines);
        assertEquals(2, lines.size());
        TranslatableContents quality = (TranslatableContents) lines.get(0).getContents();
        assertEquals("folkways.quality.premium.tooltip", quality.getKey());
        TranslatableContents bonus = (TranslatableContents) lines.get(1).getContents();
        assertEquals("folkways.quality.food_bonus", bonus.getKey());
        assertArrayEquals(new Object[] {"7", "8"}, bonus.getArgs());

        ItemStack premiumWheat = new ItemStack(Items.WHEAT);
        QualityApi.set(premiumWheat, QualityDefinitions.PREMIUM_ID);
        List<Component> wheatLines = new ArrayList<>();
        QualityTooltips.append(premiumWheat, wheatLines);
        assertEquals(List.of(QualityDefinitions.PREMIUM.tooltip()), wheatLines);
    }

    @Test
    public void fourLanguageCatalogsCarryPremium() throws Exception {
        for (var entry : PREMIUM_NAMES.entrySet()) {
            String path = "/assets/folkways_core/lang/" + entry.getKey() + ".json";
            try (InputStream stream = QualityApiTest.class.getResourceAsStream(path)) {
                assertNotNull(path, stream);
                JsonObject language = JsonParser
                    .parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
                assertEquals(path, entry.getValue(), language.get("folkways.quality.premium.name").getAsString());
                assertEquals(path, entry.getValue(),
                    language.get("folkways.quality.premium.tooltip").getAsString());
            }
        }
    }
}
