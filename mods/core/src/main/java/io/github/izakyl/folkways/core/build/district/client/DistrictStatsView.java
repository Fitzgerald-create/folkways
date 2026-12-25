package io.github.izakyl.folkways.core.build.district.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * The figures part of a district's card: who lives there, which facilities stand there and what was made there, as
 * the server reads them from the world. It asks again every little while the card is shown; the server answers from
 * its cache until something there changes.
 */
final class DistrictStatsView {
    private static final String KEY = "folkways.district.card.stats.";
    private static final String CARD = "folkways.district.card.";
    private static final int ASK_TICKS = 100;

    private record Group(ResourceLocation kind, boolean held, int count, int invalid) {
    }

    private record Made(ResourceLocation item, long count) {
    }

    private record Stats(int residents, int facilities, int invalid, List<Group> groups, List<Made> made) {
    }

    private record Shortfall(String criterion, int current, int target) {
    }

    private record Upgrade(int level, Component mainline, boolean surveyed, boolean top, List<Shortfall> shortfalls) {
    }

    private final UUID id;
    private Stats stats;
    private Upgrade upgrade;
    private Object signature;
    private long askedAt = Long.MIN_VALUE / 2;
    private boolean asking;

    DistrictStatsView(UUID id) {
        this.id = id;
    }

    /** What the card compares to know whether to draw again. */
    Object signature() {
        return signature;
    }

    void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        long now = minecraft.level.getGameTime();
        // An answer that never came is asked for again, a while later.
        if (now >= askedAt && now - askedAt < (asking ? ASK_TICKS * 4L : ASK_TICKS)) {
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("id", id.toString());
        askedAt = now;
        asking = ClientDistricts.ask("stats", body, reply -> {
            asking = false;
            if (DistrictTool.applied(reply)) {
                stats = read(reply);
                upgrade = readUpgrade(reply);
                signature = new Object[] { stats, upgrade };
            }
        });
    }

    /**
     * Adds the facility's upgrade read at the top of the card, when its kind offers one: its level, current mainline
     * and the criteria the next level lacks. Returns how many rows they take.
     */
    int header(UIElement stack) {
        if (upgrade == null) {
            return 0;
        }
        Component next;
        if (!upgrade.surveyed()) {
            next = Component.translatable(CARD + "upgrade.pending");
        } else if (upgrade.top()) {
            next = Component.translatable(CARD + "upgrade.top");
        } else {
            next = Component.translatable(CARD + "upgrade.next", upgrade.shortfalls().size());
        }
        stack.addChildren(Rows.text(Component.translatable(CARD + "upgrade.summary",
            Component.translatable(CARD + "upgrade.level", upgrade.level()), upgrade.mainline(), next)));
        int rows = 1;
        if (!upgrade.shortfalls().isEmpty()) {
            MutableComponent list = Component.empty();
            List<Shortfall> gaps = upgrade.shortfalls();
            for (int index = 0; index < gaps.size(); index++) {
                if (index > 0) {
                    list.append(Component.translatable(CARD + "upgrade.separator"));
                }
                Shortfall gap = gaps.get(index);
                list.append(Component.translatable(CARD + "upgrade.gap",
                    Component.translatableWithFallback("folkways.room.card." + gap.criterion(), gap.criterion()),
                    gap.current(), gap.target()));
            }
            stack.addChildren(Rows.note(Component.translatable(CARD + "upgrade.gaps", list)));
            rows++;
        }
        return rows;
    }

