package io.github.izakyl.folkways.core.card.net;

import io.github.izakyl.folkways.core.assignment.api.AssignmentState;
import io.github.izakyl.folkways.core.assignment.api.ResidentFacilityAssignments;
import io.github.izakyl.folkways.core.card.api.notice.Notice;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.card.client.ClientCards;
import io.github.izakyl.folkways.core.card.client.ClientGroups;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.colony.charter.CurrentColony;
import io.github.izakyl.folkways.core.facility.api.Operators;
import io.github.izakyl.folkways.core.front.engine.operation.SettingsDraft;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.MOD)
public final class CardPackets {
    private static final Map<ServerPlayer, Long> PRESSES = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> GROUP_PRESSES = new WeakHashMap<>();

    private CardPackets() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(FolkwaysCoreMod.NETWORK_VERSION)
            .playToServer(CardWatch.TYPE, CardWatch.STREAM_CODEC, (packet, context) -> context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    CardSync.watch(player, packet);
                }
            }))
            .playToServer(CardPress.TYPE, CardPress.STREAM_CODEC, (packet, context) -> context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    PacketDistributor.sendToPlayer(player, press(player, packet));
                }
            }))
            .playToServer(GroupPress.TYPE, GroupPress.STREAM_CODEC, (packet, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        PacketDistributor.sendToPlayer(player, press(player, packet));
                    }
                }))
            .playToClient(GroupReply.TYPE, GroupReply.STREAM_CODEC,
                (packet, context) -> context.enqueueWork(() -> ClientGroups.accept(packet)))
            .playToClient(CardStatus.TYPE, CardStatus.STREAM_CODEC,
                (packet, context) -> context.enqueueWork(() -> ClientCards.accept(packet)))
            .playToClient(CardPoints.TYPE, CardPoints.STREAM_CODEC,
                (packet, context) -> context.enqueueWork(() -> ClientCards.accept(packet)))
            .playToClient(CardReply.TYPE, CardReply.STREAM_CODEC,
                (packet, context) -> context.enqueueWork(() -> ClientCards.accept(packet)))
            .playToClient(CardOpen.TYPE, CardOpen.STREAM_CODEC,
                (packet, context) -> context.enqueueWork(() -> ClientCards.accept(packet)));
    }

    static GroupReply press(ServerPlayer player, GroupPress packet) {
        var colony = CurrentColony.of(player).filter(held -> held.id().equals(packet.colony())).orElse(null);
        if (colony == null) {
            return new GroupReply(packet.request(), packet.scope(), false, new ListTag(), new CompoundTag());
        }
        Optional<SettingsDraft> draft = packet.draft() ? Optional.of(SettingsDraft.of(player, colony)) : Optional.empty();
        boolean ok = false;
        if (packet.request() > GROUP_PRESSES.getOrDefault(player, -1L)) {
            GROUP_PRESSES.put(player, packet.request());
            ok = packet.apply(colony, player.server, draft);
        }
        Colony shown = packet.draft() ? SettingsDraft.view(player, colony) : colony;
        // What is asked for is told first, as saving empties the draft the groups are read from.
        CompoundTag detail = ok ? packet.detail(shown, player.server, draft) : new CompoundTag();
        return new GroupReply(packet.request(), packet.scope(), ok, GroupReply.groups(shown, packet.scope()), detail);
    }

    static CardReply press(ServerPlayer player, CardPress packet) {
        long last = PRESSES.getOrDefault(player, -1L);
        if (packet.request() <= last) {
            return new CardReply(packet.request(), packet.facility(), Optional.of(new Notice("stale", List.of())));
        }
        PRESSES.put(player, packet.request());
        var colony = CurrentColony.of(player).filter(held -> held.id().equals(packet.colony())).orElse(null);
        if (colony == null) {
            return new CardReply(packet.request(), packet.facility(), Optional.of(new Notice("missing", List.of())));
        }
        if (packet.press() instanceof CardOrders.Press.Set set
                && (set.name().equals("resident_assignment") || set.name().equals("resident_assignment_batch"))) {
            boolean changed = set.value() instanceof io.github.izakyl.folkways.core.facility.api.control.Value.Text text
                && applyAssignment(colony, set.name(), text.value());
            return new CardReply(packet.request(), packet.facility(), changed ? Optional.empty()
                : Optional.of(new Notice("missing", List.of())));
        }
        if (packet.press() instanceof CardOrders.Press.Set set && set.name().equals(WorkPolicyCard.SOURCE)) {
            boolean changed = set.value() instanceof io.github.izakyl.folkways.core.facility.api.control.Value.Text text
                && WorkPolicyCard.apply(colony, packet.facility(), text.value());
            return new CardReply(packet.request(), packet.facility(), changed ? Optional.empty()
                : Optional.of(new Notice("missing", List.of())));
        }
        var operating = Operations.find(colony, packet.facility()).orElse(null);
        if (operating == null) {
            return new CardReply(packet.request(), packet.facility(), Optional.of(new Notice("missing", List.of())));
        }
        return new CardReply(packet.request(), packet.facility(), CardOrders.apply(player, operating, packet.press()));
    }

    private static boolean applyAssignment(Colony colony, String press, String value) {
        String[] parts = value.split("/", -1);
        try {
            if (press.equals("resident_assignment")) {
                if (parts.length != 3) {
                    return false;
                }
                AssignmentState state = AssignmentState.parse(parts[2]).orElse(null);
                return state != null && ResidentFacilityAssignments.set(colony, UUID.fromString(parts[0]),
                    UUID.fromString(parts[1]), state);
            }
            if (parts.length != 3 || parts[2].isEmpty()) {
                return false;
            }
            UUID resident = UUID.fromString(parts[0]);
            AssignmentState state = AssignmentState.parse(parts[1]).orElse(null);
            if (state == null) {
                return false;
            }
            Set<UUID> facilities = new LinkedHashSet<>();
            for (String token : parts[2].split(",")) {
                if (!token.isEmpty()) {
                    facilities.add(UUID.fromString(token));
                }
            }
            return ResidentFacilityAssignments.setBatch(colony, Set.of(resident), facilities, state);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
