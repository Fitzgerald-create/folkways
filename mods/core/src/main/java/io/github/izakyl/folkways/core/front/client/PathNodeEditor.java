package io.github.izakyl.folkways.core.front.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.izakyl.folkways.core.FolkwaysClientConfig;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.front.api.ui.ModeOverlays;
import io.github.izakyl.folkways.core.front.api.ui.OverheadTools;
import io.github.izakyl.folkways.core.front.engine.net.CreatePathPacket;
import io.github.izakyl.folkways.core.front.engine.net.EditPathPacket;
import io.github.izakyl.folkways.core.front.engine.net.UpdatePathGeometryPacket;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The node editor of a saved path: pick a node, round it with Alt and the wheel, move it with Ctrl and the wheel
 * (with Shift sideways, with Alt up or down), insert a node with Ctrl and a click on a stretch, remove one with
 * Backspace or Delete, reset every corner with Ctrl+R, and hand the whole edit back with Enter. Escape discards
 * it. The keys upstream uses without a modifier stay its own: a plain wheel, R and the right button are not taken
 * while the editor is open. Nothing is sent until the edit is confirmed.
 */
public final class PathNodeEditor {

    private static final float[] NODE = ColonyHighlightState.PLACARD_RGB;
    private static final float[] SELECTED = {0.95F, 0.95F, 0.95F};

    private static boolean active;
    private static UUID colonyId;
    private static UUID pathId;
    private static final List<BlockPos> POINTS = new ArrayList<>();
    private static final List<Double> RADII = new ArrayList<>();
    private static int selected = -1;
    /** Lets one upstream check of the open screen see the editor as closed, so that key or click goes upstream. */
    private static boolean letThrough;

    private PathNodeEditor() {
    }

    public static boolean active() {
        if (active && letThrough) {
            letThrough = false;
            return false;
        }
        return active;
    }

    /** Lets the next check see the editor as closed once; used to hand a key or click back to its upstream action. */
    static void letThroughOnce() {
        letThrough = true;
    }

    static void clearLetThrough() {
        letThrough = false;
    }

    /** Clears a hand-back not consumed during its input event before the next frame draws. */
    static void tick() {
        letThrough = false;
    }

    public static void begin(EditPathPacket packet) {
        active = true;
        colonyId = packet.colonyId();
        pathId = packet.pathId();
        POINTS.clear();
        POINTS.addAll(packet.points());
        RADII.clear();
        RADII.addAll(RouteGeometry.normalizeRadii(POINTS.size(), packet.radii()));
        selected = -1;
        Draft.say(Component.translatable("folkways.path.edit.opened", POINTS.size()));
    }

    public static void reset() {
        active = false;
        colonyId = null;
        pathId = null;
        POINTS.clear();
        RADII.clear();
        selected = -1;
    }

    public static void cancel() {
        if (!active) {
            return;
        }
        reset();
        Draft.say(Component.translatable("folkways.path.edit.cancelled"));
    }

    public static void confirm() {
        if (!active) {
            return;
        }
        PacketDistributor.sendToServer(new UpdatePathGeometryPacket(colonyId, pathId, POINTS, RADII));
        reset();
        Draft.say(Component.translatable("folkways.path.edit.confirmed"));
    }

    public static Optional<Component> status() {
        if (!active) {
            return Optional.empty();
        }
        if (selected < 0 || selected >= POINTS.size()) {
            return Optional.of(Component.translatable("folkways.path.edit.hint", POINTS.size()));
        }
        RouteGeometry.Restriction restriction = RouteGeometry.restriction(selected, POINTS, RADII);
        Component detail = switch (restriction) {
            case ENDPOINT -> Component.translatable("folkways.path.status.endpoint", selected + 1);
            case SEGMENT_LENGTH -> Component.translatable("folkways.path.status.limited", selected + 1,
                RouteGeometry.formatRadius(RouteGeometry.effectiveRadius(selected, POINTS, RADII)),
                RouteGeometry.formatRadius(RouteGeometry.limit(selected, POINTS)));
            case NONE -> Component.translatable("folkways.path.status.radius", selected + 1,
                RouteGeometry.formatRadius(RouteGeometry.effectiveRadius(selected, POINTS, RADII)));
        };
        return Optional.of(Component.empty()
            .append(Component.translatable("folkways.path.edit.selected", POINTS.size()))
            .append(" · ")
            .append(detail));
    }

