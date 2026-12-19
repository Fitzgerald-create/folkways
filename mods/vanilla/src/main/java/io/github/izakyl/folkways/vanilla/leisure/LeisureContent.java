package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Category;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.api.Enrollment;
import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * Registers the first leisure venue families (restaurant and public tavern) on the same colony holding, zone and
 * card model the production facilities and scenic venues use. Leisure venues add no block, item, entity or container,
 * carry no production profile and no facility grade, and are registered in W59's Operations catalog as leisure
 * facilities. Their IDs and names stay distinct from Kaleidoscope Tavern/Cookery and from residential leisure rooms.
 */
public final class LeisureContent {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "leisure_venue");

    public static final ResourceLocation RESTAURANT =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "restaurant");

    public static final ResourceLocation PUBLIC_TAVERN =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "public_tavern");

    public static final List<ResourceLocation> FAMILIES = List.of(RESTAURANT, PUBLIC_TAVERN);

    private LeisureContent() {
    }

    public static void declare(Declaring declaring) {
        declaring.colony(ID, scope -> {
            scope.activeWhileHeld(RESTAURANT, PUBLIC_TAVERN);
            LeisurePresence state = new LeisurePresence();
            scope.share(state);
            scope.watch(RESTAURANT, state);
            scope.watch(PUBLIC_TAVERN, state);
            scope.closed(state::closed);
        });
    }

    public static void enroll(Registering registering) {
        registering.holding(RESTAURANT, colony -> kind(colony));
        registering.holding(PUBLIC_TAVERN, colony -> kind(colony));
        registering.enrollment(ID, new Enrollment(List.of(
            new Delegation(RESTAURANT, new Shape.Volume(cap()), ResourceLocation.withDefaultNamespace("cake"))
                .in(Category.CONSTRUCTION),
            new Delegation(PUBLIC_TAVERN, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("honey_bottle")).in(Category.CONSTRUCTION)),
            Schema.none()));
        FacilityCatalog.register(RESTAURANT, FacilityCatalog.Category.LEISURE);
        FacilityCatalog.register(PUBLIC_TAVERN, FacilityCatalog.Category.LEISURE);
    }

    private static Optional<HoldingKind> kind(Colony colony) {
        return colony.service(ID, LeisurePresence.class).map(HoldingKind.class::cast);
    }

    // The zone volume reuses the existing pasture facility cap; the leisure config owns every leisure threshold.
    private static int cap() {
        return (int) Math.min(Integer.MAX_VALUE, FolkwaysVanillaConfig.maxPastureCells());
    }
}
