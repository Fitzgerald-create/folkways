package io.github.izakyl.folkways.core.build.district.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.build.district.DistrictPackets;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.front.api.Books;
import io.github.izakyl.folkways.core.front.api.ui.OverheadTools;
import io.github.izakyl.folkways.core.front.client.Overhead;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * The client's copy of the colony's districts near the player and of the kinds there are, kept while the view from
 * above builds: asked again every two seconds, and at once after anything the tool sends has been applied.
 */
public final class ClientDistricts {

    private static final int REFRESH_TICKS = 40;
    /** How long an answer is waited for before the question is let go. */
    private static final int PATIENCE_TICKS = 200;

    private record Waiting(Consumer<JsonObject> then, int asked) {
    }

    private static final Map<Integer, Waiting> WAITING = new HashMap<>();
    private static int requests;
    private static int ticks;
    private static int refreshIn;
    private static boolean kindsAsked;
    private static UUID colony;

    private static List<DistrictData.Kind> kinds = List.of();
    private static boolean previews;
    private static boolean realizes;
    private static boolean acts;
    private static List<DistrictData.Plan> near = List.of();
    private static Set<Long> roadMarks = Set.of();
    private static long told;

    private ClientDistricts() {
    }

    // ------------------------------------------------------------------------------------------------ what is known

    static List<DistrictData.Kind> kinds() {
        return kinds;
    }

    static Optional<DistrictData.Kind> kind(ResourceLocation id) {
        return kinds.stream().filter(kind -> kind.id().equals(id)).findFirst();
    }

    /** Whether the server previews a paint without saving it. */
    static boolean previews() {
        return previews;
    }

    /** Whether the server takes how a paint is realised. */
    static boolean realizes() {
        return realizes;
    }

    /** Whether the server pauses, resumes, finishes and deletes districts. */
    static boolean acts() {
        return acts;
    }

    static List<DistrictData.Plan> near() {
        return near;
    }

    /** The ground columns marked as road by the player, packed as x and z pairs. */
    static Set<Long> roadMarks() {
        return roadMarks;
    }

    /** Changes whenever the districts near by are told again. */
    static long told() {
        return told;
    }

    static Optional<DistrictData.Plan> district(UUID id) {
        return near.stream().filter(plan -> plan.id().filter(id::equals).isPresent()).findFirst();
    }

    /** The district whose cells hold that cell. */
    static Optional<DistrictData.Plan> at(SurfaceCell cell) {
        return near.stream().filter(plan -> plan.surfaces().contains(cell))
            .findFirst();
    }

    /** A district and the explicit subarea of it that holds a ground cell. */
    record SubareaHit(DistrictData.Plan district, DistrictData.Subarea subarea) {
    }

    /** The explicit subarea whose cells hold that cell, with the district it belongs to. */
    static Optional<SubareaHit> subareaAt(SurfaceCell cell) {
        long column = Cells.of(cell.x(), cell.z());
        return at(cell).filter(plan -> plan.id().isPresent())
            .flatMap(plan -> plan.subareas().stream()
                .filter(DistrictData.Subarea::explicit)
                .filter(subarea -> subarea.cells().contains(column))
                .map(subarea -> new SubareaHit(plan, subarea))
                .findFirst());
    }

