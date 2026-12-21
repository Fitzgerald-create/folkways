package io.github.izakyl.folkways.vanilla.fishing;

import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.api.Sweep;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryCard;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import io.github.izakyl.folkways.vanilla.processing.FacilityProcessing;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

final class FishingPresence implements HoldingKind {

    private static final String TAG_MADE = "made";
    private static final String TAG_PROCESSING = "processing";

    private final Colony colony;

    private final Sweep sweep;

    private final Fisheries geometry = new Fisheries();
    private final FishStyles styles = new FishStyles();
    private final PastDay made = new PastDay();
    private final FacilityProcessing processing;

    private volatile Map<UUID, Spot> fisheries = Map.of();

    FishingPresence(Colony colony) {
        this.colony = colony;
        PastDay.tally(colony, made);
        this.sweep = new Sweep(colony, FishingContent.ID, 100);
        Reader kept = Reader.of(colony.kept(FishingContent.ID));
        kept.child(TAG_MADE).ifPresent(made::load);
        this.processing = new FacilityProcessing(colony, FishingContent.ID, FishingContent.FISHERY);
    }

    @Override
    public Optional<Component> invalidReason(Held held, ServerLevel level) {
        return fisheries.containsKey(held.id()) ? Optional.empty()
            : Optional.of(Component.translatable("folkways.facility.invalid.water"));
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(FishingContent.FISHERY))
            .map(zone -> {
                List<Line> lines = new ArrayList<>(styles.lines(view.level(), zone));
                lines.addAll(made.lines(zone, view));
                lines.addAll(processing.lines(zone.id()));
                FacilityMemoryCard.lines(held, view).ifPresent(lines::add);
                return List.copyOf(lines);
            }).orElseGet(List::of);
    }

    @Override
    public List<Line> panelLines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(FishingContent.FISHERY))
            .map(zone -> {
                List<Line> kept = new ArrayList<>(FacilityPanel.keep(lines(held, view), key ->
                    FacilityPanel.cardKey("folkways.fish", key) || FacilityPanel.processingKey(key)));
                // Exactly one scenery line: this fishery's own value; the surrounding and regional readings stay
                // in its hover and in the detail shell.
                kept.add(styles.scenery(view.level(), zone));
                return List.copyOf(kept);
            })
            .orElseGet(List::of);
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(FishingContent.FISHERY))
            .map(zone -> styles.sceneryDetail(view.level(), zone))
            .orElse(FacilityDetail.EMPTY);
    }

    public void tick(MinecraftServer server) {
        sweep.tick(server, this::refresh, this::goals);
    }

    void refresh(MinecraftServer server) {
        fisheries = Map.copyOf(geometry.waters(Fronts.of(colony), colony.views(server)));
        Set<UUID> present = new LinkedHashSet<>();
        ColonyFront front = ColonyFront.of(colony);
        for (ColonyView view : colony.views(server)) {
            ServerLevel level = view.level();
            for (ZoneView zone : front.zonesIn(level)) {
                if (!zone.delegation().equals(FishingContent.FISHERY)) {
                    continue;
                }
                present.add(zone.id());
                int grade = grade(level, zone.cells());
                styles.observe(level, zone);
                processing.advance(level, zone.id(), zone.cells(), grade, FacilityOutputs.FISHERY);
            }
        }
        styles.retain(present);
        processing.retain(present);
        keepMade();
    }

    private static int grade(ServerLevel level, Set<BlockPos> cells) {
        int grade = 0;
        for (BlockPos cell : cells) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            grade = Math.max(grade, HousingRooms.facilityLevel(level, cell, FishingContent.FISHERY));
        }
        return grade;
    }

    public List<Grown> goals(ColonyView view) {
        List<Grown> casts = new ArrayList<>();
        fisheries.forEach((zone, spot) -> {
            if (spot.water().in(view.level()) && view.level().isLoaded(spot.water().block(view.level()))
                    && view.level().getFluidState(spot.water().block(view.level())).is(net.minecraft.tags.FluidTags.WATER)) {
                casts.add(Grown.of(new CastNode(idOf(zone, spot), spot, sweep::nudge, made, Optional.of(zone)))
                    .atFacility(zone));
            }
        });
        return casts;
    }

    private static UUID idOf(UUID zone, Spot spot) {
        return UUID.nameUUIDFromBytes(("folkways_vanilla:fish/" + zone + "/" + spot.water())
            .getBytes(StandardCharsets.UTF_8));
    }

    public void closed(Closing why) {
        geometry.close();
        styles.close();
        made.untally();
        fisheries = Map.of();
        keepMade();
    }

    private void keepMade() {
        boolean madeChanged = made.consumeChanged();
        boolean processingChanged = processing.changed();
        if (!madeChanged && !processingChanged) {
            return;
        }
        colony.keep(FishingContent.ID, Writer.of().blob(TAG_MADE, made.save())
            .blob(TAG_PROCESSING, processing.save()).tag());
        processing.clearChanged();
    }
}
