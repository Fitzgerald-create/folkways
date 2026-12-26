package io.github.izakyl.folkways.core.build.district;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.build.RoadMarks;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.build.draft.Face;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Books;
import io.github.izakyl.folkways.core.front.api.TraitEffectText;
import io.github.izakyl.folkways.core.front.engine.Enrollments;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.item.api.ItemFilter;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.core.state.api.OperationRegistry;
import io.github.izakyl.folkways.core.state.api.StateContext;
import io.github.izakyl.folkways.core.state.api.StateRegistry;
import io.github.izakyl.folkways.core.state.api.ToolReply;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server's side of the district tool in the view from above. It only hands the player's strokes and presses to
 * the colony's state operations ({@code paint_district}, {@code district_action}) with the player as the actor, and
 * reads back what the colony's districts are; it decides nothing itself. Arguments the operation does not declare
 * are left out, so a server that does not preview or act yet says so instead of applying what was only looked at.
 */
final class DistrictDesk {

    private static final Logger LOGGER = LoggerFactory.getLogger("folkways-districts");
    static final String PAINT = "paint_district";
    static final String ACTION = "district_action";
    /** How far from the player the districts are told, in blocks. */
    private static final int NEARBY = 512;

    private DistrictDesk() {
    }

    static void asked(ServerPlayer player, DistrictPackets.Ask ask) {
        Optional<Colony> colony = Books.actingFor(player, ask.colony());
        if (colony.isEmpty()) {
            answer(player, ask, refusal("no_colony"));
            return;
        }
        JsonObject body;
        try {
            body = ask.body().isEmpty() ? new JsonObject() : JsonParser.parseString(ask.body()).getAsJsonObject();
        } catch (RuntimeException unreadable) {
            answer(player, ask, refusal("invalid_arguments"));
            return;
        }
        switch (ask.op()) {
            case "kinds" -> answer(player, ask, kinds());
            case "nearby" -> answer(player, ask, nearby(player, colony.get()));
            case "stats" -> answer(player, ask, DistrictStats.reply(player.serverLevel(), colony.get(), body));
            case "ground" -> answer(player, ask, ground(player.serverLevel(), colony.get(), body));
            case "paint" -> paint(player, colony.get(), body).thenAccept(reply -> answer(player, ask, reply));
            case "act" -> act(player, colony.get(), body).thenAccept(reply -> answer(player, ask, reply));
            case "subarea" -> answer(player, ask, subarea(player, colony.get(), body));
            case "subarea_states" -> answer(player, ask, subareaStates(player, colony.get(), body));
            case "subarea_state" -> answer(player, ask, subareaState(player, colony.get(), body));
            case "subarea_plan" -> answer(player, ask, subareaPlan(player, colony.get(), body));
            case "subarea_traits" -> answer(player, ask, subareaTraits(player, colony.get(), body));
            case "roads" -> answer(player, ask, roads(player, colony.get(), body));
            default -> answer(player, ask, refusal("invalid_arguments"));
        }
    }

    private static void answer(ServerPlayer player, DistrictPackets.Ask ask, JsonObject reply) {
        player.getServer().execute(() -> PacketDistributor.sendToPlayer(player,
            new DistrictPackets.Answer(ask.request(), ask.op(), reply.toString())));
    }

    private static JsonObject refusal(String reason) {
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", false);
        reply.addProperty("reason", reason);
        return reply;
    }

    // ------------------------------------------------------------------------------------------ the kinds there are

    static JsonObject kinds() {
        JsonObject reply = new JsonObject();
        JsonArray kinds = new JsonArray();
        DistrictKinds.all().values().stream().sorted(java.util.Comparator.comparing(kind -> kind.id().toString()))
            .forEach(kind -> {
                JsonObject entry = new JsonObject();
                entry.addProperty("id", kind.id().toString());
                entry.addProperty("layer", kind.layer().name().toLowerCase(Locale.ROOT));
                entry.addProperty("group", DistrictContents.category(kind.id()).id().toString());
                String style = DistrictSettings.style(kind, new net.minecraft.nbt.CompoundTag());
                entry.add("knobs", schema(kind, style));
                JsonObject variants = new JsonObject();
                kind.knobs().find("style").filter(Schema.Setting.Choice.class::isInstance)
                    .map(Schema.Setting.Choice.class::cast).ifPresent(choice -> choice.options().forEach(option ->
                        variants.add(option.toString(), schema(kind, option.getPath()))));
                entry.add("variants", variants);
                JsonArray roles = new JsonArray();
                kind.roles().keySet().stream().sorted().forEach(roles::add);
                entry.add("roles", roles);
                kinds.add(entry);
            });
        reply.add("kinds", kinds);
        Set<String> paint = declared(PAINT);
        reply.addProperty("preview", paint.contains("preview"));
        reply.addProperty("realize", paint.contains("realize"));
        reply.addProperty("actions", !declared(ACTION).isEmpty());
        return reply;
    }