    /** Adds the figures to the card and returns how many rows they take. */
    int rows(UIElement stack) {
        if (stats == null) {
            return 0;
        }
        int rows = 0;
        stack.addChildren(Rows.heading(Component.translatable(KEY + "title")));
        stack.addChildren(Rows.figure(Component.translatable(KEY + "residents"),
            Component.literal(Integer.toString(stats.residents()))));
        stack.addChildren(Rows.figure(Component.translatable(KEY + "facilities"),
            stats.invalid() == 0 ? Component.literal(Integer.toString(stats.facilities()))
                : Component.translatable(KEY + "facilities.invalid", stats.facilities(), stats.invalid())));
        rows += 3;
        for (Group group : stats.groups()) {
            UIElement row = Rows.row();
            Component count = group.invalid() == 0 ? Component.literal(Integer.toString(group.count()))
                : Component.translatable(KEY + "facilities.invalid", group.count(), group.invalid());
            row.addChildren(Rows.name(kindName(group)), Rows.value(count));
            stack.addChildren(row);
            rows++;
        }
        if (stats.made().isEmpty()) {
            stack.addChildren(Rows.note(Component.translatable("folkways.card.made.none")));
            rows++;
        } else {
            stack.addChildren(Rows.note(Component.translatable("folkways.card.made")));
            rows++;
            for (Made made : stats.made()) {
                ItemStack item = BuiltInRegistries.ITEM.get(made.item()).getDefaultInstance();
                UIElement row = Rows.row();
                row.addChildren(Rows.icon(item), Rows.name(item.getHoverName()),
                    Rows.value(Component.literal(Long.toString(made.count()))));
                stack.addChildren(row);
                rows++;
            }
        }
        return rows;
    }

    // As the colony book names the kind: a drawn facility by its delegation, any other by its listing kind.
    private static Component kindName(Group group) {
        ResourceLocation kind = group.kind();
        return group.held()
            ? Component.translatable("folkways.delegation." + kind.getNamespace() + "." + kind.getPath())
            : Component.translatableWithFallback(
                "folkways.book.facilities.kind." + kind.getNamespace() + "." + kind.getPath(), kind.toString());
    }

    private static Stats read(JsonObject reply) {
        List<Group> groups = new ArrayList<>();
        for (JsonElement element : DistrictData.array(reply, "groups")) {
            if (element.isJsonObject()) {
                JsonObject group = element.getAsJsonObject();
                ResourceLocation kind = ResourceLocation.tryParse(DistrictData.string(group, "kind", ""));
                if (kind != null) {
                    groups.add(new Group(kind, group.has("held") && group.get("held").getAsBoolean(),
                        DistrictData.integer(group, "count", 0), DistrictData.integer(group, "invalid", 0)));
                }
            }
        }
        List<Made> made = new ArrayList<>();
        for (JsonElement element : DistrictData.array(reply, "made")) {
            if (element.isJsonObject()) {
                JsonObject entry = element.getAsJsonObject();
                ResourceLocation item = ResourceLocation.tryParse(DistrictData.string(entry, "item", ""));
                if (item != null && entry.has("count")) {
                    made.add(new Made(item, entry.get("count").getAsLong()));
                }
            }
        }
        return new Stats(DistrictData.integer(reply, "residents", 0), DistrictData.integer(reply, "facilities", 0),
            DistrictData.integer(reply, "invalid", 0), List.copyOf(groups), List.copyOf(made));
    }

    private static Upgrade readUpgrade(JsonObject reply) {
        if (!reply.has("upgrade") || !reply.get("upgrade").isJsonObject()) {
            return null;
        }
        JsonObject found = reply.getAsJsonObject("upgrade");
        Component mainline = Component.empty();
        if (found.has("mainline") && found.get("mainline").isJsonPrimitive()) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level != null) {
                Component parsed = Component.Serializer.fromJson(found.get("mainline").getAsString(),
                    minecraft.level.registryAccess());
                if (parsed != null) {
                    mainline = parsed;
                }
            }
        }
        List<Shortfall> shortfalls = new ArrayList<>();
        for (JsonElement element : DistrictData.array(found, "shortfalls")) {
            if (element.isJsonObject()) {
                JsonObject gap = element.getAsJsonObject();
                String criterion = DistrictData.string(gap, "criterion", "");
                if (!criterion.isEmpty()) {
                    shortfalls.add(new Shortfall(criterion, DistrictData.integer(gap, "current", 0),
                        DistrictData.integer(gap, "target", 0)));
                }
            }
        }
        return new Upgrade(DistrictData.integer(found, "level", 0), mainline,
            found.has("surveyed") && found.get("surveyed").getAsBoolean(),
            found.has("top") && found.get("top").getAsBoolean(), List.copyOf(shortfalls));
    }
}
