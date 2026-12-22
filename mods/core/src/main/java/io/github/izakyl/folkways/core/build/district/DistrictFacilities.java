package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.DistrictGrowth;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.Visibility;
import io.github.izakyl.folkways.core.facility.api.Contribution;
import io.github.izakyl.folkways.core.facility.api.DefinedFacilities;
import io.github.izakyl.folkways.core.facility.api.Facility;
import io.github.izakyl.folkways.core.facility.api.FacilityExtent;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.facility.api.Routine;
import io.github.izakyl.folkways.core.facility.api.Trigger;
import io.github.izakyl.folkways.core.facility.api.control.Reading;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * The colony's districts as facilities, registered beside every other facility source. A district is found and
 * listed by its district id, wears the facility kind and icon its {@link DistrictContents} registration declares,
 * and carries its own card actions (pause or resume, retry, delete). A field district delegates its body, extent,
 * parameters and extra card elements to the held field zone the district keeps under the same id, so the field is
 * one facility with one card and one detail shell instead of a duplicate pair.
 */
public final class DistrictFacilities {

    public static final String PAUSE = "pause";
    public static final String RESUME = "resume";
    public static final String RETRY = "retry";
    public static final String DELETE = "delete";

    private static boolean installed;

    private DistrictFacilities() {
    }

