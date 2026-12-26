package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.TraitEffectText;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The one read-only way a module tells the trait chains a subarea currently has unlocked: which chains are open at
 * their highest active tier, how many still wait and which tier comes next. Registrations are keyed by the zone's
 * delegation, like crop plans and current forms; nothing is stored here, the reading is real-time from the module's
 * own latest evaluation, and a module that keeps no traits for its subareas reports nothing.
 */
public final class SubareaTraits {

    /** One displayed chain: its chain id, the highest active node, that node's tier and the chain's total tiers. */
    public record Row(String chain, String node, int tier, int total) {

        public Row {
            if (chain == null || chain.isBlank() || node == null || node.isBlank()) {
                throw new IllegalArgumentException("a trait row names its chain and node");
            }
            if (tier < 1 || total < tier) {
                throw new IllegalArgumentException("a trait row's tier lies within its chain");
            }
        }
    }

    /** One subarea's own scenery value and the points it adds to its farm's area scenery. */
    public record Scenery(double own, double farmBonus) {

        public Scenery {
            own = finiteNonNegative(own);
            farmBonus = finiteNonNegative(farmBonus);
        }

        private static double finiteNonNegative(double value) {
            return Double.isFinite(value) && value > 0.0D ? value : 0.0D;
        }
    }

    /**
     * The read-only trait summary of one subarea: its current style, displayed rows, locked chains and next tier,
     * the merged effects its unlocked traits give and the condition lines of its next locked tiers.
     */
    public record Summary(Optional<String> style, List<Row> rows, int locked, Optional<String> next,
            Optional<Scenery> scenery, List<TraitEffectText.Effect> effects, List<Line> lockedLines) {

        public Summary {
            style = style == null ? Optional.empty() : style;
            rows = rows == null ? List.of() : List.copyOf(rows);
            next = next == null ? Optional.empty() : next;
            locked = Math.max(0, locked);
            scenery = scenery == null ? Optional.empty() : scenery;
            effects = effects == null ? List.of() : List.copyOf(effects);
            lockedLines = lockedLines == null ? List.of() : List.copyOf(lockedLines);
        }

        public Summary(Optional<String> style, List<Row> rows, int locked, Optional<String> next,
                Optional<Scenery> scenery) {
            this(style, rows, locked, next, scenery, List.of(), List.of());
        }

        public Summary(Optional<String> style, List<Row> rows, int locked, Optional<String> next) {
            this(style, rows, locked, next, Optional.empty(), List.of(), List.of());
        }
    }

    /** A daily quota a module keeps for one subarea, shown beside its traits: used today and the daily cap. */
    public record Quota(int used, int cap) {

        public Quota {
            used = Math.max(0, used);
            cap = Math.max(0, cap);
        }
    }

    /** Reads the trait summary of one subarea of a zone as its module tells it now. */
    @FunctionalInterface
    public interface Reader {
        Optional<Summary> read(Colony colony, ZoneView zone, Parcel subarea);
    }

    /** Reads a subarea's current daily quota when its module keeps one and it applies now. */
    @FunctionalInterface
    public interface QuotaReader {
        Optional<Quota> read(Colony colony, ZoneView zone, Parcel subarea, ServerLevel level);
    }

    private static final Map<ResourceLocation, Reader> READERS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, QuotaReader> QUOTA_READERS = new ConcurrentHashMap<>();

    private SubareaTraits() {
    }

    /** Registers (or replaces) the reader of one delegation; registering the same delegation again is harmless. */
    public static void register(ResourceLocation delegation, Reader reader) {
        Objects.requireNonNull(delegation, "delegation");
        Objects.requireNonNull(reader, "reader");
        READERS.put(delegation, reader);
    }

    public static void unregister(ResourceLocation delegation) {
        if (delegation != null) {
            READERS.remove(delegation);
            QUOTA_READERS.remove(delegation);
        }
    }

    /** Registers (or replaces) the quota reader of one delegation; registering it again is harmless. */
    public static void registerQuota(ResourceLocation delegation, QuotaReader reader) {
        Objects.requireNonNull(delegation, "delegation");
        Objects.requireNonNull(reader, "reader");
        QUOTA_READERS.put(delegation, reader);
    }

    public static Optional<Reader> reader(ResourceLocation delegation) {
        return delegation == null ? Optional.empty() : Optional.ofNullable(READERS.get(delegation));
    }

    /**
     * Reads the trait summary of one named subarea of a district: the district's held zone names the module, the
     * parcel id names the subarea, and the module's reader answers. Empty when the district holds no zone, the
     * module keeps no traits, the subarea is unknown or the reader cannot answer.
     */
    public static Optional<Summary> read(Colony colony, District district, String parcelId) {
        if (colony == null || district == null || parcelId == null || parcelId.isBlank()) {
            return Optional.empty();
        }
        ColonyZone zone;
        try {
            zone = ColonyFront.of(colony).zone(district.id()).orElse(null);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
        if (zone == null) {
            return Optional.empty();
        }
        Reader reader = READERS.get(zone.delegation());
        if (reader == null) {
            return Optional.empty();
        }
        Parcel parcel = zone.parts().parcel(parcelId).orElse(null);
        if (parcel == null) {
            return Optional.empty();
        }
        try {
            Optional<Summary> found = reader.read(colony, zone, parcel);
            return found == null ? Optional.empty() : found;
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /**
     * Reads the daily quota of one named subarea when its module keeps one and it applies now; empty otherwise.
     * The caller supplies the level the district lives in so the module can read its own day counter.
     */
    public static Optional<Quota> quota(Colony colony, District district, String parcelId, ServerLevel level) {
        if (colony == null || district == null || parcelId == null || parcelId.isBlank() || level == null) {
            return Optional.empty();
        }
        ColonyZone zone;
        try {
            zone = ColonyFront.of(colony).zone(district.id()).orElse(null);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
        if (zone == null) {
            return Optional.empty();
        }
        QuotaReader reader = QUOTA_READERS.get(zone.delegation());
        if (reader == null) {
            return Optional.empty();
        }
        Parcel parcel = zone.parts().parcel(parcelId).orElse(null);
        if (parcel == null) {
            return Optional.empty();
        }
        try {
            Optional<Quota> found = reader.read(colony, zone, parcel, level);
            return found == null ? Optional.empty() : found;
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }
}
