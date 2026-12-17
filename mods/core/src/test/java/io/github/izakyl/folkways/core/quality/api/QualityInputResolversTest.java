package io.github.izakyl.folkways.core.quality.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.front.engine.registry.FolkwaysDataComponents;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;

public final class QualityInputResolversTest {

    private static final ResourceLocation FIRST = ResourceLocation.fromNamespaceAndPath("folkways_test", "first");
    private static final ResourceLocation SECOND = ResourceLocation.fromNamespaceAndPath("folkways_test", "second");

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

    @After
    public void cleanResolvers() {
        QualityInputResolvers.unregister(FIRST);
        QualityInputResolvers.unregister(SECOND);
    }

    private static ItemStack premium(ItemStack stack) {
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        return stack;
    }

    @Test
    public void withoutAResolverTheDecisionFallsBackToTheIngredientTag() {
        assertFalse(QualityInputResolvers.eligibleIngredient(ItemStack.EMPTY));
        assertFalse(QualityInputResolvers.eligibleIngredient(new ItemStack(Items.WHEAT)));
        assertTrue(QualityInputResolvers.resolve(new ItemStack(Items.WHEAT)).isEmpty());
        assertThrows(NullPointerException.class,
            () -> QualityInputResolvers.eligibleIngredient(null));
    }

    @Test
    public void resolversAnswerInRegistrationOrderAndTheFirstNonEmptyWins() {
        QualityInputResolvers.register(FIRST, stack ->
            stack.is(Items.STICK) ? Optional.of(true) : Optional.empty());
        QualityInputResolvers.register(SECOND, stack ->
            stack.is(Items.STICK) ? Optional.of(false) : Optional.of(true));

        assertEquals(Optional.of(true), QualityInputResolvers.resolve(new ItemStack(Items.STICK)));
        assertTrue(QualityInputResolvers.eligibleIngredient(new ItemStack(Items.STICK)));
        assertTrue(QualityInputResolvers.eligibleIngredient(new ItemStack(Items.APPLE)));

        QualityInputResolvers.unregister(FIRST);
        assertEquals(Optional.of(false), QualityInputResolvers.resolve(new ItemStack(Items.STICK)));
        assertFalse(QualityInputResolvers.eligibleIngredient(new ItemStack(Items.STICK)));

        QualityInputResolvers.unregister(SECOND);
        assertTrue(QualityInputResolvers.resolve(new ItemStack(Items.STICK)).isEmpty());
    }

    @Test
    public void anExplicitFalseExcludesAnInputAndTrueIncludesIt() {
        QualityInputResolvers.register(FIRST, stack -> {
            if (stack.is(Items.WHEAT)) {
                return Optional.of(false);
            }
            if (stack.is(Items.STICK)) {
                return Optional.of(true);
            }
            return Optional.empty();
        });

        assertFalse(QualityInputResolvers.eligibleIngredient(new ItemStack(Items.WHEAT)));
        assertTrue(QualityInputResolvers.eligibleIngredient(new ItemStack(Items.STICK)));
        assertFalse(QualityInputResolvers.eligibleIngredient(ItemStack.EMPTY));
    }

    @Test
    public void registeringTheSameOwnerTwiceIsRejected() {
        QualityInputResolvers.register(FIRST, stack -> Optional.empty());
        assertThrows(IllegalStateException.class,
            () -> QualityInputResolvers.register(FIRST, stack -> Optional.of(true)));
    }

    @Test
    public void aResolverReturningNullIsReported() {
        QualityInputResolvers.register(FIRST, stack -> null);
        NullPointerException error = assertThrows(NullPointerException.class,
            () -> QualityInputResolvers.resolve(new ItemStack(Items.STICK)));
        assertTrue(error.getMessage().contains(FIRST.toString()));
    }

    @Test
    public void propagationUsesResolverAnswersInsteadOfOnlyTheTag() {
        QualityInputResolvers.register(FIRST, stack -> {
            if (stack.is(Items.STICK)) {
                return Optional.of(true);
            }
            if (stack.is(Items.WHEAT)) {
                return Optional.of(false);
            }
            return Optional.empty();
        });

        List<ItemStack> mixedSticks = List.of(
            premium(new ItemStack(Items.STICK, 2)), new ItemStack(Items.STICK));
        assertFalse(QualityPropagation.propagates(QualityPropagation.DEFAULT_POLICY, mixedSticks));

        List<ItemStack> allPremiumSticks = List.of(
            premium(new ItemStack(Items.STICK, 2)), premium(new ItemStack(Items.STICK)));
        assertTrue(QualityPropagation.propagates(QualityPropagation.DEFAULT_POLICY, allPremiumSticks));

        // An explicitly excluded ordinary stack is not counted as an eligible ingredient to satisfy.
        List<ItemStack> excludedExtra = List.of(
            premium(new ItemStack(Items.STICK)), premium(new ItemStack(Items.WHEAT)));
        assertTrue(QualityPropagation.propagates(QualityPropagation.DEFAULT_POLICY, excludedExtra));
    }

    @Test
    public void declareOutputWritesTheSameStackOnceWithoutCopying() {
        ItemStack delivered = new ItemStack(Items.COOKED_BEEF, 3);
        ItemStack declared = QualityApi.declareOutput(delivered, QualityDefinitions.PREMIUM_ID);
        assertSame(delivered, declared);
        assertEquals(3, delivered.getCount());
        assertTrue(QualityApi.is(delivered, QualityDefinitions.PREMIUM_ID));

        // Declaring the same premium stack again is idempotent and still the same stack.
        ItemStack again = QualityApi.declarePremiumOutput(delivered);
        assertSame(delivered, again);
        assertEquals(3, delivered.getCount());
        assertTrue(QualityApi.is(delivered, QualityDefinitions.PREMIUM_ID));

        ItemStack defined = new ItemStack(Items.BREAD, 2);
        assertSame(defined, QualityApi.declareOutput(defined, QualityDefinitions.PREMIUM));
        assertTrue(QualityApi.is(defined, QualityDefinitions.PREMIUM_ID));
        assertEquals(2, defined.getCount());

        assertThrows(IllegalArgumentException.class,
            () -> QualityApi.declareOutput(ItemStack.EMPTY, QualityDefinitions.PREMIUM_ID));
    }
}
