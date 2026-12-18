package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.card.api.notice.Notice;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.api.Sweep;
import io.github.izakyl.folkways.core.facility.api.DefinedFacilities;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedConfig;
import io.github.izakyl.folkways.core.feed.api.FeedDraw;
import io.github.izakyl.folkways.core.feed.api.FeedLedger;
import io.github.izakyl.folkways.core.feed.api.FeedProfiles;
import io.github.izakyl.folkways.core.feed.api.GrazingStock;
import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.plan.api.Workshop;
import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

final class PasturePresence implements HoldingKind {

    private static final String TAG_MADE = "made";
    private static final String TAG_FEED = "feed";
    private static final String TAG_GRAZING = "grazing";
    private static final String FEED_DEPOSIT = "feed_deposit";

    private static final List<Card.Element> ELEMENTS = List.of(new Card.Element.Button(
        FEED_DEPOSIT, Optional.of(ResourceLocation.withDefaultNamespace("wheat")), Map.of(),
        Optional.of(new Card.Label("folkways_vanilla.pasture.feed.deposit", true))));

    private final Colony colony;

    private final Sweep sweep;

    private final PastDay made = new PastDay();

    private final Map<UUID, FeedLedger> ledgers = new LinkedHashMap<>();

    private final Map<UUID, GrazingStock> grazings = new LinkedHashMap<>();

    private boolean feedChanged;

    private final Herd herd;

    private final Apiaries apiaries;

    private final Map<UUID, Map<Herd.Job, PenChores>> pens = new LinkedHashMap<>();

    PasturePresence(Colony colony) {
        this.colony = colony;
        PastDay.tally(colony, made);
        this.sweep = new Sweep(colony, PastureContent.ID, 100);
        this.herd = new Herd(this::remember, made, this::feedFactor, this::feedQualityRule);
        this.apiaries = new Apiaries(colony, made, sweep::nudge);
        Reader kept = Reader.of(colony.kept(PastureContent.ID));
        if (!kept.keys().isEmpty()) {
            herd.load(kept);
            made.load(kept.child(TAG_MADE).orElseThrow());
            kept.blob(TAG_FEED).ifPresent(feed -> {
                for (Reader entry : Reader.of(feed).children("entries")) {
                    Optional<UUID> zone = entry.uuid("zone");
                    Optional<FeedLedger> ledger = entry.child("ledger").flatMap(FeedLedger::load);
                    if (zone.isPresent() && ledger.isPresent()) {
                        ledgers.put(zone.get(), ledger.get());
                    }
                }
            });
            kept.blob(TAG_GRAZING).ifPresent(grazing -> {
                for (Reader entry : Reader.of(grazing).children("entries")) {
                    Optional<UUID> zone = entry.uuid("zone");
                    Optional<GrazingStock> stock = entry.child("stock").flatMap(GrazingStock::load);
                    if (zone.isPresent() && stock.isPresent()) {
                        grazings.put(zone.get(), stock.get());
                    }
                }
            });
        }
    }

    static HoldingKind apiaryHolding(PasturePresence presence) {
        return new ApiaryHolding(presence);
    }

    private static final class ApiaryHolding implements HoldingKind {

        private final PasturePresence presence;

        ApiaryHolding(PasturePresence presence) {
            this.presence = presence;
        }

        @Override
        public List<Line> lines(Held held, ColonyView view) {
            return presence.apiaryLines(held, view);
        }
    }

    private List<Line> apiaryLines(Held held, ColonyView view) {
        ZoneView zone = held.zone().orElse(null);
        if (zone == null || !zone.delegation().equals(PastureContent.APIARY)) {
            return List.of();
        }
        List<Line> lines = new ArrayList<>(apiaries.lines(zone));
        lines.addAll(made.lines(zone, view));
        return List.copyOf(lines);
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        ZoneView zone = held.zone().orElse(null);
        if (zone == null || !zone.delegation().equals(PastureContent.PASTURE)) {
            return List.of();
        }
        List<Line> lines = new ArrayList<>();
        herd.enclosure(zone.id()).flatMap(PasturePresence::warning)
            .ifPresent(found -> lines.add(Line.blocked(Notice.of(found))));
        lines.addAll(feedLines(zone, view));
        lines.addAll(made.lines(zone, view));
        return List.copyOf(lines);
    }

