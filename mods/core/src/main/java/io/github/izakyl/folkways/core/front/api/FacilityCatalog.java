package io.github.izakyl.folkways.core.front.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;

/**
 * The data-driven categories the Operations facilities page filters by. A module registers the facility kinds it
 * already owns here; no kind is inferred from new gameplay data and registering one adds no facility, block or item.
 * Scenery venue families are recognized from the venue registry directly; areas come from the page's district and
 * zone records; a category with no registered source (leisure and networks in the first version) stays empty.
 */
public final class FacilityCatalog {

    /** One filter category bit, used in the listing rows sent to the client. */
    public enum Category {
        PRODUCTION("production"),
        SCENERY("scenery"),
        LEISURE("leisure"),
        AREAS("areas"),
        NETWORKS("networks"),
        PROBLEMS("problems");

        private final String key;

        Category(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public int bit() {
            return 1 << ordinal();
        }
    }

    private static final Map<ResourceLocation, EnumSet<Category>> REGISTERED = new ConcurrentHashMap<>();

    private FacilityCatalog() {
    }

    /** Marks a facility kind as belonging to a category; repeated registrations add to the kind's categories. */
    public static void register(ResourceLocation kind, Category category) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(category, "category");
        if (category == Category.PROBLEMS) {
            throw new IllegalArgumentException("problems are computed from each facility's state");
        }
        REGISTERED.compute(kind, (id, held) -> {
            EnumSet<Category> next = held == null ? EnumSet.noneOf(Category.class) : EnumSet.copyOf(held);
            next.add(category);
            return next;
        });
    }

    /** The registered categories of a kind, a fresh set so callers may add computed categories to it. */
    public static EnumSet<Category> categories(ResourceLocation kind) {
        Objects.requireNonNull(kind, "kind");
        EnumSet<Category> held = REGISTERED.get(kind);
        return held == null ? EnumSet.noneOf(Category.class) : EnumSet.copyOf(held);
    }

    /** Every kind registered under a category, sorted by id so callers get a stable order. */
    public static List<ResourceLocation> kinds(Category category) {
        Objects.requireNonNull(category, "category");
        List<ResourceLocation> kinds = new ArrayList<>();
        REGISTERED.forEach((kind, held) -> {
            if (held.contains(category)) {
                kinds.add(kind);
            }
        });
        kinds.sort(Comparator.comparing(ResourceLocation::toString));
        return List.copyOf(kinds);
    }

    /** Forgets every registration; meant for tests. */
    public static void clear() {
        REGISTERED.clear();
    }
}
