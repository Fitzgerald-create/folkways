package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.SubareaTexts;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.card.client.CardLines;
import io.github.izakyl.folkways.core.card.client.GroupList;
import io.github.izakyl.folkways.core.card.net.GroupReply;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.FacilityGroups;
import io.github.izakyl.folkways.core.facility.api.Operators;
import io.github.izakyl.folkways.core.front.engine.operation.SettingsDraft;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.core.front.api.ui.Inks;
import io.github.izakyl.folkways.core.front.api.ui.Pages;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyScopes;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.front.engine.colony.PanelFacilities;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The colony's facilities as the book lists them: each one's name, icon and kind, the status line that says most
 * (what stands in its way, else its first), and where it is. The server reads them at most once a second for each page
 * that lists them; the client draws each as a row that opens the facility's card, or shows its place.
 */
final class BookFacilities {
    static final int MOST = 512;
    private static final int PERIOD = 20;
    private static final int TITLE_SHARE = 40;
    private static final int TITLE_SHUT = 60;
    static final int TROUBLE = Inks.BAD;
    static final ResourceLocation DEFINED = ResourceLocation.fromNamespaceAndPath("folkways_core", "defined");
    private static final ResourceLocation DISTRICT = ResourceLocation.withDefaultNamespace("grass_block");
    private static final ResourceLocation FACILITY = ResourceLocation.withDefaultNamespace("lever");

    /**
     * One facility; {@code grouped} when it can be put in a group, {@code in} the one it is in;
     * {@code shut} when its access list lets nobody in. A district has no card. A district that shows its
     * subareas carries them in order as its own child rows.
     */
    record Entry(UUID id, Component title, ResourceLocation icon, ResourceLocation kind, Component kindName,
                 FixedGroup group, Optional<Line> line, boolean trouble, Optional<BlockPos> at, int categories,
                 ResourceLocation kindIcon, boolean grouped, Optional<UUID> in, boolean district, boolean shut,
                 List<Subarea> subareas) {
    }

    /** One subarea shown under its district on the facilities page: its id, its name and its status line. */
    record Subarea(String id, Component label, Component line) {
    }

    /**
     * A fixed fork classification of a facility row on the facilities page (zones, routes, blocks, districts, kept
     * and defined), used only to filter the page's own list. It is not a player-made group: those are the upstream
     * {@link FacilityGroups} and {@code ResidentGroups} models carried on {@link Entry#grouped()},
     * {@link Entry#in()} and {@link Listing#groups()}.
     */
    enum FixedGroup {
        ZONES("grass_block"),
        ROUTES("rail"),
        BLOCKS("bricks"),
        DISTRICTS("grass_block"),
        KEPT("repeater"),
        DEFINED("writable_book");

        private final ResourceLocation icon;

        FixedGroup(String icon) {
            this.icon = ResourceLocation.withDefaultNamespace(icon);
        }

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        ResourceLocation icon() {
            return icon;
        }

        static FixedGroup of(Operating operating) {
            if (operating instanceof DistrictFacilities.DistrictFacility) {
                return DISTRICTS;
            }
            if (operating instanceof HeldFacilities.Held held) {
                return switch (held.delegation().shape().gesture()) {
                    case BOX -> ZONES;
                    case LINE -> ROUTES;
                    case POINT -> BLOCKS;
                };
            }
            return operating.kind().equals(BookFacilities.DEFINED) ? DEFINED : KEPT;
        }

        static FixedGroup parse(String key) {
            for (FixedGroup group : values()) {
                if (group.key().equals(key)) {
                    return group;
                }
            }
            return KEPT;
        }
    }

    /** What a page last heard: the facilities it lists, how many more there were, and the colony they belong to. */
    record Listing(UUID colony, List<Entry> entries, int more, GroupList groups) {
        static final Listing NONE = new Listing(new UUID(0, 0), List.of(), 0, GroupList.NONE);
    }