    private List<Line> feedLines(ZoneView zone, ColonyView view) {
        FeedLedger ledger = ledgers.get(zone.id());
        if (ledger == null) {
            return List.of();
        }
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.demand",
            ledger.heads(), amount(ledger.dailyDemand()))));
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.intake",
            amount(ledger.intake()), amount(ledger.dailyDemand()))));
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.grazing",
            ledger.grazingCells(), amount(ledger.grazingSupply()))));
        GrazingStock forage = grazings.get(zone.id());
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.forage",
            amount(forage == null ? 0.0D : forage.stock()),
            amount(forage == null ? 0.0D : forage.capacity()),
            forage == null ? 0 : forage.cells())));
        double grazingNeed = ledger.grazingDemand();
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.grazing.need",
            amount(grazingNeed))));
        int grazingDays = forage == null ? -1 : forage.days(grazingNeed);
        if (grazingDays < 0) {
            lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.grazing.days.none")));
        } else {
            lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.grazing.days",
                grazingDays)));
        }
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.delivery",
            ledger.delivered(), ledger.deliveryRequired())));
        Optional<DietProfile> diet = FeedProfiles.dietFor(ledger.animal());
        if (diet.isPresent()) {
            FacilityFeedStore.StorageSummary stock = new FacilityFeedStore(view.level(), zone)
                .summary(diet.get(), ledger.deliveryRequired());
            lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.stock",
                stock.stored(), stock.premium())));
            if (stock.days() < 0) {
                lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.days.unlimited")));
            } else {
                lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.days", stock.days())));
            }
        }
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.source",
            ledger.delivered(), amount(ledger.grazingSupply()))));
        String quality = ledger.quality().premium()
            ? "folkways_vanilla.pasture.feed.quality.premium"
            : "folkways_vanilla.pasture.feed.quality.ordinary";
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.quality",
            Component.translatable(quality))));
        String guarantee = feedQualityRule(zone.id()).active()
            ? "folkways_vanilla.pasture.feed.guarantee.active"
            : "folkways_vanilla.pasture.feed.guarantee.inactive";
        lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.guarantee",
            Component.translatable(guarantee))));
        if (ledger.fed()) {
            lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.fed")));
        } else {
            lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.feed.underfed",
                amount(ledger.shortfall()))));
        }
        return lines;
    }

    private static String amount(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    @Override
    public List<Card.Element> elements() {
        return ELEMENTS;
    }

    @Override
    public Optional<List<DefinedFacilities.Problem>> act(Held held, ServerPlayer by, String routine,
            Map<String, Value> arguments) {
        if (!FEED_DEPOSIT.equals(routine)) {
            return Optional.empty();
        }
        ZoneView zone = held.zone().orElse(null);
        if (zone == null || !zone.delegation().equals(PastureContent.PASTURE)) {
            return Optional.of(List.of(new DefinedFacilities.Problem(routine, "refused", "pasture")));
        }
        long moved = FacilityFeedStore.depositFromPlayer(by.serverLevel(), zone, by);
        if (moved <= 0L) {
            return Optional.of(List.of(new DefinedFacilities.Problem(routine, "refused", "feed")));
        }
        return Optional.of(List.of());
    }

    private static Optional<PastureNotice> warning(Enclosure enclosure) {
        return switch (enclosure.shape()) {
            case OPEN -> Optional.of(PastureNotice.UNFENCED);
            case SPLIT -> Optional.of(PastureNotice.SPLIT);
            case BARE, FENCED -> Optional.empty();
        };
    }

    public void tick(MinecraftServer server) {
        sweep.tick(server, this::refresh, this::goals);
    }

    void refresh(MinecraftServer server) {
        FrontView front = Fronts.of(colony);
        herd.begin();
        Set<UUID> standing = new LinkedHashSet<>();
        for (ColonyView view : colony.views(server)) {
            apiaries.refresh(view, front);
            List<Workshop> udders = new ArrayList<>();
            List<Herd.Tally> tallies = herd.reconcile(view, front, udders);
            Map<UUID, ZoneView> zones = new LinkedHashMap<>();
            Set<BlockPos> guarded = new LinkedHashSet<>();
            for (ZoneView zone : front.zonesIn(view.level())) {
                zones.put(zone.id(), zone);
                if (zone.delegation().equals(PastureContent.PASTURE)) {
                    guarded.addAll(new FacilityFeedStore(view.level(), zone).storagePositions());
                }
            }
            PastureFeedGuard.publish(view.level(), colony.id(), guarded);
            long day = Math.floorDiv(view.level().getDayTime(), 24_000L);
            for (Herd.Tally tally : tallies) {
                standing.add(tally.pen().zone());
                ZoneView zone = zones.get(tally.pen().zone());
                if (zone != null) {
                    settleFeed(view.level(), zone, tally, day);
                }
            }
            for (Herd.Tally tally : tallies) {
                settle(tally);
            }
            colony.publish(PastureContent.ID, view.dimension(), udders);
        }
        retireAllBut(standing);
        herd.settle(server.overworld().getGameTime());
        if (made.consumeChanged() || feedChanged) {
            remember();
        }
    }

    private void settleFeed(ServerLevel level, ZoneView zone, Herd.Tally tally, long day) {
        UUID zoneId = tally.pen().zone();
        Optional<DietProfile> diet = FeedProfiles.dietFor(tally.pen().keeps().type());
        if (diet.isEmpty()) {
            return;
        }
        FeedConfig config = FeedProfiles.config();
        GrazingStock forage = settleGrazing(level, zone, day, config);
        FeedLedger existing = ledgers.get(zoneId);
        int heads = tally.heads();
        if (heads <= 0) {
            if (existing != null && existing.day() != day && ledgers.remove(zoneId) != null) {
                feedChanged = true;
            }
            return;
        }
        if (existing != null && existing.day() == day) {
            return;
        }
        int grazing = tally.pen().grazingCells();
        FeedLedger.Demand demand = FeedLedger.demand(diet.get(), heads, grazing, config, forage.stock());
        FacilityFeedStore store = new FacilityFeedStore(level, zone);
        FacilityFeedTask task = new FacilityFeedTask(zoneId, new FacilityFeedPoint(zoneId),
            demand.deliveryRequired());
        FeedDraw drawn = task.ready(store, diet.get()) ? task.run(store, diet.get()) : FeedDraw.EMPTY;
        FeedLedger ledger = FeedLedger.settle(day, tally.pen().keeps().type(), heads, grazing, diet.get(), config,
            drawn, forage.stock());
        ledgers.put(zoneId, ledger);
        GrazingStock remaining = forage.consume(day, ledger.grazingSupply());
        if (!remaining.equals(grazings.put(zoneId, remaining))) {
            feedChanged = true;
        }
        feedChanged = true;
    }

    /**
     * Settles one zone's forage at most once a game day: scans its grazing parcels for grazeable cells, resizes the
     * capacity and applies one day's regrowth. Repeated refreshes within the same day reuse the settled reading
     * without touching a single block.
     */
    private GrazingStock settleGrazing(ServerLevel level, ZoneView zone, long day, FeedConfig config) {
        GrazingStock existing = grazings.get(zone.id());
        if (existing != null && existing.day() == day) {
            return existing;
        }
        int cells = GrazingGround.grazeableCells(level, zone);
        FeedConfig.Forage forage = config.forage();
        GrazingStock next = existing == null
            ? GrazingStock.full(day, cells, forage.capacityPerCell())
            : existing.resized(cells, forage.capacityPerCell()).recover(day, forage.regrowthPerCellPerDay());
        if (!next.equals(grazings.put(zone.id(), next))) {
            feedChanged = true;
        }
        return next;
    }

    double feedFactor(UUID zone) {
        FeedLedger ledger = ledgers.get(zone);
        return ledger == null ? 1.0D : ledger.outputFactor(FeedProfiles.config());
    }

    /** The pen's premium-feed guarantee for its settled day, derived from the persisted feed quality. */
    QualityFeedRule feedQualityRule(UUID zone) {
        FeedLedger ledger = ledgers.get(zone);
        return QualityFeedRule.of(ledger != null && ledger.quality().premium());
    }

    Optional<FeedLedger> ledger(UUID zone) {
        return Optional.ofNullable(ledgers.get(zone));
    }

    Optional<GrazingStock> grazing(UUID zone) {
        return Optional.ofNullable(grazings.get(zone));
    }

    public void closed(Closing why) {
        PastureFeedGuard.forget(colony.id());
        made.untally();
        retireAllBut(Set.of());
        herd.close();
        apiaries.close();
        if (made.consumeChanged() || feedChanged) {
            remember();
        }
    }

    private void settle(Herd.Tally tally) {
        Map<Herd.Job, PenChores> here = pens.computeIfAbsent(tally.pen().zone(), zone -> {
            Map<Herd.Job, PenChores> chores = new EnumMap<>(Herd.Job.class);
            for (Herd.Job job : Herd.Job.values()) {
                chores.put(job, new PenChores(tally.pen(), job, sweep::nudge, made,
                    level -> Pen.find(colony.view(level), Fronts.of(colony), zone)));
            }
            return chores;
        });
        QualityFeedRule rule = feedQualityRule(tally.pen().zone());
        here.forEach((job, chores) -> chores.settle(tally.pen(), tally.work().getOrDefault(job, List.of()),
            tally.feedFactor().getAsDouble(), rule));
    }

    public List<Grown> goals(ColonyView view) {
        List<Grown> goals = new ArrayList<>(apiaries.goals(view));
        Optional<UUID> nurturer = view.residents().stream().filter(resident -> {
            var entity = view.level().getEntity(resident.id());
            return entity instanceof net.minecraft.world.entity.LivingEntity living
                && io.github.izakyl.folkways.core.resident.api.Bodies.of(living)
                    .map(body -> body.perks().rank(PastureContent.NURTURE) > 0).orElse(false);
        }).map(resident -> resident.id()).findFirst();
        pens.forEach((id, pen) -> {
            List<Grown> work = new ArrayList<>();
            pen.values().forEach(chores -> chores.goals(view.level(), work, nurturer));
            work.forEach(goal -> goals.add(goal.atFacility(id)));
        });
        return goals;
    }

    private void retireAllBut(Set<UUID> standing) {
        pens.keySet().retainAll(standing);
        if (ledgers.keySet().retainAll(standing)) {
            feedChanged = true;
        }
        if (grazings.keySet().retainAll(standing)) {
            feedChanged = true;
        }
    }

    private void remember() {
        CompoundTag feed = Writer.of().children("entries", ledgers.entrySet(), entry ->
            Writer.of().uuid("zone", entry.getKey()).blob("ledger", entry.getValue().save()).tag()).tag();
        CompoundTag grazing = Writer.of().children("entries", grazings.entrySet(), entry ->
            Writer.of().uuid("zone", entry.getKey()).blob("stock", entry.getValue().save()).tag()).tag();
        colony.keep(PastureContent.ID, Writer.of(herd.save()).blob(TAG_MADE, made.save())
            .blob(TAG_FEED, feed).blob(TAG_GRAZING, grazing).tag());
        feedChanged = false;
    }
}
