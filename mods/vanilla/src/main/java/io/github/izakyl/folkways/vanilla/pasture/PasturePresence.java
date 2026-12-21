package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.card.api.notice.Notice;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.api.Sweep;
import io.github.izakyl.folkways.core.facility.api.DefinedFacilities;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTone;
import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedConfig;
import io.github.izakyl.folkways.core.feed.api.FeedDraw;
import io.github.izakyl.folkways.core.feed.api.FeedLedger;
import io.github.izakyl.folkways.core.feed.api.FeedProfiles;
import io.github.izakyl.folkways.core.feed.api.GrazingStock;
import io.github.izakyl.folkways.core.front.api.FrontView;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.handling.api.AnimalHandling;
import io.github.izakyl.folkways.core.handling.api.AnimalHandlings;
import io.github.izakyl.folkways.core.handling.api.HandlingMode;
import io.github.izakyl.folkways.core.handling.api.HandlingRefusal;
import io.github.izakyl.folkways.core.handling.api.PenFunction;
import io.github.izakyl.folkways.core.handling.api.PenRef;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.plan.api.Before;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.plan.api.Workshop;
import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryCard;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryContent;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

final class PasturePresence implements HoldingKind {

    private static final String TAG_MADE = "made";
    private static final String TAG_FEED = "feed";
    private static final String TAG_GRAZING = "grazing";
    private static final String TAG_ORDERS = "orders";
    private static final String FEED_DEPOSIT = "feed_deposit";
    private static final String MOVE_ANIMAL = "move_animal";

    private static final List<Card.Element> ELEMENTS = List.of(
        new Card.Element.Button(
            FEED_DEPOSIT, Optional.of(ResourceLocation.withDefaultNamespace("wheat")), Map.of(),
            Optional.of(new Card.Label("folkways_vanilla.pasture.feed.deposit", true))),
        new Card.Element.Target(
            MOVE_ANIMAL, Card.Pick.ENTITY, Optional.of(ResourceLocation.withDefaultNamespace("lead")),
            Optional.of(new Card.Label("folkways_vanilla.pasture.move_animal", true)), true, Map.of()));

    private record MoveOrder(UUID animal, PenRef target, PenFunction function, boolean manual, UUID sourceZone) {
    }

    private final Colony colony;

    private final Sweep sweep;

    private final PastDay made = new PastDay();

    private final Map<UUID, FeedLedger> ledgers = new LinkedHashMap<>();

    private final Map<UUID, GrazingStock> grazings = new LinkedHashMap<>();

    private boolean feedChanged;

    private final Herd herd;

    private final Apiaries apiaries;

    private final Map<UUID, Map<Herd.Job, PenChores>> pens = new LinkedHashMap<>();

    private final Map<UUID, MoveOrder> orders = new LinkedHashMap<>();

    private final Map<UUID, TransferState> transfers = new LinkedHashMap<>();

    private final Map<UUID, Map<UUID, HandlingRefusal>> failures = new LinkedHashMap<>();

    private volatile List<NurseryRegion> nurseryRegions = List.of();

    private final Map<UUID, Double> nurseryGrowth = new HashMap<>();

    private final PastureStyles styles = new PastureStyles();

    private final PastureStyles.Neighborhood neighborhood;

    private boolean ordersChanged;

    private record NurseryRegion(ServerLevel level, ZoneView zone, Parcel parcel, AABB bounds) {
    }