    /** The server side of one page's listing, read again once its period has passed. */
    static final class Reader {
        private final Predicate<ResourceLocation> kinds;
        private long readAt = -PERIOD;
        private Tag read = new CompoundTag();
        private FacilityGroups grouped;
        private Operators listed;
        private final boolean drafted;

        /** {@code drafted} reads what the player's draft would make of the colony. */
        Reader(boolean drafted) {
            this.drafted = drafted;
            this.kinds = kind -> true;
        }

        Reader() {
            this(kind -> true);
        }

        Reader(ResourceLocation only) {
            this(only::equals);
        }

        private Reader(Predicate<ResourceLocation> kinds) {
            this.kinds = kinds;
            this.drafted = false;
        }

        private Reader(Predicate<ResourceLocation> kinds, boolean drafted) {
            this.kinds = kinds;
            this.drafted = drafted;
        }

        static Reader without(ResourceLocation kind) {
            return new Reader(other -> !other.equals(kind));
        }

        static Reader without(ResourceLocation kind, boolean drafted) {
            return new Reader(other -> !other.equals(kind), drafted);
        }

        Tag tag(Player player) {
            Optional<Colony> colony = Pages.colonyOf(player);
            Optional<ServerLevel> level = Pages.levelOf(player);
            if (colony.isEmpty() || level.isEmpty()) {
                return new CompoundTag();
            }
            MinecraftServer server = level.get().getServer();
            long now = server.getTickCount();
            // Names and groups a player just changed show without waiting for the period.
            Colony view = drafted ? SettingsDraft.view(player, colony.get()) : colony.get();
            FacilityGroups groups = FacilityGroups.read(view);
            Operators operators = Operators.read(view);
            if (now - readAt >= PERIOD || now < readAt || groups != grouped || operators != listed) {
                readAt = now;
                grouped = groups;
                listed = operators;
                read = BookFacilities.tag(player.registryAccess(), view.id(), read(server, view, kinds),
                    GroupReply.groups(view));
            }
            return read;
        }
    }

    private BookFacilities() {
    }

    /** The facilities a page lists, troubled ones first; a module's book sections and its settings are not. */
    static List<Entry> read(MinecraftServer server, Colony colony, Predicate<ResourceLocation> kinds) {
        List<Entry> entries = new ArrayList<>();
        for (Operating operating : Operations.shown(colony)) {
            if (operating instanceof ColonyScopes.Scope || operating instanceof PanelFacilities.Section) {
                continue;
            }
            if (!kinds.test(operating.kind())) {
                continue;
            }
            entries.add(entry(server, colony, operating));
        }
        // districts are listed as DistrictFacilities operatings; no separate raw rows here
        entries.sort(Comparator.comparing((Entry entry) -> !entry.trouble())
            .thenComparing(entry -> entry.kind().toString()));
        return entries;
    }

    /** How a facility names its kind in lists and in the unified detail shell. */
    static Component kindName(Operating operating) {
        ResourceLocation kind = operating.kind();
        var leisure = LeisureFamilies.of(kind);
        if (leisure.isPresent()) {
            return Component.translatable(leisure.get().name());
        }
        if (operating instanceof DistrictFacilities.DistrictFacility district) {
            return district.kindName();
        }
        return operating instanceof HeldFacilities.Held held
            ? held.kindName()
            : Component.translatableWithFallback(
                "folkways.book.facilities.kind." + kind.getNamespace() + "." + kind.getPath(), kind.toString());
    }

