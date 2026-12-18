package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.front.api.Schema;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * The parcel roles a colony may give a parcel. Built-ins cover the common uses; modules register more through the
 * front's {@link io.github.izakyl.folkways.core.front.api.Registering}. A nursery is a plant nursery; an animal
 * nursery is only a flag on a pen parcel, not a role.
 */
public final class ParcelRoles {

    public static final String NAMESPACE = "folkways_core";
    public static final ResourceLocation DEFAULT_ROLE = id("default");
    public static final ResourceLocation CROP_PLOT = id("crop_plot");
    public static final ResourceLocation FALLOW = id("fallow");
    public static final ResourceLocation PLANT_NURSERY = id("plant_nursery");
    public static final ResourceLocation PEN = id("pen");
    public static final ResourceLocation GRAZING = id("grazing");
    public static final ResourceLocation SHELTER = id("shelter");
    public static final ResourceLocation FOREST_STAND = id("forest_stand");
    public static final ResourceLocation FOREST_NURSERY = id("forest_nursery");
    public static final ResourceLocation MINE_FACE = id("mine_face");
    public static final ResourceLocation BENCH = id("bench");
    public static final ResourceLocation DOCK = id("dock");
    public static final ResourceLocation WATER = id("water");

    /** A pen parcel's functional marker for a young-animal pen. It is not a role of its own. */
    public static final String NURSERY_PEN_FLAG = "nursery_pen";

    public static final Schema.Setting PEN_NURSERY = new Schema.Setting.Flag(NURSERY_PEN_FLAG,
        "folkways.settings.parcel.nursery_pen", ResourceLocation.withDefaultNamespace("lead"), false);

    private static final Map<ResourceLocation, ParcelRole> ROLES = new LinkedHashMap<>();
    private static final Map<ResourceLocation, ResourceLocation> DELEGATIONS = new LinkedHashMap<>();

    static {
        register(ParcelRole.plain(DEFAULT_ROLE));
        register(ParcelRole.plain(CROP_PLOT));
        register(ParcelRole.plain(FALLOW));
        register(ParcelRole.plain(PLANT_NURSERY));
        register(new ParcelRole.Defined(PEN, new Schema(List.of(PEN_NURSERY)), ParcelSettingsCodec.STANDARD));
        register(ParcelRole.plain(GRAZING));
        register(ParcelRole.plain(SHELTER));
        register(ParcelRole.plain(FOREST_STAND));
        register(ParcelRole.plain(FOREST_NURSERY));
        register(ParcelRole.plain(MINE_FACE));
        register(ParcelRole.plain(BENCH));
        register(ParcelRole.plain(DOCK));
        register(ParcelRole.plain(WATER));

        alias("folkways_vanilla:farm", CROP_PLOT);
        alias("folkways_vanilla:pasture", PEN);
        alias("folkways_vanilla:apiary", SHELTER);
        alias("folkways_vanilla:fish", WATER);
        alias("folkways_vanilla:ground", DEFAULT_ROLE);
    }

    private ParcelRoles() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
    }

    public static void register(ParcelRole role) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(role.id(), "role id");
        if (ROLES.putIfAbsent(role.id(), role) != null) {
            throw new IllegalStateException(role.id() + " parcel role is already registered");
        }
    }

    /** The role a zone of this delegation uses for its implicit default parcel when it names none. */
    public static ResourceLocation defaultRole(ResourceLocation delegation) {
        return delegation == null ? DEFAULT_ROLE : DELEGATIONS.getOrDefault(delegation, DEFAULT_ROLE);
    }

    /** Lets a module choose the role its delegation's default parcel takes; the same pairing may repeat. */
    public static void registerDefaultRole(ResourceLocation delegation, ResourceLocation role) {
        Objects.requireNonNull(delegation, "delegation");
        Objects.requireNonNull(role, "role");
        require(role);
        ResourceLocation prior = alias(delegation, role);
        if (prior != null && !prior.equals(role)) {
            throw new IllegalStateException(delegation + " already defaults to parcel role " + prior);
        }
    }

    private static void alias(String delegation, ResourceLocation role) {
        DELEGATIONS.putIfAbsent(ResourceLocation.parse(delegation), role);
    }

    private static ResourceLocation alias(ResourceLocation delegation, ResourceLocation role) {
        return DELEGATIONS.putIfAbsent(delegation, role);
    }

    public static Optional<ParcelRole> find(ResourceLocation id) {
        return Optional.ofNullable(ROLES.get(id));
    }

    public static ParcelRole require(ResourceLocation id) {
        ParcelRole role = ROLES.get(id);
        if (role == null) {
            throw new ParcelRefused(ParcelRefused.Reason.UNKNOWN_ROLE, "unknown parcel role " + id);
        }
        return role;
    }

    public static List<ParcelRole> all() {
        return List.copyOf(ROLES.values());
    }

    /** Whether the parcel is a pen marked as a young-animal pen. */
    public static boolean isNurseryPen(Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        return parcel.role().equals(PEN) && parcel.settings().flag(NURSERY_PEN_FLAG);
    }
}