    PasturePresence(Colony colony) {
        this.colony = colony;
        this.neighborhood = new PastureStyles.Neighborhood() {
            @Override
            public BuildingMetrics linked(ServerLevel level, ZoneView zone, BuildingProfile profile) {
                return linkedMetrics(level, zone, profile);
            }

            @Override
            public Map<ResourceLocation, Integer> neighboringPenSpecies(ServerLevel level, ZoneView zone,
                    BuildingProfile profile) {
                return neighboringSpecies(level, zone, profile);
            }
        };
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
            kept.blob(TAG_ORDERS).ifPresent(saved -> loadOrders(Reader.of(saved)));
        }
    }

    Colony colony() {
        return colony;
    }

    private void loadOrders(Reader saved) {
        for (Reader entry : saved.children("entries")) {
            Optional<UUID> animal = entry.uuid("animal");
            Optional<UUID> zone = entry.uuid("zone");
            Optional<String> parcel = entry.string("parcel");
            Optional<ResourceLocation> role = entry.id("role");
            Optional<ResourceLocation> function = entry.id("function");
            if (animal.isEmpty() || zone.isEmpty() || parcel.isEmpty() || role.isEmpty() || function.isEmpty()) {
                continue;
            }
            PenFunction wanted = "nursery".equals(function.get().getPath())
                ? PenFunction.NURSERY : PenFunction.ORDINARY;
            orders.put(animal.get(), new MoveOrder(animal.get(),
                new PenRef(zone.get(), parcel.get(), role.get()), wanted, true, null));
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

        @Override
        public List<Line> panelLines(Held held, ColonyView view) {
            return presence.apiaryPanelLines(held);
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

    private List<Line> apiaryPanelLines(Held held) {
        ZoneView zone = held.zone().orElse(null);
        if (zone == null || !zone.delegation().equals(PastureContent.APIARY)) {
            return List.of();
        }
        return apiaries.lines(zone);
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
        lines.addAll(penLines(zone, view));
        lines.addAll(feedLines(zone, view));
        lines.addAll(handlingLines(zone));
        lines.addAll(made.lines(zone, view));
        lines.addAll(styles.lines(view.level(), zone, this::feedQualityRule, neighborhood));
        FacilityMemoryCard.lines(held, view).ifPresent(lines::add);
        return List.copyOf(lines);
    }

    @Override
    public List<Line> panelLines(Held held, ColonyView view) {
        ZoneView zone = held.zone().orElse(null);
        if (zone == null || !zone.delegation().equals(PastureContent.PASTURE)) {
            return List.of();
        }
        List<Line> lines = new ArrayList<>();
        herd.enclosure(zone.id()).flatMap(PasturePresence::warning)
            .ifPresent(found -> lines.add(Line.blocked(Notice.of(found))));
        lines.addAll(penLines(zone, view));
        lines.addAll(FacilityPanel.keep(feedLines(zone, view), key ->
            key.equals("folkways_vanilla.pasture.feed.fed")
                || key.equals("folkways_vanilla.pasture.feed.underfed")));
        lines.addAll(handlingLines(zone));
        lines.addAll(FacilityPanel.keep(styles.lines(view.level(), zone, this::feedQualityRule, neighborhood),
            key -> FacilityPanel.cardKey("folkways.pasture", key)));
        // Exactly one scenery line: this pasture's own value; the surrounding and regional readings stay in its
        // hover and in the detail shell.
        lines.add(styles.scenery(view.level(), zone, this::feedQualityRule, neighborhood));
        return List.copyOf(lines);
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        ZoneView zone = held.zone().orElse(null);
        if (zone == null || !zone.delegation().equals(PastureContent.PASTURE)) {
            return FacilityDetail.EMPTY;
        }
        return styles.sceneryDetail(view.level(), zone, this::feedQualityRule, neighborhood);
    }

    private List<Line> penLines(ZoneView zone, ColonyView view) {
        PenCensus.Counts counts = PenCensus.of(view.level(), zone);
        return List.of(
            Line.text(Component.translatable("folkways_vanilla.pasture.pen.counts",
                counts.young(), counts.adults(), counts.capacity())),
            Line.text(Component.translatable("folkways_vanilla.pasture.pen.nursery",
                Component.translatable(counts.nursery()
                    ? "folkways_vanilla.pasture.pen.nursery.yes"
                    : "folkways_vanilla.pasture.pen.nursery.no"))));
    }

    private List<Line> handlingLines(ZoneView zone) {
        List<Line> lines = new ArrayList<>();
        long pending = orders.values().stream().filter(order -> affects(order, zone.id())).count();
        if (pending > 0L) {
            lines.add(Line.text(Component.translatable("folkways_vanilla.pasture.handling.pending", pending)));
        }
        Map<UUID, HandlingRefusal> failed = failures.get(zone.id());
        if (failed != null && !failed.isEmpty()) {
            for (HandlingRefusal why : new LinkedHashSet<>(failed.values())) {
                lines.add(Line.blocked(Notice.of(why)));
            }
        }
        return lines;
    }

    private static boolean affects(MoveOrder order, UUID zone) {
        if (order.target() != null) {
            return order.target().zone().equals(zone) || zone.equals(order.sourceZone());
        }
        return zone.equals(order.sourceZone());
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
        if (MOVE_ANIMAL.equals(routine)) {
            return Optional.of(moveAnimal(held, by, routine, arguments));
        }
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

    private List<DefinedFacilities.Problem> moveAnimal(Held held, ServerPlayer by, String routine,
            Map<String, Value> arguments) {
        ZoneView zone = held.zone().orElse(null);
        if (zone == null || !zone.delegation().equals(PastureContent.PASTURE)) {
            return List.of(new DefinedFacilities.Problem(routine, "refused", "pasture"));
        }
        List<Parcel> pens = PastureTargeting.penParcels(zone);
        Parcel chosen = pens.stream().filter(parcel -> PastureTargeting.function(parcel) == PenFunction.ORDINARY)
            .findFirst().or(() -> pens.stream().findFirst()).orElse(null);
        if (chosen == null || !(arguments.get("target") instanceof Value.Text text)) {
            return List.of(new DefinedFacilities.Problem(routine, "refused", "pasture"));
        }
        UUID animal;
        try {
            animal = UUID.fromString(text.value());
        } catch (IllegalArgumentException malformed) {
            return List.of(new DefinedFacilities.Problem(routine, "refused", "pasture"));
        }
        Entity entity = by.serverLevel().getEntity(animal);
        if (!(entity instanceof Animal)) {
            return List.of(new DefinedFacilities.Problem(routine, "refused", "pasture"));
        }
        PenRef target = PenRef.of(zone, chosen);
        requestManual(new MoveOrder(animal, target, PastureTargeting.function(chosen), true, zone.id()));
        return List.of();
    }

    private void requestManual(MoveOrder order) {
        orders.put(order.animal(), order);
        transfers.remove(order.animal());
        failures.values().forEach(found -> found.remove(order.animal()));
        failures.values().removeIf(Map::isEmpty);
        ordersChanged = true;
        remember();
        sweep.nudge();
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
        growNursery();
    }

    /** Lets the calves in nursery pens age faster than vanilla's one tick per tick, without any new age system. */
    private void growNursery() {
        double multiplier = PastureNurseryConfig.growthMultiplier();
        if (!(multiplier > 1.0D) || nurseryRegions.isEmpty()) {
            if (!nurseryGrowth.isEmpty()) {
                nurseryGrowth.clear();
            }
            return;
        }
        double bonus = multiplier - 1.0D;
        Set<UUID> seen = new HashSet<>();
        for (NurseryRegion region : nurseryRegions) {
            for (Animal animal : region.level().getEntitiesOfClass(Animal.class, region.bounds(),
                    beast -> beast.isAlive() && !beast.isRemoved() && beast.isBaby())) {
                UUID id = animal.getUUID();
                if (seen.contains(id)) {
                    continue;
                }
                if (!PastureTargeting.contains(region.level(), region.zone(), region.parcel(),
                        WalkRoutes.feet(animal))) {
                    continue;
                }
                seen.add(id);
                double accumulated = nurseryGrowth.getOrDefault(id, 0.0D) + bonus;
                int extra = (int) Math.floor(accumulated + 1.0E-9D);
                double remainder = accumulated - extra;
                if (remainder < 1.0E-9D) {
                    remainder = 0.0D;
                }
                int age = animal.getAge();
                if (extra > 0 && age < 0) {
                    animal.setAge(Math.min(0, age + extra));
                }
                if (remainder > 0.0D) {
                    nurseryGrowth.put(id, remainder);
                } else {
                    nurseryGrowth.remove(id);
                }
            }
        }
        nurseryGrowth.keySet().retainAll(seen);
    }

    void refresh(MinecraftServer server) {
        FrontView front = Fronts.of(colony);
        herd.begin();
        Set<UUID> standing = new LinkedHashSet<>();
        Set<UUID> styled = new LinkedHashSet<>();
        List<NurseryRegion> regions = new ArrayList<>();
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
            scanNursery(view, front, regions);
            colony.publish(PastureContent.ID, view.dimension(), udders);
            for (ZoneView zone : PastureTargeting.pastureZones(front, view.level())) {
                styled.add(zone.id());
                styles.observe(view.level(), zone, this::feedQualityRule, neighborhood);
            }
        }
        styles.retain(styled);
        nurseryRegions = List.copyOf(regions);
        retireAllBut(standing);
        herd.settle(server.overworld().getGameTime());
        if (made.consumeChanged() || feedChanged || ordersChanged) {
            remember();
        }
    }

    private void scanNursery(ColonyView view, FrontView front, List<NurseryRegion> regions) {
        ServerLevel level = view.level();
        boolean autoMove = PastureNurseryConfig.autoMoveAdults();
        for (ZoneView zone : PastureTargeting.pastureZones(front, level)) {
            for (Parcel parcel : PastureTargeting.penParcels(zone)) {
                if (!ParcelRoles.isNurseryPen(parcel)) {
                    continue;
                }
                AABB bounds = PastureTargeting.bounds(level, zone, parcel);
                regions.add(new NurseryRegion(level, zone, parcel, bounds));
                if (!autoMove) {
                    continue;
                }
                for (Animal beast : level.getEntitiesOfClass(Animal.class, bounds, Animal::isAlive)) {
                    if (beast.isBaby() || beast.isRemoved() || orders.containsKey(beast.getUUID())) {
                        continue;
                    }
                    if (!PastureTargeting.contains(level, zone, parcel, WalkRoutes.feet(beast))) {
                        continue;
                    }
                    orders.put(beast.getUUID(), new MoveOrder(beast.getUUID(), null, PenFunction.ORDINARY,
                        false, zone.id()));
                    ordersChanged = true;
                }
            }
        }
        if (!autoMove && orders.values().removeIf(order -> !order.manual())) {
            transfers.keySet().retainAll(orders.keySet());
            failures.values().forEach(found -> found.keySet().retainAll(orders.keySet()));
            failures.values().removeIf(Map::isEmpty);
            ordersChanged = true;
        }
        for (var entries = orders.entrySet().iterator(); entries.hasNext(); ) {
            Map.Entry<UUID, MoveOrder> entry = entries.next();
            MoveOrder order = entry.getValue();
            if (order.manual()) {
                continue;
            }
            UUID anchor = order.target() != null ? order.target().zone() : order.sourceZone();
            if (anchor == null || PastureTargeting.zone(front, level, anchor).isEmpty()) {
                continue;
            }
            Entity beast = level.getEntity(order.animal());
            if (!(beast instanceof Animal animal) || !animal.isAlive() || animal.isRemoved()) {
                entries.remove();
                UUID animal = order.animal();
                failures.values().forEach(found -> found.remove(animal));
                failures.values().removeIf(Map::isEmpty);
                ordersChanged = true;
            }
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
        if (!ledger.fed()) {
            FacilityMemory.report(colony, zoneId, new FacilityMemoryEvent(FacilityMemoryKind.CUSTOM,
                FacilityMemoryTone.NEGATIVE, FacilityMemoryContent.PASTURE_FEED, level.getGameTime(), 1, 1,
                List.of(), Optional.of(FacilityMemoryContent.FEED_LOW)));
        }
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

    private BuildingMetrics linkedMetrics(ServerLevel level, ZoneView zone, BuildingProfile profile) {
        int radius = Math.max(0, Math.min(64, profile == null ? 16 : profile.intParameter("neighbor_radius", 16)));
        BoundingBox bounds = box(zone);
        int apiaries = 0;
        int farms = 0;
        int cropCells = 0;
        if (bounds != null && radius > 0) {
            for (ZoneView other : Fronts.of(colony).zonesIn(level)) {
                if (other.id().equals(zone.id())) {
                    continue;
                }
                boolean apiary = other.delegation().equals(PastureContent.APIARY);
                boolean farm = other.delegation().equals(FarmingContent.PLOT);
                if (!apiary && !farm) {
                    continue;
                }
                BoundingBox otherBox = box(other);
                if (otherBox == null) {
                    continue;
                }
                int dx = gap(bounds.minX(), bounds.maxX(), otherBox.minX(), otherBox.maxX());
                int dz = gap(bounds.minZ(), bounds.maxZ(), otherBox.minZ(), otherBox.maxZ());
                if (dx > radius || dz > radius) {
                    continue;
                }
                if (apiary) {
                    apiaries++;
                }
                if (farm) {
                    farms++;
                    cropCells += FarmingContent.cropCells(level, other);
                }
            }
        }
        return BuildingMetrics.builder()
            .metric("apiary_neighbors", apiaries, 1)
            .metric("farm_neighbors", farms, 1)
            .metric("neighbor_crop_cells", cropCells, 1)
            .build();
    }

    private Map<ResourceLocation, Integer> neighboringSpecies(ServerLevel level, ZoneView zone,
            BuildingProfile profile) {
        int radius = Math.max(0, Math.min(64, profile == null ? 16 : profile.intParameter("neighbor_radius", 16)));
        BoundingBox bounds = box(zone);
        if (bounds == null || radius <= 0) {
            return Map.of();
        }
        Map<ResourceLocation, Integer> species = new LinkedHashMap<>();
        for (ZoneView other : PastureTargeting.pastureZones(Fronts.of(colony), level)) {
            if (other.id().equals(zone.id())) {
                continue;
            }
            BoundingBox otherBox = box(other);
            if (otherBox == null) {
                continue;
            }
            int dx = gap(bounds.minX(), bounds.maxX(), otherBox.minX(), otherBox.maxX());
            int dz = gap(bounds.minZ(), bounds.maxZ(), otherBox.minZ(), otherBox.maxZ());
            if (dx > radius || dz > radius) {
                continue;
            }
            PastureStyles.penSpeciesCounts(level, other)
                .forEach((id, count) -> species.merge(id, count, Integer::sum));
        }
        return Map.copyOf(species);
    }

    private static BoundingBox box(ZoneView zone) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : zone.cells()) {
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        return minX > maxX ? null : new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static int gap(int minA, int maxA, int minB, int maxB) {
        if (maxA < minB) {
            return minB - maxA;
        }
        if (maxB < minA) {
            return minA - maxB;
        }
        return 0;
    }

    public void closed(Closing why) {
        PastureFeedGuard.forget(colony.id());
        styles.close();
        made.untally();
        retireAllBut(Set.of());
        transfers.clear();
        failures.clear();
        nurseryRegions = List.of();
        nurseryGrowth.clear();
        herd.close();
        apiaries.close();
        if (made.consumeChanged() || feedChanged || ordersChanged) {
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
        goals.addAll(handlingGoals(view, Fronts.of(colony)));
        return goals;
    }

    private List<Grown> handlingGoals(ColonyView view, FrontView front) {
        ServerLevel level = view.level();
        List<Grown> goals = new ArrayList<>();
        for (MoveOrder order : List.copyOf(orders.values())) {
            UUID anchorId = order.target() != null ? order.target().zone() : order.sourceZone();
            if (anchorId == null || PastureTargeting.zone(front, level, anchorId).isEmpty()) {
                continue;
            }
            Entity found = level.getEntity(order.animal());
            if (!(found instanceof Animal beast) || !beast.isAlive() || beast.isRemoved()) {
                if (order.manual()) {
                    recordFailureAt(anchorId, order.animal(), HandlingRefusal.ANIMAL_GONE);
                } else {
                    finishOrder(order.animal());
                }
                continue;
            }
            if (order.target() != null && PastureTargeting.inside(front, level, order.target(), beast)) {
                finishOrder(order.animal());
                continue;
            }
            TransferState task = transfers.get(order.animal());
            if (task == null || task.target != order.target() || task.function != order.function()
                    || task.manual != order.manual() || !java.util.Objects.equals(task.sourceZone, order.sourceZone())) {
                task = new TransferState(order.animal(), order.sourceZone(), order.target(), order.function());
                task.manual = order.manual();
                transfers.put(order.animal(), task);
            }
            WorldPos site = WorldPos.of(level, beast.blockPosition());
            List<AnimalMoveNode.Phase> phases = new ArrayList<>();
            if (!order.manual() && order.target() == null) {
                phases.add(AnimalMoveNode.Phase.MOVE_OUT_OF_NURSERY);
            }
            phases.add(AnimalMoveNode.Phase.APPROACH_ANIMAL);
            AnimalHandling handling = AnimalHandlings.of(beast);
            if (handling.mode(beast) == HandlingMode.LEAD && beast instanceof Mob) {
                phases.add(AnimalMoveNode.Phase.OPEN_GATE);
                phases.add(AnimalMoveNode.Phase.LEAD_ANIMAL);
            } else {
                phases.add(AnimalMoveNode.Phase.CARRY_ANIMAL);
                phases.add(AnimalMoveNode.Phase.MOVE_TO_PEN);
            }
            phases.add(AnimalMoveNode.Phase.RELEASE_ANIMAL);
            List<Node> nodes = new ArrayList<>();
            for (AnimalMoveNode.Phase phase : phases) {
                nodes.add(nodeFor(phase, task, site, anchorId));
            }
            List<Before> links = new ArrayList<>();
            for (int index = 1; index < nodes.size(); index++) {
                links.add(new Before(nodes.get(index - 1).id(), nodes.get(index).id()));
            }
            goals.add(new Grown(nodes, links).atFacility(anchorId).byOneWorker());
        }
        return goals;
    }

    private Node nodeFor(AnimalMoveNode.Phase phase, TransferState task, WorldPos site, UUID facility) {
        return switch (phase) {
            case MOVE_OUT_OF_NURSERY -> new MoveOutOfNurseryNode(this, task, site, facility);
            case APPROACH_ANIMAL -> new ApproachAnimalNode(this, task, site, facility);
            case OPEN_GATE -> new OpenGateNode(this, task, site, facility);
            case CARRY_ANIMAL -> new CarryAnimalNode(this, task, site, facility);
            case MOVE_TO_PEN -> new MoveToPenNode(this, task, site, facility);
            case LEAD_ANIMAL -> new LeadAnimalNode(this, task, site, facility);
            case RELEASE_ANIMAL -> new ReleaseAnimalNode(this, task, site, facility);
        };
    }

    private boolean current(TransferState task) {
        return transfers.get(task.animal) == task;
    }

    void recordFailure(TransferState task, HandlingRefusal why) {
        if (!current(task)) {
            return;
        }
        if (task.target != null) {
            recordFailureAt(task.target.zone(), task.animal, why);
        }
        if (task.sourceZone != null) {
            recordFailureAt(task.sourceZone, task.animal, why);
        }
    }

    private void recordFailureAt(UUID zone, UUID animal, HandlingRefusal why) {
        failures.computeIfAbsent(zone, id -> new LinkedHashMap<>()).put(animal, why);
    }

    void phaseDone(TransferState task) {
        if (!current(task)) {
            return;
        }
        failures.values().forEach(found -> found.remove(task.animal));
        failures.values().removeIf(Map::isEmpty);
    }

    void aimed(TransferState task) {
        if (!current(task)) {
            return;
        }
        MoveOrder order = orders.get(task.animal);
        if (order != null && order.target() == null && task.target != null) {
            orders.put(task.animal, new MoveOrder(task.animal, task.target, task.function, order.manual(),
                task.sourceZone));
            ordersChanged = true;
        }
    }

    void complete(TransferState task) {
        if (!current(task)) {
            return;
        }
        finishOrder(task.animal);
    }

    private void finishOrder(UUID animal) {
        MoveOrder removed = orders.remove(animal);
        transfers.remove(animal);
        failures.values().forEach(found -> found.remove(animal));
        failures.values().removeIf(Map::isEmpty);
        if (removed != null && removed.manual()) {
            ordersChanged = true;
            remember();
        }
        sweep.nudge();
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
            .blob(TAG_FEED, feed).blob(TAG_GRAZING, grazing).blob(TAG_ORDERS, ordersTag()).tag());
        feedChanged = false;
        ordersChanged = false;
    }

    private CompoundTag ordersTag() {
        List<MoveOrder> saved = orders.values().stream().filter(MoveOrder::manual).toList();
        return Writer.of().children("entries", saved, order -> Writer.of()
            .uuid("animal", order.animal())
            .uuid("zone", order.target().zone())
            .string("parcel", order.target().parcel())
            .id("role", order.target().role())
            .id("function", ResourceLocation.fromNamespaceAndPath("folkways_vanilla",
                order.function().name().toLowerCase(Locale.ROOT)))
            .tag()).tag();
    }
}