    public static boolean click(Minecraft minecraft) {
        if (!active || minecraft.player == null) {
            return false;
        }
        Player player = minecraft.player;
        Optional<Integer> point = PathSelection.aimedPoint(player, POINTS, -1);
        if (point.isPresent()) {
            selected = point.get();
            Draft.say(Component.translatable("folkways.path.edit.picked", selected + 1));
            return true;
        }
        if (FolkwaysClientGameEvents.modifierDown()) {
            Optional<PathSelection.Insertion> segment = PathSelection.aimedSegment(player, POINTS, -1);
            if (segment.isPresent()) {
                if (POINTS.size() >= CreatePathPacket.MAX_POINTS) {
                    Draft.say(Component.translatable("folkways.path.full", CreatePathPacket.MAX_POINTS));
                    return true;
                }
                int at = segment.get().at();
                Vec3 near = segment.get().point();
                POINTS.add(at, BlockPos.containing(near.x, near.y, near.z));
                RADII.add(at, RouteGeometry.NONE);
                selected = at;
                Draft.say(Component.translatable("folkways.path.inserted", at + 1));
            }
        }
        return true;
    }

    public static boolean scroll(double verticalDelta) {
        if (!active || verticalDelta == 0.0D) {
            return false;
        }
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        PathSelection.Wheel action = PathSelection.wheelAction(
            FolkwaysClientGameEvents.controlDown(),
            FolkwaysClientGameEvents.altDown(),
            FolkwaysClientGameEvents.shiftDown());
        if (action == PathSelection.Wheel.NONE) {
            return false;
        }
        if (selected < 0 || selected >= POINTS.size()) {
            Draft.say(Component.translatable("folkways.path.edit.pick.first"));
            return true;
        }
        if (action == PathSelection.Wheel.RADIUS) {
            return PathSelection.adjustRadius(POINTS, RADII, selected, verticalDelta, player, false);
        }
        int step = verticalDelta > 0.0D ? Mth.ceil(verticalDelta) : Mth.floor(verticalDelta);
        boolean across = action == PathSelection.Wheel.ACROSS;
        boolean up = action == PathSelection.Wheel.UP;
        Direction direction = PathSelection.push(player, across, up);
        BlockPos moved = POINTS.get(selected).relative(direction,
            across || up ? step : FolkwaysClientConfig.away(step));
        POINTS.set(selected, moved);
        BlockPos shown = Placed.shown(player.level(), moved);
        Draft.say(Component.translatable("folkways.path.moved", selected + 1, shown.getX(), shown.getY(),
            shown.getZ()));
        return true;
    }

    public static boolean deleteSelected() {
        if (!active) {
            return false;
        }
        if (selected < 0 || selected >= POINTS.size()) {
            Draft.say(Component.translatable("folkways.path.edit.pick.first"));
            return true;
        }
        if (POINTS.size() <= 2) {
            Draft.say(Component.translatable("folkways.path.edit.least"));
            return true;
        }
        POINTS.remove(selected);
        if (RADII.size() > selected) {
            RADII.remove(selected);
        }
        selected = Math.min(selected, POINTS.size() - 1);
        Draft.say(Component.translatable("folkways.path.edit.deleted", POINTS.size()));
        return true;
    }

    public static boolean resetRadii() {
        if (!active) {
            return false;
        }
        for (int at = 0; at < RADII.size(); at++) {
            RADII.set(at, RouteGeometry.NONE);
        }
        Draft.say(Component.translatable("folkways.path.edit.reset"));
        return true;
    }

    public static void render(RenderLevelStageEvent event) {
        if (!active || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null
                || ColonyHighlightState.shownColonyId(minecraft.player) == null) {
            return;
        }
        Level level = minecraft.level;
        Vec3 camera = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        List<Double> radii = RouteGeometry.normalizeRadii(POINTS.size(), RADII);
        VertexConsumer fills = ModeOverlays.vertices(
            buffers.getBuffer(RenderType.debugFilledBox()), OverheadTools.BUILD);
        new PathRibbon(level, poseStack, fills, NODE, partialTick, cell -> true)
            .draw(PathSelection.cellsOf(RouteGeometry.sample(POINTS, radii)), ColonyHighlightState.RIBBON_FILL);
        buffers.endBatch(RenderType.debugFilledBox());
        VertexConsumer lines = ModeOverlays.vertices(buffers.getBuffer(RenderType.lines()), OverheadTools.BUILD);
        List<BlockPos> sampled = PathSelection.cellsOf(RouteGeometry.sample(POINTS, radii));
        for (int at = 1; at < sampled.size(); at++) {
            PathSelection.stretch(level, poseStack, lines, sampled.get(at - 1), sampled.get(at), NODE, 1.0F,
                partialTick);
        }
        for (int index = 0; index < POINTS.size(); index++) {
            boolean chosen = index == selected;
            float[] rgb = chosen ? SELECTED : NODE;
            BlockPos point = POINTS.get(index);
            Placed.drawAt(level, poseStack, point, partialTick, () -> {
                Vec3 foot = ColonyHighlightState.surface(level, point);
                double grow = chosen ? 0.42D : 0.3D;
                LevelRenderer.renderLineBox(poseStack, lines,
                    new AABB(foot.x - grow, foot.y, foot.z - grow, foot.x + grow, foot.y + 0.7D, foot.z + grow),
                    rgb[0], rgb[1], rgb[2], 1.0F);
            });
        }
        poseStack.popPose();
        buffers.endBatch(RenderType.lines());
    }
}
