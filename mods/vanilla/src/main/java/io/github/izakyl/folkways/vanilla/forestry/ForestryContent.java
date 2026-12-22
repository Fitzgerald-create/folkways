package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.effect.Modifier;
import io.github.izakyl.folkways.core.effect.Scope;
import io.github.izakyl.folkways.core.effect.Stats;
import io.github.izakyl.folkways.core.effect.perk.Perk;
import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Category;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.api.Enrollment;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.vocation.api.Keenness;
import io.github.izakyl.folkways.core.vocation.api.Vocation;
import io.github.izakyl.folkways.core.vocation.api.VocationGroup;
import io.github.izakyl.folkways.core.vocation.api.VocationSpec;
import io.github.izakyl.folkways.core.vocation.api.Vocations;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;

/**
 * The independent forestry facility: a tree stand holding with its own delegation, parcel roles, plan settings,
 * work nodes and the forester vocation. Its residents work the stand under their own trade rather than reusing
 * farming, and every node accrues forestry experience and speed.
 */
public final class ForestryContent {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forestry");

    public static final ResourceLocation FORESTRY = ID;

    public static final ResourceLocation VOCATION =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "forestry");

    public static final String QUICK_HANDS = "forestry_quick_hands";
    public static final String TOOL_CARE = "forestry_tool_care";

    private static final VocationSpec SPEC = new VocationSpec(VOCATION, List.of(
        new Perk(QUICK_HANDS, 3, Perk.Grant.haste(VOCATION, FolkwaysVanillaConfig::forestryHaste)),
        new Perk(TOOL_CARE, 3, rank -> List.of(new Modifier.Multiply(Stats.TOOL_WEAR,
            new double[] {.85D, .7D, .55D}[rank - 1], Scope.trade(VOCATION))))),
        List.of(ItemSpec.of(ItemTags.AXES)))
        .ordered(150)
        .priority(Keenness.SECOND)
        .grouped(VocationGroup.GATHERING);

    private static final Workload.Haste HASTE = Workload.Haste.of(VOCATION);

    public static double haste(Worker who) {
        return HASTE.of(who);
    }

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

    public static final ResourceLocation INSPECTING =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "inspecting");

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
        declaring.vocation(SPEC);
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
            .in(Category.PRODUCTION)), Schema.none()));
    }

    public static Vocation trade() {
        return Vocations.required(VOCATION);
    }

    // Work done in one go takes longer the more of it there is, but less and less so.
    static int ticksFor(int unit, double amount) {
        return Math.max(1, (int) Math.round(unit * Math.log1p(amount) / Math.log(2)));
    }
}
