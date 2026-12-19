package io.github.izakyl.folkways.core.front.engine.net;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPolicy;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSnapshot;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSnapshot.Segment;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSnapshot.Street;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The client's read-only street crowd snapshot: derived targets and centreline segments, never world state. */
public record StreetCrowdPacket(UUID colony, StreetCrowdSnapshot snapshot) implements CustomPacketPayload {
    public static final Type<StreetCrowdPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "street_crowd"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StreetCrowdPacket> STREAM_CODEC =
        StreamCodec.of(StreetCrowdPacket::write, StreetCrowdPacket::read);

    public StreetCrowdPacket {
        if (snapshot.streets().size() > StreetCrowdSnapshot.MOST_STREETS
                || snapshot.maxWalkers() < 0 || snapshot.maxWalkers() > StreetCrowdSnapshot.MOST_WALKERS) {
            throw new IllegalArgumentException("street crowd snapshot exceeds packet limits");
        }
        int segments = 0;
        for (Street street : snapshot.streets()) {
            segments += street.segments().size();
        }
        if (segments > StreetCrowdSnapshot.MOST_SEGMENTS) {
            throw new IllegalArgumentException("street crowd snapshot has too many segments");
        }
    }

    private static void write(RegistryFriendlyByteBuf buffer, StreetCrowdPacket packet) {
        StreetCrowdSnapshot snapshot = packet.snapshot();
        buffer.writeUUID(packet.colony());
        buffer.writeResourceKey(snapshot.dimension());
        buffer.writeBoolean(snapshot.truncated());
        buffer.writeVarInt(snapshot.maxWalkers());
        buffer.writeDouble(snapshot.renderDistance());
        buffer.writeVarInt(snapshot.streets().size());
        for (Street street : snapshot.streets()) {
            buffer.writeUUID(street.owner());
            buffer.writeBoolean(street.resolvable());
            buffer.writeEnum(street.policy());
            buffer.writeDouble(street.width());
            buffer.writeDouble(street.length());
            buffer.writeVarInt(street.segments().size());
            for (Segment segment : street.segments()) {
                writePoint(buffer, segment.start());
                writePoint(buffer, segment.end());
                buffer.writeDouble(segment.density());
                buffer.writeVarInt(segment.target());
            }
        }
    }

    private static StreetCrowdPacket read(RegistryFriendlyByteBuf buffer) {
        UUID colony = buffer.readUUID();
        ResourceKey<Level> dimension = buffer.readResourceKey(Registries.DIMENSION);
        boolean truncated = buffer.readBoolean();
        int maxWalkers = buffer.readVarInt();
        double renderDistance = buffer.readDouble();
        int streets = count(buffer, StreetCrowdSnapshot.MOST_STREETS);
        List<Street> read = new ArrayList<>(streets);
        int segmentBudget = StreetCrowdSnapshot.MOST_SEGMENTS;
        for (int index = 0; index < streets; index++) {
            UUID owner = buffer.readUUID();
            boolean resolvable = buffer.readBoolean();
            StreetCrowdPolicy policy = buffer.readEnum(StreetCrowdPolicy.class);
            double width = buffer.readDouble();
            double length = buffer.readDouble();
            int segments = count(buffer, Math.min(segmentBudget, StreetCrowdSnapshot.MOST_SEGMENTS));
            segmentBudget -= segments;
            List<Segment> readSegments = new ArrayList<>(segments);
            for (int at = 0; at < segments; at++) {
                Vec3 start = readPoint(buffer);
                Vec3 end = readPoint(buffer);
                double density = buffer.readDouble();
                int target = buffer.readVarInt();
                readSegments.add(new Segment(start, end, density, target));
            }
            read.add(new Street(owner, resolvable, policy, width, length, readSegments));
        }
        return new StreetCrowdPacket(colony, new StreetCrowdSnapshot(colony, dimension, truncated, maxWalkers,
            renderDistance, read));
    }

    private static void writePoint(RegistryFriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x);
        buffer.writeDouble(point.y);
        buffer.writeDouble(point.z);
    }

    private static Vec3 readPoint(RegistryFriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }

    private static int count(RegistryFriendlyByteBuf buffer, int maximum) {
        int count = buffer.readVarInt();
        if (count < 0 || count > maximum) {
            throw new IllegalArgumentException("street crowd collection exceeds packet limits");
        }
        return count;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
