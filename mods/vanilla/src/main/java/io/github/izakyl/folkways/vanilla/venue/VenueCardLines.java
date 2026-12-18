package io.github.izakyl.folkways.vanilla.venue;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.venue.api.VenueEvaluation;
import io.github.izakyl.folkways.core.venue.api.VenueFamily;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** The venue card data: family, recognized state, each evidence count against its data-pack threshold, and local scenery. */
final class VenueCardLines {

    private VenueCardLines() {
    }

    static List<Line> lines(VenueFamily family, VenueEvaluation evaluation, double localDisplay) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable(family.name())));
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
        lines.add(Line.text(Component.translatable("folkways.venue.card.scenery",
            String.format(Locale.ROOT, "%.1f", localDisplay))));
        return List.copyOf(lines);
    }

    static List<Line> unloaded(VenueFamily family) {
        return List.of(Line.text(Component.translatable(family.name())),
            Line.text(Component.translatable("folkways.venue.card.unloaded")));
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
