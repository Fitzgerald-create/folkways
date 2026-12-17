package io.github.izakyl.folkways.core.quality.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Registry of third-party ingredient resolvers. Resolvers answer in registration order; the first non-empty
 * answer decides, and no answer falls back to {@link QualityTags#PREMIUM_INGREDIENT}.
 */
public final class QualityInputResolvers {

    private record Entry(ResourceLocation owner, QualityInputResolver resolver) {
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final AtomicReference<List<Entry>> SNAPSHOT = new AtomicReference<>(List.of());

    private QualityInputResolvers() {
    }

    /** Registers one resolver under its owner; an owner may register only once. */
    public static synchronized void register(ResourceLocation owner, QualityInputResolver resolver) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(resolver, "resolver");
        if (ENTRIES.stream().anyMatch(entry -> entry.owner().equals(owner))) {
            throw new IllegalStateException("quality input resolver " + owner + " is already registered");
        }
        ENTRIES.add(new Entry(owner, resolver));
        SNAPSHOT.set(List.copyOf(ENTRIES));
    }

    /** Removes the resolver registered by an owner; used by tests and integration reloads. */
    public static synchronized void unregister(ResourceLocation owner) {
        Objects.requireNonNull(owner, "owner");
        if (ENTRIES.removeIf(entry -> entry.owner().equals(owner))) {
            SNAPSHOT.set(List.copyOf(ENTRIES));
        }
    }

    /** The first explicit resolver answer for the stack, or empty when every resolver defers. */
    public static Optional<Boolean> resolve(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        for (Entry entry : SNAPSHOT.get()) {
            Optional<Boolean> answer = Objects.requireNonNull(entry.resolver().eligibleIngredient(stack),
                () -> "quality input resolver " + entry.owner() + " returned null");
            if (answer.isPresent()) {
                return answer;
            }
        }
        return Optional.empty();
    }

    /** Resolves the stack's ingredient decision, falling back to the built-in tag when no resolver answers. */
    public static boolean eligibleIngredient(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        if (stack.isEmpty()) {
            return false;
        }
        return resolve(stack).orElseGet(() -> stack.is(QualityTags.PREMIUM_INGREDIENT));
    }
}