    private static JsonArray schema(DistrictKind kind, String style) {
        Schema schema = DistrictSettings.schema(kind, style);
        var patterns = DistrictSettings.patterns(kind, style);
        JsonArray settings = new JsonArray();
        for (Schema.Setting setting : schema.settings()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("key", setting.key());
            entry.addProperty("name", setting.nameKey());
            Face face = kind.knobs().find(setting.key()).isPresent() ? kind.face()
                : patterns.get(setting.key()).face();
            JsonObject words = new JsonObject();
            face.words().forEach((language, dictionary) -> {
                JsonObject local = new JsonObject();
                dictionary.forEach((key, word) -> {
                    if (key.equals(setting.key()) || key.startsWith(setting.key() + ".")) {
                        local.addProperty(key, word);
                    }
                });
                words.add(language, local);
            });
            entry.add("words", words);
            JsonArray offered = new JsonArray();
            for (Face.Option option : face.offered(setting.key())) {
                JsonObject each = new JsonObject();
                each.addProperty("key", option.key());
                option.icon().ifPresent(icon -> each.addProperty("icon", icon.toString()));
                offered.add(each);
            }
            entry.add("offered", offered);
            entry.addProperty("icon", setting.icon().toString());
            switch (setting) {
                case Schema.Setting.Flag flag -> {
                    entry.addProperty("type", "flag");
                    entry.addProperty("default", flag.byDefault());
                }
                case Schema.Setting.Count count -> {
                    entry.addProperty("type", "count");
                    entry.addProperty("min", count.min());
                    entry.addProperty("max", count.max());
                    entry.addProperty("default", count.byDefault());
                }
                case Schema.Setting.Hours ignored -> throw new IllegalArgumentException("Colony-only setting");
                case Schema.Setting.Choice choice -> {
                    entry.addProperty("type", "choice");
                    JsonArray options = new JsonArray();
                    choice.options().forEach(option -> options.add(option.toString()));
                    entry.add("options", options);
                    entry.addProperty("default", choice.byDefault().toString());
                }
                case Schema.Setting.Items items -> {
                    entry.addProperty("type", "items");
                    JsonArray held = new JsonArray();
                    items.byDefault().stream().map(ItemFilter::write).forEach(held::add);
                    entry.add("default", held);
                    entry.addProperty("single", items.single());
                    entry.addProperty("blocks", items.blocks());
                }
            }
            settings.add(entry);
        }
        return settings;
    }

    /** The arguments an operation declares, none when it is not registered. */
    private static Set<String> declared(String operation) {
        return StateRegistry.STATES.operations().specs().stream()
            .filter(spec -> spec.tool().id().equals(operation))
            .findFirst()
            .map(spec -> spec.tool().schema().getAsJsonObject("properties"))
            .map(properties -> properties.keySet().stream().collect(Collectors.toUnmodifiableSet()))
            .orElse(Set.of());
    }

    // ------------------------------------------------------------------------------------------------- operations

