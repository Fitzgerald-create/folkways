package io.github.izakyl.folkways.vanilla.venue;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import io.github.izakyl.folkways.core.venue.api.VenueEvaluation;
import io.github.izakyl.folkways.core.venue.api.VenueFamily;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * The venue card data: family, recognized state, each evidence count against its data-pack threshold, every trait
 * level (unlocked or locked) with its condition/current/target/missing hover data, and local scenery.
 */
final class VenueCardLines {

    private VenueCardLines() {
    }

    static List<Line> lines(VenueFamily family, VenueEvaluation evaluation, double localDisplay, double roadShare) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable(family.name())));
        lines.addAll(exhibits(evaluation));
        for (TraitStatus status : evaluation.traits().statuses()) {
            lines.add(Line.text(traitLabel(status)));
        }
        lines.add(Line.text(Component.translatable("folkways.venue.card.scenery",
            String.format(Locale.ROOT, "%.1f", localDisplay))));
        if (roadShare <= 0.0D) {
            lines.add(Line.text(Component.translatable("folkways.venue.card.unreachable")));
        }
        return List.copyOf(lines);
    }

    /** The recognized state and each evidence count against its data-pack threshold, for the exhibit summary. */
    static List<Line> exhibits(VenueEvaluation evaluation) {
        List<Line> lines = new ArrayList<>();
        if (evaluation.recognized()) {
            lines.add(Line.text(Component.translatable("folkways.venue.card.recognized")));
        } else {
            List<Component> missing = evaluation.missingRequired().stream()
                .<Component>map(evidence -> Component.translatable(evidence.rule().name())).toList();
            lines.add(Line.text(Component.translatable("folkways.venue.card.unrecognized", join(missing))));
        }
        for (VenueEvaluation.Evidence evidence : evaluation.evidence()) {
            String key = evidence.required() ? "folkways.venue.card.evidence_required"
                : "folkways.venue.card.evidence";
            lines.add(Line.text(Component.translatable(key, Component.translatable(evidence.rule().name()),
                evidence.count(), evidence.rule().atLeast())));
        }
        return List.copyOf(lines);
    }

    static List<Line> unloaded(VenueFamily family) {
        return List.of(Line.text(Component.translatable(family.name())),
            Line.text(Component.translatable("folkways.venue.card.unloaded")));
    }

    private static Component traitLabel(TraitStatus status) {
        String state = !status.unlocked() ? "folkways.venue.card.trait_locked"
            : status.active() ? "folkways.venue.card.trait_active" : "folkways.venue.card.trait_unlocked";
        MutableComponent label = Component.translatable("folkways.venue.card.trait",
            Component.translatable(status.name()), Component.translatable(state));
        return label.withStyle(style -> style.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
            traitTooltip(status))));
    }

    private static Component traitTooltip(TraitStatus status) {
        List<Component> requirements = status.requirements().stream().map(VenueCardLines::requirement).toList();
        List<Component> missing = status.missing().stream().map(VenueCardLines::requirement).toList();
        Component condition = Component.translatable("folkways.venue.card.trait_condition", join(requirements));
        Component gaps = Component.translatable("folkways.venue.card.trait_missing",
            missing.isEmpty() ? Component.translatable("folkways.venue.card.trait_none") : join(missing));
        return Component.empty().append(condition).append(Component.literal("\n")).append(gaps);
    }

    private static Component requirement(TraitRequirement requirement) {
        return Component.translatable("folkways.venue.card.trait_requirement",
            Component.translatable(requirement.name()), format(requirement.current()), format(requirement.target()));
    }

    private static String format(double value) {
        if (Math.abs(value - Math.rint(value)) <= 1.0E-9D) {
            return Long.toString(Math.round(value));
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static Component join(List<Component> parts) {
        MutableComponent joined = Component.empty();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                joined.append(", ");
            }
            joined.append(parts.get(index));
        }
        return parts.isEmpty() ? Component.literal("-") : joined;
    }
}
