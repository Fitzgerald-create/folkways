package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.ClaimRelease;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureVenueSources;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.scenery.api.SceneryAccess;
import io.github.izakyl.folkways.vanilla.scenery.FacilityScenerySources;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The colony state of the leisure venues. It turns each held leisure venue zone into one card whose lines carry the
 * family's evidence and local leisure value, and explicitly publishes a recognized venue's per-metric scores on the
 * unified facility metric field (base evidence and leisure traits to LEISURE, scenery traits to SCENERY with access
 * scaling only SCENERY). No production output, facility grade, exclusive building style or tick scan is involved.
 */
final class LeisurePresence implements HoldingKind, Claim.Watch {

    private final LeisureSurveys surveys = new LeisureSurveys();
    private final Set<ResourceLocation> published = new LinkedHashSet<>();

    LeisurePresence() {
    }

    @Override
    public void held(Claim holding) {
    }

    @Override
    public void released(Claim holding, ClaimRelease why) {
        ResourceLocation sourceId = LeisureVenueSources.sourceId(holding.owner(), holding.id());
        LeisureVenueSources.remove(holding.owner(), holding.id());
        published.remove(sourceId);
        surveys.remove(holding.id());
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        return held.zone().map(zone -> linesOf(view.level(), held.colony(), zone)).orElseGet(List::of);
    }

    private List<Line> linesOf(ServerLevel level, Colony colony, ZoneView zone) {
        LeisureVenueFamily family = LeisureFamilies.of(zone.delegation()).orElse(null);
        if (family == null || zone.cells().isEmpty()) {
            return List.of();
        }
        Optional<LeisureRead> read = read(level, colony, zone, family);
        if (read.isEmpty()) {
            return LeisureCardLines.unloaded(family);
        }
        LeisureRead got = read.get();
        return LeisureCardLines.lines(family, got.evaluation(), got.leisure());
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        return held.zone().map(zone -> detailOf(view.level(), held.colony(), zone)).orElse(FacilityDetail.EMPTY);
    }

    private FacilityDetail detailOf(ServerLevel level, Colony colony, ZoneView zone) {
        LeisureVenueFamily family = LeisureFamilies.of(zone.delegation()).orElse(null);
        if (family == null || zone.cells().isEmpty()) {
            return FacilityDetail.EMPTY;
        }
        Optional<LeisureRead> read = read(level, colony, zone, family);
        if (read.isEmpty()) {
            return new FacilityDetail(Optional.empty(), Optional.empty(),
                List.of(Line.text(Component.translatable("folkways.leisure.card.unloaded"))), List.of());
        }
        LeisureRead got = read.get();
        return new FacilityDetail(Optional.of(got.scenery()), Optional.of(got.leisure()),
            LeisureCardLines.exhibits(got.evaluation()), got.evaluation().traits().statuses());
    }

    private record LeisureRead(LeisureEvaluation evaluation, double leisure, double scenery) {
    }

    private Optional<LeisureRead> read(ServerLevel level, Colony colony, ZoneView zone,
            LeisureVenueFamily family) {
        Optional<LeisureEvaluation> evaluated = surveys.evaluate(level, zone, family);
        if (evaluated.isEmpty()) {
            return Optional.empty();
        }
        LeisureEvaluation evaluation = evaluated.get();
        BlockPos anchor = FacilityScenerySources.anchor(zone.cells());
        ResourceLocation sourceId = LeisureVenueSources.sourceId(family.id(), zone.id());
        double share = SceneryAccess.share(level, colony, zone.id(), zone.cells());
        if (LeisureVenueSources.publish(family, zone.id(), level.dimension(), anchor, evaluation, share) == null) {
            published.remove(sourceId);
        } else {
            published.add(sourceId);
        }
        double leisure = FacilityMetricField.local(FacilityMetric.LEISURE, level.dimension(), anchor).display();
        double scenery = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(), anchor).display();
        return Optional.of(new LeisureRead(evaluation, leisure, scenery));
    }

    void closed(Closing why) {
        for (ResourceLocation sourceId : List.copyOf(published)) {
            FacilityMetricField.remove(sourceId);
        }
        published.clear();
        surveys.close();
    }
}
