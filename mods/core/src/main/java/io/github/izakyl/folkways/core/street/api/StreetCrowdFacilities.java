package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.district.DistrictContents;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.DefinedFacilities;
import io.github.izakyl.folkways.core.facility.api.ListedFacility;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The card every road gets: the same road the unified road register knows, whichever way it was built (hand drawn or
 * grown from a district), whose single {@code street_crowd} choice stores NORMAL, REDUCED or NONE in the colony's
 * sparse policy bag. Installing this source before the build content's own source keeps the road's card reachable by
 * the road's id while preserving the rebuild marker as its first status line.
 */
public final class StreetCrowdFacilities {

    private static boolean installed;

    private StreetCrowdFacilities() {
    }

    public static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        Operations.register((colony, id) -> find(colony, id).map(facility -> (Operating) facility));
        Operations.listing(StreetCrowdFacilities::listed);
    }

    public static Optional<ListedFacility> find(Colony colony, UUID id) {
        if (colony == null || id == null) {
            return Optional.empty();
        }
        return Roads.find(colony, id).map(road -> new StreetFacility(colony, road));
    }

    private static List<Operating> listed(Colony colony) {
        if (colony == null) {
            return List.of();
        }
        List<Operating> listed = new ArrayList<>();
        for (Roads.Road road : Roads.of(colony)) {
            listed.add(new StreetFacility(colony, road));
        }
        return listed;
    }

    private static final class StreetFacility implements ListedFacility {

        private static final String POLICY_PARAMETER = "street_crowd";

        private final Colony colony;
        private final Roads.Road road;

        StreetFacility(Colony colony, Roads.Road road) {
            this.colony = colony;
            this.road = road;
        }

        @Override
        public ResourceLocation kind() {
            return BuildContent.ID;
        }

        @Override
        public UUID id() {
            return road.id();
        }

        @Override
        public WorldPos site() {
            return WorldPos.of(road.dimension(), road.site());
        }

        @Override
        public boolean covers(ServerLevel level, WorldPos pos) {
            if (!road.dimension().equals(level.dimension()) || !pos.in(level)) {
                return false;
            }
            return road.cover().contains(pos.block(level));
        }

        @Override
        public Component title() {
            if (road.marked()) {
                return Component.translatable("folkways.road.manual");
            }
            if (road.network() && road.districtKind().isPresent()) {
                ResourceLocation kind = road.districtKind().get();
                return Component.translatableWithFallback(DistrictContents.titleKey(kind), kind.getPath());
            }
            return Component.literal(road.label());
        }

        @Override
        public Optional<ResourceLocation> icon() {
            return Optional.of(ResourceLocation.withDefaultNamespace("bricks"));
        }

        @Override
        public Card card() {
            StreetCrowdPolicy current = StreetCrowdPolicies.of(colony, road.id());
            return new Card(List.of(
                new Card.Element.Lines(),
                new Card.Element.Heading(new Card.Label("folkways.street.policy.title", true)),
                new Card.Element.Choice(POLICY_PARAMETER, List.of("normal", "reduced", "none"), List.of(),
                    List.of(), Optional.empty(), Optional.empty(), Optional.of(current.token()), Optional.empty(),
                    Map.of())),
                List.of(), List.of(), Card.Places.ON_TOP);
        }

        @Override
        public List<Line> lines(ServerLevel level, Map<String, Value> readings) {
            List<Line> lines = new ArrayList<>();
            if (BuildPresence.markedForRebuild(colony, road.id())) {
                lines.add(Line.text(Component.translatable("folkways.build.rebuild_marked")));
            }
            if (!road.resolvable()) {
                lines.add(Line.text(Component.translatable("folkways.street.unresolved")));
            }
            if (level != null) {
                FacilityInfluences.Report report = FacilityInfluences.of(level, colony, road.id());
                long incoming = report.incoming().stream()
                    .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().count();
                long outgoing = report.outgoing().stream()
                    .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().count();
                lines.add(Line.chip(Component.translatable("folkways.road.influence.chip", incoming, outgoing),
                    Component.translatable("folkways.road.influence.chip.detail",
                        names(report.incoming()), names(report.outgoing())),
                    Line.Tone.NEUTRAL));
            }
            return List.copyOf(lines);
        }

        /** The bounded names of the facilities on one side of the influence chip, for its hover detail. */
        private Component names(List<FacilityInfluences.Influence> influences) {
            List<UUID> unique = influences.stream()
                .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().limit(4).toList();
            if (unique.isEmpty()) {
                return Component.translatable("folkways.road.influence.none");
            }
            net.minecraft.network.chat.MutableComponent listed = Component.empty();
            for (int at = 0; at < unique.size(); at++) {
                if (at > 0) {
                    listed.append(Component.translatable("folkways.road.influence.separator"));
                }
                UUID other = unique.get(at);
                listed.append(Operations.find(colony, other).map(Operating::title)
                    .orElseGet(() -> Component.literal(other.toString().substring(0, 8))));
            }
            long total = influences.stream()
                .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().count();
            if (total > unique.size()) {
                listed.append(Component.translatable("folkways.road.influence.more", total - unique.size()));
            }
            return listed;
        }

        @Override
        public Map<String, Value> parameters() {
            return Map.of(POLICY_PARAMETER, new Value.Text(StreetCrowdPolicies.of(colony, road.id()).token()));
        }

        @Override
        public List<DefinedFacilities.Problem> setParameter(String parameter, Value value) {
            if (!POLICY_PARAMETER.equals(parameter)) {
                return List.of(new DefinedFacilities.Problem("parameters." + parameter, "missing", parameter));
            }
            if (!(value instanceof Value.Text text)) {
                return List.of(new DefinedFacilities.Problem("parameters." + parameter, "invalid",
                    String.valueOf(value)));
            }
            Optional<StreetCrowdPolicy> parsed = StreetCrowdPolicy.parse(text.value());
            if (parsed.isEmpty()) {
                return List.of(new DefinedFacilities.Problem("parameters." + parameter, "invalid", text.value()));
            }
            StreetCrowdPolicies.set(colony, road.id(), parsed.get());
            return List.of();
        }
    }
}
