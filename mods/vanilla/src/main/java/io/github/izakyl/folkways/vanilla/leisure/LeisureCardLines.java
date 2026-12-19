package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueFamily;
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * The leisure venue card data: family, recognized state, each evidence count against its data-pack threshold, every
 * trait level (unlocked or locked) with its condition/current/target/missing hover data and local leisure. It never
 * shows an M30 scenery score as leisure; scenery stays in the separate scenery section.
 */
final class LeisureCardLines {

    private LeisureCardLines() {
    }

    static List<Line> lines(LeisureVenueFamily family, LeisureEvaluation evaluation, double localDisplay) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable(family.name())));
        lines.addAll(exhibits(evaluation));
        for (TraitStatus status : evaluation.traits().statuses()) {
            lines.add(Line.text(traitLabel(status)));
        }
        lines.add(Line.text(Component.translatable("folkways.leisure.card.leisure",
            String.format(Locale.ROOT, "%.1f", localDisplay))));
        return List.copyOf(lines);
    }

    /** The recognized state and each evidence count against its data-pack threshold. */
    static List<Line> exhibits(LeisureEvaluation evaluation) {
        List<Line> lines = new ArrayList<>();
        if (evaluation.recognized()) {
            lines.add(Line.text(Component.translatable("folkways.leisure.card.recognized")));
        } else {
            List<Component> missing = evaluation.missingRequired().stream()
                .<Component>map(evidence -> Component.translatable(evidence.rule().name())).toList();
            lines.add(Line.text(Component.translatable("folkways.leisure.card.unrecognized", join(missing))));
        }
        for (var evidence : evaluation.evidence()) {
            String key = evidence.required() ? "folkways.leisure.card.evidence_required"
                : "folkways.leisure.card.evidence";
            lines.add(Line.text(Component.translatable(key, Component.translatable(evidence.rule().name()),
                evidence.count(), evidence.rule().atLeast())));
        }
        return List.copyOf(lines);
    }

    static List<Line> unloaded(LeisureVenueFamily family) {
        return List.of(Line.text(Component.translatable(family.name())),
            Line.text(Component.translatable("folkways.leisure.card.unloaded")));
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
        List<Component> requirements = status.requirements().stream().map(LeisureCardLines::requirement).toList();
        List<Component> missing = status.missing().stream().map(LeisureCardLines::requirement).toList();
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
