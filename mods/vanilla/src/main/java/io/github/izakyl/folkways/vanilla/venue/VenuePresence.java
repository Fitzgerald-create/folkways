package io.github.izakyl.folkways.vanilla.venue;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.ClaimRelease;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.scenery.api.SceneryField;
import io.github.izakyl.folkways.core.scenery.api.ScenerySource;
import io.github.izakyl.folkways.core.venue.api.VenueEvaluation;
import io.github.izakyl.folkways.core.venue.api.VenueFamilies;
import io.github.izakyl.folkways.core.venue.api.VenueFamily;
import io.github.izakyl.folkways.core.venue.api.VenueScenerySources;
import io.github.izakyl.folkways.vanilla.scenery.FacilityScenerySources;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The colony state of the scenic venues. It turns each held zoo or aquarium zone into one card whose lines carry
 * the family's evidence and local scenery value, and explicitly publishes a recognized venue as one M30 scenery
 * source. Production facilities never hold either delegation, so they are never read as venues; no production
 * output, facility grade, exclusive building style or tick scan is involved.
 */
final class VenuePresence implements HoldingKind, Claim.Watch {

    private final VenueSurveys surveys = new VenueSurveys();
    private final Set<ResourceLocation> published = new LinkedHashSet<>();

    VenuePresence() {
    }

    @Override
    public void held(Claim holding) {
    }

    @Override
    public void released(Claim holding, ClaimRelease why) {
        ResourceLocation sourceId = ScenerySource.facilityId(holding.owner(), holding.id());
        SceneryField.remove(sourceId);
        published.remove(sourceId);
        surveys.remove(holding.id());
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        return held.zone().map(zone -> linesOf(view.level(), zone)).orElseGet(List::of);
    }

    private List<Line> linesOf(ServerLevel level, ZoneView zone) {
        VenueFamily family = VenueFamilies.of(zone.delegation()).orElse(null);
        if (family == null || zone.cells().isEmpty()) {
            return List.of();
        }
        Optional<VenueEvaluation> evaluated = surveys.evaluate(level, zone, family);
        if (evaluated.isEmpty()) {
            return VenueCardLines.unloaded(family);
        }
        VenueEvaluation evaluation = evaluated.get();
        BlockPos anchor = FacilityScenerySources.anchor(zone.cells());
        ResourceLocation sourceId = VenueScenerySources.sourceId(family.id(), zone.id());
        if (VenueScenerySources.publish(family, zone.id(), level.dimension(), anchor, evaluation) == null) {
            published.remove(sourceId);
        } else {
            published.add(sourceId);
        }
        double display = SceneryField.local(level.dimension(), anchor).display();
        return VenueCardLines.lines(family, evaluation, display);
    }

    void closed(Closing why) {
        for (ResourceLocation sourceId : List.copyOf(published)) {
            SceneryField.remove(sourceId);
        }
        published.clear();
        surveys.close();
    }
}
