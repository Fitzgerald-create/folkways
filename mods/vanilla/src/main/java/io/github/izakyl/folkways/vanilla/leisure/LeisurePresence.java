package io.github.izakyl.folkways.vanilla.leisure;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.ClaimRelease;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.FacilitySceneryLine;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.leisure.api.LeisureEvaluation;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamily;
import io.github.izakyl.folkways.core.leisure.api.LeisureSources;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.core.scenery.api.FacilitySceneryValue;
import io.github.izakyl.folkways.core.scenery.api.SceneryAccess;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The colony state of every leisure facility family (zoo, aquarium, restaurant, public tavern, tea house, theatre,
 * bathhouse and fairground). It turns each held leisure zone into one card whose lines carry the family's evidence,
 * the local leisure value and the one compact scenery line of this venue's own value, and explicitly publishes a
 * recognized facility's per-metric scores on the unified facility metric field (base evidence and leisure traits to
 * LEISURE; scenery traits to SCENERY with access scaling only SCENERY). No production output, facility grade,
 * exclusive building style or tick scan is involved.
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
        ResourceLocation sourceId = LeisureSources.sourceId(holding.owner(), holding.id());
        LeisureSources.remove(holding.owner(), holding.id());
        published.remove(sourceId);
        surveys.remove(holding.id());
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        return held.zone().map(zone -> linesOf(view.level(), held.colony(), zone)).orElseGet(List::of);
    }

    private List<Line> linesOf(ServerLevel level, Colony colony, ZoneView zone) {
        LeisureFamily family = LeisureFamilies.of(zone.delegation()).orElse(null);
        if (family == null || zone.cells().isEmpty()) {
            return List.of();
        }
        Optional<LeisureRead> read = read(level, colony, zone, family);
        if (read.isEmpty()) {
            return LeisureCardLines.unloaded(family);
        }
        LeisureRead got = read.get();
        return LeisureCardLines.lines(family, got.evaluation(), got.leisure(), got.scenery(), got.share());
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        return held.zone().map(zone -> detailOf(view.level(), held.colony(), zone)).orElse(FacilityDetail.EMPTY);
    }

    private FacilityDetail detailOf(ServerLevel level, Colony colony, ZoneView zone) {
        LeisureFamily family = LeisureFamilies.of(zone.delegation()).orElse(null);
        if (family == null || zone.cells().isEmpty()) {
            return FacilityDetail.EMPTY;
        }
        Optional<LeisureRead> read = read(level, colony, zone, family);
        if (read.isEmpty()) {
            return new FacilityDetail(Optional.empty(), List.of(), Optional.empty(),
                List.of(Line.text(Component.translatable("folkways.venue.card.unloaded"))), List.of());
        }
        LeisureRead got = read.get();
        return new FacilityDetail(got.scenery().own(), sourceLines(got.scenery().sources()),
            Optional.of(got.leisure()), LeisureCardLines.exhibits(got.evaluation()),
            got.evaluation().traits().statuses());
    }

    private record LeisureRead(LeisureEvaluation evaluation, double leisure, FacilitySceneryLine.Reading scenery,
            double share) {
    }

    private Optional<LeisureRead> read(ServerLevel level, Colony colony, ZoneView zone, LeisureFamily family) {
        Optional<LeisureEvaluation> evaluated = surveys.evaluate(level, zone, family);
        if (evaluated.isEmpty()) {
            return Optional.empty();
        }
        LeisureEvaluation evaluation = evaluated.get();
        BlockPos anchor = FacilityScenerySources.anchor(zone.cells());
        ResourceLocation sourceId = LeisureSources.sourceId(family.id(), zone.id());
        double share = SceneryAccess.share(level, colony, zone.id(), zone.cells());
        if (LeisureSources.publish(family, zone.id(), level.dimension(), anchor, evaluation, share) == null) {
            published.remove(sourceId);
        } else {
            published.add(sourceId);
        }
        // This venue's own leisure value: a neighbouring venue inside the local radius never replaces it.
        double leisure = FacilityMetricField.ownDisplay(FacilityMetric.LEISURE, sourceId);
        return Optional.of(new LeisureRead(evaluation, leisure, sceneryOf(evaluation, share, level, anchor), share));
    }

    /**
     * This venue's own scenery value exactly as the unified SCENERY publish registers it, with the active scenery
     * trait levels it is made of. The parts always add up to the value; a venue with no scenery source lists none,
     * and a venue whose evidence could not be read at all is not read here at all.
     */
    private static FacilitySceneryLine.Reading sceneryOf(LeisureEvaluation evaluation, double share,
            ServerLevel level, BlockPos anchor) {
        double own = LeisureSources.ownScenery(evaluation, share);
        Map<String, Double> raw = new LinkedHashMap<>();
        Map<String, Component> labels = new LinkedHashMap<>();
        for (TraitStatus status : evaluation.traits().active()) {
            double points = status.effect(TraitEffects.SCENERY);
            if (points <= 0.0D) {
                continue;
            }
            String id = status.lineId() + "/" + status.tier();
            raw.merge(id, points, Double::sum);
            labels.putIfAbsent(id, Component.translatable(status.name()));
        }
        List<Component> sources = new ArrayList<>();
        for (FacilitySceneryValue.Source source : FacilitySceneryValue.of(own, raw).sources()) {
            sources.add(FacilitySceneryLine.source(
                labels.getOrDefault(source.id(), Component.literal(source.id())), source.points()));
        }
        return FacilitySceneryLine.reading(Optional.of(own), sources, level, anchor);
    }

    private static List<Line> sourceLines(List<Component> sources) {
        List<Line> lines = new ArrayList<>();
        for (Component source : sources) {
            lines.add(Line.text(source));
        }
        return List.copyOf(lines);
    }

    void closed(Closing why) {
        for (ResourceLocation sourceId : List.copyOf(published)) {
            FacilityMetricField.remove(sourceId);
        }
        published.clear();
        surveys.close();
    }
}