    private static CompletableFuture<JsonObject> paint(ServerPlayer player, Colony colony, JsonObject body) {
        Set<String> declared = declared(PAINT);
        boolean preview = body.has("preview") && body.get("preview").getAsBoolean();
        if (preview && !declared.contains("preview")) {
            JsonObject reply = refusal("preview_unavailable");
            reply.addProperty("preview", true);
            return CompletableFuture.completedFuture(reply);
        }
        JsonObject args = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : body.entrySet()) {
            if (declared.contains(entry.getKey())) {
                args.add(entry.getKey(), entry.getValue());
            }
        }
        args.addProperty("dimension", player.level().dimension().location().toString());
        return run(player, colony, PAINT, args).thenApplyAsync(reply -> {
            reply.addProperty("preview", preview);
            if (!preview && applied(reply)) {
                clipSubareas(player.serverLevel(), colony, args, reply);
                addNearby(reply, player, colony);
            }
            return reply;
        }, player.getServer());
    }

    /** Clips the subareas stored for every district a paint changed back inside the district's new ground. */
    private static void clipSubareas(ServerLevel level, Colony colony, JsonObject args, JsonObject reply) {
        Set<UUID> changed = new LinkedHashSet<>();
        if (reply.has("districts") && reply.get("districts").isJsonArray()) {
            for (JsonElement element : reply.getAsJsonArray("districts")) {
                if (!element.isJsonObject() || !element.getAsJsonObject().has("id")) {
                    continue;
                }
                try {
                    changed.add(UUID.fromString(element.getAsJsonObject().get("id").getAsString()));
                } catch (RuntimeException malformed) {
                    // An entry without a readable id names no district to clip.
                }
            }
        }
        if (args.has("id") && args.get("id").isJsonPrimitive()) {
            try {
                changed.add(UUID.fromString(args.get("id").getAsString()));
            } catch (RuntimeException malformed) {
                // A malformed request id names no district to clip.
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        for (District district : Districts.all(colony)) {
            if (changed.contains(district.id())) {
                Subareas.clip(level, colony, district);
            }
        }
    }

    private static CompletableFuture<JsonObject> act(ServerPlayer player, Colony colony, JsonObject body) {
        return run(player, colony, ACTION, body).thenApplyAsync(reply -> {
            addNearby(reply, player, colony);
            return reply;
        }, player.getServer());
    }

    private static void addNearby(JsonObject reply, ServerPlayer player, Colony colony) {
        JsonObject near = nearby(player, colony);
        reply.add("nearby", near.get("districts"));
        reply.add("roadMarks", near.get("roadMarks"));
    }

    private static CompletableFuture<JsonObject> run(ServerPlayer player, Colony colony, String operation,
            JsonObject args) {
        try {
            var plan = StateRegistry.STATES.operations().prepare(StateContext.forPlayer(player, colony),
                operation, args);
            return plan.apply().get().handle((reply, failure) -> failure == null ? reply.data()
                : failed(failure));
        } catch (RuntimeException failure) {
            return CompletableFuture.completedFuture(failed(failure));
        }
    }

    private static JsonObject failed(Throwable failure) {
        ToolReply error = OperationRegistry.error(failure);
        JsonObject data = error.data();
        String code = data.has("code") ? data.get("code").getAsString()
            : data.has("error") ? data.get("error").getAsString() : "invalid_arguments";
        if (code.startsWith("unsupported_action")) {
            code = "unsupported";
        }
        if (!(failure instanceof OperationRegistry.Refused)) {
            LOGGER.debug("district operation failed", failure);
        }
        JsonObject reply = refusal(code);
        if (data.has("message")) {
            reply.addProperty("message", data.get("message").getAsString());
        }
        return reply;
    }

    private static boolean applied(JsonObject reply) {
        return reply.has("applied") && reply.get("applied").getAsBoolean();
    }

    // ------------------------------------------------------------------------------------------------ subareas

    private static JsonObject subarea(ServerPlayer player, Colony colony, JsonObject body) {
        if (!body.has("id") || !body.has("cells")) {
            return refusal("invalid_arguments");
        }
        java.util.UUID id;
        try {
            id = java.util.UUID.fromString(body.get("id").getAsString());
        } catch (RuntimeException unreadable) {
            return refusal("invalid_arguments");
        }
        District district = Districts.all(colony).stream().filter(record -> record.id().equals(id))
            .findFirst().orElse(null);
        if (district == null) {
            return refusal("unknown_district");
        }
        ServerLevel level = player.getServer() == null ? null : player.getServer()
            .getLevel(ResourceKey.create(Registries.DIMENSION, district.dimension()));
        if (level == null) {
            return refusal("invalid_arguments");
        }
        if (!body.get("cells").isJsonPrimitive() || body.get("cells").getAsString().isEmpty()) {
            return refusal("invalid_arguments");
        }
        Set<Cell> cells = new java.util.HashSet<>();
        String written = body.get("cells").getAsString();
        for (String pair : written.split(";")) {
            String[] parts = pair.split(",");
            if (parts.length != 2 || cells.size() >= MOST_MARK_CELLS) {
                return refusal("invalid_arguments");
            }
            try {
                cells.add(new Cell(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])));
            } catch (NumberFormatException unreadable) {
                return refusal("invalid_arguments");
            }
        }
        boolean erase = body.has("erase") && body.get("erase").getAsBoolean();
        String subarea = null;
        if (body.has("subarea") && body.get("subarea").isJsonPrimitive()) {
            subarea = body.get("subarea").getAsString();
        }
        boolean preview = body.has("preview") && body.get("preview").isJsonPrimitive()
            && body.get("preview").getAsBoolean();
        if (preview) {
            Subareas.BrushPreview plan = Subareas.preview(level, colony, district, cells, erase, subarea);
            JsonObject reply = new JsonObject();
            reply.addProperty("applied", plan.allowed());
            if (!plan.allowed()) {
                reply.addProperty("reason", plan.reason().isEmpty() ? "refused" : plan.reason());
            }
            reply.add("cells", packed(plan.cells()));
            return reply;
        }
        Subareas.Outcome outcome = Subareas.brush(level, colony, district, cells, erase, subarea);
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", outcome.applied());
        if (!outcome.applied()) {
            reply.addProperty("reason", outcome.reason().isEmpty() ? "refused" : outcome.reason());
        }
        addNearby(reply, player, colony);
        return reply;
    }

    /** The states an explicit subarea may be given, as the configuration of its parent facility offers them. */
    private static JsonObject subareaStates(ServerPlayer player, Colony colony, JsonObject body) {
        if (!body.has("id") || !body.has("subarea")) {
            return refusal("invalid_arguments");
        }
        District district = district(colony, body);
        if (district == null) {
            return refusal("unknown_district");
        }
        ServerLevel level = levelOf(player, district);
        if (level == null) {
            return refusal("invalid_arguments");
        }
        Optional<Parcel> held = Subareas.explicit(level, colony, district, body.get("subarea").getAsString());
        if (held.isEmpty()) {
            return refusal("unknown_subarea");
        }
        Parcel subarea = held.get();
        boolean building = SubareaStates.underConstruction(level, colony, district, subarea);
        boolean rebuilding = SubareaBuilds.rebuilding(colony, district.id(), subarea);
        // Shape comparison happens only here, when the menu is opened, and never while orders are still out.
        boolean stale = !building && SubareaBuilds.stale(level, colony, district.id(), subarea);
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", true);
        reply.addProperty("subarea", subarea.id());
        reply.addProperty("area", Subareas.area(subarea));
        reply.addProperty("under_construction", building);
        reply.addProperty("stale", stale);
        reply.addProperty("replaces_structure", SubareaBuilds.record(colony, district.id(), subarea.id()).isPresent());
        subarea.kind().ifPresent(kind -> reply.addProperty("state", kind.toString()));
        subarea.kind().flatMap(SubareaKindConfigs::of)
            .ifPresent(config -> reply.addProperty("kind_label", config.label()));
        addForm(reply, SubareaStyles.read(level, district, subarea));
        SubareaPlans.view(level, colony, district, subarea.id())
            .ifPresent(plan -> reply.add("crop_plan", plan));
        addTraits(reply, colony, district, subarea.id(), level);
        JsonArray states = new JsonArray();
        for (SubareaKindConfig state : SubareaStates.candidates(district)) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", state.id().toString());
            entry.addProperty("label", state.label());
            state.icon().ifPresent(icon -> entry.addProperty("icon", icon.toString()));
            state.role().ifPresent(role -> entry.addProperty("role", role.toString()));
            entry.addProperty("build", state.build().isPresent());
            state.build().ifPresent(build -> entry.addProperty("structure", build.structure().toString()));
            entry.addProperty("files", state.build()
                .filter(build -> SubareaBuilds.planner(build.structure()).isPresent()).isPresent());
            entry.addProperty("min_cells", state.areaRule().minCells());
            entry.addProperty("max_cells", state.areaRule().maxCells());
            entry.addProperty("auto_split", state.areaRule().autoSplit());
            entry.addProperty("rectangle_only", state.rectangleOnly());
            entry.addProperty("current", subarea.kind().filter(state.id()::equals).isPresent());
            String reason = building ? "under_construction"
                : SubareaStates.refused(level, colony, district, subarea, state, rebuilding).orElse("");
            entry.addProperty("disabled", !reason.isEmpty());
            entry.addProperty("reason", reason);
            states.add(entry);
        }
        reply.add("states", states);
        return reply;
    }

    /** The read-only trait summary of one explicit subarea, as its module reports it now. */
    private static JsonObject subareaTraits(ServerPlayer player, Colony colony, JsonObject body) {
        if (!body.has("id") || !body.has("subarea") || !body.get("subarea").isJsonPrimitive()) {
            return refusal("invalid_arguments");
        }
        District district = district(colony, body);
        if (district == null) {
            return refusal("unknown_district");
        }
        ServerLevel level = levelOf(player, district);
        if (level == null) {
            return refusal("invalid_arguments");
        }
        String subarea = body.get("subarea").getAsString();
        if (Subareas.explicit(level, colony, district, subarea).isEmpty()) {
            return refusal("unknown_subarea");
        }
        Optional<SubareaTraits.Summary> summary = SubareaTraits.read(colony, district, subarea);
        if (summary.isEmpty()) {
            return refusal("traits_unavailable");
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", true);
        reply.addProperty("subarea", subarea);
        summary.get().style().ifPresent(style -> reply.addProperty("style", style));
        addTraits(reply, summary.get(), SubareaTraits.quota(colony, district, subarea, level));
        return reply;
    }

    /** Adds a subarea's trait summary to a reply or a subarea entry when its module reports one. */
    private static void addTraits(JsonObject target, Colony colony, District district, String subarea,
            ServerLevel level) {
        SubareaTraits.read(colony, district, subarea).ifPresent(summary ->
            addTraits(target, summary, SubareaTraits.quota(colony, district, subarea, level)));
    }

    private static void addTraits(JsonObject target, SubareaTraits.Summary summary,
            Optional<SubareaTraits.Quota> quota) {
        JsonArray traits = new JsonArray();
        for (SubareaTraits.Row row : summary.rows()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("chain", row.chain());
            entry.addProperty("node", row.node());
            entry.addProperty("tier", row.tier());
            entry.addProperty("total", row.total());
            traits.add(entry);
        }
        target.add("traits", traits);
        JsonArray effects = new JsonArray();
        for (TraitEffectText.Effect effect : summary.effects()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("stat", effect.stat());
            entry.addProperty("value", effect.value());
            entry.addProperty("percent", effect.percent());
            effects.add(entry);
        }
        target.add("effects", effects);
        target.addProperty("locked", summary.locked());
        summary.next().ifPresent(next -> target.addProperty("next", next));
        summary.scenery().ifPresent(scenery -> {
            JsonObject points = new JsonObject();
            points.addProperty("own", scenery.own());
            points.addProperty("farm_bonus", scenery.farmBonus());
            target.add("scenery", points);
        });
        quota.ifPresent(found -> {
            JsonObject shed = new JsonObject();
            shed.addProperty("active", true);
            shed.addProperty("used", found.used());
            shed.addProperty("cap", found.cap());
            target.add("shed", shed);
        });
    }

    /** Writes a state into an explicit subarea, as the right-click menu asks. */
    private static JsonObject subareaState(ServerPlayer player, Colony colony, JsonObject body) {
        if (!body.has("id") || !body.has("subarea") || !body.has("state")) {
            return refusal("invalid_arguments");
        }
        District district = district(colony, body);
        if (district == null) {
            return refusal("unknown_district");
        }
        ServerLevel level = levelOf(player, district);
        if (level == null) {
            return refusal("invalid_arguments");
        }
        ResourceLocation state = ResourceLocation.tryParse(body.get("state").getAsString());
        if (state == null) {
            return refusal("invalid_arguments");
        }
        boolean rebuild = body.has("rebuild") && body.get("rebuild").isJsonPrimitive()
            && body.get("rebuild").getAsBoolean();
        SubareaStates.Outcome outcome = SubareaStates.apply(level, colony, district,
            body.get("subarea").getAsString(), state, rebuild);
        // A player has a subarea's ground finished at once only in creative, as Build now is.
        String realize = body.has("realize") && body.get("realize").isJsonPrimitive()
            ? body.get("realize").getAsString() : "";
        boolean planted = false;
        if (outcome.applied() && realize.equals("print") && player.isCreative()) {
            planted = completeSubareas(level, colony, district, state);
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", outcome.applied());
        if (!outcome.applied()) {
            reply.addProperty("reason", outcome.reason().isEmpty() ? "refused" : outcome.reason());
        }
        reply.addProperty("filed", outcome.filed());
        reply.addProperty("split", outcome.split());
        reply.addProperty("planted", planted);
        Optional<SubareaKindConfig.Build> asks = SubareaKindConfigs.of(state)
            .flatMap(SubareaKindConfig::build);
        reply.addProperty("wants", asks.isPresent());
        reply.addProperty("files", asks
            .filter(build -> SubareaBuilds.planner(build.structure()).isPresent()).isPresent());
        asks.ifPresent(build -> reply.addProperty("structure", build.structure().toString()));
        addNearby(reply, player, colony);
        return reply;
    }

    /**
     * Asks the field's own kinds to realize at once the subareas that just took this state, and says whether any of
     * them actually sowed or tilled ground; a non-cropping state (storage, homestead, fallow) plants nothing.
     */
    private static boolean completeSubareas(ServerLevel level, Colony colony, District district,
            ResourceLocation state) {
        DistrictKind kind = DistrictKinds.find(district.kind()).orElse(null);
        if (kind == null || kind.field() == null) {
            return false;
        }
        List<Parcel> written = Subareas.of(level, colony, district).subareas().stream()
            .filter(parcel -> parcel.kind().filter(state::equals).isPresent()).toList();
        if (written.isEmpty()) {
            return false;
        }
        var zone = ColonyFront.of(colony).zone(district.id()).orElse(null);
        if (zone == null) {
            return false;
        }
        boolean planted = false;
        for (var holding : Enrollments.kinds(colony, kind.field())) {
            planted |= holding.plantsSubareas(zone, written);
            holding.completeSubareas(level, zone, written);
        }
        return planted;
    }

    /**
     * Reads or stores one parcel's crop plan: {@code action} is {@code get} (the plan now, the crops the host
     * accepts and their approximate days to maturity) or {@code set} (a plan from its kind, crops, group, trigger
     * and per-step periods). A plan the host cannot take is refused whole.
     */
    private static JsonObject subareaPlan(ServerPlayer player, Colony colony, JsonObject body) {
        if (!body.has("id") || !body.has("subarea") || !body.get("subarea").isJsonPrimitive()) {
            return refusal("invalid_arguments");
        }
        District district = district(colony, body);
        if (district == null) {
            return refusal("unknown_district");
        }
        ServerLevel level = levelOf(player, district);
        if (level == null) {
            return refusal("invalid_arguments");
        }
        String subarea = body.get("subarea").getAsString();
        String action = body.has("action") && body.get("action").isJsonPrimitive()
            ? body.get("action").getAsString() : "get";
        switch (action) {
            case "get" -> {
                java.util.Optional<JsonObject> plan = SubareaPlans.view(level, colony, district, subarea);
                if (plan.isEmpty()) {
                    return refusal("not_planable");
                }
                JsonObject reply = new JsonObject();
                reply.addProperty("applied", true);
                reply.addProperty("subarea", subarea);
                reply.add("crop_plan", plan.get());
                JsonArray crops = new JsonArray();
                for (ResourceLocation crop : SubareaPlans.crops(level, colony, district)) {
                    crops.add(crop.toString());
                }
                reply.add("crops", crops);
                JsonObject maturity = new JsonObject();
                for (Map.Entry<ResourceLocation, Integer> step
                        : SubareaPlans.maturityDays(level, colony, district).entrySet()) {
                    maturity.addProperty(step.getKey().toString(), step.getValue());
                }
                reply.add("maturity_days", maturity);
                return reply;
            }
            case "set" -> {
                return subareaPlanSet(player, colony, level, district, subarea, body);
            }
            default -> {
                return refusal("invalid_arguments");
            }
        }
    }

    private static JsonObject subareaPlanSet(ServerPlayer player, Colony colony, ServerLevel level, District district,
            String subarea, JsonObject body) {
        CropPlan plan;
        try {
            if (!body.has("kind") || !body.get("kind").isJsonPrimitive()) {
                return refusal("invalid_plan");
            }
            String asked = body.get("kind").getAsString();
            if ("nursery".equalsIgnoreCase(asked)) {
                return refusal("nursery_retired");
            }
            CropPlan.Kind kind = CropPlan.Kind.parse(asked);
            java.util.List<ResourceLocation> crops = new java.util.ArrayList<>();
            if (body.has("crops")) {
                if (!body.get("crops").isJsonArray()) {
                    return refusal("invalid_plan");
                }
                for (JsonElement element : body.getAsJsonArray("crops")) {
                    if (!element.isJsonPrimitive()) {
                        return refusal("invalid_plan");
                    }
                    ResourceLocation crop = ResourceLocation.tryParse(element.getAsString());
                    if (crop == null) {
                        return refusal("invalid_plan");
                    }
                    crops.add(crop);
                }
            }
            int group = body.has("group") && body.get("group").isJsonPrimitive() ? body.get("group").getAsInt() : 0;
            CropPlan.Trigger trigger = body.has("trigger") && body.get("trigger").isJsonPrimitive()
                ? CropPlan.Trigger.parse(body.get("trigger").getAsString()) : CropPlan.Trigger.HARVEST;
            List<Integer> periods = new ArrayList<>();
            if (kind == CropPlan.Kind.ROTATION) {
                if (body.has("periods")) {
                    if (!body.get("periods").isJsonArray()) {
                        return refusal("invalid_plan");
                    }
                    for (JsonElement element : body.getAsJsonArray("periods")) {
                        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
                            return refusal("invalid_plan");
                        }
                        periods.add(element.getAsInt());
                    }
                } else {
                    int period = body.has("period") && body.get("period").isJsonPrimitive()
                        ? body.get("period").getAsInt() : 1;
                    for (int index = 0; index < crops.size(); index++) {
                        periods.add(period);
                    }
                }
            } else {
                group = 0;
                trigger = CropPlan.Trigger.HARVEST;
            }
            boolean preferPremium = body.has("prefer_premium") && body.get("prefer_premium").isJsonPrimitive()
                && body.get("prefer_premium").getAsBoolean();
            plan = new CropPlan(kind, crops, group, trigger, periods, preferPremium);
        } catch (RuntimeException invalid) {
            return refusal("invalid_plan");
        }
        SubareaPlans.Outcome outcome = SubareaPlans.apply(level, colony, district, subarea, plan);
        return subareaPlanReply(player, colony, level, district, subarea, outcome);
    }

    private static JsonObject subareaPlanReply(ServerPlayer player, Colony colony, ServerLevel level, District district,
            String subarea, SubareaPlans.Outcome outcome) {
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", outcome.applied());
        if (!outcome.applied()) {
            reply.addProperty("reason", outcome.reason());
        }
        SubareaPlans.view(level, colony, district, subarea)
            .ifPresent(plan -> reply.add("crop_plan", plan));
        if (outcome.applied()) {
            addNearby(reply, player, colony);
        }
        return reply;
    }

    private static District district(Colony colony, JsonObject body) {
        java.util.UUID id;
        try {
            id = java.util.UUID.fromString(body.get("id").getAsString());
        } catch (RuntimeException unreadable) {
            return null;
        }
        return Districts.all(colony).stream().filter(record -> record.id().equals(id)).findFirst().orElse(null);
    }

    private static ServerLevel levelOf(ServerPlayer player, District district) {
        return player.getServer() == null ? null
            : player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, district.dimension()));
    }

    // ------------------------------------------------------------------------------------------------ road marks

    private static JsonObject roads(ServerPlayer player, Colony colony, JsonObject body) {
        if (!body.has("cells") || !body.get("cells").isJsonPrimitive()
                || body.get("cells").getAsString().isEmpty()) {
            return refusal("invalid_arguments");
        }
        Set<Cell> cells = new java.util.HashSet<>();
        for (String pair : body.get("cells").getAsString().split(";")) {
            String[] parts = pair.split(",");
            if (parts.length != 2 || cells.size() >= MOST_MARK_CELLS) {
                return refusal("invalid_arguments");
            }
            try {
                cells.add(new Cell(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])));
            } catch (NumberFormatException unreadable) {
                return refusal("invalid_arguments");
            }
        }
        boolean erase = body.has("erase") && body.get("erase").getAsJsonPrimitive().isBoolean()
            && body.get("erase").getAsBoolean();
        RoadMarks.Outcome outcome = RoadMarks.paint(player.serverLevel(), colony, cells, erase);
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", outcome.applied());
        if (!outcome.applied()) {
            reply.addProperty("reason", outcome.reason().isEmpty() ? "refused" : outcome.reason());
        }
        outcome.road().ifPresent(id -> reply.addProperty("road", id.toString()));
        addNearby(reply, player, colony);
        return reply;
    }

    // ------------------------------------------------------------------------------------- the ground under the tool

    /** The most columns one question about the ground may ask after. */
    static final int MOST_GROUND = 4096;
    /** The most cells one manual subdistrict mark stroke may carry. */
    private static final int MOST_MARK_CELLS = 16_384;

    /**
     * What keeps the columns asked after from being built on, for the tool to mark: each flawed column as its x, z
     * and the index of its flaw among {@code names}. Columns of chunks the server does not hold are left out.
     */
    static JsonObject ground(ServerLevel level, Colony colony, JsonObject body) {
        Set<Cell> cells = new java.util.HashSet<>();
        String written = body.has("cells") ? body.get("cells").getAsString() : "";
        for (String pair : written.isEmpty() ? new String[0] : written.split(";")) {
            String[] parts = pair.split(",");
            if (parts.length != 2 || cells.size() >= MOST_GROUND) {
                return refusal("invalid_arguments");
            }
            try {
                cells.add(new Cell(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])));
            } catch (NumberFormatException unreadable) {
                return refusal("invalid_arguments");
            }
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", true);
        JsonArray names = new JsonArray();
        for (GroundReadiness.Flaw flaw : GroundReadiness.Flaw.values()) {
            names.add(flaw.key());
        }
        reply.add("names", names);
        JsonArray loaded = new JsonArray();
        cells.removeIf(cell -> !level.hasChunkAt(cell.x(), cell.z()));
        cells.forEach(cell -> {
            loaded.add(cell.x());
            loaded.add(cell.z());
        });
        reply.add("loaded", loaded);
        JsonArray flaws = new JsonArray();
        DistrictGroundwork.flaws(level, cells, DistrictGroundwork.held(colony, level)).forEach((cell, flaw) -> {
            flaws.add(cell.x());
            flaws.add(cell.z());
            flaws.add(flaw.ordinal());
        });
        reply.add("flaws", flaws);
        return reply;
    }

    // ------------------------------------------------------------------------------------- the districts near by

    /**
     * The districts in the player's dimension near them: their cells and plan as the colony keeps them, with what the
     * state tree reads of them now (each lot's state, how they are being realised, how far they have got).
     */
    static JsonObject nearby(ServerPlayer player, Colony colony) {
        String dimension = player.level().dimension().location().toString();
        int px = player.getBlockX();
        int pz = player.getBlockZ();
        List<District> near = Districts.all(colony).stream()
            .filter(district -> district.dimension().toString().equals(dimension))
            .filter(district -> district.cells().stream().anyMatch(cell ->
                Math.abs(cell.x() - px) <= NEARBY && Math.abs(cell.z() - pz) <= NEARBY))
            .toList();
        JsonArray districts = new JsonArray();
        ServerLevel nearbyLevel = player.serverLevel();
        List<SubareaBuilds.OpenOrder> openOrders = SubareaBuilds.openOrders(colony, nearbyLevel);
        for (District district : near) {
            JsonObject view = new JsonObject();
            view.addProperty("id", district.id().toString());
            view.addProperty("kind", district.kind().toString());
            DistrictKinds.find(district.kind()).ifPresent(kind -> {
                view.addProperty("layer", kind.layer().name().toLowerCase(Locale.ROOT));
                addLotRule(view, player, colony, district, kind);
            });
            view.addProperty("knobs", district.knobs().toString());
            JsonArray surfaces = new JsonArray();
            for (int coordinate : District.packSurfaces(district.cells())) {
                surfaces.add(coordinate);
            }
            view.add("surfaces", surfaces);
            JsonArray excluded = new JsonArray();
            for (int coordinate : District.packSurfaces(district.atlas().excluded())) {
                excluded.add(coordinate);
            }
            view.add("excluded", excluded);
            view.add("cells", packed(district.floorCells()));
            view.add("streets", packed(district.plan().streets()));
            view.add("connections", packed(district.plan().connections()));
            JsonArray crossings = new JsonArray();
            district.plan().crossings().keySet().stream().sorted().forEach(cell -> {
                crossings.add(cell.x());
                crossings.add(cell.z());
            });
            view.add("crossings", crossings);
            Subareas.Listing listing = Subareas.of(nearbyLevel, colony, district);
            JsonArray subareas = new JsonArray();
            if (listing.divided()) {
                SubareaBuilds.Activity activity = SubareaBuilds.activity(district.id(), openOrders);
                for (Parcel subarea : listing.subareas()) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("id", subarea.id());
                    entry.addProperty("explicit", listing.explicit()
                        && !subarea.id().equals(ZoneParts.DEFAULT_ID));
                    entry.addProperty("area", Subareas.area(subarea));
                    entry.addProperty("role", subarea.role().toString());
                    subarea.kind().ifPresent(kind -> entry.addProperty("kind", kind.toString()));
                    subarea.kind().flatMap(SubareaKindConfigs::of)
                        .ifPresent(config -> entry.addProperty("kind_label", config.label()));
                    addForm(entry, SubareaStyles.read(nearbyLevel, district, subarea));
                    SubareaPlans.view(nearbyLevel, colony, district, subarea.id())
                        .ifPresent(plan -> entry.add("crop_plan", plan));
                    addTraits(entry, colony, district, subarea.id(), nearbyLevel);
                    entry.addProperty("under_construction", activity.underConstruction(nearbyLevel, subarea));
                    Set<Cell> columns = new TreeSet<>();
                    JsonArray subareaSurfaces = new JsonArray();
                    JsonArray blocks = new JsonArray();
                    for (SubareaCell cell : subarea.subareaCells()) {
                        BlockPos at = cell.block();
                        columns.add(new Cell(at.getX(), at.getZ()));
                        if (cell.face().isPresent()) {
                            subareaSurfaces.add(at.getX());
                            subareaSurfaces.add(at.getY());
                            subareaSurfaces.add(at.getZ());
                            subareaSurfaces.add(cell.face().get().get3DDataValue());
                        } else {
                            blocks.add(at.getX());
                            blocks.add(at.getY());
                            blocks.add(at.getZ());
                        }
                    }
                    entry.add("cells", packed(columns));
                    entry.add("surfaces", subareaSurfaces);
                    entry.add("blocks", blocks);
                    subareas.add(entry);
                }
            }
            view.add("subareas", subareas);
            if (!listing.explicit()) {
                SubareaPlans.view(nearbyLevel, colony, district, ZoneParts.DEFAULT_ID)
                    .ifPresent(plan -> view.add("crop_plan", plan));
            }
            var status = DistrictStats.status(colony, district, player.serverLevel());
            JsonArray lots = new JsonArray();
            for (int index = 0; index < district.plan().lots().size(); index++) {
                var lot = district.plan().lots().get(index);
                JsonObject entry = new JsonObject();
                JsonArray rect = new JsonArray();
                rect.add(lot.rect().x());
                rect.add(lot.rect().z());
                rect.add(lot.rect().width());
                rect.add(lot.rect().depth());
                entry.add("rect", rect);
                entry.addProperty("facing", lot.facing().getName());
                entry.addProperty("normal", lot.normal().getName());
                JsonArray anchors = new JsonArray();
                for (int coordinate : District.packSurfaces(lot.anchors())) {
                    anchors.add(coordinate);
                }
                entry.add("anchors", anchors);
                entry.addProperty("role", lot.role());
                entry.addProperty("state", status.lots().get(index));
                lots.add(entry);
            }
            view.add("lots", lots);
            view.addProperty("realize", status.realize());
            view.add("progress", status.progress());
            view.add("maintenance", status.maintenance());
            districts.add(view);
        }
        JsonArray roadMarks = new JsonArray();
        RoadMarks.cells(colony, player.level().dimension().location()).forEach(cell -> {
            roadMarks.add(cell.x());
            roadMarks.add(cell.z());
        });
        JsonObject reply = new JsonObject();
        reply.add("districts", districts);
        reply.add("roadMarks", roadMarks);
        return reply;
    }

    /**
     * Adds what a kind that plans lots asks of its ground: the least lot size and street width, and when it planned
     * no lot at all, the leading reason read from its floor: too small, too narrow or shallow for the least lot, or
     * no side touching a road. Read on demand with the nearby list; nothing extra is stored.
     */
    private static void addLotRule(JsonObject view, ServerPlayer player, Colony colony, District district,
            DistrictKind kind) {
        if (kind.roles().isEmpty()) {
            return;
        }
        DistrictPlanner.Parameters rule = kind.lots();
        JsonObject limits = new JsonObject();
        limits.addProperty("minWidth", rule.lotWidth().min());
        limits.addProperty("maxWidth", rule.lotWidth().max());
        limits.addProperty("minDepth", rule.lotDepth().min());
        limits.addProperty("maxDepth", rule.lotDepth().max());
        limits.addProperty("areaMin", rule.lotAreaMin());
        limits.addProperty("streetWidth", rule.streetWidth());
        view.add("lotRule", limits);
        if (district.plan().lots().isEmpty()) {
            Set<Cell> ground = district.floorCells();
            view.addProperty("lotGap", lotGap(ground, kind, roadFrontage(player.serverLevel(), colony, ground)));
        }
    }

    /** The leading reason a kind that plans lots planned none, from the district floor and its road frontage. */
    static String lotGap(Set<Cell> ground, DistrictKind kind, boolean frontage) {
        return lotGap(ground, kind.lots(), frontage);
    }

    /** The same reading for a district on the server, as its facility panels show when it planned no lot. */
    static String lotGap(ServerLevel level, Colony colony, District district, DistrictKind kind) {
        Set<Cell> ground = district.floorCells();
        return lotGap(ground, kind, roadFrontage(level, colony, ground));
    }

    /** The same reading against explicit lot parameters, so the rule can be checked without a loaded data pack. */
    static String lotGap(Set<Cell> ground, DistrictPlanner.Parameters rule, boolean frontage) {
        int minWidth = rule.lotWidth().min();
        int minDepth = rule.lotDepth().min();
        int least = Math.max(rule.lotAreaMin(), minWidth * minDepth);
        if (ground.size() < least) {
            return "area";
        }
        if (!fitsLot(ground, minWidth, minDepth) && !fitsLot(ground, minDepth, minWidth)) {
            return "size";
        }
        return frontage ? "size" : "frontage";
    }

    private static boolean roadFrontage(ServerLevel level, Colony colony, Set<Cell> ground) {
        return Roads.touchesAny(Districts.roads(colony, level), ground);
    }

    /** Whether an axis-aligned rectangle of this width and depth lies wholly on the ground. */
    private static boolean fitsLot(Set<Cell> ground, int width, int depth) {
        if (ground.isEmpty()) {
            return false;
        }
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Cell cell : ground) {
            minX = Math.min(minX, cell.x());
            minZ = Math.min(minZ, cell.z());
            maxX = Math.max(maxX, cell.x());
            maxZ = Math.max(maxZ, cell.z());
        }
        int wide = maxX - minX + 1;
        int tall = maxZ - minZ + 1;
        if (width > wide || depth > tall) {
            return false;
        }
        int[][] prefix = new int[wide + 1][tall + 1];
        for (Cell cell : ground) {
            prefix[cell.x() - minX + 1][cell.z() - minZ + 1]++;
        }
        for (int x = 1; x <= wide; x++) {
            for (int z = 1; z <= tall; z++) {
                prefix[x][z] += prefix[x - 1][z] + prefix[x][z - 1] - prefix[x - 1][z - 1];
            }
        }
        int want = width * depth;
        for (int x = 0; x + width <= wide; x++) {
            for (int z = 0; z + depth <= tall; z++) {
                int sum = prefix[x + width][z + depth] - prefix[x][z + depth]
                    - prefix[x + width][z] + prefix[x][z];
                if (sum == want) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Writes a subarea's read-only current form into a reply entry. */
    private static void addForm(JsonObject entry, SubareaStyles.Reading form) {
        form.style().ifPresent(style -> entry.addProperty("current_style", style));
        form.label().ifPresent(label -> entry.addProperty("current_style_label", label));
        entry.addProperty("missing_structure", form.missingStructure());
    }

    private static JsonArray packed(Set<Cell> cells) {
        JsonArray packed = new JsonArray();
        new TreeSet<>(cells).forEach(cell -> {
            packed.add(cell.x());
            packed.add(cell.z());
        });
        return packed;
    }
}