    private static Entry entry(MinecraftServer server, Colony colony, Operating operating) {
        ResourceLocation kind = operating.kind();
        Component kindName = kindName(operating);
        List<Line> lines = List.of();
        boolean invalid = false;
        Optional<BlockPos> at = Optional.empty();
        ServerLevel level = null;
        try {
            at = Optional.of(operating.facility().site().cell());
            ServerLevel loaded = operating.loaded(server).orElse(null);
            level = loaded;
            if (loaded != null) {
                invalid = operating.facility().invalidReason(loaded).isPresent();
                Map<String, Value> taken = new LinkedHashMap<>();
                operating.facility().readings(loaded)
                    .forEach((name, reading) -> reading.read(loaded).ifPresent(value -> taken.put(name, value)));
                lines = operating.panelLines(loaded, taken);
            }
        } catch (RuntimeException unreadable) {
            lines = List.of();
        }
        List<Line> told = lines;
        Optional<Line> blocked = told.stream().filter(Line.Blocked.class::isInstance).findFirst();
        Optional<Line> chips = told.stream().filter(Line.Chips.class::isInstance).findFirst();
        Optional<Line> line = blocked.<Line>or(() -> chips).or(() -> told.stream().findFirst());
        FixedGroup group = FixedGroup.of(operating);
        boolean trouble = invalid || blocked.isPresent();
        List<Subarea> subareas = subareas(level, colony, operating);
        return new Entry(operating.id(), operating.shownTitle(colony), operating.shownIcon(colony).orElse(FACILITY), kind,
            kindName, group, line, trouble, at, categories(operating, group, trouble),
            operating.icon().orElse(FACILITY), operating.operatorAssignment(),
            FacilityGroups.read(colony).groupOf(operating.id()).map(FacilityGroups.Group::id), false,
            operating.operatorAssignment() && Operators.read(colony).access(operating.id(), true).value().shut(),
            subareas);
    }

    /** The subareas a district shows, read when its ground is loaded; a district that is whole has none. */
    private static List<Subarea> subareas(ServerLevel level, Colony colony, Operating operating) {
        if (level == null || !(operating instanceof DistrictFacilities.DistrictFacility district)) {
            return List.of();
        }
        try {
            return SubareaTexts.shown(level, colony, district.district()).stream()
                .map(shown -> new Subarea(shown.id(), shown.label(), shown.line()))
                .toList();
        } catch (RuntimeException unreadable) {
            return List.of();
        }
    }

    /** The filter bits a row matches: the instance's categories, area records and current trouble. */
    private static int categories(Operating operating, FixedGroup group, boolean trouble) {
        EnumSet<FacilityCatalog.Category> categories = FacilityCatalog.categories(operating);
        if (group == FixedGroup.ZONES || group == FixedGroup.ROUTES || group == FixedGroup.DISTRICTS) {
            categories.add(FacilityCatalog.Category.AREAS);
        }
        if (trouble) {
            categories.add(FacilityCatalog.Category.PROBLEMS);
        }
        int mask = 0;
        for (FacilityCatalog.Category category : categories) {
            mask |= category.bit();
        }
        return mask;
    }

