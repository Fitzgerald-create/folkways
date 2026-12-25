package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.FacilitySceneryLine;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.core.scenery.api.FacilitySceneryValue;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * Shared end-of-card summary for the five facility cards: the facility's own scenery value with the sources it is
 * made of, and the clamped facility-side effect totals with the ceilings currently in force. It reads the same
 * evaluation and {@link FacilityEffects} settings the gameplay uses, so the card, the panel, the detail and the
 * unified SCENERY publish show one set of numbers.
 */
public final class FacilityCardSummary {

    private FacilityCardSummary() {
    }

    /** Appends the own scenery value with its source breakdown and the facility effect totals to a card's lines. */
    public static void append(List<Line> lines, BuildingProfile profile, BuildingEvaluation evaluation) {
        FacilitySceneryValue.Reading own = FacilitySceneryValue.of(evaluation);
        lines.add(Line.text(Component.translatable(FacilitySceneryLine.KEY,
            FacilitySceneryLine.own(Optional.of(own.total())))));
        lines.add(Line.text(Component.translatable(FacilitySceneryLine.SOURCES_KEY,
            FacilitySceneryLine.sources(sourceRows(profile, own)))));

        FacilityEffectLedger ledger = FacilityEffects.atFacility(evaluation);
        Component effects = Component.translatable("folkways.card.effects",
            Component.translatable("folkways.card.effect_count",
                value(ledger, FacilityEffectKeys.PRIMARY_OUTPUT_COUNT, true)),
            Component.translatable("folkways.card.effect_high_tier",
                value(ledger, FacilityEffectKeys.HIGH_TIER_CHANCE, true)),
            Component.translatable("folkways.card.effect_premium",
                value(ledger, FacilityEffectKeys.PREMIUM_CHANCE, true)),
            Component.translatable("folkways.card.effect_scenery",
                value(ledger, FacilityEffectKeys.SCENERY, false)));
        lines.add(Line.text(effects));
    }

    /**
     * The one compact scenery line a facility panel shows: this facility's own scenery value, with the hover that
     * names its sources and the surrounding and regional 0-100 readings. The own value is the same one the unified
     * SCENERY publish registers.
     */
    public static Line sceneryLine(BuildingProfile profile, BuildingEvaluation evaluation, ServerLevel level,
            Collection<BlockPos> cells) {
        return sceneryLine(profile, FacilitySceneryValue.of(evaluation), level, cells);
    }

    /** The compact scenery line of a facility whose own scenery reading is already combined from its layers. */
    public static Line sceneryLine(BuildingProfile profile, FacilitySceneryValue.Reading own, ServerLevel level,
            Collection<BlockPos> cells) {
        BlockPos anchor = cells == null || cells.isEmpty() ? null : FacilityScenerySources.anchor(cells);
        return FacilitySceneryLine.line(FacilitySceneryLine.reading(Optional.of(own.total()),
            sourceRows(profile, own), level, anchor));
    }

    /** The panel scenery line of a facility whose own scenery value cannot be read at all. */
    public static Line unreadableSceneryLine() {
        return FacilitySceneryLine.line(FacilitySceneryLine.Reading.unknown());
    }

    /** What one production facility adds to the unified detail shell: its own scenery value and its sources. */
    public static FacilityDetail sceneryDetail(BuildingProfile profile, BuildingEvaluation evaluation) {
        return sceneryDetail(profile, FacilitySceneryValue.of(evaluation));
    }

    /** What a facility with an already combined scenery reading adds to the unified detail shell. */
    public static FacilityDetail sceneryDetail(BuildingProfile profile, FacilitySceneryValue.Reading own) {
        return new FacilityDetail(Optional.of(own.total()), scenerySourceLines(profile, own),
            Optional.empty(), List.of(), List.of());
    }

    /** What a production facility adds to the detail shell when its own scenery value cannot be read. */
    public static FacilityDetail unreadableSceneryDetail() {
        return new FacilityDetail(Optional.empty(), List.of(), Optional.empty(), List.of(), List.of());
    }

    /** One row per source of a facility's own scenery value; the rows add up to its total. */
    public static List<Component> sourceRows(BuildingProfile profile, FacilitySceneryValue.Reading own) {
        List<Component> rows = new ArrayList<>();
        for (FacilitySceneryValue.Source source : own.sources()) {
            rows.add(FacilitySceneryLine.source(label(profile, source.id()), source.points()));
        }
        return List.copyOf(rows);
    }

    /** The source breakdown of one facility's own scenery value as detail lines. */
    public static List<Line> scenerySourceLines(BuildingProfile profile, FacilitySceneryValue.Reading own) {
        List<Line> lines = new ArrayList<>();
        for (Component row : sourceRows(profile, own)) {
            lines.add(Line.text(row));
        }
        return List.copyOf(lines);
    }

    private static Component value(FacilityEffectLedger ledger, ResourceLocation key, boolean percent) {
        FacilityEffectLedger.Value held = ledger.value(key).orElse(null);
        double applied = held == null ? 0.0D : held.applied();
        double cap = ledger.settings().capFor(FacilityEffectKeys.require(key));
        Component value = Component.translatable("folkways.card.effect_value",
            Component.literal(percent ? formatPercent(applied) : formatPoints(applied)),
            Component.literal(percent ? formatPercent(cap) : formatPoints(cap)));
        if (held != null && held.capped()) {
            return Component.translatable("folkways.card.effect_capped", value);
        }
        return value;
    }

    private static Component label(BuildingProfile profile, String id) {
        for (BuildingProfile.Root root : profile.styles()) {
            if (root.id().equals(id)) {
                return label(root.name(), id);
            }
        }
        for (BuildingProfile.Root root : profile.modes()) {
            if (root.id().equals(id)) {
                return label(root.name(), id);
            }
        }
        for (BuildingProfile.Node node : profile.nodes()) {
            if (node.id().equals(id)) {
                return label(node.name(), id);
            }
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            if (craft.id().equals(id)) {
                return label(craft.name(), id);
            }
        }
        for (BuildingProfile.Beauty beauty : profile.beauty()) {
            if (beauty.id().equals(id)) {
                return label(beauty.name(), id);
            }
        }
        return id.startsWith("folkways.") ? Component.translatable(id) : Component.literal(id);
    }

    private static Component label(Optional<String> name, String fallback) {
        return name.<Component>map(Component::translatable).orElseGet(() -> Component.literal(fallback));
    }

    private static String formatPercent(double value) {
        double percent = value * 100.0D;
        if (Math.abs(percent) < 1.0E-9D) {
            return "0%";
        }
        String number = Math.abs(percent - Math.rint(percent)) < 1.0E-6D
            ? Long.toString(Math.round(percent))
            : String.format(Locale.ROOT, "%.1f", percent);
        return (percent > 0.0D ? "+" : "") + number + "%";
    }

    private static String formatPoints(double value) {
        return Math.abs(value - Math.rint(value)) < 1.0E-9D
            ? Long.toString(Math.round(value))
            : String.format(Locale.ROOT, "%.2f", value);
    }
}
