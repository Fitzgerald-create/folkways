package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueFamily;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The leisure venue card data: family, recognized state, each evidence count against its data-pack threshold and
 * local leisure. It never shows an M30 scenery score as leisure; scenery stays in the separate scenery section.
 */
final class LeisureCardLines {

    private LeisureCardLines() {
    }

    static List<Line> lines(LeisureVenueFamily family, LeisureEvaluation evaluation, double localDisplay) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable(family.name())));
        lines.addAll(exhibits(evaluation));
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
