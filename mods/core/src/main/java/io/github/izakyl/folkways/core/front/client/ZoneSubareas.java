package io.github.izakyl.folkways.core.front.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import io.github.izakyl.folkways.core.front.api.ui.LonePanel;
import io.github.izakyl.folkways.core.front.api.ui.Pane;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.engine.item.HeldBook;
import io.github.izakyl.folkways.core.front.engine.net.OpenZoneSubareasPacket;
import io.github.izakyl.folkways.core.front.engine.net.ZonePackets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The book's tool for drawing the subareas of a held zone: what the zone holds, a stroke that draws or erases one,
 * and the role one is given. The card of a held zone opens it, and it stands only while the bound book is in hand;
 * Escape, or putting the book away, puts it down. Two clicks mark a rectangle of the zone's ground, which is drawn
 * as subareas or taken back as the tool is set to; the use key on a subarea asks what role it takes, and anywhere
 * else turns the tool from drawing to erasing.
 */
public final class ZoneSubareas {

    private static final String PANEL = "folkways_zone_subareas";
    private static final float WIDTH = 200f;
    private static final float HEIGHT = 180f;

    /** How far above the ground a subarea's tint and line are laid, so both read over grass, sand or snow. */
    private static final double LIFT = 0.02D;
    private static final double EDGE = 0.04D;
    private static final float TINT = 0.28F;
    private static final float PREVIEW_TINT = 0.18F;
    private static final float[] WHITE = {0.95F, 0.95F, 0.95F};
    private static final float[] RED = {0.90F, 0.27F, 0.22F};
    /** The colours the subareas are drawn in, one after another, so each reads apart from the others. */
    private static final int[] COLORS = {
        0x7FC8A9, 0x9C8FE0, 0xF2B66D, 0x6FB3E0, 0xE080A8, 0xD6C36A, 0x7FD6C8, 0xD08F6F};

    private static UUID colony;
    private static UUID zone;
    /** The zone's ground: the highest cell of each column, by column. */
    private static final Map<Long, Integer> GROUND = new LinkedHashMap<>();
    private static final List<Subarea> SUBAREAS = new ArrayList<>();
    private static final List<Role> ROLES = new ArrayList<>();
    /** The questions asked and not yet answered; an answer to anything else is stale and dropped. */
    private static final Set<Integer> WAITING = new HashSet<>();
    private static int asked;
    private static boolean erase;
    /** The first corner of the rectangle being marked, once it is set down. */
    private static Long corner;
    /** The subarea the first corner fell in, which a stroke set down from there grows instead of crossing. */
    private static String target;

    private ZoneSubareas() {
    }

    private record Role(String id, String label) {
    }

    private record Subarea(String id, String role, String label, Set<Long> columns) {
    }

    /** Whether the book is drawing the subareas of a held zone. */
    public static boolean active() {
        return colony != null && zone != null;
    }

    /** The card of a held zone asked for its subareas: the book takes up drawing them on that zone's ground. */
    public static void open(OpenZoneSubareasPacket packet) {
        colony = packet.colony();
        zone = packet.zone();
        GROUND.clear();
        SUBAREAS.clear();
        ROLES.clear();
        WAITING.clear();
        erase = false;
        corner = null;
        target = null;
        ask("subareas", new JsonObject());
        Draft.say(Component.translatable("folkways.zone.subareas.hint"));
    }

    /** Puts the tool down, keeping nothing of the zone it was drawing. */
    public static void reset() {
        colony = null;
        zone = null;
        GROUND.clear();
        SUBAREAS.clear();
        ROLES.clear();
        WAITING.clear();
        erase = false;
        corner = null;
        target = null;
    }

