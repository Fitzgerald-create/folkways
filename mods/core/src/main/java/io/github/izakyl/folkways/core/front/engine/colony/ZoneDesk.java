package io.github.izakyl.folkways.core.front.engine.colony;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.authority.ColonyAuthority;
import io.github.izakyl.folkways.core.front.engine.net.ZonePackets;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The server side of a held zone's subareas, as the book asks about them: what a zone holds and the roles its
 * subareas may take, a stroke that draws or erases one, and the role one is given. Every question names the zone it
 * is about, and a zone the player's colony does not hold in the level they stand in is unknown.
 */
public final class ZoneDesk {

    /** The most cells one stroke may lay, so that what a client sends stays small. */
    private static final int MOST_CELLS = 16_384;

    private ZoneDesk() {
    }

    /** Answers one question about a held zone's subareas; nothing is sent when the player keeps no such colony. */
    public static void asked(ServerPlayer player, ZonePackets.Ask ask) {
        Optional<ColonyAuthority> authority = ColonyAuthority.forColony(player, ask.colony());
        if (authority.isEmpty()) {
            return;
        }
        Colony colony = authority.get().colony();
        ServerLevel level = player.serverLevel();
        JsonObject body = read(ask.body());
        JsonObject reply = switch (ask.op()) {
            case "subareas" -> listing(colony, level, body, true);
            case "brush" -> brush(colony, level, body);
            case "role" -> role(colony, level, body);
            default -> refusal("invalid_arguments");
        };
        PacketDistributor.sendToPlayer(player, new ZonePackets.Answer(ask.request(), ask.op(), reply.toString()));
    }

    private static JsonObject listing(Colony colony, ServerLevel level, JsonObject body, boolean ground) {
        ColonyZone zone = zone(colony, level, body);
        if (zone == null) {
            return refusal("unknown_zone");
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", true);
        reply.addProperty("zone", zone.id().toString());
        if (ground) {
            reply.add("ground", ground(zone));
        }
        JsonArray roles = new JsonArray();
        for (ResourceLocation role : Subareas.roles(zone)) {
            JsonObject one = new JsonObject();
            one.addProperty("id", role.toString());
            one.addProperty("label", label(role));
            roles.add(one);
        }
        reply.add("roles", roles);
        JsonArray parcels = new JsonArray();
        for (Parcel parcel : Subareas.explicit(zone)) {
            JsonObject one = new JsonObject();
            one.addProperty("id", parcel.id());
            one.addProperty("role", parcel.role().toString());
            one.addProperty("label", label(parcel.role()));
            one.addProperty("area", Subareas.area(parcel));
            Set<Cell> columns = new TreeSet<>();
            for (SubareaCell cell : parcel.subareaCells()) {
                columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
            }
            JsonArray cells = new JsonArray();
            columns.forEach(column -> {
                cells.add(column.x());
                cells.add(column.z());
            });
            one.add("cells", cells);
            parcels.add(one);
        }
        reply.add("parcels", parcels);
        return reply;
    }

    private static JsonObject brush(Colony colony, ServerLevel level, JsonObject body) {
        ColonyZone zone = zone(colony, level, body);
        if (zone == null) {
            return refusal("unknown_zone");
        }
        Set<Cell> cells = cells(body);
        if (cells.isEmpty() || cells.size() > MOST_CELLS) {
            return refusal("invalid_arguments");
        }
        boolean erase = body.has("erase") && body.get("erase").isJsonPrimitive()
            && body.get("erase").getAsBoolean();
        String subarea = body.has("subarea") && body.get("subarea").isJsonPrimitive()
            ? body.get("subarea").getAsString() : null;
        Subareas.Outcome outcome = Subareas.brush(level, colony, zone, cells, erase, subarea);
        return told(colony, level, body, outcome);
    }

    private static JsonObject role(Colony colony, ServerLevel level, JsonObject body) {
        ColonyZone zone = zone(colony, level, body);
        if (zone == null) {
            return refusal("unknown_zone");
        }
        if (!body.has("subarea") || !body.get("subarea").isJsonPrimitive()
                || !body.has("role") || !body.get("role").isJsonPrimitive()) {
            return refusal("invalid_arguments");
        }
        ResourceLocation wanted = ResourceLocation.tryParse(body.get("role").getAsString());
        Subareas.Outcome outcome = Subareas.role(level, colony, zone, body.get("subarea").getAsString(), wanted);
        return told(colony, level, body, outcome);
    }

    /** What the zone holds after a change, with what the change did and why it was refused. */
    private static JsonObject told(Colony colony, ServerLevel level, JsonObject body, Subareas.Outcome outcome) {
        JsonObject reply = listing(colony, level, body, false);
        reply.addProperty("applied", outcome.applied());
        if (!outcome.applied()) {
            reply.addProperty("reason", outcome.reason());
        }
        return reply;
    }

    private static ColonyZone zone(Colony colony, ServerLevel level, JsonObject body) {
        if (!body.has("zone") || !body.get("zone").isJsonPrimitive()) {
            return null;
        }
        try {
            UUID id = UUID.fromString(body.get("zone").getAsString());
            return ColonyFront.of(colony).zonesIn(level).stream()
                .filter(zone -> zone.id().equals(id)).findFirst().orElse(null);
        } catch (IllegalArgumentException unreadable) {
            return null;
        }
    }

    /** The zone's ground as the book reads it: the highest cell of each column, as x, y, z runs. */
    private static JsonArray ground(ColonyZone zone) {
        Map<Cell, Integer> highest = new TreeMap<>();
        for (BlockPos cell : zone.cells()) {
            highest.merge(new Cell(cell.getX(), cell.getZ()), cell.getY(), Math::max);
        }
        JsonArray array = new JsonArray();
        highest.forEach((column, y) -> {
            array.add(column.x());
            array.add(y);
            array.add(column.z());
        });
        return array;
    }

    private static Set<Cell> cells(JsonObject body) {
        Set<Cell> cells = new LinkedHashSet<>();
        if (!body.has("cells") || !body.get("cells").isJsonArray()) {
            return cells;
        }
        JsonArray array = body.getAsJsonArray("cells");
        for (int at = 0; at + 1 < array.size(); at += 2) {
            try {
                cells.add(new Cell(array.get(at).getAsInt(), array.get(at + 1).getAsInt()));
            } catch (RuntimeException unreadable) {
                return new LinkedHashSet<>();
            }
        }
        return cells;
    }

    /** The translation key a parcel role is shown under; a module names its own roles in its own language files. */
    private static String label(ResourceLocation role) {
        return "folkways.parcel.role." + role.getNamespace() + "." + role.getPath();
    }

    private static JsonObject read(String body) {
        try {
            return JsonParser.parseString(body).getAsJsonObject();
        } catch (RuntimeException unreadable) {
            return new JsonObject();
        }
    }

    private static JsonObject refusal(String reason) {
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", false);
        reply.addProperty("reason", reason);
        return reply;
    }
}