    static Tag tag(RegistryAccess access, UUID colony, List<Entry> entries, ListTag groups) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("colony", colony);
        tag.put("groups", groups);
        ListTag list = new ListTag();
        for (Entry entry : entries.subList(0, Math.min(MOST, entries.size()))) {
            CompoundTag row = new CompoundTag();
            row.putUUID("id", entry.id());
            row.put("title", Pages.text(access, entry.title()));
            row.putString("icon", entry.icon().toString());
            row.putString("kind", entry.kind().toString());
            row.put("kindName", Pages.text(access, entry.kindName()));
            row.putBoolean("trouble", entry.trouble());
            row.putInt("categories", entry.categories());
            row.putString("kindIcon", entry.kindIcon().toString());
            row.putBoolean("grouped", entry.grouped());
            row.putBoolean("district", entry.district());
            row.putBoolean("shut", entry.shut());
            if (!entry.subareas().isEmpty()) {
                ListTag parts = new ListTag();
                for (Subarea part : entry.subareas()) {
                    CompoundTag child = new CompoundTag();
                    child.putString("id", part.id());
                    child.put("label", Pages.text(access, part.label()));
                    child.put("line", Pages.text(access, part.line()));
                    parts.add(child);
                }
                row.put("subareas", parts);
            }
            entry.in().ifPresent(group -> row.putUUID("in", group));
            entry.at().ifPresent(at -> row.putLong("at", at.asLong()));
            entry.line().ifPresent(line -> {
                var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
                try {
                    Line.encodeAll(buffer, List.of(line), 1);
                    byte[] bytes = new byte[buffer.readableBytes()];
                    buffer.readBytes(bytes);
                    row.putByteArray("line", bytes);
                } finally {
                    buffer.release();
                }
            });
            list.add(row);
        }
        tag.put("entries", list);
        tag.putInt("more", Math.max(0, entries.size() - MOST));
        return tag;
    }

    static Listing parse(RegistryAccess access, Tag tag) {
        if (!(tag instanceof CompoundTag data) || !data.hasUUID("colony")) {
            return Listing.NONE;
        }
        List<Entry> entries = new ArrayList<>();
        for (Tag each : data.getList("entries", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) each;
            Optional<Line> line = Optional.empty();
            if (row.contains("line")) {
                var buffer = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(row.getByteArray("line")), access);
                try {
                    line = Line.decodeAll(buffer, 1).stream().findFirst();
                } catch (RuntimeException malformed) {
                    line = Optional.empty();
                } finally {
                    buffer.release();
                }
            }
            ResourceLocation icon = ResourceLocation.tryParse(row.getString("icon"));
            ResourceLocation kind = ResourceLocation.tryParse(row.getString("kind"));
            ResourceLocation kindIcon = ResourceLocation.tryParse(row.getString("kindIcon"));
            List<Subarea> subareas = new ArrayList<>();
            for (Tag partTag : row.getList("subareas", Tag.TAG_COMPOUND)) {
                CompoundTag child = (CompoundTag) partTag;
                subareas.add(new Subarea(child.getString("id"), Pages.readText(access, child.get("label")),
                    Pages.readText(access, child.get("line"))));
            }
            entries.add(new Entry(row.getUUID("id"), Pages.readText(access, row.get("title")),
                icon == null ? FACILITY : icon, kind == null ? DEFINED : kind,
                Pages.readText(access, row.get("kindName")), FixedGroup.parse(row.getString("group")),
                line, row.getBoolean("trouble"),
                row.contains("at") ? Optional.of(BlockPos.of(row.getLong("at"))) : Optional.empty(),
                row.getInt("categories"), kindIcon == null ? FACILITY : kindIcon, row.getBoolean("grouped"),
                row.hasUUID("in") ? Optional.of(row.getUUID("in")) : Optional.empty(),
                row.getBoolean("district"), row.getBoolean("shut"), List.copyOf(subareas)));
        }
        return new Listing(data.getUUID("colony"), List.copyOf(entries), data.getInt("more"),
            GroupList.parse(data.getList("groups", Tag.TAG_COMPOUND)));
    }

    /**
     * One facility on a page. A press opens its card beside the book; the map at its end puts the book away for the
     * view from above, looking at the place with the card docked beside it.
     */
    static UIElement row(UUID colony, Entry entry) {
        return row(colony, entry, (Consumer<Entry>) null, false);
    }

    /** One facility on a page; a page handler replaces the client card-open press when the page asks for details. */
    static UIElement row(UUID colony, Entry entry, Consumer<Entry> serverOpen) {
        return row(colony, entry, serverOpen, false);
    }

    static UIElement row(UUID colony, Entry entry, boolean unsaved) {
        return row(colony, entry, null, unsaved);
    }

    static UIElement row(UUID colony, Entry entry, Consumer<Entry> serverOpen, boolean unsaved) {
        UIElement mark = new UIElement()
            .layout(layout -> layout.width(2).heightPercent(100).flexShrink(0))
            .style(style -> style.background(new ColorRectTexture(entry.trouble() ? TROUBLE : 0)));
        Label title = Rows.value(entry.title());
        title.setOverflowVisible(false);
        title.layout(layout -> layout.width(Minecraft.getInstance().font.width(entry.title()) + 1).flexShrink(1)
            .minWidth(0));
        title.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).adaptiveWidth(false));
        UIElement named = new UIElement().addChildren(title);
        named.layout(layout -> layout.flexDirection(FlexDirection.ROW).alignItems(AlignItems.CENTER)
            .widthPercent(entry.shut() ? TITLE_SHUT : TITLE_SHARE).heightPercent(100).flexShrink(0).minWidth(0)
            .gapAll(Rows.GAP));
        if (entry.shut()) {
            named.addChildren(shut("folkways.book.facility.shut." + entry.id(), false));
        }
        if (unsaved) {
            named.addChildren(BookDraft.mark());
        }
        UIElement status = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.ROW).flexGrow(1).flexShrink(1).minWidth(0)
                .heightPercent(100).alignItems(AlignItems.CENTER));
        status.setOverflowVisible(false);
        entry.line().ifPresent(line -> status.addChildren(status(line)));
        Button press = new Button().noText();
        press.layout(layout -> layout.flexDirection(FlexDirection.ROW).flexGrow(1).flexShrink(1).minWidth(0)
            .heightPercent(100).alignItems(AlignItems.CENTER).gapAll(Rows.GAP).paddingAll(1).paddingRight(Rows.GAP));
        press.addClass("folkways_nav");
        press.setOverflowVisible(false);
        press.addChildren(mark, Rows.icon(SettingsPage.iconOf(entry.icon())), named, status);
        List<Component> tip = new ArrayList<>();
        tip.add(entry.title());
        tip.add(entry.kindName().copy().withStyle(ChatFormatting.GRAY));
        entry.line().map(CardLines::words).filter(words -> !words.getString().isEmpty())
            .ifPresent(words -> tip.add(words.copy().withStyle(entry.trouble() ? ChatFormatting.RED
                : ChatFormatting.GRAY)));
        tip.add(Component.translatable(serverOpen == null ? "folkways.book.facilities.open"
            : "folkways.book.facilities.details").withStyle(ChatFormatting.GRAY));
        // The press runs on the client for both: the page answers a detail request through its synced value,
        // not through a per-row server event, since the rows are rebuilt from the listing after the page is built.
        if (serverOpen == null) {
            press.setOnClick(event -> BookCards.open(colony, entry.id()));
        } else {
            press.setOnClick(event -> serverOpen.accept(entry));
        }
        press.style(style -> style.tooltips(tip.toArray(Component[]::new)));
        Tokens.name(press, "folkways.book.facility." + entry.id());
        UIElement row = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.ROW).widthPercent(100).height(Rows.ROW_HEIGHT)
                .flexShrink(0).alignItems(AlignItems.CENTER).gapAll(2));
        row.setOverflowVisible(false);
        row.addChildren(press);
        entry.at().ifPresent(at -> {
            Button ping = Rows.act();
            ping.addChildren(Rows.actIcon(new ItemStack(Items.FILLED_MAP)));
            ping.style(style -> style.tooltips(Component.translatable("folkways.card.on_map"),
                Component.translatable("folkways.book.facilities.at", at.getX(), at.getY(), at.getZ())
                    .withStyle(ChatFormatting.GRAY)));
            ping.setOnClick(event -> BookDraft.leaving(ping, () -> {
                if (entry.district()) {
                    BookCards.onMapOnly(at);
                } else {
                    BookCards.onMap(colony, entry.id(), at);
                }
            }));
            Tokens.name(ping, "folkways.book.facility.show." + entry.id());
            row.addChildren(ping);
        });
        return row;
    }

    /**
     * One subarea shown under its district: an indented line with its name and status, pressed to open its own
     * details. It has no drag dots of its own and no map button: it moves with its district and its details carry
     * the actions of the place.
     */
    static UIElement subareaRow(UUID district, Subarea part, Consumer<Subarea> open) {
        UIElement mark = new UIElement()
            .layout(layout -> layout.width(2).heightPercent(100).flexShrink(0));
        Label title = Rows.value(part.label());
        title.setOverflowVisible(false);
        title.layout(layout -> layout.width(Minecraft.getInstance().font.width(part.label()) + 1).flexShrink(1)
            .minWidth(0));
        title.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).adaptiveWidth(false));
        UIElement named = new UIElement().addChildren(title);
        named.layout(layout -> layout.flexDirection(FlexDirection.ROW).alignItems(AlignItems.CENTER)
            .widthPercent(TITLE_SHARE).heightPercent(100).flexShrink(0).minWidth(0).gapAll(Rows.GAP));
        Label status = Rows.name(part.line());
        status.textStyle(style -> style.textColor(Rows.QUIET));
        UIElement statusBox = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.ROW)
            .flexGrow(1).flexShrink(1).minWidth(0).heightPercent(100).alignItems(AlignItems.CENTER))
            .addChildren(status);
        statusBox.setOverflowVisible(false);
        Button press = new Button().noText();
        press.layout(layout -> layout.flexDirection(FlexDirection.ROW).flexGrow(1).flexShrink(1).minWidth(0)
            .heightPercent(100).alignItems(AlignItems.CENTER).gapAll(Rows.GAP).paddingAll(1).paddingRight(Rows.GAP));
        press.addClass("folkways_nav");
        press.setOverflowVisible(false);
        press.addChildren(mark, Rows.icon(SettingsPage.iconOf(DISTRICT)), named, statusBox);
        press.setOnClick(event -> open.accept(part));
        press.style(style -> style.tooltips(part.label(), part.line().copy().withStyle(ChatFormatting.GRAY),
            Component.translatable("folkways.book.facilities.details").withStyle(ChatFormatting.GRAY)));
        Tokens.name(press, "folkways.book.subarea." + district + "." + part.id());
        UIElement row = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.ROW).widthPercent(100).height(Rows.ROW_HEIGHT)
                .flexShrink(0).alignItems(AlignItems.CENTER).gapAll(2));
        row.setOverflowVisible(false);
        row.addChildren(press);
        return row;
    }

    /** Stands after the name of what lets nobody in. */
    static Label shut(String token, boolean group) {
        Label warning = Rows.value(Component.translatable("folkways.operators.residents.shut" + (group ? ".group" : "")));
        warning.layout(layout -> layout.flexShrink(0));
        warning.textStyle(style -> style.textColor(TROUBLE));
        warning.style(style -> style.tooltips(Component.translatable("folkways.operators.residents.nobody")));
        Tokens.name(warning, token);
        return warning;
    }

    // The line in a row's height: words on one line, rolling when long; pictures as they are; a row of chips as the
    // one that says most — what is wrong first, then what waits, else the first.
    private static UIElement status(Line line) {
        if (line instanceof Line.Chips chips) {
            if (chips.chips().isEmpty()) {
                return new UIElement();
            }
            Line.Chip pick = chips.chips().getFirst();
            for (Line.Chip chip : chips.chips()) {
                if (chip.tone() == Line.Tone.BAD) {
                    pick = chip;
                    break;
                }
                if (chip.tone() == Line.Tone.BUSY && pick.tone() != Line.Tone.BAD) {
                    pick = chip;
                }
            }
            return Rows.chip(pick);
        }
        Component words = CardLines.words(line);
        if (!words.getString().isEmpty()) {
            Label label = Rows.name(words);
            int ink = line instanceof Line.Blocked ? CardLines.WARN : Rows.QUIET;
            label.textStyle(style -> style.textColor(ink));
            return label;
        }
        List<UIElement> drawn = CardLines.of(line, Rows.QUIET);
        return drawn.isEmpty() ? new UIElement() : drawn.getFirst();
    }
}