    public static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        Operations.register((colony, id) -> find(colony, id).map(facility -> (Operating) facility));
        Operations.listing(DistrictFacilities::all);
    }

    public static Optional<DistrictFacility> find(Colony colony, UUID id) {
        if (colony == null || id == null) {
            return Optional.empty();
        }
        for (District district : Districts.all(colony)) {
            if (district.id().equals(id)) {
                return Optional.of(facility(colony, district));
            }
        }
        return Optional.empty();
    }

    public static List<Operating> all(Colony colony) {
        if (colony == null) {
            return List.of();
        }
        List<Operating> listed = new ArrayList<>();
        for (District district : Districts.all(colony)) {
            listed.add(facility(colony, district));
        }
        return listed;
    }

    private static DistrictFacility facility(Colony colony, District district) {
        DistrictKind kind = DistrictKinds.find(district.kind()).orElse(null);
        DistrictContents.Content content = kind == null ? DistrictContents.content(district.kind())
            : DistrictContents.of(kind);
        boolean fieldKind = kind != null && kind.field() != null;
        Optional<HeldFacilities.Held> held = fieldKind
            ? HeldFacilities.find(colony, district.id()) : Optional.empty();
        return new DistrictFacility(colony, district, content, fieldKind, held);
    }

    /** One district as a facility of the colony book. */
    public static final class DistrictFacility implements Facility, Operating {

        private final Colony colony;
        private final District district;
        private final DistrictContents.Content content;
        private final boolean fieldKind;
        private final Optional<HeldFacilities.Held> held;

        DistrictFacility(Colony colony, District district, DistrictContents.Content content, boolean fieldKind,
                Optional<HeldFacilities.Held> held) {
            this.colony = colony;
            this.district = district;
            this.content = content;
            this.fieldKind = fieldKind;
            this.held = held;
        }

        public District district() {
            return district;
        }

        public DistrictContents.Content content() {
            return content;
        }

        /** Whether this district kind is a field, whether or not its held zone has been made yet. */
        public boolean fieldKind() {
            return fieldKind;
        }

        /** The held field zone this district keeps under the same id, when one exists. */
        public Optional<HeldFacilities.Held> field() {
            return held;
        }

        @Override
        public UUID id() {
            return district.id();
        }

        @Override
        public ResourceLocation kind() {
            return content.facilityKind();
        }

        @Override
        public Facility facility() {
            return this;
        }

        @Override
        public Visibility visibility() {
            return held.map(HeldFacilities.Held::visibility).orElse(Visibility.SHOWN);
        }

        @Override
        public Optional<UUID> parent() {
            return held.flatMap(HeldFacilities.Held::parent);
        }

        @Override
        public Operating.Role role() {
            if (roadDistrict()) {
                return Operating.Role.ROAD;
            }
            return held.map(HeldFacilities.Held::role).orElseGet(() -> FacilityPanel.roleOf(kind()));
        }

        /** Whether this district is a road district: a road registered under it, or a right of way drawn as one. */
        private boolean roadDistrict() {
            if (Roads.of(colony).stream()
                    .anyMatch(road -> road.district().filter(district.id()::equals).isPresent())) {
                return true;
            }
            return DistrictKinds.find(district.kind()).map(drawn -> "road".equals(drawn.pattern())).orElse(false);
        }

        @Override
        public boolean operatorAssignment() {
            return fieldKind && role() == Operating.Role.PRODUCTION;
        }

        @Override
        public Component title() {
            return Component.translatableWithFallback(DistrictContents.titleKey(district.kind()),
                district.kind().getPath());
        }

        /** Its kind's name alone, as lists and the detail shell show it. */
        public Component kindName() {
            return title();
        }

        @Override
        public Optional<ResourceLocation> icon() {
            return Optional.of(content.icon());
        }

        @Override
        public WorldPos site() {
            if (held.isPresent()) {
                return held.get().site();
            }
            BlockPos at = district.cells().stream().sorted().findFirst().map(SurfaceCell::block)
                .orElse(BlockPos.ZERO);
            return WorldPos.of(ResourceKey.create(Registries.DIMENSION, district.dimension()), at);
        }

        @Override
        public Optional<ServerLevel> loaded(MinecraftServer server) {
            if (held.isPresent()) {
                return held.get().loaded(server);
            }
            return site().level(server);
        }

        @Override
        public boolean covers(ServerLevel level, WorldPos pos) {
            if (held.isPresent()) {
                return held.get().covers(level, pos);
            }
            return site().equals(pos);
        }

        @Override
        public FacilityExtent extent(ServerLevel level) {
            return held.map(zone -> zone.extent(level)).orElse(FacilityExtent.EMPTY);
        }

        @Override
        public Optional<Component> invalidReason(ServerLevel level) {
            return held.flatMap(zone -> zone.invalidReason(level));
        }

        @Override
        public List<Contribution> projections(ServerLevel level, Map<String, Value> readings) {
            return held.map(zone -> zone.projections(level, readings)).orElse(List.of());
        }

        @Override
        public List<Contribution> geometry(ServerLevel level) {
            return held.map(zone -> zone.geometry(level)).orElse(List.of());
        }

        @Override
        public Map<String, Routine.Use> routines() {
            return held.map(HeldFacilities.Held::routines).orElse(Map.of());
        }

        @Override
        public List<Trigger> triggers() {
            return card().elements().stream().filter(Card.Element.Button.class::isInstance)
                .map(element -> (Trigger) new Trigger.Manual(((Card.Element.Button) element).routine())).toList();
        }

        @Override
        public Map<String, Value> parameters() {
            return held.map(HeldFacilities.Held::parameters).orElse(Map.of());
        }

        @Override
        public Map<String, Reading> readings(ServerLevel level) {
            return held.map(zone -> zone.readings(level)).orElse(Map.of());
        }

        @Override
        public Map<String, Boolean> switches() {
            return held.map(HeldFacilities.Held::switches).orElse(Map.of());
        }

        @Override
        public List<String> running() {
            return held.map(HeldFacilities.Held::running).orElse(List.of());
        }

        @Override
        public Optional<Recent> recent() {
            return held.flatMap(HeldFacilities.Held::recent);
        }

        @Override
        public Optional<String> disabled(String routine, Map<String, Value> enabledWhen) {
            return held.flatMap(zone -> zone.disabled(routine, enabledWhen));
        }

        @Override
        public Card card() {
            List<Card.Element> elements = new ArrayList<>();
            elements.add(new Card.Element.Lines());
            if (held.isPresent()) {
                for (Card.Element element : held.get().card().elements()) {
                    if (element instanceof Card.Element.Lines) {
                        continue;
                    }
                    if (element instanceof Card.Element.Button button
                            && (HeldFacilities.RELEASE.equals(button.routine())
                                || HeldFacilities.EDIT_NODES.equals(button.routine()))) {
                        continue;
                    }
                    elements.add(element);
                }
            }
            boolean paused = BuildPresence.districtPaused(colony, district.id());
            elements.add(action(paused ? RESUME : PAUSE, false));
            elements.add(action(RETRY, false));
            elements.add(action(DELETE, true));
            return new Card(elements, List.of(), List.of(), Card.Places.ON_TOP);
        }

        private static Card.Element.Button action(String routine, boolean removes) {
            return new Card.Element.Button(routine, Optional.empty(), Map.of(),
                Optional.of(new Card.Label("folkways.district.do." + routine, true)), removes);
        }

        @Override
        public List<Line> lines(ServerLevel level, Map<String, Value> readings) {
            List<Line> lines = new ArrayList<>();
            held.ifPresent(zone -> lines.addAll(zone.lines(level, readings)));
            Subareas.Listing listing = Subareas.of(level, colony, district);
            subdistrictLine(listing).ifPresent(lines::add);
            lines.addAll(subdistrictLines(level, listing));
            lines.add(Line.text(Component.translatable("folkways.district.tool.status.lots",
                district.plan().lots().size())));
            if (BuildPresence.districtPaused(colony, district.id())) {
                lines.add(Line.text(Component.translatable("folkways.district.realize.paused")));
            }
            lines.addAll(content.lines().lines(level, colony, district));
            return List.copyOf(lines);
        }

        @Override
        public List<Line> panelLines(ServerLevel level, Map<String, Value> readings) {
            Operating.Role role = role();
            if (role == Operating.Role.ROAD) {
                List<Roads.Road> roads = Roads.of(colony).stream()
                    .filter(road -> road.district().filter(district.id()::equals).isPresent()).toList();
                return FacilityPanel.roadLines(colony, level, roads);
            }
            List<Line> lines = new ArrayList<>();
            held.ifPresent(zone -> lines.addAll(zone.panelLines(level, readings)));
            Subareas.Listing listing = Subareas.of(level, colony, district);
            subdistrictLine(listing).ifPresent(lines::add);
            lines.addAll(subdistrictLines(level, listing));
            if (role == Operating.Role.PRODUCTION) {
                DistrictKind kind = DistrictKinds.find(district.kind()).orElse(null);
                if (kind == null || !kind.roles().isEmpty()) {
                    if (district.plan().lots().isEmpty() && kind != null) {
                        String gap = DistrictDesk.lotGap(level, colony, district, kind);
                        lines.add(Line.text(Component.translatable("folkways.district.card.no_lots",
                            Component.translatableWithFallback("folkways.district.lot_gap." + gap,
                                gap.replace('_', ' ')))));
                        DistrictPlanner.Parameters rule = kind.lots();
                        lines.add(Line.text(Component.translatable("folkways.district.card.lot_rule",
                            rule.lotWidth().min(), rule.lotDepth().min(), rule.streetWidth())));
                    } else {
                        lines.add(Line.text(Component.translatable("folkways.district.tool.status.lots",
                            district.plan().lots().size())));
                    }
                }
            }
            if (BuildPresence.districtPaused(colony, district.id())) {
                lines.add(Line.text(Component.translatable("folkways.district.realize.paused")));
            }
            lines.addAll(content.lines().lines(level, colony, district));
            return List.copyOf(lines);
        }

        /** One quiet chip with the subarea count and each subarea's ground area, on the card and detail. */
        private Optional<Line> subdistrictLine(Subareas.Listing listing) {
            if (!listing.divided()) {
                return Optional.empty();
            }
            List<Parcel> parts = listing.subareas();
            String areas = areas(parts);
            Component source = Component.translatable(listing.explicit()
                ? "folkways.district.subdistrict.source.manual" : "folkways.district.subdistrict.source.auto");
            return Optional.of(Line.chip(Component.translatable("folkways.district.subdistrict.chip", parts.size(), areas),
                Component.translatable("folkways.district.subdistrict.chip.detail", source, areas),
                Line.Tone.NEUTRAL));
        }

        /**
         * One line per subarea: its ground area, the target state set on it and the current form read from its own
         * cells, with a roof/structure gap when the target builds one that does not stand yet. Read-only; the whole
         * district's own farm style stays on its lines beside these.
         */
        private List<Line> subdistrictLines(ServerLevel level, Subareas.Listing listing) {
            if (!listing.divided()) {
                return List.of();
            }
            List<Parcel> parts = listing.subareas();
            SubareaBuilds.Activity activity = SubareaBuilds.activity(district.id(),
                SubareaBuilds.openOrders(colony, level));
            List<Line> lines = new ArrayList<>(parts.size());
            for (int index = 0; index < parts.size(); index++) {
                Parcel part = parts.get(index);
                lines.add(Line.text(subdistrictEntry(part, index + 1,
                    SubareaStyles.read(level, district, part), activity.underConstruction(level, part))));
            }
            return List.copyOf(lines);
        }

        private static Component subdistrictEntry(Parcel part, int number, SubareaStyles.Reading form,
                boolean underConstruction) {
            Component target = part.kind().flatMap(SubareaKindConfigs::of)
                .map(SubareaKindConfig::label)
                .<Component>map(Component::translatable)
                .orElseGet(() -> part.kind().<Component>map(id -> Component.literal(id.toString()))
                    .orElseGet(() -> Component.translatable("folkways.district.subarea.menu.unset")));
            Component current = form.style()
                .map(style -> form.label().<Component>map(Component::translatable)
                    .orElseGet(() -> Component.literal(style)))
                .orElseGet(() -> Component.translatable("folkways.district.subdistrict.current.undetermined"));
            Component entry = Component.translatable("folkways.district.subdistrict.entry", number,
                Subareas.area(part), target, current);
            if (form.missingStructure()) {
                entry = entry.copy().append(Component.literal(" · "))
                    .append(Component.translatable("folkways.district.subdistrict.missing_structure"));
            }
            if (underConstruction) {
                entry = entry.copy().append(Component.literal(" · "))
                    .append(Component.translatable("folkways.district.subdistrict.under_construction"));
            }
            return entry;
        }

        private static String areas(List<Parcel> parts) {
            String listed = parts.stream().limit(12).map(part -> Integer.toString(Subareas.area(part)))
                .collect(java.util.stream.Collectors.joining(" / "));
            return parts.size() > 12 ? listed + " / +" + (parts.size() - 12) : listed;
        }

        @Override
        public List<Card.Row> rows(ServerLevel level, String source, Map<String, Value> readings) {
            return held.map(zone -> zone.rows(level, source, readings)).orElse(List.of());
        }

        @Override
        public List<DefinedFacilities.Problem> run(ServerPlayer by, String routine, Map<String, Value> arguments) {
            if (PAUSE.equals(routine) || RESUME.equals(routine) || RETRY.equals(routine) || DELETE.equals(routine)) {
                District current = Districts.all(colony).stream().filter(record -> record.id().equals(district.id()))
                    .findFirst().orElse(null);
                if (current == null) {
                    return List.of(new DefinedFacilities.Problem("routine", "refused", routine));
                }
                switch (routine) {
                    case PAUSE -> BuildPresence.pauseDistrict(colony, current.id(), true);
                    case RESUME -> BuildPresence.pauseDistrict(colony, current.id(), false);
                    case DELETE -> Districts.delete(colony, current.id());
                    case RETRY -> {
                        MinecraftServer server = by != null ? by.getServer() : ServerLifecycleHooks.getCurrentServer();
                        ServerLevel level = server == null ? null
                            : server.getLevel(ResourceKey.create(Registries.DIMENSION, current.dimension()));
                        if (level == null) {
                            return List.of(new DefinedFacilities.Problem("routine", "refused", routine));
                        }
                        DistrictGrowth.generate(level, colony, current, current.print(), current.maintenance(),
                            reason -> { });
                    }
                    default -> {
                    }
                }
                return List.of();
            }
            if (held.isPresent()) {
                return held.get().run(by, routine, arguments);
            }
            return List.of(new DefinedFacilities.Problem("routine", "manual", routine));
        }

        @Override
        public List<DefinedFacilities.Problem> setParameter(String parameter, Value value) {
            if (held.isPresent()) {
                return held.get().setParameter(parameter, value);
            }
            return List.of(new DefinedFacilities.Problem("parameters." + parameter, "missing", parameter));
        }

        @Override
        public List<DefinedFacilities.Problem> toggle(String trigger, boolean enabled) {
            if (held.isPresent()) {
                return held.get().toggle(trigger, enabled);
            }
            return List.of(new DefinedFacilities.Problem("triggers." + trigger, "background", trigger));
        }
    }
}
