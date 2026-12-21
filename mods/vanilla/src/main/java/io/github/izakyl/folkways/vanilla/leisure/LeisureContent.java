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
 * Registers every shipped leisure facility family — zoo, aquarium, restaurant, public tavern, tea house/cafe,
 * theatre/music stage, bathhouse/hot spring and fairground/amusement fair — on the same colony holding, zone and
 * card model the production facilities use. All of them are leisure facilities in the operations catalog: there is no
 * separate scenery venue kind. They add no block, item, entity or container, carry no production profile and no
 * facility grade. Their IDs and names stay distinct from Kaleidoscope Tavern/Cookery and from residential leisure
 * rooms. Every threshold stays in the family's data file under {@code folkways/leisure/}; no service, dining, stock
 * or tick behaviour is registered here.
 */
public final class LeisureContent {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "leisure");

    public static final ResourceLocation ZOO = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "zoo");

    public static final ResourceLocation AQUARIUM =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "aquarium");

    public static final ResourceLocation RESTAURANT =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "restaurant");

    public static final ResourceLocation PUBLIC_TAVERN =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "public_tavern");

    public static final ResourceLocation TEA_HOUSE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "tea_house");

    public static final ResourceLocation THEATRE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "theatre");

    public static final ResourceLocation BATHHOUSE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "bathhouse");

    public static final ResourceLocation FAIRGROUND =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fairground");

    public static final List<ResourceLocation> FAMILIES = List.of(ZOO, AQUARIUM, RESTAURANT, PUBLIC_TAVERN,
        TEA_HOUSE, THEATRE, BATHHOUSE, FAIRGROUND);

    private LeisureContent() {
    }

    public static void declare(Declaring declaring) {
        declaring.colony(ID, scope -> {
            scope.activeWhileHeld(ZOO, AQUARIUM, RESTAURANT, PUBLIC_TAVERN, TEA_HOUSE, THEATRE, BATHHOUSE,
                FAIRGROUND);
            LeisurePresence state = new LeisurePresence();
            scope.share(state);
            for (ResourceLocation family : FAMILIES) {
                scope.watch(family, state);
            }
            scope.closed(state::closed);
        });
    }

    public static void enroll(Registering registering) {
        for (ResourceLocation family : FAMILIES) {
            registering.holding(family, colony -> kind(colony));
        }
        registering.enrollment(ID, new Enrollment(List.of(
            new Delegation(ZOO, new Shape.Volume(cap()), ResourceLocation.withDefaultNamespace("cow_spawn_egg"))
                .in(Category.CONSTRUCTION),
            new Delegation(AQUARIUM, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("tropical_fish_bucket")).in(Category.CONSTRUCTION),
            new Delegation(RESTAURANT, new Shape.Volume(cap()), ResourceLocation.withDefaultNamespace("cake"))
                .in(Category.CONSTRUCTION),
            new Delegation(PUBLIC_TAVERN, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("honey_bottle")).in(Category.CONSTRUCTION),
            new Delegation(TEA_HOUSE, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("glass_bottle")).in(Category.CONSTRUCTION),
            new Delegation(THEATRE, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("jukebox")).in(Category.CONSTRUCTION),
            new Delegation(BATHHOUSE, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("water_bucket")).in(Category.CONSTRUCTION),
            new Delegation(FAIRGROUND, new Shape.Volume(cap()),
                ResourceLocation.withDefaultNamespace("firework_rocket")).in(Category.CONSTRUCTION)),
            Schema.none()));
        for (ResourceLocation family : FAMILIES) {
            FacilityCatalog.register(family, FacilityCatalog.Category.LEISURE);
        }
    }

    private static Optional<HoldingKind> kind(Colony colony) {
        return colony.service(ID, LeisurePresence.class).map(HoldingKind.class::cast);
    }

    // The zone volume reuses the existing pasture facility cap; the leisure config owns every leisure threshold.
    private static int cap() {
        return (int) Math.min(Integer.MAX_VALUE, FolkwaysVanillaConfig.maxPastureCells());
    }
}