    static Optional<UUID> colony() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player == null ? Optional.empty() : Books.heldColony(minecraft.player);
    }

    /** Whether the view from above is building now, where districts are drawn and painted. */
    static boolean building() {
        return Overhead.activeScreen() && OverheadTools.mode().equals(OverheadTools.BUILD);
    }

    // ------------------------------------------------------------------------------------ read from other packages

    /**
     * The ground cell a ray from {@code from} to {@code to} first strikes, as the tool's pointer finds it; empty when
     * the ray strikes nothing or the client has no level.
     */
    public static Optional<SurfaceCell> cellAt(Vec3 from, Vec3 to, @Nullable Entity looker) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level == null ? Optional.empty() : SurfaceCell.struck(minecraft.level, from, to, looker);
    }

    /** The id of the district whose ground holds that cell, when the client has been told it. */
    public static Optional<UUID> districtAt(SurfaceCell cell) {
        return cell == null ? Optional.empty() : at(cell).flatMap(DistrictData.Plan::id);
    }

    /** The id of the district under a ray from {@code from} to {@code to}, when the ray strikes its ground. */
    public static Optional<UUID> districtUnder(Vec3 from, Vec3 to, @Nullable Entity looker) {
        return cellAt(from, to, looker).flatMap(ClientDistricts::districtAt);
    }

    /** What the district of that id is called, as its kind is called. */
    public static Optional<Component> title(UUID id) {
        return id == null ? Optional.empty() : district(id).map(plan -> DistrictData.Kind.title(plan.kind()));
    }

    /** The box around the district of that id, when the client has been told its cells. */
    public static Optional<AABB> bounds(UUID id) {
        return id == null ? Optional.empty() : district(id).flatMap(DistrictData.Plan::bounds);
    }

    // ------------------------------------------------------------------------------------------------- asking

    /** Asks the server; {@code then} hears the answer on the client thread, or nothing if none comes in time. */
    static boolean ask(String op, JsonObject body, Consumer<JsonObject> then) {
        Optional<UUID> held = colony();
        if (held.isEmpty() || Minecraft.getInstance().getConnection() == null) {
            return false;
        }
        int request = ++requests;
        WAITING.put(request, new Waiting(then, ticks));
        PacketDistributor.sendToServer(new DistrictPackets.Ask(held.get(), request, op, body.toString()));
        return true;
    }

    public static void answered(DistrictPackets.Answer answer) {
        JsonObject reply;
        try {
            reply = JsonParser.parseString(answer.body()).getAsJsonObject();
        } catch (RuntimeException unreadable) {
            return;
        }
        switch (answer.op()) {
            case "kinds" -> {
                kinds = DistrictData.kinds(reply);
                previews = reply.has("preview") && reply.get("preview").getAsBoolean();
                realizes = reply.has("realize") && reply.get("realize").getAsBoolean();
                acts = reply.has("actions") && reply.get("actions").getAsBoolean();
            }
            case "nearby" -> {
                told(reply.get("districts"));
                toldRoadMarks(reply.get("roadMarks"));
            }
            default -> {
                if (reply.has("nearby")) {
                    told(reply.get("nearby"));
                }
                if (reply.has("roadMarks")) {
                    toldRoadMarks(reply.get("roadMarks"));
                }
            }
        }
        Waiting waiting = WAITING.remove(answer.request());
        if (waiting != null) {
            waiting.then().accept(reply);
        }
    }

    private static void told(JsonElement districts) {
        if (districts == null || !districts.isJsonArray()) {
            return;
        }
        List<DistrictData.Plan> read = new ArrayList<>();
        districts.getAsJsonArray().forEach(element ->
            DistrictData.plan(element, Optional.empty()).filter(plan -> plan.id().isPresent()).ifPresent(read::add));
        near = List.copyOf(read);
        told++;
    }

    private static void toldRoadMarks(JsonElement marks) {
        if (marks == null || !marks.isJsonArray()) {
            return;
        }
        java.util.Set<Long> read = new java.util.HashSet<>();
        var array = marks.getAsJsonArray();
        for (int at = 0; at + 1 < array.size(); at += 2) {
            read.add(Cells.of(array.get(at).getAsInt(), array.get(at + 1).getAsInt()));
        }
        roadMarks = java.util.Set.copyOf(read);
        told++;
    }

    /** Asks for the districts near by now, rather than at the next refresh. */
    static void refresh() {
        refreshIn = 0;
    }

    /** Asks for the kinds again, as after a data pack reload. */
    static void askKinds() {
        kindsAsked = ask("kinds", new JsonObject(), reply -> { });
    }

    static void tick() {
        ticks++;
        WAITING.entrySet().removeIf(entry -> ticks - entry.getValue().asked() > PATIENCE_TICKS);
        Optional<UUID> held = colony();
        if (held.isEmpty()) {
            if (colony != null) {
                reset();
            }
            return;
        }
        if (!held.get().equals(colony)) {
            reset();
            colony = held.get();
        }
        if (!Overhead.activeScreen()) {
            return;
        }
        if (!kindsAsked) {
            askKinds();
        }
        if (--refreshIn <= 0) {
            refreshIn = REFRESH_TICKS;
            ask("nearby", new JsonObject(), reply -> { });
        }
    }

    static void reset() {
        WAITING.clear();
        kinds = List.of();
        near = List.of();
        roadMarks = Set.of();
        kindsAsked = false;
        previews = false;
        realizes = false;
        acts = false;
        refreshIn = 0;
        colony = null;
        told++;
    }
}
