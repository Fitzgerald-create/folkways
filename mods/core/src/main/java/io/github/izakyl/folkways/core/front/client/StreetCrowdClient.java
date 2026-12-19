package io.github.izakyl.folkways.core.front.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.izakyl.folkways.core.FolkwaysClientConfig;
import io.github.izakyl.folkways.core.colony.charter.CurrentColony;
import io.github.izakyl.folkways.core.front.engine.net.RequestStreetCrowdPacket;
import io.github.izakyl.folkways.core.front.engine.net.StreetCrowdPacket;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPolicy;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSnapshot;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSnapshot.Segment;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSnapshot.Street;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client-only street crowd atmosphere: asks the server for the current colony's derived snapshot every two seconds,
 * and draws deterministic semi-transparent walker outlines along the planned segments. It creates no entity, sends
 * no client-to-world change and respects the client's show-street-crowd switch.
 */
public final class StreetCrowdClient {

    private static final int REQUEST_INTERVAL_MS = 2000;
    private static final int FRESH_MS = 5000;
    private static final double WALK_SPEED = 1.4D;
    private static final RenderType LINES = Layers.lines("folkways_street_crowd", 1.4D);

    private static StreetCrowdSnapshot snapshot;
    private static long lastRequest;
    private static long lastReply;

    private StreetCrowdClient() {
    }

    public static void heard(StreetCrowdPacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (!packet.snapshot().dimension().equals(minecraft.level.dimension())) {
            return;
        }
        Optional<UUID> colony = CurrentColony.id(minecraft.player);
        if (colony.isEmpty() || !colony.get().equals(packet.colony())) {
            return;
        }
        snapshot = packet.snapshot();
        lastReply = Util.getMillis();
    }

    public static void reset() {
        snapshot = null;
        lastRequest = 0L;
        lastReply = 0L;
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null || minecraft.getConnection() == null) {
            reset();
            return;
        }
        if (!FolkwaysClientConfig.streetCrowd()) {
            snapshot = null;
            return;
        }
        if (snapshot != null && !snapshot.dimension().equals(minecraft.level.dimension())) {
            snapshot = null;
        }
        Optional<UUID> colony = CurrentColony.id(minecraft.player);
        if (colony.isEmpty()) {
            snapshot = null;
            return;
        }
        if (snapshot != null && !snapshot.colony().equals(colony.get())) {
            snapshot = null;
        }
        long now = Util.getMillis();
        if (now - lastRequest >= REQUEST_INTERVAL_MS) {
            lastRequest = now;
            PacketDistributor.sendToServer(new RequestStreetCrowdPacket(colony.get(),
                minecraft.level.dimension()));
        }
    }

    static void render(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (ShadowPass.active() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS
                || !FolkwaysClientConfig.streetCrowd() || minecraft.level == null || snapshot == null
                || Util.getMillis() - lastReply > FRESH_MS) {
            return;
        }
        if (!snapshot.dimension().equals(minecraft.level.dimension()) || snapshot.maxWalkers() <= 0
                || snapshot.streets().isEmpty() || !(snapshot.renderDistance() > 0.0D)) {
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camera = event.getCamera().getPosition();
        double nowSeconds = (minecraft.level.getGameTime() + partial) / 20.0D;
        double renderDistance = snapshot.renderDistance();
        double renderDistanceSqr = renderDistance * renderDistance;
        var stack = event.getPoseStack();
        var buffers = minecraft.renderBuffers().bufferSource();
        stack.pushPose();
        stack.translate(-camera.x, -camera.y, -camera.z);
        VertexConsumer lines = buffers.getBuffer(LINES);
        int budget = snapshot.maxWalkers();
        for (Street street : snapshot.streets()) {
            if (budget <= 0) {
                break;
            }
            if (!street.resolvable() || street.policy() == StreetCrowdPolicy.NONE) {
                continue;
            }
            float shade = street.policy() == StreetCrowdPolicy.REDUCED ? 0.55F : 1.0F;
            for (int index = 0; index < street.segments().size() && budget > 0; index++) {
                Segment segment = street.segments().get(index);
                if (segment.target() <= 0) {
                    continue;
                }
                double length = segment.start().distanceTo(segment.end());
                if (length <= 1.0E-4D) {
                    continue;
                }
                Vec3 middle = segment.start().add(segment.end()).scale(0.5D);
                double distanceSqr = middle.distanceToSqr(camera);
                if (distanceSqr > renderDistanceSqr) {
                    continue;
                }
                int count = Math.min(segment.target(), budget);
                if (distanceSqr > renderDistanceSqr * 0.25D) {
                    count = Math.max(1, (count + 1) / 2);
                }
                count = Math.min(count, budget);
                for (int walker = 0; walker < count; walker++) {
                    long seed = seed(street.owner(), index, walker);
                    double phase = (seed >>> 11 & 0xFFFFL) / 65536.0D;
                    double along = nowSeconds * WALK_SPEED / length + phase;
                    double t = pingPong(along);
                    Vec3 at = segment.start().lerp(segment.end(), t);
                    double y = at.y + 0.05D;
                    LevelRenderer.renderLineBox(stack, lines,
                        new AABB(at.x - 0.15D, y, at.z - 0.15D, at.x + 0.15D, y + 1.4D, at.z + 0.15D),
                        0.95F * shade, 0.85F * shade, 0.5F * shade, 0.75F);
                    budget--;
                }
            }
        }
        buffers.endBatch(LINES);
        stack.popPose();
    }

    private static long seed(UUID owner, int segment, int walker) {
        long seed = owner.getMostSignificantBits() ^ Long.rotateLeft(owner.getLeastSignificantBits(), 32);
        seed ^= (segment + 1L) * 0x9E3779B97F4A7C15L;
        seed ^= (walker + 1L) * 0xBF58476D1CE4E5B9L;
        seed ^= seed >>> 29;
        return seed;
    }

    private static double pingPong(double along) {
        double cycle = along % 2.0D;
        if (cycle < 0.0D) {
            cycle += 2.0D;
        }
        return cycle <= 1.0D ? cycle : 2.0D - cycle;
    }

    private static final class Layers extends RenderType {
        static RenderType lines(String name, double width) {
            return create(name, DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 1536,
                CompositeState.builder()
                    .setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new LineStateShard(OptionalDouble.of(width)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));
        }

        private Layers(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling,
                boolean sorted, Runnable setup, Runnable clear) {
            super(name, format, mode, size, crumbling, sorted, setup, clear);
        }
    }
}
