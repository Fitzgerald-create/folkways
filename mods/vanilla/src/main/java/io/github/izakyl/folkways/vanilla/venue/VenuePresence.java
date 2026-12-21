package io.github.izakyl.folkways.vanilla.venue;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.ClaimRelease;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.scenery.api.SceneryAccess;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The colony state of the zoo and aquarium venue families. It turns each held zone into one card whose lines carry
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
        return held.zone().map(zone -> linesOf(view.level(), held.colony(), zone)).orElseGet(List::of);
    }

    private List<Line> linesOf(ServerLevel level, Colony colony, ZoneView zone) {
        VenueFamily family = VenueFamilies.of(zone.delegation()).orElse(null);
        if (family == null || zone.cells().isEmpty()) {
            return List.of();
        }
        Optional<VenueRead> read = read(level, colony, zone, family);
        if (read.isEmpty()) {
            return VenueCardLines.unloaded(family);
        }
        VenueRead got = read.get();
        return VenueCardLines.lines(family, got.evaluation(), got.display(), got.share());
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        return held.zone().map(zone -> detailOf(view.level(), held.colony(), zone)).orElse(FacilityDetail.EMPTY);
    }

    private FacilityDetail detailOf(ServerLevel level, Colony colony, ZoneView zone) {
        VenueFamily family = VenueFamilies.of(zone.delegation()).orElse(null);
        if (family == null || zone.cells().isEmpty()) {
            return FacilityDetail.EMPTY;
        }
        Optional<VenueRead> read = read(level, colony, zone, family);
        if (read.isEmpty()) {
            return new FacilityDetail(Optional.empty(), Optional.empty(),
                List.of(Line.text(Component.translatable("folkways.venue.card.unloaded"))), List.of());
        }
        VenueRead got = read.get();
        return new FacilityDetail(Optional.of(got.display()), Optional.empty(),
            VenueCardLines.exhibits(got.evaluation()), got.evaluation().traits().statuses());
    }

    private record VenueRead(VenueEvaluation evaluation, double display, double share) {
    }

    private Optional<VenueRead> read(ServerLevel level, Colony colony, ZoneView zone, VenueFamily family) {
        Optional<VenueEvaluation> evaluated = surveys.evaluate(level, zone, family);
        if (evaluated.isEmpty()) {
            return Optional.empty();
        }
        VenueEvaluation evaluation = evaluated.get();
        BlockPos anchor = FacilityScenerySources.anchor(zone.cells());
        ResourceLocation sourceId = VenueScenerySources.sourceId(family.id(), zone.id());
        double share = SceneryAccess.share(level, colony, zone.id(), zone.cells());
        double score = evaluation.recognized() ? evaluation.score() * share : 0.0D;
        if (VenueScenerySources.publish(family.id(), family.tags(), zone.id(), level.dimension(), anchor,
                score) == null) {
            published.remove(sourceId);
        } else {
            published.add(sourceId);
        }
        double display = SceneryField.local(level.dimension(), anchor).display();
        return Optional.of(new VenueRead(evaluation, display, share));
    }

    void closed(Closing why) {
        for (ResourceLocation sourceId : List.copyOf(published)) {
            SceneryField.remove(sourceId);
        }
        published.clear();
        surveys.close();
    }
}
