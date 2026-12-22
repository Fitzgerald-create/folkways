package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Category;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The registry of what a district kind paints into being. A kind registered here declares which facility kind the
 * district appears as in the colony book, the icon it wears and which growth stage it follows, so new build content
 * only registers a content and does not change the district framework. Kinds not registered fall back to what the
 * kind data itself declares (field kinds fence, groundwork kinds prepare and leave, every other kind grows).
 */
public final class DistrictContents {

    /** How a district of this content is realised. */
    public enum Stage {
        /** Streets and lots grow through the ordinary order pipeline. */
        STANDARD,
        /** The painted area becomes a held field zone and its edge is fenced. */
        FIELD,
        /** The ground is prepared and the district is let go once it has. */
        GROUNDWORK
    }

    /** An optional source of extra status lines for a district facility, beyond the standard ones. */
    @FunctionalInterface
    public interface Lines {
        List<Line> lines(ServerLevel level, Colony colony, District district);
    }

    /**
     * One registered district content: the district kind it belongs to, the facility kind it is listed under, its
     * book icon, its growth stage and optional extra card lines.
     */
    public record Content(ResourceLocation kind, ResourceLocation facilityKind, ResourceLocation icon, Stage stage,
            Lines lines, Category category) {

        public static final Lines NO_LINES = (level, colony, district) -> List.of();

        public Content {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(facilityKind, "facilityKind");
            Objects.requireNonNull(icon, "icon");
            Objects.requireNonNull(stage, "stage");
            Objects.requireNonNull(lines, "lines");
            Objects.requireNonNull(category, "category");
        }

        public Content(ResourceLocation kind, ResourceLocation facilityKind, ResourceLocation icon, Stage stage,
                Lines lines) {
            this(kind, facilityKind, icon, stage, lines, Category.PUBLIC);
        }

        public Content(ResourceLocation kind, ResourceLocation facilityKind, ResourceLocation icon, Stage stage) {
            this(kind, facilityKind, icon, stage, NO_LINES, Category.PUBLIC);
        }
    }

    private static final ResourceLocation GRASS = ResourceLocation.withDefaultNamespace("grass_block");
    private static final Map<ResourceLocation, Content> REGISTERED = new ConcurrentHashMap<>();

    static {
        vanilla("residential", Stage.STANDARD, "grass_block", Category.RESIDENTIAL);
        vanilla("road", Stage.STANDARD, "bricks", Category.LOGISTICS);
        vanilla("railway", Stage.STANDARD, "rail", Category.LOGISTICS);
        vanilla("wall", Stage.STANDARD, "stone_bricks", Category.DEFENSE);
        vanilla("farm", Stage.FIELD, "wheat", Category.PRODUCTION);
        vanilla("forestry", Stage.FIELD, "oak_sapling", Category.PRODUCTION);
        vanilla("zoo", Stage.FIELD, "cow_spawn_egg", Category.LEISURE);
        vanilla("groundwork", Stage.GROUNDWORK, "dirt", Category.PUBLIC);
    }

    private DistrictContents() {
    }

    /** Registers (or replaces) what a district kind paints; the same content may be registered again harmlessly. */
    public static void register(Content content) {
        Objects.requireNonNull(content, "content");
        REGISTERED.put(content.kind(), content);
    }

    /** Removes a registration, falling back to the kind's own declaration again. */
    public static void unregister(ResourceLocation kind) {
        if (kind != null) {
            REGISTERED.remove(kind);
        }
    }

    public static Optional<Content> find(ResourceLocation kind) {
        return Optional.ofNullable(kind == null ? null : REGISTERED.get(kind));
    }

    /** Every registered content, sorted by district kind id. */
    public static List<Content> all() {
        return REGISTERED.values().stream()
            .sorted(Comparator.comparing(content -> content.kind().toString())).toList();
    }

    /** The registered content of a district kind, or the fallback derived from the kind's own declaration. */
    public static Content of(DistrictKind kind) {
        Objects.requireNonNull(kind, "kind");
        Content registered = REGISTERED.get(kind.id());
        if (registered != null) {
            return registered;
        }
        Stage stage = kind.field() != null ? Stage.FIELD
            : DistrictGroundwork.groundwork(kind) ? Stage.GROUNDWORK : Stage.STANDARD;
        return new Content(kind.id(), kind.id(), GRASS, stage);
    }

    /** The content for a district kind id, even when the kind itself is no longer loaded. */
    public static Content content(ResourceLocation kindId) {
        Objects.requireNonNull(kindId, "kindId");
        Content registered = REGISTERED.get(kindId);
        if (registered != null) {
            return registered;
        }
        return DistrictKinds.find(kindId).map(DistrictContents::of)
            .orElseGet(() -> new Content(kindId, kindId, GRASS, Stage.STANDARD));
    }

    /**
     * The group a district content is filed under: one of the book's five for a build task, and a public tool for
     * clearing the ground and for kinds that name no group of their own.
     */
    public static Category category(ResourceLocation kind) {
        return content(kind).category();
    }

    /** The translation key of a district kind's name, as its facility and card show it. */
    public static String titleKey(ResourceLocation kind) {
        Objects.requireNonNull(kind, "kind");
        return "folkways.district.kind." + kind.getNamespace() + "." + kind.getPath().replace('/', '.');
    }

    private static void vanilla(String path, Stage stage, String icon, Category category) {
        ResourceLocation kind = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path);
        register(new Content(kind, kind, ResourceLocation.withDefaultNamespace(icon), stage, Content.NO_LINES,
            category));
    }
}
