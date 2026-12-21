package io.github.izakyl.folkways.vanilla.venue;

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
 * Registers the zoo and aquarium families on the same colony holding, zone and card model the production
 * facilities use; they are listed as leisure facilities in the operations catalog. They add no block, item, entity
 * or container, carry no production profile and no facility grade: a held zone is only a family instance whose card
 * reads its family's world evidence config.
 */
public final class VenueContent {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "venue");

    public static final ResourceLocation ZOO = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "zoo");

    public static final ResourceLocation AQUARIUM =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "aquarium");

    public static final List<ResourceLocation> FAMILIES = List.of(ZOO, AQUARIUM);

    private VenueContent() {
    }

    public static void declare(Declaring declaring) {
        declaring.colony(ID, scope -> {
            scope.activeWhileHeld(ZOO, AQUARIUM);
            VenuePresence state = new VenuePresence();
            scope.share(state);
            scope.watch(ZOO, state);
            scope.watch(AQUARIUM, state);
            scope.closed(state::closed);
        });
    }

    public static void enroll(Registering registering) {
        registering.holding(ZOO, colony -> kind(colony));
        registering.holding(AQUARIUM, colony -> kind(colony));
        registering.enrollment(ID, new Enrollment(List.of(
            new Delegation(ZOO, new Shape.Volume(cap()), ResourceLocation.withDefaultNamespace("cow_spawn_egg"))
                .in(Category.CONSTRUCTION),
            new Delegation(AQUARIUM, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("tropical_fish_bucket")).in(Category.CONSTRUCTION)),
            Schema.none()));
        for (ResourceLocation family : FAMILIES) {
            FacilityCatalog.register(family, FacilityCatalog.Category.LEISURE);
        }
    }

    private static Optional<HoldingKind> kind(Colony colony) {
        return colony.service(ID, VenuePresence.class).map(HoldingKind.class::cast);
    }

    // The zone volume reuses the existing pasture facility cap; the venue config owns every scenery threshold.
    private static int cap() {
        return (int) Math.min(Integer.MAX_VALUE, FolkwaysVanillaConfig.maxPastureCells());
    }
}
