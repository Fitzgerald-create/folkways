package io.github.izakyl.folkways.core.build.district.client;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.draft.client.KnobValues;
import io.github.izakyl.folkways.core.front.api.Category;
import io.github.izakyl.folkways.core.front.api.ui.Cue;
import io.github.izakyl.folkways.core.front.api.ui.OverheadTools;
import io.github.izakyl.folkways.core.front.client.Overhead;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * The district tool of the view from above, whose buttons are an action tree: a build task picked from the colony
 * book's five groups, a mark, or a public tool such as clearing the ground. Under a build task a kind is picked among
 * the leaves of the open group and configured in its settings window; then a drag paints its cells with a brush whose
 * shape (a round dab by default, or a filled rectangle dragged corner to corner) and size Ctrl and the wheel change,
 * and in erase mode (the Erase button, or X) a drag erases them with the same shape, or, for a right of way, clicks
 * set down the corners of a line of the width chosen. Shift is left to the view of above, which takes the camera
 * down with it. A stroke started on
 * a district of the same kind carries on that district; anywhere else it begins a new one. Base painting stops at
 * other base districts unless set to take their ground; rights of way always cut them. While it is drawn the server
 * is asked what it would plan, and once let go it is painted; what is already built on the way is told to be confirmed first. In
 * creative, what is painted may be finished at once rather than filed as work. A mark draws no order: it marks road,
 * as a freehand stroke or as a route set point by point, or marks a subarea inside a district. Ctrl and a click picks
 * a district to show its card.
 */
final class DistrictTool implements OverheadTools.Handler {

    static final ResourceLocation ID = io.github.izakyl.folkways.core.build.district.DistrictContent.TOOL;
    static final String KEY = "folkways.district.tool.";
    /** The widest brush and line; both grow by a cell each side a notch of the wheel. */
    static final int MOST_BRUSH = 31;
    static final int MOST_WIDTH = 15;
    /** The most cells one stroke may lay, so that what it sends stays small. */
    private static final int MOST_CELLS = 16_384;
    private static final int MOST_POINTS = 64;
    private static final int PREVIEW_TICKS = 5;
    private static final long REFUSAL_MS = 6000;

    static final DistrictTool TOOL = new DistrictTool();

    /** A stroke being dragged: the district it paints or erases, and the cells laid so far. */
    private static final class Stroke {
        final UUID id;
        final DistrictData.Kind kind;
        final boolean erase;
        final boolean continued;
        final int button;
        final boolean rectangular;
        final SurfaceCell anchor;
        final Set<SurfaceCell> cells = new LinkedHashSet<>();
        SurfaceCell last;

        Stroke(UUID id, DistrictData.Kind kind, boolean erase, boolean continued, int button, SurfaceCell first,
                boolean rectangular) {
            this.id = id;
            this.kind = kind;
            this.erase = erase;
            this.continued = continued;
            this.button = button;
            this.rectangular = rectangular;
            this.anchor = first;
            this.last = first;
        }

        /**
         * The brush laid at a cell. A groundwork keeps only the floor of what it covers, as the server does, so the
         * sides of the trees and steps it is painted over count for nothing against the most a stroke may lay. A
         * rectangular brush replaces the dab with the filled rectangle from the anchor to that cell.
         */
        void lay(SurfaceCell at, int size) {
            if (rectangular) {
                Set<SurfaceCell> dab = new LinkedHashSet<>();
                Cells.surfaceRect(dab, anchor, at);
                cells.clear();
                if (kind.layer() == DistrictData.Layer.GROUNDWORK) {
                    dab.stream().filter(SurfaceCell::floor).forEach(cells::add);
                } else {
                    cells.addAll(dab);
                }
                return;
            }
            if (kind.layer() != DistrictData.Layer.GROUNDWORK) {
                Cells.surfaceBrush(cells, at, size);
                return;
            }
            Set<SurfaceCell> dab = new LinkedHashSet<>();
            Cells.surfaceBrush(dab, at, size);
            dab.stream().filter(SurfaceCell::floor).forEach(cells::add);
        }
    }

    /** Manual subareas being dragged inside one district: its cells and the subarea id continued, if any. */
    private static final class Mark {
        final UUID district;
        final boolean erase;
        final String subarea;
        final int button;
        final boolean rectangular;
        final SurfaceCell anchor;
        final Set<SurfaceCell> cells = new LinkedHashSet<>();
        SurfaceCell last;
        /** Grows each time the stroke is laid again, so an answer about an older stroke is dropped. */
        int version;

        Mark(UUID district, boolean erase, String subarea, int button, SurfaceCell first, boolean rectangular) {
            this.district = district;
            this.erase = erase;
            this.subarea = subarea;
            this.button = button;
            this.rectangular = rectangular;
            this.anchor = first;
            this.last = first;
        }

        void lay(SurfaceCell at, int size) {
            Set<SurfaceCell> dab = new LinkedHashSet<>();
            if (rectangular) {
                Cells.surfaceRect(dab, anchor, at);
                cells.clear();
            } else {
                Cells.surfaceBrush(dab, at, size);
            }
            dab.stream().filter(SurfaceCell::floor).forEach(cells::add);
            version++;
        }
    }

    /** Manual road marks being dragged anywhere on the ground: its cells, whether it erases and the button held. */
    private static final class RoadMark {
        final boolean erase;
        final int button;
        final boolean rectangular;
        final SurfaceCell anchor;
        final Set<SurfaceCell> cells = new LinkedHashSet<>();
        SurfaceCell last;

        RoadMark(boolean erase, int button, SurfaceCell first, boolean rectangular) {
            this.erase = erase;
            this.button = button;
            this.rectangular = rectangular;
            this.anchor = first;
            this.last = first;
        }

        void lay(SurfaceCell at, int size) {
            Set<SurfaceCell> dab = new LinkedHashSet<>();
            if (rectangular) {
                Cells.surfaceRect(dab, anchor, at);
                cells.clear();
            } else {
                Cells.surfaceBrush(dab, at, size);
            }
            dab.stream().filter(SurfaceCell::floor).forEach(cells::add);
        }
    }

    /** A line being set down for a right of way. */
    private static final class Line {
        final UUID id;
        final DistrictData.Kind kind;
        final boolean erase;
        final boolean continued;
        final List<SurfaceCell> points = new ArrayList<>();

        Line(UUID id, DistrictData.Kind kind, boolean erase, boolean continued) {
            this.id = id;
            this.kind = kind;
            this.erase = erase;
            this.continued = continued;
        }
    }

    /** What the server would plan for what is being drawn, and the cells in the way. */
    record Preview(int revision, List<DistrictData.Plan> plans, Set<Long> conflicts, String reason) {
    }

    private ResourceLocation chosen;
    private final Map<ResourceLocation, KnobValues> knobs = new HashMap<>();
    private int brush = 3;
    private int width = 3;
    private DistrictActions.Shape shape = DistrictActions.Shape.ROUND;
    private boolean erasing;
    /**
     * The action tree: what kind of action is open, the group a build task is picked from, which mark is drawn and
     * how a road mark is laid down.
     */
    private DistrictActions.Root root = DistrictActions.Root.BUILD;
    private Category group = DistrictActions.groups().getFirst();
    private DistrictActions.Mark action = DistrictActions.Mark.ROADS;
    private DistrictActions.Input input = DistrictActions.Input.FREEHAND;
    /** Whether the brush paints or erases manual subarea marks inside a district instead of district cells. */
    private boolean marking;
    /** Whether the brush paints or erases manual road marks anywhere on the ground instead of district cells. */
    private boolean roadMarking;
    /** Whether road marking places route points that become one road line instead of painting a freehand stroke. */
    private boolean routeDrawing;
    /** The points of the road route being drawn, in order. */
    private final List<SurfaceCell> route = new ArrayList<>();
    private int routeRevision = -1;
    private Set<SurfaceCell> routeDrawn = Set.of();
    private boolean autoDamageControl = true;
    /** Whether what is painted takes the ground of the districts already there, rather than stopping at them. */
    private boolean overriding;
    /** In creative, whether what is painted is finished at once rather than filed as work. */
    private boolean completing = true;
    /** A paint waiting on what it would cover: the cells, and what to do once it is confirmed or let go. */
    private Pending pending;

