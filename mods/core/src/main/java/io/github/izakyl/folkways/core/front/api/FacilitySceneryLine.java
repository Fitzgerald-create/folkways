package io.github.izakyl.folkways.core.front.api;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;

/**
 * The one compact scenery line every production and leisure facility panel shows: this facility's own scenery
 * value, and a hover that explains it with the same three values the detail window shows. The three are never
 * added together: the own value is what this facility contributes, the surrounding reading is the local 0-100
 * SCENERY aggregate around it, and the regional index is the 0-100 SCENERY index of the whole dimension.
 *
 * <p>A value of 0 shows as 0; a value that cannot be read at all shows the dash {@link #UNKNOWN} rather than a
 * false 0. Nothing here is saved: the line is derived on demand from the read layers.</p>
 */
public final class FacilitySceneryLine {

    /** The translation key of the compact panel line; a panel shows exactly one line with this key. */
    public static final String KEY = "folkways.card.scenery";
    /** The key of the full source breakdown; panels never keep it, details and hovers do. */
    public static final String SOURCES_KEY = "folkways.card.scenery_sources";
    /** The key of one source inside a breakdown. */
    public static final String SOURCE_KEY = "folkways.card.scenery_source";
    /** The key of the breakdown entry of a facility that has no scenery source. */
    public static final String NONE_KEY = "folkways.card.scenery_none";
    /** The key of the hover line naming this facility's own contribution. */
    public static final String OWN_KEY = "folkways.card.scenery.own";
    /** The key of the hover line naming the surrounding 0-100 reading. */
    public static final String LOCAL_KEY = "folkways.card.scenery.local";
    /** The key of the hover line naming the regional 0-100 index. */
    public static final String REGION_KEY = "folkways.card.scenery.region";
    /** The key of the hover line saying the three readings are separate and never added. */
    public static final String NOTE_KEY = "folkways.card.scenery.note";
    /** Shown instead of a number when the value cannot be read at all. */
    public static final String UNKNOWN = "—";

    /** One facility's scenery as a panel reads it: its own value, its sources and the two 0-100 readings. */
    public record Reading(Optional<Double> own, List<Component> sources, Optional<Double> local,
                          Optional<Double> region) {
        public Reading {
            Objects.requireNonNull(own, "own");
            Objects.requireNonNull(sources, "sources");
            Objects.requireNonNull(local, "local");
            Objects.requireNonNull(region, "region");
            sources = List.copyOf(sources);
        }

        /** The reading of a facility whose scenery cannot be read at all. */
        public static Reading unknown() {
            return new Reading(Optional.empty(), List.of(), Optional.empty(), Optional.empty());
        }
    }

    private FacilitySceneryLine() {
    }

    /** The compact panel line: this facility's own scenery value with the hover that explains it. */
    public static Line line(Reading reading) {
        Objects.requireNonNull(reading, "reading");
        return Line.text(Component.translatable(KEY, own(reading.own()))
            .withStyle(style -> style.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                hover(reading)))));
    }

    /** The hover of the compact line: this facility's contribution, its sources and the two 0-100 readings. */
    public static Component hover(Reading reading) {
        Objects.requireNonNull(reading, "reading");
        MutableComponent hover = Component.empty();
        hover.append(Component.translatable(OWN_KEY, signed(reading.own())));
        hover.append(Component.literal("\n")).append(Component.translatable(LOCAL_KEY, index(reading.local())));
        hover.append(Component.literal("\n")).append(Component.translatable(REGION_KEY, index(reading.region())));
        hover.append(Component.literal("\n")).append(Component.translatable(SOURCES_KEY,
            sources(reading.sources())));
        hover.append(Component.literal("\n")).append(Component.translatable(NOTE_KEY));
        return hover;
    }

    /** One row of a source breakdown: what a source is called and the points it adds. */
    public static Component source(Component label, double points) {
        Objects.requireNonNull(label, "label");
        return Component.translatable(SOURCE_KEY, label, amount(points));
    }

    /** The joined source breakdown, or the "none" entry when the facility has no scenery source. */
    public static Component sources(List<Component> parts) {
        Objects.requireNonNull(parts, "parts");
        if (parts.isEmpty()) {
            return Component.translatable(NONE_KEY);
        }
        MutableComponent joined = Component.empty();
        for (int at = 0; at < parts.size(); at++) {
            if (at > 0) {
                joined.append(", ");
            }
            joined.append(parts.get(at));
        }
        return joined;
    }

    /** The own value as the panel line shows it: a number, or the dash when it cannot be read. */
    public static String own(Optional<Double> value) {
        Objects.requireNonNull(value, "value");
        return value.map(FacilitySceneryLine::amount).orElse(UNKNOWN);
    }

    /** The own value with an explicit plus for a positive contribution, or the dash when it cannot be read. */
    public static String signed(Optional<Double> value) {
        Objects.requireNonNull(value, "value");
        return value.map(points -> points > 0.0D ? "+" + amount(points) : amount(points)).orElse(UNKNOWN);
    }

    /** A 0-100 reading as "12.0/100", or the dash when it cannot be read. */
    public static String index(Optional<Double> value) {
        Objects.requireNonNull(value, "value");
        return value.map(points -> amount(points) + "/100").orElse(UNKNOWN);
    }

    /** The surrounding 0-100 SCENERY reading at one anchor, or empty when it cannot be read. */
    public static Optional<Double> local(ServerLevel level, BlockPos anchor) {
        if (level == null || anchor == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(FacilityMetricField.localDisplay(FacilityMetric.SCENERY, level.dimension(),
                anchor));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    /** The regional 0-100 SCENERY index of one dimension, or empty when it cannot be read. */
    public static Optional<Double> region(ServerLevel level) {
        if (level == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(FacilityMetricField.regionDisplay(FacilityMetric.SCENERY, level.dimension()));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    /** One facility's reading with the two 0-100 values read at its anchor in the given level. */
    public static Reading reading(Optional<Double> own, List<Component> sources, ServerLevel level,
            BlockPos anchor) {
        return new Reading(own, sources, local(level, anchor), region(level));
    }

    private static String amount(double points) {
        return String.format(Locale.ROOT, "%.1f", points);
    }
}
