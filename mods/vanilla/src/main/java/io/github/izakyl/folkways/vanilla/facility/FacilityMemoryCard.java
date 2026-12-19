package io.github.izakyl.folkways.vanilla.facility;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryMode;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryStatus;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The one or two short typed sentences a tracked production facility adds to its card for M27 recent memory. The
 * line is absent when there is no event, when the mode hides the panel, or when the facility kind is not tracked,
 * so a facility with no recent event shows nothing rather than a guessed state.
 */
public final class FacilityMemoryCard {

    private static final String CARD_KEY = "folkways.facility_memory.card.";

    private FacilityMemoryCard() {
    }

    public static Optional<Line> lines(HoldingKind.Held held, ColonyView view) {
        return lines(held.colony(), held.id(), held.delegation(), view.level());
    }

    public static Optional<Line> lines(Colony colony, UUID facility, ResourceLocation kind, ServerLevel level) {
        FacilityMemorySettings settings = FacilityMemorySettings.current();
        if (!settings.tracks(kind)) {
            return Optional.empty();
        }
        FacilityMemoryMode effective = FacilityMemory.effectiveMode(settings);
        if (!effective.showsPanel()) {
            return Optional.empty();
        }
        FacilityMemoryStatus status = FacilityMemory.status(colony, facility, kind, level.getGameTime());
        if (!status.panelVisible() || status.summaries().isEmpty()) {
            return Optional.empty();
        }
        List<Component> sentences = new ArrayList<>(status.summaries().size());
        for (FacilityMemoryStatus.Summary summary : status.summaries()) {
            sentences.add(Component.translatable(CARD_KEY + summary.kind().id()));
        }
        Component text = sentences.size() == 1 ? sentences.getFirst()
            : Component.translatable(CARD_KEY + "pair", sentences.get(0), sentences.get(1));
        return Optional.of(Line.text(text));
    }
}