    private record Pending(Set<Long> conflicts, Runnable confirmed, Runnable cancelled) {
    }

    private Stroke stroke;
    private Mark mark;
    private RoadMark roadMark;
    private Line line;
    private int lineDrawnRevision = -1;
    private Set<SurfaceCell> lineDrawn = Set.of();
    /** Whether a paint has been sent and not yet answered. */
    private boolean sending;
    private int revision;
    private int asked = -1;
    private boolean previewing;
    private int previewIn;
    private Preview preview;
    /** The columns a subarea mark leaves out because another subarea holds them, as the server last answered. */
    private Set<Long> markAvoided;
    /** Why the subarea mark being dragged would not land at all, as its preview last answered; null when it lands. */
    private String markRefused;
    private Optional<SurfaceCell> hovered = Optional.empty();
    /** The columns whose readiness is shown now: about the brush, under the stroke and of the district picked. */
    private Set<Long> inspected = Set.of();
    private Set<Long> brushColumns = Set.of();
    private UUID selected;
    private Component refusal;
    private long refusedAt;
    private Component notice;
    private long noticedAt;

    private DistrictTool() {
    }

    // --------------------------------------------------------------------------------------------- what is chosen

    Optional<DistrictData.Kind> kind() {
        List<DistrictData.Kind> offered = DistrictActions.leaves(ClientDistricts.kinds(), root, group);
        Optional<DistrictData.Kind> found = offered.stream().filter(kind -> kind.id().equals(chosen)).findFirst();
        if (found.isEmpty() && !offered.isEmpty()) {
            // The first leaf of what is open to begin with, as the server lists them.
            DistrictData.Kind first = offered.getFirst();
            chosen = first.id();
            return Optional.of(first);
        }
        return found;
    }

    void choose(ResourceLocation kind) {
        if (!kind.equals(chosen)) {
            DistrictWindow.WINDOW.closeAllPopups();
            chosen = kind;
            dropDrawing();
        }
    }

    KnobValues knobs(DistrictData.Kind kind) {
        return knobs.computeIfAbsent(kind.id(), ignored -> KnobValues.of(kind.knobs()));
    }

    int brush() {
        return brush;
    }

    void brush(int size) {
        brush = Math.max(1, Math.min(MOST_BRUSH, size));
    }

    DistrictActions.Shape shape() {
        return shape;
    }

    boolean rectangular() {
        return shape == DistrictActions.Shape.RECTANGLE;
    }

    void shape(DistrictActions.Shape next) {
        if (shape != next) {
            shape = next;
            dropDrawing();
            revision++;
        }
    }

    int width() {
        return width;
    }

    void width(int size) {
        width = Math.max(1, Math.min(MOST_WIDTH, size));
        if (line != null) {
            revision++;
        }
    }

    boolean autoDamageControl() {
        return autoDamageControl;
    }

    void toggleDamageControl() {
        autoDamageControl = !autoDamageControl;
    }

    boolean overriding() {
        return overriding;
    }

    void toggleOverriding() {
        overriding = !overriding;
        revision++;
    }

    boolean completing() {
        return completing;
    }

    void toggleCompleting() {
        completing = !completing;
    }

