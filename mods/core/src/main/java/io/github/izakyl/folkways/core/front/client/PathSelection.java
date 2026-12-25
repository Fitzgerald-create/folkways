package io.github.izakyl.folkways.core.front.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.izakyl.folkways.core.FolkwaysClientConfig;
import io.github.izakyl.folkways.core.front.api.PathGeometryView;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.core.front.api.ui.ModeOverlays;
import io.github.izakyl.folkways.core.front.api.ui.OverheadTools;
import io.github.izakyl.folkways.core.front.engine.item.HeldBook;
import io.github.izakyl.folkways.core.front.engine.net.CreatePathPacket;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class PathSelection {

    private static final int MAX_POINTS = CreatePathPacket.MAX_POINTS;

    private static final float[] SET = {0.95F, 0.95F, 0.95F};

    /** The same amber as a commissioned work's placard, so the draft reads as the footprint it will leave. */
    private static final float[] DRAFT = ColonyHighlightState.PLACARD_RGB;

    private static final float NEXT_FILL = 0.18F;

    private static final float NEXT_LINE = 0.55F;

    /** How far past the block behind it a post is still taken, squared: it stands on that block's face. */
    private static final double POST_SLACK = 0.25D;

    /** How near the aim must pass a stretch for Ctrl and a click to put a node on it. */
    private static final double SEGMENT_REACH = 3.0D;

    /** What the wheel with its modifiers does to a path node: nothing unmodified, so the wheel stays upstream's. */
    enum Wheel {
        NONE,
        RADIUS,
        ALONG,
        ACROSS,
        UP
    }

    private static final List<io.github.izakyl.folkways.core.front.engine.colony.ColonyPath> PATHS = new ArrayList<>();

    public static void overview(List<net.minecraft.nbt.CompoundTag> paths) {
        PATHS.clear();
        paths.forEach(tag -> io.github.izakyl.folkways.core.front.engine.colony.ColonyPath.load(
            io.github.izakyl.folkways.core.base.persist.Reader.of(tag)).ifPresent(PATHS::add));
    }

    private static final List<BlockPos> POINTS = new ArrayList<>();

    /** One corner radius per point, kept in step with POINTS; endpoints stay sharp. */
    private static final List<Double> RADII = new ArrayList<>();

    /** The point the wheel moves: the last one set down, until another is picked up. */
    private static int held = -1;

    private PathSelection() {
    }

    public record Drawn(List<BlockPos> points, List<Double> radii, BlockPos site) {

        public Drawn {
            points = List.copyOf(points);
            radii = RouteGeometry.normalizeRadii(points.size(), radii);
        }

        public Drawn(List<BlockPos> points, BlockPos site) {
            this(points, List.of(), site);
        }

        public PathGeometryView geometry() {
            return PathGeometryView.of(points, radii);
        }
    }

    static List<BlockPos> points() {
        return List.copyOf(POINTS);
    }

    static List<Double> radii() {
        return RouteGeometry.normalizeRadii(POINTS.size(), RADII);
    }

    public static Optional<Drawn> drawn() {
        return POINTS.size() < 2 ? Optional.empty() : Optional.of(new Drawn(POINTS, RADII, POINTS.get(held)));
    }

    public static void clear() {
        POINTS.clear();
        RADII.clear();
        held = -1;
    }

    public static boolean drafting() {
        return !POINTS.isEmpty();
    }

    public static void tick() {
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            clear();
            return;
        }
        Optional<HeldBook> book = HeldBook.bound(player);
        if (book.isEmpty() || BookTools.gesture() != Shape.Gesture.LINE) {
            clear();
        }
    }

    public static boolean handleLeftClick() {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || minecraft.level == null) {
            return false;
        }
        if (FolkwaysClientGameEvents.sneakDown(player)) {
            discard();
            return true;
        }
        if (FolkwaysClientGameEvents.modifierDown()) {
            Optional<Integer> point = aimedPoint(player);
            if (point.isPresent()) {
                held = point.get();
                Draft.say(Component.translatable("folkways.path.held", held + 1));
                return true;
            }
            Optional<Insertion> segment = aimedSegment(player, POINTS, -1);
            if (segment.isPresent()) {
                if (POINTS.size() >= MAX_POINTS) {
                    Draft.say(Component.translatable("folkways.path.full", MAX_POINTS));
                    return true;
                }
                int at = segment.get().at();
                POINTS.add(at, BlockPos.containing(segment.get().point().x, segment.get().point().y,
                    segment.get().point().z));
                RADII.add(at, RouteGeometry.NONE);
                held = at;
                BookTools.mark(player.level());
                Draft.say(Component.translatable("folkways.path.inserted", at + 1));
                return true;
            }
            return true;
        }
        Optional<BlockPos> aimed = Aim.cell(player);
        if (aimed.isEmpty()) {
            return true;
        }
        if (POINTS.size() >= MAX_POINTS) {
            Draft.say(Component.translatable("folkways.path.full", MAX_POINTS));
            return true;
        }
        POINTS.add(aimed.get());
        RADII.add(RouteGeometry.NONE);
        BookTools.mark(player.level());
        held = POINTS.size() - 1;
        Draft.say(Component.translatable("folkways.path.point", POINTS.size()));
        return true;
    }

    static void discard() {
        if (drafting()) {
            clear();
            Draft.say(Component.translatable("folkways.path.dropped"));
        }
    }

    /** Takes back the point set down last, and holds the one before it. */
    static void undo() {
        if (!POINTS.isEmpty()) {
            POINTS.removeLast();
            if (!RADII.isEmpty()) {
                RADII.removeLast();
            }
            held = POINTS.size() - 1;
            Draft.say(POINTS.isEmpty() ? Component.translatable("folkways.path.dropped")
                : Component.translatable("folkways.path.point", POINTS.size()));
        }
    }

    /** Whether a point already set down is under the aim, to be picked up with Ctrl and a click. */
    static boolean aimsPoint(Player player) {
        return aimedPoint(player).isPresent();
    }

    /** Whether a stretch between points is under the aim, to put a node on with Ctrl and a click. */
    static boolean aimsSegment(Player player) {
        return POINTS.size() >= 2 && aimedSegment(player, POINTS, -1).isPresent();
    }

    static Optional<Component> status() {
        if (POINTS.isEmpty()) {
            return Optional.empty();
        }
        Component base = Component.translatable("folkways.zoneconfig.drawn", POINTS.size());
        if (held < 0 || held >= POINTS.size()) {
            return Optional.of(base);
        }
        RouteGeometry.Restriction restriction = RouteGeometry.restriction(held, POINTS, RADII);
        Component detail = switch (restriction) {
            case ENDPOINT -> Component.translatable("folkways.path.status.endpoint", held + 1);
            case SEGMENT_LENGTH -> Component.translatable("folkways.path.status.limited", held + 1,
                RouteGeometry.formatRadius(RouteGeometry.effectiveRadius(held, POINTS, RADII)),
                RouteGeometry.formatRadius(RouteGeometry.limit(held, POINTS)));
            case NONE -> Component.translatable("folkways.path.status.radius", held + 1,
                RouteGeometry.formatRadius(RouteGeometry.effectiveRadius(held, POINTS, RADII)));
        };
        return Optional.of(Component.empty().append(base).append(" · ").append(detail));
    }

    /**
     * The wheel that moves the held node of a draft: Ctrl pushes it away or back, Ctrl+Shift moves it sideways,
     * and Ctrl+Alt raises or lowers it. A plain wheel, or one with only Shift, is not the draft's.
     */
    public static boolean handleScroll(double verticalDelta, boolean across, boolean up) {
        Player player = Minecraft.getInstance().player;
        if (player == null || verticalDelta == 0.0D || held < 0) {
            return false;
        }
        int step = verticalDelta > 0.0D ? Mth.ceil(verticalDelta) : Mth.floor(verticalDelta);
        boolean along = !across && !up;
        BlockPos moved = POINTS.get(held).relative(push(player, across, up),
            along ? FolkwaysClientConfig.away(step) : step);
        POINTS.set(held, moved);
        BookTools.mark(player.level());
        // The player is told where the point shows, not the cell a ship keeps it in.
        BlockPos shown = Placed.shown(player.level(), moved);
        Draft.say(Component.translatable("folkways.path.moved", held + 1, shown.getX(), shown.getY(), shown.getZ()));
        return true;
    }

    /** Alt and the wheel round the held node of a draft, a quarter block at a time. */
    public static boolean handleRadiusScroll(double verticalDelta) {
        Player player = Minecraft.getInstance().player;
        if (player == null || verticalDelta == 0.0D || held < 0 || held >= POINTS.size()) {
            return false;
        }
        return adjustRadius(POINTS, RADII, held, verticalDelta, player, true);
    }

    /** Ctrl+R sets the held node of a draft back to a sharp corner. */
    public static boolean handleRadiusReset() {
        Player player = Minecraft.getInstance().player;
        if (player == null || POINTS.isEmpty() || held < 0 || held >= POINTS.size()) {
            return false;
        }
        setRadius(RADII, held, RouteGeometry.NONE);
        BookTools.mark(player.level());
        Draft.say(Component.translatable("folkways.path.radius.reset", held + 1));
        return true;
    }

    /** Adjusts one node's radius by whole wheel notches, keeping it within its neighbours' room. */
    static boolean adjustRadius(List<BlockPos> points, List<Double> radii, int index, double verticalDelta,
            Player player, boolean mark) {
        if (verticalDelta == 0.0D || index < 0 || index >= points.size()) {
            return false;
        }
        int step = verticalDelta > 0.0D ? Mth.ceil(verticalDelta) : Mth.floor(verticalDelta);
        RouteGeometry.Restriction restriction = RouteGeometry.restriction(index, points, radii);
        if (restriction == RouteGeometry.Restriction.ENDPOINT) {
            if (mark) {
                BookTools.mark(player.level());
            }
            Draft.say(Component.translatable("folkways.path.radius.endpoint", index + 1));
            return true;
        }
        double current = RouteGeometry.radiusAt(radii, index);
        double wanted = RouteGeometry.clamp(current + step * RouteGeometry.STEP);
        double limit = RouteGeometry.limit(index, points);
        double effective = Math.min(wanted, limit);
        if (effective > 0.0D && effective < RouteGeometry.MIN_RADIUS) {
            effective = RouteGeometry.MIN_RADIUS;
        }
        setRadius(radii, index, effective);
        if (mark) {
            BookTools.mark(player.level());
        }
        if (wanted > limit + 1.0E-9D) {
            Draft.say(Component.translatable("folkways.path.radius.limited", index + 1,
                RouteGeometry.formatRadius(effective), RouteGeometry.formatRadius(limit)));
        } else {
            Draft.say(Component.translatable("folkways.path.radius", index + 1,
                RouteGeometry.formatRadius(effective)));
        }
        return true;
    }

    static void setRadius(List<Double> radii, int index, double value) {
        while (radii.size() <= index) {
            radii.add(RouteGeometry.NONE);
        }
        radii.set(index, value);
    }

    /** Which node wheel action a set of held modifiers asks for; plain and Shift-only wheels belong to upstream. */
    static Wheel wheelAction(boolean control, boolean alternate, boolean shift) {
        if (!control) {
            return alternate && !shift ? Wheel.RADIUS : Wheel.NONE;
        }
        if (alternate) {
            return Wheel.UP;
        }
        return shift ? Wheel.ACROSS : Wheel.ALONG;
    }

    /** Where a turn up of the wheel moves the node: away from the player, to their right with across, or up. */
    static Direction push(Player player, boolean across, boolean up) {
        if (up) {
            return Direction.UP;
        }
        Vec3 look = Aim.of(player).look();
        Direction ahead = look.horizontalDistanceSqr() < 1.0E-6D
            ? player.getDirection() : Direction.getNearest(look.x, 0.0D, look.z);
        return across ? ahead.getClockWise() : ahead;
    }

    /** The point of the draft whose post is under the crosshair, when it is not the one held already. */
    static Optional<Integer> aimedPoint(Player player) {
        return aimedPoint(player, POINTS, held);
    }

    static Optional<Integer> aimedPoint(Player player, List<BlockPos> points, int skip) {
        Aim aim = Aim.of(player);
        Level level = player.level();
        // A block hit on a ship lands in the cells the ship keeps, and is measured from the eye as that ship sees it.
        double reach = aim.block(player)
            .map(hit -> hit.getLocation().distanceToSqr(aim.in(level, hit.getBlockPos()).from()))
            .orElse(Aim.range() * Aim.range()) + POST_SLACK;
        Integer best = null;
        for (int index = 0; index < points.size(); index++) {
            Aim there = aim.in(level, points.get(index));
            Optional<Vec3> hit = post(level, points.get(index)).inflate(0.1D)
                .clip(there.from(), there.at(Aim.range()));
            if (index != skip && hit.isPresent() && hit.get().distanceToSqr(there.from()) < reach) {
                reach = hit.get().distanceToSqr(there.from());
                best = index;
            }
        }
        return Optional.ofNullable(best);
    }

    /** A place a node may be inserted on a draft, with the stretch it splits. */
    record Insertion(int at, Vec3 point) {
    }

    static Optional<Insertion> aimedSegment(Player player, List<BlockPos> points, int skip) {
        if (points.size() < 2) {
            return Optional.empty();
        }
        Aim aim = Aim.of(player);
        Vec3 from = aim.from();
        Vec3 to = aim.at(Aim.range());
        Insertion best = null;
        double reach = SEGMENT_REACH * SEGMENT_REACH;
        for (int at = 1; at < points.size(); at++) {
            Vec3 a = Vec3.atCenterOf(points.get(at - 1));
            Vec3 b = Vec3.atCenterOf(points.get(at));
            Closest closest = closest(from, to, a, b);
            if (closest.distanceSqr() < reach) {
                reach = closest.distanceSqr();
                best = new Insertion(at, closest.point());
            }
        }
        return Optional.ofNullable(best);
    }

    private record Closest(double distanceSqr, Vec3 point) {
    }

    /** The closest pair of points between two stretches, and the point on the second. */
    private static Closest closest(Vec3 from, Vec3 to, Vec3 a, Vec3 b) {
        Vec3 d1 = to.subtract(from);
        Vec3 d2 = b.subtract(a);
        Vec3 r = from.subtract(a);
        double a11 = d1.dot(d1);
        double e = d2.dot(d2);
        double f = d2.dot(r);
        if (e <= 1.0E-9D) {
            double t = a11 <= 1.0E-9D ? 0.0D : Math.max(0.0D, Math.min(1.0D, d1.dot(r) / a11));
            Vec3 p = from.add(d1.scale(t));
            return new Closest(p.distanceToSqr(a), a);
        }
        if (a11 <= 1.0E-9D) {
            Vec3 p = a.add(d2.scale(Math.max(0.0D, Math.min(1.0D, f / e))));
            return new Closest(from.distanceToSqr(p), p);
        }
        double c = d1.dot(r);
        double b2 = d1.dot(d2);
        double denom = a11 * e - b2 * b2;
        double s = denom > 1.0E-9D ? Math.max(0.0D, Math.min(1.0D, (b2 * f - c * e) / denom)) : 0.0D;
        double t = (b2 * s + f) / e;
        if (t < 0.0D) {
            t = 0.0D;
            s = Math.max(0.0D, Math.min(1.0D, -c / a11));
        } else if (t > 1.0D) {
            t = 1.0D;
            s = Math.max(0.0D, Math.min(1.0D, (b2 - c) / a11));
        }
        Vec3 first = from.add(d1.scale(s));
        Vec3 second = a.add(d2.scale(t));
        return new Closest(first.distanceToSqr(second), second);
    }

    private static AABB post(Level level, BlockPos point) {
        Vec3 foot = ColonyHighlightState.surface(level, point);
        return new AABB(foot.x - 0.3D, foot.y, foot.z - 0.3D, foot.x + 0.3D, foot.y + 0.6D, foot.z + 0.3D);
    }

    static Optional<java.util.UUID> aimedPath(Minecraft minecraft) {
        Optional<BlockHitResult> hit = Aim.of(minecraft.player).block(minecraft.player);
        if (hit.isEmpty() || !Layer.PATHS.shown()) {
            return Optional.empty();
        }
        Vec3 target = hit.get().getLocation();
        for (var path : PATHS) {
            List<Vec3> line = path.geometry().centreline();
            for (int at = 1; at < line.size(); at++) {
                Vec3 a = line.get(at - 1);
                Vec3 b = line.get(at);
                Vec3 delta = b.subtract(a);
                double t = delta.lengthSqr() == 0 ? 0 : Mth.clamp(
                    target.subtract(a).dot(delta) / delta.lengthSqr(), 0, 1);
                if (a.add(delta.scale(t)).distanceToSqr(target) < 1.5) {
                    return Optional.of(path.id());
                }
            }
        }
        return Optional.empty();
    }

    static List<BlockPos> cellsOf(List<Vec3> line) {
        List<BlockPos> cells = new ArrayList<>(line.size());
        for (Vec3 point : line) {
            cells.add(BlockPos.containing(point.x, point.y, point.z));
        }
        return cells;
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // Without the book the draft is already cleared away; what is left is the colony's own paths, if shown.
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
        // The draft is laid out as the road it would become: an amber ribbon on the ground through the points set
        // down so far, running on, fainter, to the block the player is aiming at. Points are kept where the level
        // stores them, and each piece is drawn where it shows: on a ship, with the ship.
        Optional<BlockPos> next = POINTS.isEmpty() || POINTS.size() >= MAX_POINTS ? Optional.empty() : aimed(minecraft);
        VertexConsumer fills = ModeOverlays.vertices(
            buffers.getBuffer(RenderType.debugFilledBox()), OverheadTools.BUILD);
        PathRibbon ribbon = new PathRibbon(level, poseStack, fills, DRAFT, partialTick, cell -> true);
        List<Double> radii = normalized(RADII, POINTS.size());
        boolean rounded = RouteGeometry.any(radii) && POINTS.size() >= 3;
        List<BlockPos> laid = rounded ? cellsOf(RouteGeometry.sample(POINTS, radii)) : List.of();
        ribbon.draw(rounded ? laid : POINTS, ColonyHighlightState.RIBBON_FILL);
        Set<BlockPos> draft = new java.util.HashSet<>(laid);
        next.ifPresent(aim -> {
            if (!rounded) {
                ribbon.draw(List.of(POINTS.getLast(), aim), NEXT_FILL);
                return;
            }
            List<BlockPos> preview = new ArrayList<>(POINTS);
            preview.add(aim);
            List<Double> previewRadii = new ArrayList<>(radii);
            previewRadii.add(RouteGeometry.NONE);
            for (BlockPos cell : cellsOf(RouteGeometry.sample(preview, previewRadii))) {
                if (!draft.contains(cell)) {
                    ribbon.draw(List.of(cell), NEXT_FILL);
                }
            }
        });
        buffers.endBatch(RenderType.debugFilledBox());

        VertexConsumer lines = ModeOverlays.vertices(
            buffers.getBuffer(RenderType.lines()), OverheadTools.BUILD);
        for (var path : Layer.PATHS.shown() ? PATHS : List.<io.github.izakyl.folkways.core.front.engine.colony.ColonyPath>of()) {
            List<BlockPos> cells = cellsOf(path.geometry().centreline());
            for (int at = 1; at < cells.size(); at++) {
                BlockPos from = cells.get(at - 1);
                BlockPos to = cells.get(at);
                if (Placed.at(level, from, partialTick).centre().distanceToSqr(camera) < 4096
                        || Placed.at(level, to, partialTick).centre().distanceToSqr(camera) < 4096) {
                    stretch(level, poseStack, lines, from, to, SET, 1.0F, partialTick);
                }
            }
        }
        // Each point set down stands as a short post on the ribbon, so it reads apart from the cursor's own outline.
        // The held one stands out in the colour of what is already set.
        for (int index = 0; index < POINTS.size(); index++) {
            float[] rgb = index == held ? SET : DRAFT;
            BlockPos point = POINTS.get(index);
            Placed.drawAt(level, poseStack, point, partialTick, () ->
                LevelRenderer.renderLineBox(poseStack, lines, post(level, point), rgb[0], rgb[1], rgb[2], 1.0F));
        }
        List<BlockPos> draftCells = cellsOf(RouteGeometry.sample(POINTS, normalized(RADII, POINTS.size())));
        for (int at = 1; at < draftCells.size(); at++) {
            stretch(level, poseStack, lines, draftCells.get(at - 1), draftCells.get(at), DRAFT, 1.0F, partialTick);
        }
        next.ifPresent(aim -> stretch(level, poseStack, lines, POINTS.getLast(), aim, DRAFT, NEXT_LINE, partialTick));
        poseStack.popPose();
        buffers.endBatch(RenderType.lines());
    }

    static List<Double> normalized(List<Double> radii, int size) {
        return RouteGeometry.normalizeRadii(size, radii);
    }

    // The line between two points over their ribbon, where it shows; none between a ship and what is off it.
    static void stretch(Level level, PoseStack poseStack, VertexConsumer lines, BlockPos from, BlockPos to,
            float[] rgb, float alpha, float partialTick) {
        if (Placed.together(level, from, to)) {
            Placed.drawAt(level, poseStack, from, partialTick, () -> segment(poseStack, lines,
                ColonyHighlightState.surface(level, from), ColonyHighlightState.surface(level, to), rgb, alpha));
        }
    }

    private static Optional<BlockPos> aimed(Minecraft minecraft) {
        return Aim.cell(minecraft.player);
    }

    static List<io.github.izakyl.folkways.core.front.engine.colony.ColonyPath> paths() {
        return List.copyOf(PATHS);
    }

    /** Read-only geometry overlay for the author debug view: sampled centrelines and their control nodes. */
    static void renderGeometryDebug(PoseStack poseStack, VertexConsumer lines) {
        if (PATHS.isEmpty()) {
            return;
        }
        float[] lineRgb = {0.35F, 0.95F, 0.95F};
        float[] nodeRgb = {1.0F, 0.62F, 0.2F};
        for (var path : PATHS) {
            List<Vec3> centre = path.geometry().centreline();
            for (int at = 1; at < centre.size(); at++) {
                Vec3 a = centre.get(at - 1).add(0.0D, 0.15D, 0.0D);
                Vec3 b = centre.get(at).add(0.0D, 0.15D, 0.0D);
                segment(poseStack, lines, a, b, lineRgb, 0.9F);
            }
            for (BlockPos point : path.points()) {
                double x = point.getX() + 0.5D;
                double y = point.getY() + 0.15D;
                double z = point.getZ() + 0.5D;
                LevelRenderer.renderLineBox(poseStack, lines,
                    new AABB(x - 0.15D, y - 0.15D, z - 0.15D, x + 0.15D, y + 0.15D, z + 0.15D),
                    nodeRgb[0], nodeRgb[1], nodeRgb[2], 0.95F);
            }
        }
    }

    static void segment(PoseStack poseStack, VertexConsumer lines, Vec3 from, Vec3 to, float[] rgb, float alpha) {
        float dx = (float) (to.x - from.x);
        float dy = (float) (to.y - from.y);
        float dz = (float) (to.z - from.z);
        float length = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        if (length == 0.0F) {
            return;
        }
        PoseStack.Pose pose = poseStack.last();
        lines.addVertex(pose, (float) from.x, (float) from.y, (float) from.z)
            .setColor(rgb[0], rgb[1], rgb[2], alpha)
            .setNormal(pose, dx / length, dy / length, dz / length);
        lines.addVertex(pose, (float) to.x, (float) to.y, (float) to.z)
            .setColor(rgb[0], rgb[1], rgb[2], alpha)
            .setNormal(pose, dx / length, dy / length, dz / length);
    }
}
