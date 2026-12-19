package io.github.izakyl.folkways.core.front.api;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What a facility kind adds to the unified facility detail shell, besides what every facility already says about
 * itself: its scenery and leisure values (from the shared read layers, never summed together), its exhibit or
 * furnishing summary, and every possible trait level of its family, unlocked or locked. A kind with nothing to add
 * returns {@link #EMPTY}; the shell then shows only the shared sections.
 */
public record FacilityDetail(Optional<Double> scenery, Optional<Double> leisure, List<Line> exhibits,
                             List<TraitStatus> traits) {
    public static final FacilityDetail EMPTY =
        new FacilityDetail(Optional.empty(), Optional.empty(), List.of(), List.of());

    public FacilityDetail {
        Objects.requireNonNull(scenery, "scenery");
        Objects.requireNonNull(leisure, "leisure");
        Objects.requireNonNull(exhibits, "exhibits");
        Objects.requireNonNull(traits, "traits");
        exhibits = List.copyOf(exhibits);
        traits = List.copyOf(traits);
    }
}