    static boolean creative() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.isCreative();
    }

    boolean erasing() {
        return erasing;
    }

    boolean marking() {
        return marking;
    }

    boolean roadMarking() {
        return roadMarking;
    }

    boolean routeDrawing() {
        return routeDrawing;
    }

    /** What the open action draws, for the three ways the tool paints that are not a district. */
    private void sync() {
        marking = root == DistrictActions.Root.MARK && action == DistrictActions.Mark.SUBAREAS;
        roadMarking = root == DistrictActions.Root.MARK && action == DistrictActions.Mark.ROADS;
        routeDrawing = roadMarking && input == DistrictActions.Input.ROUTE;
    }

    /** Opens a kind of action: a build task, a mark, or a public tool. */
    void root(DistrictActions.Root next) {
        if (root != next) {
            root = next;
            DistrictWindow.WINDOW.closeAllPopups();
            sync();
            dropDrawing();
        }
    }

    /** Opens a group of the build tree, with the leaves the server lists in it. */
    void group(Category next) {
        if (!group.equals(next)) {
            group = next;
            DistrictWindow.WINDOW.closeAllPopups();
            dropDrawing();
        }
    }

    /** Opens one of the two marks: road, or a subarea inside a district. */
    void action(DistrictActions.Mark next) {
        if (action != next) {
            action = next;
            sync();
            dropDrawing();
        }
    }

    /** Opens how a road mark is laid down: a freehand stroke, or a route set point by point. */
    void input(DistrictActions.Input next) {
        if (input != next) {
            input = next;
            sync();
            dropDrawing();
        }
    }

    void erasing(boolean erase) {
        erasing = erase;
    }

    Optional<UUID> selected() {
        return Optional.ofNullable(selected);
    }

    void select(UUID district) {
        selected = district;
    }

    Optional<Component> refusal() {
        return refusal != null && net.minecraft.Util.getMillis() - refusedAt < REFUSAL_MS
            ? Optional.of(refusal) : Optional.empty();
    }

    void refuse(String reason) {
        refusal = reason(reason);
        refusedAt = net.minecraft.Util.getMillis();
    }

    /**
     * Tells the player something that went as asked and is still worth saying, such as a state written without the
     * order its structure asks for; it stands for as long as a refusal does.
     */
    void notice(Component message) {
        notice = message;
        noticedAt = net.minecraft.Util.getMillis();
    }

    Optional<Component> notice() {
        return notice != null && net.minecraft.Util.getMillis() - noticedAt < REFUSAL_MS
            ? Optional.of(notice) : Optional.empty();
    }

    static Component reason(String reason) {
        return Component.translatableWithFallback("folkways.district.reason." + reason, reason.replace('_', ' '));
    }

    // ----------------------------------------------------------------------------------------- what is drawn now

    /** The cells being drawn, as the stroke or the line lays them. */
    Set<SurfaceCell> drawn() {
        if (roadMarking && routeDrawing && !route.isEmpty()) {
            if (routeRevision != revision) {
                routeDrawn = Cells.surfaceLine(route, width);
                routeRevision = revision;
            }
            return routeDrawn;
        }
        if (roadMark != null) {
            return roadMark.cells;
        }
        if (mark != null) {
            if (mark.erase || markAvoided == null || markAvoided.isEmpty()) {
                return mark.cells;
            }
            // Cells another subarea holds are left out of the stroke, so the drawn shape is what would land.
            Set<SurfaceCell> lands = new LinkedHashSet<>();
            for (SurfaceCell cell : mark.cells) {
                if (!markAvoided.contains(Cells.of(cell.x(), cell.z()))) {
                    lands.add(cell);
                }
            }
            return lands;
        }
        if (stroke != null) {
            return stroke.cells;
        }
        if (line != null) {
            if (lineDrawnRevision != revision) {
                lineDrawn = Cells.surfaceLine(line.points, width);
                lineDrawnRevision = revision;
            }
            return lineDrawn;
        }
        return Set.of();
    }

    boolean drawingErase() {
        return roadMarking && routeDrawing && !route.isEmpty() ? erasing
            : roadMark != null ? roadMark.erase
            : mark != null ? mark.erase : stroke != null ? stroke.erase : line != null && line.erase;
    }

    List<SurfaceCell> points() {
        if (roadMarking && routeDrawing) {
            return List.copyOf(route);
        }
        return line == null ? List.of() : List.copyOf(line.points);
    }

    Optional<SurfaceCell> hovered() {
        return hovered;
    }

    Set<Long> inspected() {
        return inspected;
    }

    Set<Long> brushColumns() {
        return brushColumns;
    }

    boolean warnsGround() {
        return !marking && !roadMarking && kind().map(kind -> kind.layer() == DistrictData.Layer.BASE && kind.hasLots()).orElse(false)
            && !erasing && !drawingErase();
    }

    /** How far round the brush the ground is read, so the player sees what lies ahead of the stroke. */
    private static final int LOOK_AROUND = 6;

    /**
     * The ground worth telling ready or not: what is painted on lies under a base district or groundwork, and only
     * such kinds build on the floor. About the brush, along the stroke, and over the district picked.
     */
    private Set<Long> inspecting() {
        if (roadMarking) {
            return Set.of();
        }
        Optional<DistrictData.Kind> kind = kind();
        if (root != DistrictActions.Root.MARK
            && (kind.isEmpty() || kind.get().layer() == DistrictData.Layer.RIGHT_OF_WAY)) {
            return Set.of();
        }
        Set<Long> cells = new java.util.LinkedHashSet<>(brushColumns);
        hovered.ifPresent(cell -> Cells.brush(cells, cell.x(), cell.z(), brush + 2 * LOOK_AROUND));
        if (stroke != null) {
            stroke.cells.forEach(cell -> cells.add(Cells.of(cell.x(), cell.z())));
        }
        Optional.ofNullable(selected).flatMap(ClientDistricts::district).ifPresent(plan ->
            plan.cells().stream().limit(4096).forEach(cells::add));
        return cells;
    }

    /** What the server would plan for what is drawn, while it is still what was asked about. */
    Optional<Preview> preview() {
        return Optional.ofNullable(preview).filter(seen -> stroke != null || line != null || sending);
    }

    /** The districts the preview stands in for, which are not drawn as they were. */
    Set<UUID> previewed() {
        Set<UUID> ids = new java.util.HashSet<>();
        preview().ifPresent(seen -> seen.plans().forEach(plan -> plan.id().ifPresent(ids::add)));
        if (stroke != null) {
            ids.add(stroke.id);
        } else if (line != null) {
            ids.add(line.id);
        }
        return ids;
    }

    /** The district being drawn, while it is. */
    Optional<UUID> drawing() {
        return stroke != null ? Optional.of(stroke.id) : line != null ? Optional.of(line.id) : Optional.empty();
    }

    // ------------------------------------------------------------------------------------------------ the pointer

    private static Optional<SurfaceCell> cellAt(double mouseX, double mouseY) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return Optional.empty();
        }
        return Overhead.screenRay(mouseX, mouseY).flatMap(ray -> {
            Vec3 end = ray.origin().add(ray.direction().scale(512));
            return SurfaceCell.struck(minecraft.level, ray.origin(), end, minecraft.player);
        });
    }

    @Override
    public boolean blocksCameraFocus() {
        return stroke != null || mark != null || roadMark != null || line != null || !route.isEmpty()
            || sending || pending != null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT) {
            return false;
        }
        if (DistrictWindow.WINDOW.covers(mouseX, mouseY)) {
            return true;
        }
        Optional<SurfaceCell> at = cellAt(mouseX, mouseY);
        Optional<DistrictData.Kind> kind = kind();
        if (at.isEmpty() || sending) {
            return true;
        }
        SurfaceCell cell = at.get();
        int x = cell.x();
        int z = cell.z();
        if (Screen.hasControlDown()) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                selected = ClientDistricts.at(cell).flatMap(DistrictData.Plan::id).orElse(null);
            }
            return true;
        }
        if (roadMarking) {
            if (routeDrawing) {
                if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                    if (!route.isEmpty()) {
                        route.removeLast();
                        routeRevision = -1;
                        revision++;
                    } else {
                        OverheadTools.deselect();
                    }
                    return true;
                }
                if (route.size() >= MOST_POINTS) {
                    refuse("too_many_points");
                    return true;
                }
                if (route.isEmpty() || !route.getLast().equals(cell)) {
                    route.add(cell);
                    revision++;
                }
                return true;
            }
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                if (roadMark != null) {
                    roadMark = null;
                    revision++;
                } else {
                    OverheadTools.deselect();
                }
                return true;
            }
            roadMark = new RoadMark(erasing, button, cell, rectangular());
            roadMark.lay(cell, brush);
            revision++;
            return true;
        }
        if (marking) {
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                if (mark != null) {
                    mark = null;
                    revision++;
                } else {
                    Optional<ClientDistricts.SubareaHit> subarea = ClientDistricts.subareaAt(cell);
                    if (subarea.isPresent()) {
                        DistrictWindow.WINDOW.states(subarea.get().district().id().orElseThrow(),
                            subarea.get().subarea().id());
                    } else {
                        OverheadTools.deselect();
                    }
                }
                return true;
            }
            Optional<DistrictData.Plan> under = ClientDistricts.at(cell);
            if (under.isEmpty() || under.get().id().isEmpty()) {
                refuse("not_in_district");
                return true;
            }
            DistrictData.Plan target = under.get();
            boolean erase = erasing;
            String subarea = null;
            if (!erase) {
                long column = Cells.of(x, z);
                subarea = target.subareas().stream().filter(DistrictData.Subarea::explicit)
                    .filter(sub -> sub.cells().contains(column))
                    .map(DistrictData.Subarea::id).findFirst().orElse(null);
            }
            mark = new Mark(target.id().orElseThrow(), erase, subarea, button, cell, rectangular());
            mark.lay(cell, brush);
            markAvoided = null;
            markRefused = null;
            revision++;
            return true;
        }
        if (kind.isEmpty()) {
            return true;
        }
        // The right button steps back: the last corner of a line, else out of the tool.
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
            if (line != null) {
                undo();
            } else if (stroke == null) {
                OverheadTools.deselect();
            }
            return true;
        }
        boolean erase = erasing;
        if (kind.get().drawnAsLine() && !erase) {
            point(kind.get(), cell);
            return true;
        }
        Optional<DistrictData.Plan> under = ClientDistricts.at(cell);
        UUID id;
        DistrictData.Kind picked = kind.get();
        DistrictData.Kind painted = picked;
        boolean continued;
        if (erase) {
            // An erasing stroke takes cells from the district it begins on, of whatever kind.
            Optional<DistrictData.Plan> target = under.or(() -> ClientDistricts.near().stream()
                .filter(plan -> plan.kind().equals(picked.id()) && plan.covers(x, z)).findFirst());
            if (target.isEmpty()) {
                return true;
            }
            id = target.get().id().orElseThrow();
            painted = ClientDistricts.kind(target.get().kind()).orElse(painted);
            continued = true;
        } else {
            // A stroke carries on the district of its kind it begins on, or the first its brush reaches into.
            Set<SurfaceCell> dab = new LinkedHashSet<>();
            Cells.surfaceBrush(dab, cell, picked.drawnAsLine() ? width : brush);
            Optional<DistrictData.Plan> same = under.filter(plan -> sameKnobs(picked, plan))
                .or(() -> ClientDistricts.near().stream().filter(plan -> sameKnobs(picked, plan))
                    .filter(plan -> Districts.touches(dab, plan.surfaces())).findFirst());
            continued = same.isPresent();
            id = same.flatMap(DistrictData.Plan::id).orElseGet(UUID::randomUUID);
        }
        stroke = new Stroke(id, painted, erase, continued, button, cell, rectangular());
        stroke.lay(cell, painted.drawnAsLine() ? width : brush);
        revision++;
        preview = null;
        return true;
    }

    private boolean sameKnobs(DistrictData.Kind kind, DistrictData.Plan plan) {
        return plan.kind().equals(kind.id()) && knobs(kind).save(kind.schema(knobs(kind)))
            .equals(KnobValues.restore(kind.schema(plan.knobs()), plan.knobs()).save(kind.schema(plan.knobs())));
    }

    private void point(DistrictData.Kind kind, SurfaceCell cell) {
        if (line == null) {
            Optional<DistrictData.Plan> same = ClientDistricts.at(cell)
                .filter(plan -> sameKnobs(kind, plan));
            line = new Line(same.flatMap(DistrictData.Plan::id).orElseGet(UUID::randomUUID), kind, erasing,
                same.isPresent());
            preview = null;
        }
        if (line.points.size() >= MOST_POINTS) {
            refuse("too_many_points");
            return;
        }
        if (!line.points.isEmpty() && line.points.getLast().equals(cell)) {
            return;
        }
        line.points.add(cell);
        revision++;
    }

    /** Whether a rectangle between two corners spans more columns than one stroke may lay. */
    private static boolean rectTooLarge(SurfaceCell anchor, SurfaceCell corner) {
        long width = Math.abs((long) anchor.x() - corner.x()) + 1;
        long depth = Math.abs((long) anchor.z() - corner.z()) + 1;
        return width * depth > MOST_CELLS;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (roadMark != null) {
            if (roadMark.button != button) {
                return true;
            }
            cellAt(mouseX, mouseY).ifPresent(cell -> {
                if (cell.equals(roadMark.last)) {
                    return;
                }
                if (roadMark.rectangular) {
                    if (rectTooLarge(roadMark.anchor, cell)) {
                        refuse("road_too_large");
                        roadMark = null;
                        return;
                    }
                    roadMark.lay(cell, brush);
                } else {
                    for (SurfaceCell walked : Cells.surfaceBetween(roadMark.last, cell)) {
                        roadMark.lay(walked, brush);
                    }
                }
                roadMark.last = cell;
                if (roadMark.cells.size() > MOST_CELLS) {
                    refuse("road_too_large");
                    roadMark = null;
                    return;
                }
                revision++;
            });
            return true;
        }
        if (mark != null) {
            if (mark.button != button) {
                return true;
            }
            cellAt(mouseX, mouseY).ifPresent(cell -> {
                if (cell.equals(mark.last)) {
                    return;
                }
                if (mark.rectangular) {
                    if (rectTooLarge(mark.anchor, cell)) {
                        refuse("district_too_large");
                        mark = null;
                        return;
                    }
                    mark.lay(cell, brush);
                } else {
                    for (SurfaceCell walked : Cells.surfaceBetween(mark.last, cell)) {
                        mark.lay(walked, brush);
                    }
                }
                mark.last = cell;
                markAvoided = null;
                markRefused = null;
                if (mark.cells.size() > MOST_CELLS) {
                    refuse("district_too_large");
                    mark = null;
                    return;
                }
                revision++;
            });
            return true;
        }
        if (stroke == null || stroke.button != button) {
            return true;
        }
        cellAt(mouseX, mouseY).ifPresent(cell -> {
            if (cell.equals(stroke.last)) {
                return;
            }
            int size = stroke.kind.drawnAsLine() ? width : brush;
            if (stroke.rectangular) {
                if (rectTooLarge(stroke.anchor, cell)) {
                    refuse("district_too_large");
                    stroke = null;
                    return;
                }
                stroke.lay(cell, size);
            } else {
                for (SurfaceCell walked : Cells.surfaceBetween(stroke.last, cell)) {
                    stroke.lay(walked, size);
                }
            }
            stroke.last = cell;
            if (stroke.cells.size() > MOST_CELLS) {
                refuse("district_too_large");
                stroke = null;
                return;
            }
            revision++;
        });
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (roadMark != null && roadMark.button == button) {
            if (roadMark.rectangular) {
                Optional<SurfaceCell> corner = cellAt(mouseX, mouseY);
                if (corner.isPresent() && !corner.get().equals(roadMark.last)) {
                    if (rectTooLarge(roadMark.anchor, corner.get())) {
                        refuse("road_too_large");
                        roadMark = null;
                        return true;
                    }
                    roadMark.lay(corner.get(), brush);
                    roadMark.last = corner.get();
                }
                if (roadMark.cells.size() > MOST_CELLS) {
                    refuse("road_too_large");
                    roadMark = null;
                    return true;
                }
            }
            RoadMark done = roadMark;
            JsonObject args = new JsonObject();
            args.addProperty("cells", marksWritten(done.cells));
            args.addProperty("erase", done.erase);
            if (!ClientDistricts.ask("roads", args, this::roadMarked)) {
                dropDrawing();
            }
            return true;
        }
        if (mark != null && mark.button == button) {
            if (mark.rectangular) {
                Optional<SurfaceCell> corner = cellAt(mouseX, mouseY);
                if (corner.isPresent() && !corner.get().equals(mark.last)) {
                    if (rectTooLarge(mark.anchor, corner.get())) {
                        refuse("district_too_large");
                        mark = null;
                        return true;
                    }
                    mark.lay(corner.get(), brush);
                    mark.last = corner.get();
                }
                if (mark.cells.size() > MOST_CELLS) {
                    refuse("district_too_large");
                    mark = null;
                    return true;
                }
            }
            Mark done = mark;
            if (!done.erase && (repeatsTarget(done) || "covered_by_subarea".equals(markRefused))) {
                refuse("covered_by_subarea");
                mark = null;
                markAvoided = null;
                markRefused = null;
                revision++;
                return true;
            }
            JsonObject args = new JsonObject();
            args.addProperty("id", done.district.toString());
            args.addProperty("cells", marksWritten(done.cells));
            args.addProperty("erase", done.erase);
            if (!done.erase && done.subarea != null && !done.subarea.isBlank()) {
                args.addProperty("subarea", done.subarea);
            }
            if (!ClientDistricts.ask("subarea", args, reply -> marked(done.district, reply))) {
                dropDrawing();
            }
            return true;
        }
        if (stroke != null && stroke.button == button) {
            if (stroke.rectangular) {
                Optional<SurfaceCell> corner = cellAt(mouseX, mouseY);
                if (corner.isPresent() && !corner.get().equals(stroke.last)) {
                    if (rectTooLarge(stroke.anchor, corner.get())) {
                        refuse("district_too_large");
                        stroke = null;
                        return true;
                    }
                    stroke.lay(corner.get(), stroke.kind.drawnAsLine() ? width : brush);
                    stroke.last = corner.get();
                }
                if (stroke.cells.size() > MOST_CELLS) {
                    refuse("district_too_large");
                    stroke = null;
                    return true;
                }
            }
            Stroke done = stroke;
            JsonObject args = args(done.id, done.kind, done.continued, done.erase);
            args.addProperty("cells", Cells.surfaceWritten(done.cells));
            send(args, done.id, done.erase);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (!Screen.hasControlDown() || scrollY == 0) {
            return false;
        }
        // A notch grows or shrinks the brush by a cell on each side; the brush is always centred on a cell.
        int step = scrollY > 0 ? 2 : -2;
        boolean lined = (!marking && !roadMarking && kind().map(DistrictData.Kind::drawnAsLine).orElse(false))
            || (roadMarking && routeDrawing);
        if (lined) {
            width((width | 1) + step);
        } else {
            brush((brush | 1) + step);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (DistrictWindow.WINDOW.typing() && keyCode != InputConstants.KEY_ESCAPE) {
            return false;
        }
        switch (keyCode) {
            case InputConstants.KEY_ESCAPE -> {
                if (DistrictWindow.WINDOW.closePopup() || cancelPending()) {
                    return true;
                }
                if (line != null || stroke != null || mark != null || roadMark != null || !route.isEmpty()) {
                    dropDrawing();
                    return true;
                }
                if (selected != null) {
                    selected = null;
                    return true;
                }
                return false;
            }
            case InputConstants.KEY_BACKSPACE, InputConstants.KEY_DELETE -> {
                if (line != null || (roadMarking && routeDrawing && !route.isEmpty())) {
                    undo();
                } else if (stroke != null || mark != null || roadMark != null) {
                    dropDrawing();
                } else {
                    selected = null;
                }
                return true;
            }
            case InputConstants.KEY_X -> {
                erasing(!erasing);
                return true;
            }
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (confirmPending()) {
                    return true;
                }
                if (roadMarking && routeDrawing) {
                    finish();
                    return true;
                }
                if (line != null) {
                    finish();
                    return true;
                }
                return false;
            }
            default -> {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- painting

    /** Paints the line set down so far. */
    void finish() {
        if (roadMarking && routeDrawing) {
            finishRoute();
            return;
        }
        if (line == null || line.points.isEmpty() || sending) {
            return;
        }
        Line done = line;
        JsonObject args = args(done.id, done.kind, done.continued, done.erase);
        args.addProperty("cells", Cells.surfaceWritten(Cells.surfaceLine(done.points, width)));
        send(args, done.id, done.erase);
    }

    /** Turns the road route points into one marked road. */
    private void finishRoute() {
        if (!roadMarking || !routeDrawing || route.isEmpty() || sending) {
            return;
        }
        Set<SurfaceCell> cells = Cells.surfaceLine(route, width);
        if (cells.isEmpty()) {
            return;
        }
        JsonObject args = new JsonObject();
        args.addProperty("cells", marksWritten(cells));
        args.addProperty("erase", erasing);
        if (!ClientDistricts.ask("roads", args, this::roadMarked)) {
            dropDrawing();
        }
    }

    /** Takes back the corner set down last. */
    void undo() {
        if (roadMarking && routeDrawing) {
            if (!route.isEmpty()) {
                route.removeLast();
                routeRevision = -1;
                revision++;
            }
            return;
        }
        if (line != null) {
            line.points.removeLast();
            revision++;
            if (line.points.isEmpty()) {
                dropDrawing();
            }
        }
    }

    void dropDrawing() {
        stroke = null;
        mark = null;
        markAvoided = null;
        markRefused = null;
        roadMark = null;
        route.clear();
        routeRevision = -1;
        routeDrawn = Set.of();
        line = null;
        preview = null;
        revision++;
    }

    private static String marksWritten(Set<SurfaceCell> cells) {
        return cells.stream().map(SurfaceCell::column).distinct()
            .map(cell -> cell.x() + "," + cell.z())
            .collect(java.util.stream.Collectors.joining(";"));
    }

    private void marked(UUID district, JsonObject reply) {
        mark = null;
        markAvoided = null;
        markRefused = null;
        if (applied(reply)) {
            refusal = null;
            selected = district;
            ClientDistricts.refresh();
            return;
        }
        String reason = DistrictData.string(reply, "reason", "");
        refuse(reason.isEmpty() ? "refused" : reason);
    }

    private void roadMarked(JsonObject reply) {
        roadMark = null;
        route.clear();
        routeRevision = -1;
        routeDrawn = Set.of();
        revision++;
        if (applied(reply)) {
            refusal = null;
            ClientDistricts.refresh();
            return;
        }
        String reason = DistrictData.string(reply, "reason", "");
        refuse(reason.isEmpty() ? "refused" : reason);
    }

    private JsonObject args(UUID id, DistrictData.Kind kind, boolean continued, boolean erase) {
        JsonObject args = new JsonObject();
        args.addProperty("id", id.toString());
        args.addProperty("kind", kind.id().toString());
        // A district carried on keeps its own knobs; a new one takes those set in the tool.
        if (!continued && !erase) {
            args.addProperty("knobs", knobs(kind).save(kind.schema(knobs(kind))).toString());
        }
        args.addProperty("erase", erase);
        args.addProperty("autoDamageControl", autoDamageControl);
        args.addProperty("overlap", overriding ? "override" : "blocked");
        // Only a creative player may have it finished at once; anyone else's is filed as work.
        if (creative()) {
            args.addProperty("realize", completing ? "print" : "build");
        }
        args.addProperty("confirm", false);
        return args;
    }

    private void send(JsonObject args, UUID id, boolean erase) {
        sending = ClientDistricts.ask("paint", args, reply -> painted(args, id, erase, reply));
        if (!sending) {
            dropDrawing();
        }
    }

    private void painted(JsonObject args, UUID id, boolean erase, JsonObject reply) {
        sending = false;
        if (applied(reply)) {
            dropDrawing();
            refusal = null;
            if (!erase) {
                selected = DistrictData.array(reply, "districts").asList().stream()
                    .map(element -> DistrictData.plan(element, Optional.empty())).flatMap(Optional::stream)
                    .filter(plan -> plan.kind().toString().equals(args.get("kind").getAsString()))
                    .reduce((first, last) -> last).flatMap(DistrictData.Plan::id).orElse(id);
            } else if (ClientDistricts.district(id).isEmpty() && id.equals(selected)) {
                selected = null;
            }
            return;
        }
        String reason = DistrictData.string(reply, "reason", "");
        Set<Long> conflicts = DistrictData.cells(reply.get("conflicts"));
        if (reason.equals("confirm_required") && !conflicts.isEmpty()) {
            preview = new Preview(revision, preview == null ? List.of() : preview.plans(), conflicts, reason);
            confirm(conflicts, () -> {
                args.addProperty("confirm", true);
                send(args, id, erase);
            }, this::dropDrawing);
            return;
        }
        refuse(reason.isEmpty() ? "refused" : reason);
        dropDrawing();
    }

    /**
     * Holds the paint until what stands on the cells it would cover, drawn red on the ground, is confirmed (Enter)
     * or let go (Escape), by the buttons along the bottom.
     */
    private void confirm(Set<Long> conflicts, Runnable confirmed, Runnable cancelled) {
        if (pending != null) {
            pending.cancelled().run();
        }
        pending = new Pending(Set.copyOf(conflicts), confirmed, cancelled);
    }

    /** Paints the stroke waiting on its conflicts; false when none waits. */
    boolean confirmPending() {
        Pending waiting = pending;
        if (waiting == null) {
            return false;
        }
        pending = null;
        waiting.confirmed().run();
        return true;
    }

    /** Lets go of the stroke waiting on its conflicts; false when none waits. */
    boolean cancelPending() {
        Pending waiting = pending;
        if (waiting == null) {
            return false;
        }
        pending = null;
        waiting.cancelled().run();
        return true;
    }

    static boolean applied(JsonObject reply) {
        return reply.has("applied") && reply.get("applied").getAsBoolean();
    }

    // ---------------------------------------------------------------------------------------------- the preview

    void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!OverheadTools.selected().map(tool -> tool.id().equals(ID)).orElse(false) || !Overhead.activeScreen()) {
            hovered = Optional.empty();
            brushColumns = Set.of();
            return;
        }
        double mouseX = minecraft.mouseHandler.xpos() * minecraft.getWindow().getGuiScaledWidth()
            / minecraft.getWindow().getScreenWidth();
        double mouseY = minecraft.mouseHandler.ypos() * minecraft.getWindow().getGuiScaledHeight()
            / minecraft.getWindow().getScreenHeight();
        // Over the view's buttons or an open picker the brush is not on the ground.
        double x = mouseX;
        double y = mouseY;
        boolean onButton = minecraft.screen != null && minecraft.screen.children().stream()
            .anyMatch(child -> child instanceof net.minecraft.client.gui.components.AbstractWidget
                && child.isMouseOver(x, y));
        hovered = onButton || DistrictWindow.WINDOW.covers(mouseX, mouseY) ? Optional.empty()
            : cellAt(mouseX, mouseY);
        brushColumns = Set.of();
        if (warnsGround() && hovered.isPresent()) {
            Set<SurfaceCell> surfaces = new java.util.HashSet<>();
            if (rectangular()) {
                Set<SurfaceCell> active = drawn();
                if (active.isEmpty()) {
                    surfaces.add(hovered.get());
                } else {
                    surfaces.addAll(active);
                }
            } else {
                Cells.surfaceBrush(surfaces, hovered.get(), brush);
            }
            Set<Long> columns = new java.util.LinkedHashSet<>();
            surfaces.forEach(cell -> columns.add(Cells.of(cell.x(), cell.z())));
            brushColumns = columns;
        }
        inspected = inspecting();
        ClientGround.want(inspected);
        if (--previewIn > 0 || previewing || sending || revision == asked
            || (stroke == null && line == null && mark == null && roadMark == null)
            || !ClientDistricts.previews()) {
            return;
        }
        if (roadMark != null) {
            return;
        }
        if (mark != null) {
            if (mark.erase) {
                return;
            }
            // Ask what of the subarea mark would actually land, so the dragged shape shows what is given up.
            JsonObject args = new JsonObject();
            args.addProperty("id", mark.district.toString());
            args.addProperty("cells", marksWritten(mark.cells));
            args.addProperty("erase", false);
            if (mark.subarea != null && !mark.subarea.isBlank()) {
                args.addProperty("subarea", mark.subarea);
            }
            args.addProperty("preview", true);
            Set<Long> askedCells = new LinkedHashSet<>();
            for (SurfaceCell cell : mark.cells) {
                askedCells.add(Cells.of(cell.x(), cell.z()));
            }
            int seen = revision;
            Mark askedMark = mark;
            int askedVersion = mark.version;
            previewing = ClientDistricts.ask("subarea", args,
                reply -> markPreviewed(askedMark, askedVersion, askedCells, reply));
            asked = seen;
            previewIn = PREVIEW_TICKS;
            return;
        }
        JsonObject args;
        if (stroke != null) {
            args = args(stroke.id, stroke.kind, stroke.continued, stroke.erase);
            args.addProperty("cells", Cells.surfaceWritten(stroke.cells));
        } else {
            args = args(line.id, line.kind, line.continued, line.erase);
            args.addProperty("cells", Cells.surfaceWritten(drawn()));
        }
        args.addProperty("preview", true);
        int seen = revision;
        UUID id = stroke != null ? stroke.id : line.id;
        previewing = ClientDistricts.ask("paint", args, reply -> previewed(seen, id, reply));
        asked = seen;
        previewIn = PREVIEW_TICKS;
    }

    private void previewed(int seen, UUID id, JsonObject reply) {
        previewing = false;
        if (stroke == null && line == null) {
            return;
        }
        List<DistrictData.Plan> plans = new ArrayList<>();
        DistrictData.array(reply, "districts").forEach(element -> DistrictData.plan(element,
            element.isJsonObject() && element.getAsJsonObject().has("id") ? Optional.empty() : Optional.of(id))
            .ifPresent(plans::add));
        preview = new Preview(seen, List.copyOf(plans), DistrictData.cells(reply.get("conflicts")),
            DistrictData.string(reply, "reason", ""));
    }

    private void markPreviewed(Mark askedMark, int askedVersion, Set<Long> asked, JsonObject reply) {
        previewing = false;
        if (mark != askedMark || mark.erase || mark.version != askedVersion) {
            return;
        }
        String reason = DistrictData.string(reply, "reason", "");
        if (!applied(reply) && reason.equals("outside_district")) {
            // A mark leaving the district is refused whole when let go; while it is dragged it is shown as drawn.
            markAvoided = Set.of();
            markRefused = null;
            return;
        }
        if (!applied(reply) && !reason.isEmpty()) {
            // Nothing of the mark would land: say why while it is dragged, and hold the stroke back when let go.
            markAvoided = Set.copyOf(asked);
            markRefused = reason;
            return;
        }
        if (!reply.has("cells")) {
            return;
        }
        Set<Long> lands = DistrictData.cells(reply.get("cells"));
        Set<Long> avoided = new LinkedHashSet<>();
        for (Long column : asked) {
            if (!lands.contains(column)) {
                avoided.add(column);
            }
        }
        markAvoided = Set.copyOf(avoided);
        markRefused = null;
    }

    /** Whether every column of a subarea stroke is already held by the subarea it began on, so nothing new lands. */
    private static boolean repeatsTarget(Mark stroke) {
        if (stroke.erase || stroke.subarea == null || stroke.cells.isEmpty()) {
            return false;
        }
        Optional<DistrictData.Plan> plan = ClientDistricts.district(stroke.district);
        if (plan.isEmpty()) {
            return false;
        }
        Optional<DistrictData.Subarea> target = plan.get().subareas().stream()
            .filter(sub -> sub.explicit() && sub.id().equals(stroke.subarea)).findFirst();
        if (target.isEmpty()) {
            return false;
        }
        for (SurfaceCell cell : stroke.cells) {
            if (!target.get().cells().contains(Cells.of(cell.x(), cell.z()))) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------------------------- the view's own controls

    @Override
    public List<Cue> cues() {
        List<Cue> cues = new ArrayList<>();
        if (roadMarking) {
            if (routeDrawing) {
                cues.add(Cue.of(KEY + "hint.route_point", Cue.Key.CLICK));
                cues.add(Cue.of(KEY + "hint.route_finish", Cue.Key.ENTER));
                cues.add(Cue.of(KEY + "hint.route_width", Cue.Key.MODIFIER, Cue.Key.WHEEL));
                return cues;
            }
            cues.add(Cue.of(erasing ? KEY + "hint.erase" : KEY + "hint.mark_roads", Cue.Key.CLICK, Cue.Key.DRAG));
            cues.add(Cue.of(KEY + "hint.erase_toggle", Cue.Key.ERASE));
            cues.add(Cue.of(KEY + "hint.brush", Cue.Key.MODIFIER, Cue.Key.WHEEL));
            return cues;
        }
        if (marking) {
            cues.add(Cue.of(erasing ? KEY + "hint.erase" : KEY + "hint.mark", Cue.Key.CLICK, Cue.Key.DRAG));
            cues.add(Cue.of(KEY + "hint.state_menu", Cue.Key.CLICK));
            cues.add(Cue.of(KEY + "hint.erase_toggle", Cue.Key.ERASE));
            cues.add(Cue.of(KEY + "hint.brush", Cue.Key.MODIFIER, Cue.Key.WHEEL));
            return cues;
        }
        boolean lined = kind().map(DistrictData.Kind::drawnAsLine).orElse(false);
        if (lined) {
            cues.add(Cue.of(KEY + "hint.point", Cue.Key.CLICK));
            if (line != null) {
                cues.add(Cue.of(KEY + "hint.finish", Cue.Key.ENTER));
            } else {
                cues.add(Cue.of(erasing ? KEY + "hint.erase" : KEY + "hint.point", Cue.Key.CLICK));
            }
            cues.add(Cue.of(KEY + "hint.erase_toggle", Cue.Key.ERASE));
            cues.add(Cue.of(KEY + "hint.width", Cue.Key.MODIFIER, Cue.Key.WHEEL));
        } else {
            cues.add(Cue.of(erasing ? KEY + "hint.erase" : KEY + "hint.paint", Cue.Key.CLICK, Cue.Key.DRAG));
            cues.add(Cue.of(KEY + "hint.erase_toggle", Cue.Key.ERASE));
            cues.add(Cue.of(KEY + "hint.brush", Cue.Key.MODIFIER, Cue.Key.WHEEL));
        }
        cues.add(Cue.of(KEY + "hint.select", Cue.Key.MODIFIER, Cue.Key.CLICK));
        return cues;
    }

    @Override
    public boolean compactHints() {
        return true;
    }

    /**
     * The action tree as rows under the tool: what kind of action is open, then the group of a build task with the
     * leaves it holds, or the mark with how a road mark is laid down, or the public tools, and last the settings that
     * belong to what is open.
     */
    @Override
    public List<List<OverheadTools.Option>> options() {
        List<DistrictData.Kind> kinds = ClientDistricts.kinds();
        List<List<OverheadTools.Option>> rows = new ArrayList<>();
        rows.add(roots());
        List<DistrictData.Kind> leaves = DistrictActions.leaves(kinds, root, group);
        switch (root) {
            case BUILD -> {
                rows.add(groups());
                if (!leaves.isEmpty()) {
                    rows.add(leaves(leaves));
                }
            }
            case MARK -> {
                rows.add(marks());
                if (action == DistrictActions.Mark.ROADS) {
                    rows.add(inputs());
                }
            }
            case CLEAR -> {
                if (!leaves.isEmpty()) {
                    rows.add(leaves(leaves));
                }
            }
        }
        rows.add(settings());
        return List.copyOf(rows);
    }

    /** What kind of action is open: a build task, a mark, or a public tool of its own. */
    private List<OverheadTools.Option> roots() {
        return List.of(
            OverheadTools.Option.of(Component.translatable(KEY + "root.build"), new ItemStack(Items.BRICKS),
                () -> root == DistrictActions.Root.BUILD, () -> root(DistrictActions.Root.BUILD))
                .tip(Component.translatable(KEY + "root.build.tip")),
            OverheadTools.Option.of(Component.translatable(KEY + "root.mark"), new ItemStack(Items.MAP),
                () -> root == DistrictActions.Root.MARK, () -> root(DistrictActions.Root.MARK))
                .tip(Component.translatable(KEY + "root.mark.tip")),
            OverheadTools.Option.of(Component.translatable(KEY + "root.clear"), new ItemStack(Items.IRON_SHOVEL),
                () -> root == DistrictActions.Root.CLEAR, () -> root(DistrictActions.Root.CLEAR))
                .tip(Component.translatable(KEY + "root.clear.tip")));
    }

    /** The build tree's groups, the colony book's own five in the book's order. */
    private List<OverheadTools.Option> groups() {
        List<OverheadTools.Option> options = new ArrayList<>();
        for (Category category : DistrictActions.groups()) {
            options.add(OverheadTools.Option.of(Component.translatable(category.nameKey()),
                new ItemStack(BuiltInRegistries.ITEM.get(category.icon())),
                () -> group.equals(category), () -> group(category))
                .tip(Component.translatable(KEY + "group.tip")));
        }
        return options;
    }

    /** The leaves of what is open: the kinds the server lists there, and nothing that has no district of its own. */
    private List<OverheadTools.Option> leaves(List<DistrictData.Kind> kinds) {
        List<OverheadTools.Option> options = new ArrayList<>();
        for (DistrictData.Kind each : kinds) {
            options.add(OverheadTools.Option.of(each.title(), icon(each),
                () -> each.id().equals(chosen()), () -> choose(each.id())));
        }
        return options;
    }

    /** The two marks: road, and a subarea inside a district. */
    private List<OverheadTools.Option> marks() {
        return List.of(
            OverheadTools.Option.of(Component.translatable(KEY + "action.mark_roads"), new ItemStack(Items.DIRT_PATH),
                () -> action == DistrictActions.Mark.ROADS, () -> action(DistrictActions.Mark.ROADS))
                .tip(Component.translatable(KEY + "action.mark_roads.tip")),
            OverheadTools.Option.of(Component.translatable(KEY + "action.subarea_brush"), new ItemStack(Items.BRUSH),
                () -> action == DistrictActions.Mark.SUBAREAS, () -> action(DistrictActions.Mark.SUBAREAS))
                .tip(Component.translatable(KEY + "action.subarea_brush.tip")));
    }

    /** How a road mark is laid down, within the one action: a freehand stroke, or a route set point by point. */
    private List<OverheadTools.Option> inputs() {
        return List.of(
            OverheadTools.Option.of(Component.translatable(KEY + "input.freehand"), ItemStack.EMPTY,
                () -> input == DistrictActions.Input.FREEHAND, () -> input(DistrictActions.Input.FREEHAND))
                .tip(Component.translatable(KEY + "input.freehand.tip")),
            OverheadTools.Option.of(Component.translatable(KEY + "input.route"), ItemStack.EMPTY,
                () -> input == DistrictActions.Input.ROUTE, () -> input(DistrictActions.Input.ROUTE))
                .tip(Component.translatable(KEY + "input.route.tip")));
    }

    /**
     * How the brush paints what is open: the left button's pen, and for a build task its settings window, whether
     * damage is mended, other districts are painted over, and, in creative, the paint finished at once.
     */
    private List<OverheadTools.Option> settings() {
        Optional<DistrictData.Kind> picked = kind();
        List<OverheadTools.Option> how = new ArrayList<>();
        for (DistrictActions.Setting setting : DistrictActions.settings(root, picked.isPresent(), creative())) {
            switch (setting) {
                case PAINT -> how.add(OverheadTools.Option.of(Component.translatable("folkways.district.pen.paint"),
                    ItemStack.EMPTY, () -> !erasing, () -> erasing(false)));
                case ERASE -> how.add(OverheadTools.Option.of(Component.translatable("folkways.district.pen.erase"),
                    ItemStack.EMPTY, () -> erasing, () -> erasing(true))
                    .tip(Component.translatable(KEY + "option.erase.tip")));
                case SHAPE -> {
                    how.add(OverheadTools.Option.of(Component.translatable(KEY + "option.shape.round"),
                        ItemStack.EMPTY, () -> shape == DistrictActions.Shape.ROUND,
                        () -> shape(DistrictActions.Shape.ROUND))
                        .tip(Component.translatable(KEY + "option.shape.round.tip")).setApart());
                    how.add(OverheadTools.Option.of(Component.translatable(KEY + "option.shape.rect"),
                        ItemStack.EMPTY, () -> shape == DistrictActions.Shape.RECTANGLE,
                        () -> shape(DistrictActions.Shape.RECTANGLE))
                        .tip(Component.translatable(KEY + "option.shape.rect.tip")));
                }
                case KNOBS -> how.add(OverheadTools.Option.of(Component.translatable("folkways.district.knobs"),
                    ItemStack.EMPTY, () -> false, () -> kind().ifPresent(kind -> DistrictWindow.WINDOW.settings(kind,
                        knobs(kind), values -> knobs.put(kind.id(), values)))).setApart());
                case DAMAGE_CONTROL -> how.add(OverheadTools.Option.of(
                    Component.translatable(KEY + "option.damage_control"), ItemStack.EMPTY,
                    this::autoDamageControl, this::toggleDamageControl)
                    .tip(Component.translatable(KEY + "option.damage_control.tip")).setApart());
                case OVERRIDE -> how.add(OverheadTools.Option.of(Component.translatable(KEY + "option.override"),
                    ItemStack.EMPTY, this::overriding, this::toggleOverriding)
                    .tip(Component.translatable(KEY + "option.override.tip")));
                case COMPLETE -> how.add(OverheadTools.Option.of(Component.translatable(KEY + "option.complete"),
                    ItemStack.EMPTY, this::completing, this::toggleCompleting)
                    .tip(Component.translatable(KEY + "option.complete.tip")));
            }
        }
        return how;
    }

    private ResourceLocation chosen() {
        return chosen;
    }

    /** A kind's icon by the layer it is on; a kind names none of its own. */
    static ItemStack icon(DistrictData.Kind kind) {
        return new ItemStack(switch (kind.layer()) {
            case BASE -> Items.GRASS_BLOCK;
            case RIGHT_OF_WAY -> Items.DIRT_PATH;
            case GROUNDWORK -> Items.IRON_SHOVEL;
        });
    }

    @Override
    public List<OverheadTools.Action> actions() {
        if (pending != null) {
            return List.of(
                OverheadTools.Action.of("folkways.district.conflict.confirm", this::confirmPending, Cue.Key.ENTER),
                OverheadTools.Action.of("folkways.action.cancel", this::cancelPending, Cue.Key.ESCAPE));
        }
        if ((line == null || line.points.isEmpty()) && !(roadMarking && routeDrawing && !route.isEmpty())) {
            return List.of();
        }
        return List.of(
            OverheadTools.Action.of(KEY + "finish", this::finish, Cue.Key.ENTER),
            OverheadTools.Action.of("folkways.keys.undo", this::undo, Cue.Key.BACKSPACE),
            OverheadTools.Action.of("folkways.keys.discard", this::dropDrawing, Cue.Key.ESCAPE));
    }

    @Override
    public Optional<Component> status() {
        Optional<Component> refused = refusal();
        if (refused.isPresent()) {
            return Optional.of(refused.get().copy().withStyle(ChatFormatting.RED));
        }
        Optional<Component> noticed = notice();
        if (noticed.isPresent()) {
            return Optional.of(noticed.get().copy().withStyle(ChatFormatting.GOLD));
        }
        Optional<DistrictData.Kind> kind = kind();
        Component name = kind.map(DistrictData.Kind::title).orElse(Component.empty());
        if (pending != null) {
            return Optional.of(Component.translatable(KEY + "status.conflict", name, pending.conflicts().size())
                .withStyle(ChatFormatting.GOLD));
        }
        if (sending) {
            return Optional.of(Component.translatable(KEY + "status.sending", name));
        }
        if (roadMarking && routeDrawing && !route.isEmpty()) {
            return Optional.of(Component.translatable(KEY + "status.route", width, drawn().size()));
        }
        if (roadMark != null) {
            int cells = roadMark.cells.size();
            return Optional.of(Component.translatable(roadMark.erase ? KEY + "status.unmarking_road"
                : KEY + "status.marking_road", cells));
        }
        if (mark != null) {
            if (markRefused != null && !markRefused.isEmpty()) {
                return Optional.of(reason(markRefused).copy().withStyle(ChatFormatting.RED));
            }
            int cells = drawn().size();
            return Optional.of(Component.translatable(mark.erase ? KEY + "status.unmarking" : KEY + "status.marking",
                cells));
        }
        if (stroke != null || line != null) {
            int cells = drawn().size();
            Component told = Component.translatable(drawingErase() ? KEY + "status.erasing" : KEY + "status.painting",
                (stroke != null ? stroke.kind : line.kind).title(), cells);
            Optional<Preview> seen = preview();
            if (seen.isPresent() && !seen.get().reason().isEmpty()) {
                return Optional.of(told.copy().append(" · ")
                    .append(reason(seen.get().reason()).copy().withStyle(ChatFormatting.RED)));
            }
            int lots = seen.map(shown -> shown.plans().stream().mapToInt(plan -> plan.lots().size()).sum()).orElse(0);
            return Optional.of(lots == 0 ? told
                : told.copy().append(" · ").append(Component.translatable(KEY + "status.lots", lots)));
        }
        if (marking) {
            Component brush = Component.translatable(KEY + "status.subarea", this.brush);
            return Optional.of(hovered.map(cell -> withGround(brush, cell)).orElse(brush));
        }
        if (roadMarking) {
            Component idle = routeDrawing
                ? Component.translatable(KEY + "status.route_idle", width)
                : Component.translatable(KEY + "status.road", brush);
            return Optional.of(hovered.map(cell -> withGround(idle, cell)).orElse(idle));
        }
        if (kind.isEmpty()) {
            return Optional.of(Component.translatable(KEY + "no_kinds"));
        }
        Component idle = kind.get().drawnAsLine()
            ? Component.translatable(KEY + "status.line", name, width)
            : Component.translatable(KEY + "status.brush", name, brush);
        return Optional.of(hovered.map(cell -> withGround(idle, cell)).orElse(idle));
    }

    /** What keeps the ground under the brush from being built on, told after what the tool is set to. */
    private Component withGround(Component told, SurfaceCell cell) {
        if (inspected.isEmpty()) {
            return told;
        }
        Set<Long> under = new java.util.HashSet<>();
        if (warnsGround()) {
            under.addAll(brushColumns);
        } else {
            Cells.brush(under, cell.x(), cell.z(), brush);
        }
        Map<String, Integer> flaws = ClientGround.tally(under);
        if (flaws.isEmpty()) {
            return told;
        }
        return told.copy().append(" · ").append(Component.translatable(KEY + "status.ground", groundReasons(flaws)));
    }

    static Component groundReasons(Map<String, Integer> flaws) {
        net.minecraft.network.chat.MutableComponent listed = Component.empty();
        boolean first = true;
        for (Map.Entry<String, Integer> flaw : flaws.entrySet()) {
            if (!first) {
                listed.append(Component.translatable(KEY + "status.ground.separator"));
            }
            first = false;
            listed.append(Component.translatable(KEY + "status.ground.flaw", ClientGround.name(flaw.getKey()),
                flaw.getValue()));
        }
        return listed;
    }

    @Override
    public boolean showResidentCard(UUID resident) {
        return stroke == null && line == null && roadMark == null;
    }

    @Override
    public void renderOverlay(GuiGraphics graphics, float partialTick) {
        DistrictOverlay.labels(graphics);
    }

    @Override
    public void cancelPointer() {
        stroke = null;
        roadMark = null;
        preview = line == null ? null : preview;
    }

    @Override
    public void cancel() {
        pending = null;
        dropDrawing();
        sending = false;
        previewing = false;
    }

    void reset() {
        cancel();
        pending = null;
        selected = null;
        refusal = null;
        notice = null;
        knobs.clear();
        chosen = null;
        root = DistrictActions.Root.BUILD;
        group = DistrictActions.groups().getFirst();
        action = DistrictActions.Mark.ROADS;
        input = DistrictActions.Input.FREEHAND;
        sync();
        inspected = Set.of();
        brushColumns = Set.of();
        ClientGround.reset();
    }
}
