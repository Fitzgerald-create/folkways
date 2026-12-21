package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import java.util.ArrayList;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Shared end-of-card summary for the five facility cards: the beauty scenery breakdown and the clamped facility-side
 * effect totals with the ceilings currently in force. It reads the same evaluation and {@link FacilityEffects}
 * settings the gameplay uses, so the card, tests and debug queries show one set of numbers.
 */
public final class FacilityCardSummary {

    private FacilityCardSummary() {
    }

    /** Appends the scenery breakdown and facility effect totals to a card's lines. */
    public static void append(List<Line> lines, BuildingProfile profile, BuildingEvaluation evaluation) {
        List<Component> sources = new ArrayList<>();
        boolean keyed = hasSceneryKey(evaluation);
        for (String id : evaluation.activeBeauty()) {
            BuildingEvaluation.EntryResult entry = evaluation.entry(id).orElse(null);
            if (entry == null || entry.status() != BuildingEvaluation.EntryStatus.ACTIVE) {
                continue;
            }
            double points = keyed ? keyedScenery(evaluation, id) : entry.scenery();
            sources.add(Component.translatable("folkways.card.scenery_source", label(profile, id),
                formatPoints(points, true)));
        }
        lines.add(Line.text(Component.translatable("folkways.card.scenery",
            formatPoints(FacilityScenerySources.ownScenery(evaluation), false))));
        if (!sources.isEmpty()) {
            lines.add(Line.text(Component.translatable("folkways.card.scenery_sources", join(sources))));
        }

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

    private static boolean hasSceneryKey(BuildingEvaluation evaluation) {
        for (BuildingEvaluation.Contribution contribution : evaluation.contributions()) {
            if (FacilityEffectKeys.SCENERY.equals(contribution.effect().stat())) {
                return true;
            }
        }
        return false;
    }

    private static double keyedScenery(BuildingEvaluation evaluation, String sourceId) {
        double total = 0.0D;
        for (BuildingEvaluation.Contribution contribution : evaluation.contributions()) {
            if (sourceId.equals(contribution.sourceId()) && FacilityEffectKeys.SCENERY.equals(contribution.effect().stat())
                    && contribution.effect().operation() == BuildingEffect.Operation.ADD) {
                total += contribution.effect().value();
            }
        }
        return total;
    }

    private static Component value(FacilityEffectLedger ledger, ResourceLocation key, boolean percent) {
        FacilityEffectLedger.Value held = ledger.value(key).orElse(null);
        double applied = held == null ? 0.0D : held.applied();
        double cap = ledger.settings().capFor(FacilityEffectKeys.require(key));
        Component value = Component.translatable("folkways.card.effect_value",
            Component.literal(percent ? formatPercent(applied) : formatPoints(applied, false)),
            Component.literal(percent ? formatPercent(cap) : formatPoints(cap, false)));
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
        return Component.literal(id);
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

    private static String formatPoints(double value, boolean signed) {
        String number = Math.abs(value - Math.rint(value)) < 1.0E-9D
            ? Long.toString(Math.round(value))
            : String.format(Locale.ROOT, "%.2f", value);
        return signed && value > 0.0D ? "+" + number : number;
    }

    private static Component join(List<Component> parts) {
        MutableComponent joined = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                joined.append(", ");
            }
            joined.append(parts.get(i));
        }
        return joined;
    }
}
