package io.github.izakyl.folkways.core.front.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import io.github.izakyl.folkways.core.facility.api.Operating;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;

/**
 * The data-driven categories the Operations facilities page filters by. A module registers the facility kinds it
 * already owns here; no kind is inferred from new gameplay data and registering one adds no facility, block or item.
 * Facility kinds are listed as production or leisure facilities; areas, networks and problems are filter views.
 */
public final class FacilityCatalog {

    /** One filter category bit, used in the listing rows sent to the client. */
    public enum Category {
        PRODUCTION("production"),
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

    /**
     * The categories of one facility instance. The kind's registration is the base; when the instance's current role
     * differs from it (for example a future fishery or forestry upgraded from production to leisure), the instance's
     * role decides which facility category it is listed under.
     */
    public static EnumSet<Category> categories(Operating facility) {
        Objects.requireNonNull(facility, "facility");
        EnumSet<Category> held = categories(facility.kind());
        Operating.Role role = facility.role();
        if (role == Operating.Role.LEISURE) {
            held.remove(Category.PRODUCTION);
            held.add(Category.LEISURE);
        } else if (role == Operating.Role.PRODUCTION && held.contains(Category.LEISURE)) {
            held.remove(Category.LEISURE);
            held.add(Category.PRODUCTION);
        }
        return held;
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
