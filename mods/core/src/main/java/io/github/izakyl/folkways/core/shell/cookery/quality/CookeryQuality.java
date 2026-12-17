package io.github.izakyl.folkways.core.shell.cookery.quality;

import com.github.ysbbbbbb.kaleidoscopecookery.init.tag.TagMod;
import io.github.izakyl.folkways.core.quality.api.QualityInputResolvers;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Kaleidoscope Cookery's quality adapter: which Cookery inputs count as food ingredients, and which Cookery
 * outputs may carry a quality. All decisions stay in this optional integration, never in Core's generic layer.
 */
public final class CookeryQuality {

    private static final ResourceLocation OWNER = ResourceLocation.fromNamespaceAndPath("folkways_core", "cookery");
    private static final String NAMESPACE = "kaleidoscope_cookery";
    private static final Set<ResourceLocation> INTERMEDIATES = Set.of(
        id("flour"),
        id("raw_dough"),
        id("raw_noodles"),
        id("stuffed_dough_food"),
        id("raw_zongzi"),
        id("raw_bamboo_tube_rice"),
        id("fresh_tea_leaves"),
        id("dried_tea_leaves"),
        id("rice"));
    private static boolean registered;

    private CookeryQuality() {
    }

    /** Registers the Cookery ingredient resolver while the Cookery integration is enabled. */
    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        QualityInputResolvers.register(OWNER, CookeryQuality::input);
    }

    /**
     * True when the stack is a Cookery food, tea ingredient or processed food input. Everything else defers so
     * data packs and the built-in tags keep control; oil and tools are never food inputs.
     */
    public static Optional<Boolean> input(ItemStack stack) {
        if (stack.isEmpty() || !cookery(stack)) {
            return Optional.empty();
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        boolean eligible = stack.is(TagMod.MEALS) || stack.is(TagMod.FEASTS) || stack.is(TagMod.TEA_BAGS)
            || INTERMEDIATES.contains(id) || stack.has(DataComponents.FOOD);
        return eligible ? Optional.of(true) : Optional.empty();
    }

    /**
     * True when a Cookery output may carry quality: its meals/feasts, processed intermediates and any food item
     * with vanilla food properties. Failed dishes stay ordinary. Vanilla outputs are judged by Core's tags.
     */
    public static boolean eligibleOutput(ItemStack stack) {
        if (stack.isEmpty() || !cookery(stack)) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id.getPath().equals("dark_cuisine") || id.getPath().equals("suspicious_stir_fry")) {
            return false;
        }
        return stack.is(TagMod.MEALS) || stack.is(TagMod.FEASTS) || INTERMEDIATES.contains(id)
            || stack.has(DataComponents.FOOD);
    }

    private static boolean cookery(ItemStack stack) {
        return NAMESPACE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace());
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
    }
}