    /** The tool stands only while the bound book is in hand. */
    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (active() && (minecraft.player == null || HeldBook.bound(minecraft.player).isEmpty())) {
            reset();
        }
    }

    /** An answer to a question about a held zone's subareas. */
    public static void answered(ZonePackets.Answer answer) {
        if (!active() || !WAITING.remove(answer.request())) {
            return;
        }
        JsonObject reply;
        try {
            reply = JsonParser.parseString(answer.body()).getAsJsonObject();
        } catch (RuntimeException unreadable) {
            return;
        }
        if (!reply.has("zone")) {
            Draft.say(refusal(reply));
            return;
        }
        read(reply);
        if (reply.has("applied") && !reply.get("applied").getAsBoolean()) {
            Draft.say(refusal(reply));
        }
    }

    private static void ask(String op, JsonObject body) {
        if (!active()) {
            return;
        }
        body.addProperty("zone", zone.toString());
        int request = ++asked;
        WAITING.add(request);
        PacketDistributor.sendToServer(new ZonePackets.Ask(colony, request, op, body.toString()));
    }

    private static void read(JsonObject reply) {
        if (reply.has("ground") && reply.get("ground").isJsonArray()) {
            GROUND.clear();
            JsonArray ground = reply.getAsJsonArray("ground");
            for (int at = 0; at + 2 < ground.size(); at += 3) {
                GROUND.put(column(ground.get(at).getAsInt(), ground.get(at + 2).getAsInt()),
                    ground.get(at + 1).getAsInt());
            }
        }
        if (reply.has("roles") && reply.get("roles").isJsonArray()) {
            ROLES.clear();
            for (JsonElement each : reply.getAsJsonArray("roles")) {
                JsonObject one = each.getAsJsonObject();
                ROLES.add(new Role(one.get("id").getAsString(), one.get("label").getAsString()));
            }
        }
        if (reply.has("parcels") && reply.get("parcels").isJsonArray()) {
            SUBAREAS.clear();
            for (JsonElement each : reply.getAsJsonArray("parcels")) {
                JsonObject one = each.getAsJsonObject();
                Set<Long> columns = new HashSet<>();
                JsonArray cells = one.getAsJsonArray("cells");
                for (int at = 0; at + 1 < cells.size(); at += 2) {
                    columns.add(column(cells.get(at).getAsInt(), cells.get(at + 1).getAsInt()));
                }
                SUBAREAS.add(new Subarea(one.get("id").getAsString(), one.get("role").getAsString(),
                    one.get("label").getAsString(), columns));
            }
        }
    }

    private static Component refusal(JsonObject reply) {
        String why = reply.has("reason") && reply.get("reason").isJsonPrimitive()
            ? reply.get("reason").getAsString() : "refused";
        return Component.translatable("folkways.zone.subareas.reason." + why);
    }

    // ------------------------------------------------------------------------------------------- the gestures

    /** The book's left click: the first corner of a rectangle, then the second, which is drawn or taken back. */
    public static boolean handleLeftClick() {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (!active() || player == null) {
            return false;
        }
        if (FolkwaysClientGameEvents.sneakDown(player)) {
            if (corner != null) {
                corner = null;
                target = null;
                Draft.say(Component.translatable("folkways.zone.dropped"));
            }
            return true;
        }
        Optional<Long> aimed = aimed(player);
        if (aimed.isEmpty()) {
            return true;
        }
        if (!GROUND.containsKey(aimed.get())) {
            Draft.say(Component.translatable("folkways.zone.subareas.reason.outside_district"));
            return true;
        }
        if (corner == null) {
            corner = aimed.get();
            target = subareaAt(aimed.get()).map(Subarea::id).orElse(null);
            Draft.say(Component.translatable("folkways.zone.subareas.corner"));
            return true;
        }
        Set<Long> stroke = between(corner, aimed.get());
        corner = null;
        if (stroke.isEmpty()) {
            Draft.say(Component.translatable("folkways.zone.subareas.reason.outside_district"));
            return true;
        }
        JsonArray cells = new JsonArray();
        for (long cell : stroke) {
            cells.add(x(cell));
            cells.add(z(cell));
        }
        JsonObject body = new JsonObject();
        body.addProperty("erase", erase);
        if (target != null && !erase) {
            body.addProperty("subarea", target);
        }
        target = null;
        body.add("cells", cells);
        ask("brush", body);
        return true;
    }

    /** The subarea standing on that column, if one does. */
    private static Optional<Subarea> subareaAt(long column) {
        return SUBAREAS.stream().filter(subarea -> subarea.columns().contains(column)).findFirst();
    }

    /** The use key: on a subarea, what role it takes; anywhere else, drawing or erasing. */
    public static boolean handleUse() {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (!active() || player == null) {
            return false;
        }
        Optional<Long> aimed = aimed(player);
        if (aimed.isPresent()) {
            for (Subarea subarea : SUBAREAS) {
                if (subarea.columns().contains(aimed.get())) {
                    openRoles(subarea);
                    return true;
                }
            }
        }
        turn();
        return true;
    }

    /** The wheel: drawing or erasing. */
    public static boolean handleScroll(double delta) {
        if (!active() || delta == 0.0D) {
            return false;
        }
        turn();
        return true;
    }

    private static void turn() {
        erase = !erase;
        Draft.say(Component.translatable(erase ? "folkways.zone.subareas.erase" : "folkways.zone.subareas.draw"));
    }

    private static Optional<Long> aimed(Player player) {
        return Aim.cell(player).map(cell -> column(cell.getX(), cell.getZ()));
    }

    /** The columns of the zone's ground between two corners, both taken in. */
    private static Set<Long> between(long first, long second) {
        Set<Long> columns = new LinkedHashSet<>();
        for (int x = Math.min(x(first), x(second)); x <= Math.max(x(first), x(second)); x++) {
            for (int z = Math.min(z(first), z(second)); z <= Math.max(z(first), z(second)); z++) {
                long cell = column(x, z);
                if (GROUND.containsKey(cell)) {
                    columns.add(cell);
                }
            }
        }
        return columns;
    }

    private static void openRoles(Subarea subarea) {
        LonePanel.open(PANEL, Component.translatable("folkways.zone.subareas.role"), WIDTH, HEIGHT, pane -> {
            UIElement page = Rows.page();
            page.layout(layout -> layout.flexGrow(1).flexShrink(1).minHeight(0));
            UIElement list = new UIElement()
                .layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100).gapAll(1));
            for (Role role : ROLES) {
                list.addChildren(roleRow(pane, subarea, role));
            }
            ScrollerView rows = Rows.fills(Rows.box());
            rows.addScrollViewChild(list);
            return page.addChildren(rows);
        });
    }

    private static UIElement roleRow(Pane pane, Subarea subarea, Role role) {
        Button row = new Button().noText();
        row.layout(layout -> layout.flexDirection(FlexDirection.ROW)
            .widthPercent(100).height(Rows.ROW_HEIGHT).flexShrink(0)
            .alignItems(AlignItems.CENTER).gapAll(Rows.GAP - 1).paddingAll(1));
        row.addClass("folkways_nav");
        row.setOverflowVisible(false);
        Label name = Rows.name(Component.translatable(role.label()));
        row.addChildren(name);
        if (role.id().equals(subarea.role())) {
            row.setActive(false);
        } else {
            row.setOnClick(event -> {
                pane.close();
                JsonObject body = new JsonObject();
                body.addProperty("subarea", subarea.id());
                body.addProperty("role", role.id());
                ask("role", body);
            });
        }
        return row;
    }

    // --------------------------------------------------------------------------------------------- the picture

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || !active()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        VertexConsumer fills = buffers.getBuffer(Layers.FACE_FILL);
        for (int index = 0; index < SUBAREAS.size(); index++) {
            Subarea subarea = SUBAREAS.get(index);
            float[] rgb = rgb(COLORS[Math.floorMod(index, COLORS.length)]);
            for (long cell : subarea.columns()) {
                slab(pose, fills, cell, rgb, TINT);
            }
        }
        if (corner != null) {
            Optional<Long> aimed = aimed(minecraft.player);
            if (aimed.isPresent()) {
                float[] rgb = erase ? RED : WHITE;
                for (long cell : between(corner, aimed.get())) {
                    slab(pose, fills, cell, rgb, PREVIEW_TINT);
                }
            }
        }
        buffers.endBatch(Layers.FACE_FILL);

        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (int index = 0; index < SUBAREAS.size(); index++) {
            outline(pose, lines, SUBAREAS.get(index), rgb(COLORS[Math.floorMod(index, COLORS.length)]), 0.9F);
        }
        if (corner != null) {
            Optional<Long> aimed = aimed(minecraft.player);
            if (aimed.isPresent()) {
                Set<Long> stroke = between(corner, aimed.get());
                Subarea preview = new Subarea("", "", "", stroke);
                outline(pose, lines, preview, erase ? RED : WHITE, 1.0F);
            }
        }
        buffers.endBatch(RenderType.lines());
        pose.popPose();
    }

    private static void slab(PoseStack pose, VertexConsumer fills, long cell, float[] rgb, float alpha) {
        Integer ground = GROUND.get(cell);
        if (ground == null) {
            return;
        }
        double y = ground + 1 + LIFT;
        LevelRenderer.addChainedFilledBoxVertices(pose, fills, x(cell), y, z(cell), x(cell) + 1, y + 0.01D,
            z(cell) + 1, rgb[0], rgb[1], rgb[2], alpha);
    }

    /** The edges of a subarea: each side of a column with no column of the same subarea across it. */
    private static void outline(PoseStack pose, VertexConsumer lines, Subarea subarea, float[] rgb, float alpha) {
        for (long cell : subarea.columns()) {
            Integer ground = GROUND.get(cell);
            if (ground == null) {
                continue;
            }
            double y = ground + 1 + EDGE;
            int x = x(cell);
            int z = z(cell);
            Set<Long> columns = subarea.columns();
            if (!columns.contains(column(x, z - 1))) {
                segment(pose, lines, x, y, z, x + 1, y, z, rgb, alpha);
            }
            if (!columns.contains(column(x, z + 1))) {
                segment(pose, lines, x, y, z + 1, x + 1, y, z + 1, rgb, alpha);
            }
            if (!columns.contains(column(x - 1, z))) {
                segment(pose, lines, x, y, z, x, y, z + 1, rgb, alpha);
            }
            if (!columns.contains(column(x + 1, z))) {
                segment(pose, lines, x + 1, y, z, x + 1, y, z + 1, rgb, alpha);
            }
        }
    }

    private static void segment(PoseStack pose, VertexConsumer lines, double ax, double ay, double az,
            double bx, double by, double bz, float[] rgb, float alpha) {
        float dx = (float) (bx - ax);
        float dy = (float) (by - ay);
        float dz = (float) (bz - az);
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length == 0.0F) {
            return;
        }
        PoseStack.Pose last = pose.last();
        lines.addVertex(last, (float) ax, (float) ay, (float) az).setColor(rgb[0], rgb[1], rgb[2], alpha)
            .setNormal(last, dx / length, dy / length, dz / length);
        lines.addVertex(last, (float) bx, (float) by, (float) bz).setColor(rgb[0], rgb[1], rgb[2], alpha)
            .setNormal(last, dx / length, dy / length, dz / length);
    }

    private static float[] rgb(int color) {
        return new float[]{((color >> 16) & 255) / 255.0F, ((color >> 8) & 255) / 255.0F, (color & 255) / 255.0F};
    }

    private static long column(int x, int z) {
        return (x & 0xFFFFFFFFL) | ((z & 0xFFFFFFFFL) << 32);
    }

    private static int x(long column) {
        return (int) (column & 0xFFFFFFFFL);
    }

    private static int z(long column) {
        return (int) (column >> 32);
    }

    /** The tint of a subarea tests against solid terrain but leaves depth clear for later previews. */
    private static final class Layers extends RenderType {
        static final RenderType FACE_FILL = create("folkways_zone_subarea_fill", DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.TRIANGLE_STRIP, 1536, false, true,
            CompositeState.builder()
                .setShaderState(POSITION_COLOR_SHADER)
                .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                .setWriteMaskState(COLOR_WRITE)
                .createCompositeState(false));

        private Layers(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling,
                boolean sorted, Runnable setup, Runnable clear) {
            super(name, format, mode, size, crumbling, sorted, setup, clear);
        }
    }
}
