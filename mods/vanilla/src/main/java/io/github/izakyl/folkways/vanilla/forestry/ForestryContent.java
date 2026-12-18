package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Category;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.api.Enrollment;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.vocation.api.Vocation;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * The independent forestry facility: a tree stand holding with its own delegation, parcel roles, plan settings
 * and work nodes. It reuses the farming trade until the forestry vocation arrives in W25.
 */
public final class ForestryContent {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forestry");

    public static final ResourceLocation FORESTRY = ID;

    public static final ResourceLocation NURSERY =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "nursery");

    public static final ResourceLocation REPLANTING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "replanting");

    public static final ResourceLocation LOGGING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "logging");

    public static final ResourceLocation SKIDDING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "skidding");

    public static final ResourceLocation RENEWAL =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "renewal");

    public static final ResourceLocation SELECTING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "selecting");

    public static final ResourceLocation BUCKING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "bucking");

    public static final ResourceLocation THINNING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "thinning");

    public static final ResourceLocation TIDYING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "tidying_understory");

    public static final String CROP = "crop";
    public static final String INTENSITY = "intensity";
    public static final String RENEW = "renew";

    static final int CELL_TICKS = 10;
    static final int LOG_TICKS_PER_LOG = 12;
    static final int LOG_TICKS_PER_LEAF = 2;

    public static final ResourceLocation OAK_SAPLING = id("oak_sapling");
    public static final ResourceLocation SPRUCE_SAPLING = id("spruce_sapling");
    public static final ResourceLocation BIRCH_SAPLING = id("birch_sapling");
    public static final ResourceLocation JUNGLE_SAPLING = id("jungle_sapling");
    public static final ResourceLocation ACACIA_SAPLING = id("acacia_sapling");
    public static final ResourceLocation DARK_OAK_SAPLING = id("dark_oak_sapling");
    public static final ResourceLocation CHERRY_SAPLING = id("cherry_sapling");
    public static final ResourceLocation MANGROVE_PROPAGULE = id("mangrove_propagule");

    private static final List<ResourceLocation> SAPLINGS = List.of(
        OAK_SAPLING,
        SPRUCE_SAPLING,
        BIRCH_SAPLING,
        JUNGLE_SAPLING,
        ACACIA_SAPLING,
        DARK_OAK_SAPLING,
        CHERRY_SAPLING,
        MANGROVE_PROPAGULE,
        ResourceLocation.fromNamespaceAndPath("minecraft", "spruce_sapling/square"),
        ResourceLocation.fromNamespaceAndPath("minecraft", "jungle_sapling/square"));

    public static final Schema.Setting SPECIES = new Schema.Setting.Choice(CROP,
        "folkways.settings.forestry.species", OAK_SAPLING, SAPLINGS, OAK_SAPLING);

    public static final Schema.Setting INTENSITY_SETTING = new Schema.Setting.Count(INTENSITY,
        "folkways.settings.forestry.intensity", ResourceLocation.withDefaultNamespace("iron_axe"), 0, 100, 50);

    public static final Schema.Setting RENEW_SETTING = new Schema.Setting.Flag(RENEW,
        "folkways.settings.forestry.renew", OAK_SAPLING, true);

    private static final Schema SCHEMA = new Schema(List.of(SPECIES, INTENSITY_SETTING, RENEW_SETTING));

    private ForestryContent() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.withDefaultNamespace(path);
    }

    public static Schema schema() {
        return SCHEMA;
    }

    public static List<ResourceLocation> saplings() {
        return SAPLINGS;
    }

    public static void declare(Declaring declaring) {
        declaring.colony(ID, scope -> {
            // The presence also runs while an old farm is held so the one-time sapling-farm migration can move it.
            scope.activeWhileHeld(FORESTRY, FarmingContent.PLOT);
            ForestryPresence state = new ForestryPresence(scope.colony(), scope.server());
            scope.share(state);
            scope.tick(state::tick);
            scope.closed(state::closed);
        });
    }

    public static void enroll(Registering registering) {
        registering.defaultParcelRole(FORESTRY, ParcelRoles.FOREST_STAND);
        registering.holding(FORESTRY,
            colony -> colony.service(ID, ForestryPresence.class).map(HoldingKind.class::cast));
        registering.enrollment(ID, new Enrollment(List.of(new Delegation(FORESTRY,
            new Shape.Volume(FolkwaysVanillaConfig.maxForestryCells()), SCHEMA, OAK_SAPLING)
            .in(Category.FOOD)), Schema.none()));
    }

    public static Vocation trade() {
        return FarmingContent.trade();
    }

    // Work done in one go takes longer the more of it there is, but less and less so.
    static int ticksFor(int unit, double amount) {
        return Math.max(1, (int) Math.round(unit * Math.log1p(amount) / Math.log(2)));
    }
}
