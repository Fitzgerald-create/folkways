package io.github.izakyl.folkways.core.street.api;

import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildPresence;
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
 * The card every derived street gets: the same road or district facility the colony book lists, whose single
 * {@code street_crowd} choice stores NORMAL, REDUCED or NONE in the colony's sparse policy bag. Installing this
 * source before the build content's own source keeps the road's card reachable by the road's id while preserving the
 * rebuild marker as its first status line.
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
        for (StreetGraph.Street street : StreetGraph.of(colony)) {
            if (street.owner().equals(id)) {
                return Optional.of(new StreetFacility(colony, street));
            }
        }
        return Optional.empty();
    }

    private static List<Operating> listed(Colony colony) {
        if (colony == null) {
            return List.of();
        }
        List<Operating> listed = new ArrayList<>();
        for (StreetGraph.Street street : StreetGraph.of(colony)) {
            if (street.source() == StreetGraph.Source.ROAD && BuildPresence.markedForRebuild(colony, street.owner())) {
                continue;
            }
            listed.add(new StreetFacility(colony, street));
        }
        return listed;
    }

    private static final class StreetFacility implements ListedFacility {

        private static final String POLICY_PARAMETER = "street_crowd";

        private final Colony colony;
        private final StreetGraph.Street street;

        StreetFacility(Colony colony, StreetGraph.Street street) {
            this.colony = colony;
            this.street = street;
        }

        @Override
        public ResourceLocation kind() {
            return BuildContent.ID;
        }

        @Override
        public UUID id() {
            return street.owner();
        }

        @Override
        public WorldPos site() {
            return WorldPos.of(street.dimension(), street.site());
        }

        @Override
        public boolean covers(ServerLevel level, WorldPos pos) {
            if (!street.dimension().equals(level.dimension()) || !pos.in(level)) {
                return false;
            }
            return street.cover().contains(pos.block(level));
        }

        @Override
        public Component title() {
            if (street.source() == StreetGraph.Source.DISTRICT) {
                ResourceLocation kind = ResourceLocation.tryParse(street.label());
                if (kind != null) {
                    return Component.translatableWithFallback("folkways.district.kind." + kind.getNamespace()
                        + "." + kind.getPath().replace('/', '.'), street.label());
                }
            }
            return Component.literal(street.label());
        }

        @Override
        public Optional<ResourceLocation> icon() {
            return Optional.of(ResourceLocation.withDefaultNamespace("bricks"));
        }

        @Override
        public Card card() {
            StreetCrowdPolicy current = StreetCrowdPolicies.of(colony, street.owner());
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
            if (BuildPresence.markedForRebuild(colony, street.owner())) {
                lines.add(Line.text(Component.translatable("folkways.build.rebuild_marked")));
            }
            if (!street.resolvable()) {
                lines.add(Line.text(Component.translatable("folkways.street.unresolved")));
            }
            return List.copyOf(lines);
        }

        @Override
        public Map<String, Value> parameters() {
            return Map.of(POLICY_PARAMETER, new Value.Text(StreetCrowdPolicies.of(colony, street.owner()).token()));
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
            StreetCrowdPolicies.set(colony, street.owner(), parsed.get());
            return List.of();
        }
    }
}
