package io.github.izakyl.folkways.core.quality.api;

import io.github.izakyl.folkways.core.front.engine.registry.FolkwaysDataComponents;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;

/**
 * Reads, sets and clears quality on an item stack. It only touches the stack's data components, so copying,
 * splitting, saving and network sync follow the vanilla component rules without extra bookkeeping.
 */
public final class QualityApi {

    private QualityApi() {
    }

    /** The stored quality id, or empty when the stack is ordinary. */
    public static Optional<QualityId> id(ItemStack stack) {
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(stack.get(FolkwaysDataComponents.QUALITY));
    }

    /** The resolved definition of the stack's quality, or empty when the stack is ordinary. */
    public static Optional<QualityDefinition> get(ItemStack stack) {
        return id(stack).flatMap(QualityDefinitions::of);
    }

    public static boolean is(ItemStack stack, QualityId id) {
        Objects.requireNonNull(id, "id");
        return id(stack).filter(id::equals).isPresent();
    }

    public static void set(ItemStack stack, QualityId id) {
        Objects.requireNonNull(id, "id");
        QualityDefinitions.required(id);
        requireItems(stack);
        stack.set(FolkwaysDataComponents.QUALITY, id);
    }

    public static void set(ItemStack stack, QualityDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        set(stack, definition.id());
    }

    /**
     * Declares the quality a third-party processor has decided this output carries. The caller owns this exact
     * delivered stack and must call this at most once for each delivered stack, on the stack itself rather than a
     * copy; this writes the component on that same stack and never copies, splits or deduplicates outputs.
     */
    public static ItemStack declareOutput(ItemStack output, QualityId id) {
        set(output, id);
        return output;
    }

    /** Declares the built-in premium quality on this exact delivered output stack, at most once per stack. */
    public static ItemStack declarePremiumOutput(ItemStack output) {
        return declareOutput(output, QualityDefinitions.PREMIUM_ID);
    }

    /** Declares a quality definition on this exact delivered output stack, at most once per stack. */
    public static ItemStack declareOutput(ItemStack output, QualityDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        return declareOutput(output, definition.id());
    }

    public static void clear(ItemStack stack) {
        requireItems(stack);
        stack.remove(FolkwaysDataComponents.QUALITY);
    }

    private static void requireItems(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        if (stack.isEmpty()) {
            throw new IllegalArgumentException("an empty stack cannot carry quality");
        }
    }
}
