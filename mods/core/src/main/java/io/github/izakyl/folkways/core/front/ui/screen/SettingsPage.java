package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import io.github.izakyl.folkways.core.FolkwaysClientConfig;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.ui.Tick;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.item.api.ItemFilter;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import io.github.izakyl.folkways.core.item.api.OptionQuery.Syntax;
import io.github.izakyl.folkways.core.vocation.api.Vocation;
import io.github.izakyl.folkways.core.vocation.api.Vocations;
import io.github.izakyl.folkways.core.work.support.Tools;
import io.github.izakyl.folkways.core.front.api.CoreSettings;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.api.ui.GameToggle;
import io.github.izakyl.folkways.core.front.api.ui.Picker;
import io.github.izakyl.folkways.core.front.api.ui.Draw;
import io.github.izakyl.folkways.core.front.api.ui.ItemPicker;
import io.github.izakyl.folkways.core.front.api.ui.Pages;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Segments;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.front.engine.colony.LaborDebug;
import io.github.izakyl.folkways.core.front.engine.operation.SettingChanges;
import io.github.izakyl.folkways.core.front.ui.UiRegistrations;
import io.github.izakyl.folkways.core.shell.api.OptionalIntegrations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class SettingsPage implements Draw {

    static final int CONTROL_MIN = 28;

    /** The key the game settings page sends a chosen experience tier under. */
    private static final String PRESET_KEY = "folkways_core:life_preset";

    public sealed interface Scope {

        record AtColony(ResourceLocation scope) implements Scope {
        }

        record OnPath(UUID path, ResourceLocation delegation) implements Scope {
        }

        record OnZone(UUID zone, ResourceLocation delegation) implements Scope {
        }
    }

    private SettingsPage() {
    }

    public static SettingsPage of() {
        return new SettingsPage();
    }

    @Override
    public UIElement build(Player player) {
        UIElement content = Rows.page();
        content.addChildren(integrationNotices(player));

        // Game-wide switches belong to the world and are saved in its server configuration.
        List<GameToggle> gameSettings = UiRegistrations.settings();
        UIElement gameTable = Rows.table();
        lifePreset(gameTable);
        for (GameToggle setting : gameSettings) {
            Toggle toggle = Tick.bare();
            toggle.bind(DataBindingBuilder.bool(() -> setting.read().getAsBoolean(),
                on -> setting.write().accept(on)).build());
            Component tip = setting.tooltipKey().map(key -> (Component) Component.translatable(key)).orElse(null);
            gameTable.addChildren(toggleRow(setting.labelKey(),
                Component.translatable(setting.labelKey()), toggle, tip));
        }
        content.addChildren(Rows.heading(Component.translatable("folkways.book.settings.game")), gameTable);

        UIElement table = Rows.table();
        Button resetLayout = new Button()
            .setText(Component.translatable("folkways.settings.reset_layout"))
            .setOnClick(event -> Desk.resetLayout());
        Tokens.name(resetLayout, "folkways.settings.reset_layout");
        table.addChildren(Rows.row().addChildren(
            Rows.icon(ItemStack.EMPTY),
            Rows.name(Component.translatable("folkways.settings.layout")),
            resetLayout));

        // The wheel is the player's own, kept in their client config: the server side of the page leaves it alone.
        Toggle invertWheel = Tick.bare();
        if (LDLib2.isRemote()) {
            invertWheel.setOn(FolkwaysClientConfig.invertWheel(), false);
            invertWheel.setOnToggleChanged(FolkwaysClientConfig::invertWheel);
        }
        table.addChildren(toggleRow("folkways.settings.invert_wheel",
            Component.translatable("folkways.settings.invert_wheel"), invertWheel, null));

        Toggle forgetDrawingSettings = Tick.bare();
        if (LDLib2.isRemote()) {
            forgetDrawingSettings.setOn(!FolkwaysClientConfig.rememberDrawingSettings(), false);
            forgetDrawingSettings.setOnToggleChanged(on -> FolkwaysClientConfig.rememberDrawingSettings(!on));
        }
        table.addChildren(toggleRow("folkways.settings.forget_drawing_settings",
            Component.translatable("folkways.settings.forget_drawing_settings"), forgetDrawingSettings, null));

        // Like the wheel, the player's own, in their client config.
        Toggle overlaysWithoutBook = Tick.bare();
        if (LDLib2.isRemote()) {
            overlaysWithoutBook.setOn(FolkwaysClientConfig.overlaysWithoutBook(), false);
            overlaysWithoutBook.setOnToggleChanged(FolkwaysClientConfig::overlaysWithoutBook);
        }
        table.addChildren(toggleRow("folkways.settings.overlays_without_book",
            Component.translatable("folkways.settings.overlays_without_book"), overlaysWithoutBook,
            Component.translatable("folkways.settings.overlays_without_book.tooltip")));

        // The camera's steering is the player's own too.
        Toggle edgeScrollCamera = Tick.bare();
        if (LDLib2.isRemote()) {
            edgeScrollCamera.setOn(FolkwaysClientConfig.edgeScrollCamera(), false);
            edgeScrollCamera.setOnToggleChanged(FolkwaysClientConfig::edgeScrollCamera);
        }
        table.addChildren(toggleRow("folkways.settings.edge_scroll_camera",
            Component.translatable("folkways.settings.edge_scroll_camera"), edgeScrollCamera,
            Component.translatable("folkways.settings.edge_scroll_camera.tooltip")));

        String syntaxKey = "folkways.settings.item_search_syntax";
        Button syntax = new Button();
        if (LDLib2.isRemote()) {
            syntax.setText(Component.literal(FolkwaysClientConfig.itemSearchSyntax().name()));
            List<Picker.Row> viewers = Stream.of(Syntax.values())
                .map(viewer -> new Picker.Row(viewer.name(), Component.literal(viewer.name()), ItemStack.EMPTY))
                .toList();
            syntax.setOnClick(event -> Picker.open(syntax, syntaxKey, viewers,
                FolkwaysClientConfig.itemSearchSyntax().name(), selected -> {
                    FolkwaysClientConfig.itemSearchSyntax(Syntax.valueOf(selected));
                    syntax.setText(Component.literal(selected));
                }));
        }
        Tokens.name(syntax, syntaxKey);
        table.addChildren(Rows.row().addChildren(
            Rows.icon(ItemStack.EMPTY), Rows.name(Component.translatable(syntaxKey)), syntax));

        UIElement advanced = Rows.table();
        Toggle debugLogs = Tick.bare();
        debugLogs.bind(DataBindingBuilder.bool(() -> LaborDebug.enabled(player), on -> LaborDebug.set(player, on)).build());
        advanced.addChildren(toggleRow("folkways.settings.debug_logs",
            Component.translatable("folkways.settings.debug_logs"), debugLogs,
            Component.translatable("folkways.settings.debug_logs.tip")));

        // This player's own settings and the integrations' notices; the colony's are on their own page.
        content.addChildren(
            Rows.heading(Component.translatable("folkways.book.settings.client")), table,
            Rows.heading(Component.translatable("folkways.book.settings.advanced")), advanced);
        ScrollerView scroller = Rows.fills(Rows.box());
        scroller.addScrollViewChild(content);

        UIElement page = Rows.page().addChildren(scroller);
        page.layout(layout -> layout.flexGrow(1).flexShrink(1).minHeight(0));
        return page;
    }

    /**
     * The experience tier row: quiet, life and bustling side by side, the tier in force pressed in. A tier only says
     * which value a group of already existing switches and numbers takes when a data pack does not name that field
     * itself, so nothing here is a switch of its own and every single field stays overridable. Under the row stands
     * what the bustling tier costs, shown only while it is chosen, and once only the one line that says which tier
     * is in force and that it can be switched here.
     */
    private static void lifePreset(UIElement table) {
        Label hint = Rows.name(Component.empty());
        hint.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true));
        UIElement hintRow = Rows.row().addChildren(Rows.icon(new ItemStack(Items.PAPER)), hint);
        hintRow.layout(layout -> layout.heightAuto().minHeight(Rows.ROW_HEIGHT));
        hintRow.setDisplay(false);

        List<Picker.Row> rows = Stream.of(LifePreset.values())
            .map(preset -> new Picker.Row(preset.id().toString(),
                Component.translatable(preset.translationKey()), ItemStack.EMPTY))
            .toList();
        Segments segments = new Segments("folkways.settings.life_preset", rows,
            LifePreset.current().id().toString(), key -> {
            });

        Label note = Rows.name(Component.translatable("folkways.settings.life_preset.bustling_cost"));
        note.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true));
        UIElement noteRow = Rows.row().addChildren(Rows.icon(new ItemStack(Items.PAPER)), note);
        noteRow.layout(layout -> layout.heightAuto().minHeight(Rows.ROW_HEIGHT));
        noteRow.setDisplay(false);

        segments.addSyncValue(DataBindingBuilder.stringS2C(() -> LifePreset.current().id().toString())
            .onSyncReceived(key -> {
                segments.mark(key);
                noteRow.setDisplay(LifePreset.BUSTLING.id().toString().equals(key));
                if (LDLib2.isRemote() && !FolkwaysClientConfig.lifePresetHintSeen()) {
                    ResourceLocation named = ResourceLocation.tryParse(key);
                    LifePreset shown = named == null ? LifePreset.current()
                        : LifePreset.of(named).orElse(LifePreset.current());
                    hint.setText(Component.translatable("folkways.settings.life_preset.hint",
                        Component.translatable(shown.translationKey())));
                    hintRow.setDisplay(true);
                    FolkwaysClientConfig.lifePresetHintSeen(true);
                }
            }).build().getSyncValue());
        Picker.Asking asking = new Picker.Asking(segments, (key, option) -> {
            if (key.equals(PRESET_KEY)) {
                LifePreset.of(option).ifPresent(LifePreset::select);
            }
        });
        segments.onPick(key -> asking.ask(PRESET_KEY, ResourceLocation.parse(key)));

        UIElement name = Rows.name(Component.translatable("folkways.settings.life_preset"));
        Component tip = Component.translatable("folkways.settings.life_preset.tooltip");
        name.style(style -> style.tooltips(tip));
        segments.style(style -> style.tooltips(tip));
        table.addChildren(hintRow, Rows.row().addChildren(Rows.icon(ItemStack.EMPTY), name, segments), noteRow);
    }

    // A setting row whose icon and name answer a click as its box does: the row is the switch, not only its corner.
    private static UIElement toggleRow(String token, Component label, Toggle toggle, Component tooltip) {
        UIElement icon = Rows.icon(ItemStack.EMPTY);
        UIElement name = Rows.name(label);
        Runnable flip = () -> toggle.setOn(!toggle.isOn(), true);
        icon.addEventListener(UIEvents.MOUSE_DOWN, event -> flip.run());
        name.addEventListener(UIEvents.MOUSE_DOWN, event -> flip.run());
        if (tooltip != null) {
            toggle.style(style -> style.tooltips(tooltip));
            name.style(style -> style.tooltips(tooltip));
        }
        Tokens.name(toggle, token);
        return Rows.row().addChildren(icon, name, toggle);
    }

    private static UIElement integrationNotices(Player player) {
        UIElement notices = Rows.table();
        notices.setDisplay(false);
        notices.addSyncValue(DataBindingBuilder.tagS2C(() -> {
            CompoundTag reading = new CompoundTag();
            ListTag messages = new ListTag();
            if (player instanceof ServerPlayer server) {
                for (var status : OptionalIntegrations.disabled()) {
                    Component message = switch (status.reason()) {
                        case MANUAL -> Component.translatable("folkways.settings.integration.manual", status.name());
                        case INCOMPATIBLE -> Component.translatable("folkways.settings.integration.incompatible",
                            status.name(), status.installedVersion(), status.verifiedRange());
                    };
                    messages.add(Pages.text(server.registryAccess(), message));
                }
            }
            reading.put("messages", messages);
            return reading;
        }).onSyncReceived(tag -> {
            notices.clearAllChildren();
            if (tag instanceof CompoundTag reading && reading.get("messages") instanceof ListTag messages
                && !messages.isEmpty()) {
                notices.addChildren(Rows.heading(Component.translatable("folkways.settings.integration.read_only")));
                for (Tag message : messages) {
                    Label label = Rows.name(Pages.readText(player.registryAccess(), message));
                    label.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true));
                    UIElement row = Rows.row().addChildren(Rows.icon(new ItemStack(Items.PAPER)), label);
                    row.layout(layout -> layout.heightAuto().minHeight(Rows.ROW_HEIGHT));
                    notices.addChildren(row);
                }
            }
            notices.setDisplay(!notices.getChildren().isEmpty());
        }).build().getSyncValue());
        return notices;
    }

    static UIElement tools(Player player, Vocation vocation, String context) {
        Schema.Setting.Items items = CoreSettings.tool(vocation);
        UIElement editor = opener(player, vocation.id(), items);
        Tokens.name(editor, "folkways.settings.open.tool." + Tokens.of(vocation.id()) + context);
        UIElement icon = Rows.icon(iconOf(items.icon()));
        icon.style(style -> style.tooltips(Component.translatable("folkways.vocation." + Tokens.of(vocation.id()))));
        return Rows.row().addChildren(icon,
            Rows.name(Component.translatable("folkways.settings.tools.allowed")), editor);
    }

    static UIElement control(Player player, ResourceLocation scope, Schema.Setting setting) {
        Scope where = new Scope.AtColony(scope);
        UIElement control = switch (setting) {
            case Schema.Setting.Items items -> opener(player, scope, items);
            case Schema.Setting.Count count -> {
                TextField field = ScreenControls.count(count.min(), count.max());
                field.bind(DataBindingBuilder.string(
                    () -> Integer.toString(countOf(player, where, count)),
                    typed -> setCount(player, where, count, typed)).build());
                yield field;
            }
            case Schema.Setting.Hours ignored -> throw new IllegalArgumentException("Use the colony scope card");
            case Schema.Setting.Choice choice -> picker(player, where, choice);
            case Schema.Setting.Flag flag -> {
                Toggle toggle = Tick.bare();
                toggle.bind(DataBindingBuilder.bool(
                    () -> flagOf(player, where, flag),
                    on -> setFlag(player, where, flag, on)).build());
                yield toggle;
            }
        };
        Tokens.name(control, (setting instanceof Schema.Setting.Items
            ? "folkways.settings.open." : "folkways.settings.value.") + setting.key());
        return control;
    }

    // A choice of a few options lays them side by side; a longer one is picked from a list. Only the count decides,
    // as the page is built on the server too, which knows neither the font nor the player's words.
    private static UIElement picker(Player player, Scope where, Schema.Setting.Choice choice) {
        if (Segments.few(choice.options().size())) {
            Segments segments = new Segments("folkways.settings.value." + choice.key(), choice.options().stream()
                .map(id -> new Picker.Row(id.toString(), Picker.labelOf(id), Picker.iconOf(id))).toList(),
                choice.byDefault().toString(), key -> { });
            segments.addSyncValue(DataBindingBuilder.stringS2C(() -> choiceOf(player, where, choice).toString())
                .onSyncReceived(segments::mark).build().getSyncValue());
            Picker.Asking asking = new Picker.Asking(segments, (key, option) -> {
                if (key.equals(choice.key())) {
                    setChoice(player, where, choice, option);
                }
            });
            segments.onPick(key -> asking.ask(choice.key(), ResourceLocation.parse(key)));
            return segments;
        }
        Label shown = Rows.worn(Component.empty());
        shown.bind(DataBindingBuilder.componentS2C(() -> label(player, where, choice)).build());
        Button press = Rows.wearing();
        press.layout(layout -> layout.widthAuto().minWidth(CONTROL_MIN).flexShrink(0));
        UIElement worn = ScreenControls.worn(choice.byDefault());
        press.addChildren(worn, shown);
        ResourceLocation[] current = { choice.byDefault() };
        press.addSyncValue(DataBindingBuilder.stringS2C(() -> choiceOf(player, where, choice).toString())
            .onSyncReceived(id -> {
                ResourceLocation parsed = ResourceLocation.tryParse(id);
                if (parsed != null && !parsed.equals(current[0])) {
                    worn.style(style -> style.background(new ItemStackTexture(Picker.iconOf(parsed))));
                }
                if (parsed != null) {
                    current[0] = parsed;
                }
            }).build().getSyncValue());
        Picker.Asking asking = new Picker.Asking(press, (key, option) -> {
            if (key.equals(choice.key())) {
                setChoice(player, where, choice, option);
            }
        });
        press.setOnClick(event -> Picker.open(press, choice, current[0],
            option -> asking.ask(choice.key(), option)));
        return press;
    }

    // The rules held, worn as the first one's icon and what they come to; a click opens the picker on them.
    private static UIElement opener(Player player, ResourceLocation scope,
            Schema.Setting.Items items) {
        Scope where = new Scope.AtColony(scope);
        Label shown = Rows.worn(Component.empty());
        shown.bind(DataBindingBuilder.componentS2C(() -> label(player, where, items)).build());
        Button press = Rows.wearing();
        press.layout(layout -> layout.widthAuto().minWidth(CONTROL_MIN).flexShrink(0));
        UIElement worn = Rows.icon(ItemStack.EMPTY);
        press.addChildren(worn, shown);
        String[] current = { "" };
        press.addSyncValue(DataBindingBuilder.stringS2C(() -> ItemPicker.encode(itemsOf(player, where, items)))
            .onSyncReceived(raw -> {
                if (!raw.equals(current[0])) {
                    current[0] = raw;
                    worn.style(style -> style.background(new ItemStackTexture(firstIcon(raw))));
                }
            }).build().getSyncValue());
        ItemPicker.Sending sending = new ItemPicker.Sending(press, (key, filters) -> {
            if (key.equals(items.key())) {
                setItems(player, where, items, filters);
            }
        });
        press.setOnClick(event -> {
            if (items.key().equals(CoreSettings.TOOL_KEY) && Vocations.of(scope).isPresent()) {
                ItemPicker.many(press, items.name(), ItemPicker.decode(current[0]), items.blocks(), true,
                    filters -> sending.send(items.key(), filters));
            } else {
                openItems(press, items.name(), items.single(), items.blocks(), ItemPicker.decode(current[0]),
                    filters -> sending.send(items.key(), filters));
            }
        });
        return press;
    }

    // The picker a setting of items asks for: one item, or rules.
    static void openItems(UIElement host, Component title, boolean single, boolean blocks, List<ItemFilter> held,
            Consumer<List<ItemFilter>> confirmed) {
        if (single) {
            ResourceLocation current = held.stream().filter(filter -> filter.kind() == ItemFilter.Kind.ITEM)
                .map(ItemFilter::id).findFirst().orElse(null);
            ItemPicker.one(host, title, current, blocks, id -> confirmed.accept(List.of(ItemFilter.item(id))));
        } else {
            ItemPicker.many(host, title, held, blocks, confirmed);
        }
    }

    static ItemStack firstIcon(String raw) {
        List<ItemFilter> held = ItemPicker.decode(raw);
        return held.isEmpty() ? ItemStack.EMPTY : ItemPicker.iconOf(held.getFirst());
    }

    static Component label(Player player, ResourceLocation scope, Schema.Setting setting) {
        return label(player, new Scope.AtColony(scope), setting);
    }

    static Component label(Player player, Scope where, Schema.Setting setting) {
        ColonySettings held = filled(player, where).orElse(null);
        if (held == null) {
            return Component.empty();
        }
        return switch (setting) {
            case Schema.Setting.Flag flag -> Component.translatable(
                flagOf(held, flag) ? "folkways.action.on" : "folkways.action.off");
            case Schema.Setting.Count count -> Component.literal(Integer.toString(countOf(held, count)));
            case Schema.Setting.Hours hours -> held.hours(hours.key()).words();
            case Schema.Setting.Choice choice -> Picker.labelOf(choiceOf(held, choice));
            case Schema.Setting.Items items -> items.single()
                ? itemsOf(held, items).stream().findFirst().map(ItemPicker::labelOf).orElse(Component.empty())
                : Component.translatable("folkways.settings.rules", itemsOf(held, items).size());
        };
    }

    static void setCount(Player player, Scope where, Schema.Setting.Count count, String typed) {
        Integer wanted = ScreenControls.parse(typed);
        if (wanted == null) {
            return;
        }
        put(player, where, count.key(), new ColonySettings.Value.Count(
            Math.max(count.min(), Math.min(count.max(), wanted))));
    }

    static void setChoice(Player player, Scope where, Schema.Setting.Choice choice, ResourceLocation option) {
        if (choice.options().contains(option)) {
            put(player, where, choice.key(), new ColonySettings.Value.Choice(option));
        }
    }

    static void setItem(Player player, Scope where, Schema.Setting.Items items, ResourceLocation item) {
        setItems(player, where, items, List.of(ItemFilter.item(item)));
    }

    // What a client sends is weighed again here: a lone item where one is named, blocks where blocks are.
    static void setItems(Player player, Scope where, Schema.Setting.Items items, List<ItemFilter> filters) {
        List<ItemFilter> kept = keptItems(items, filters);
        if (items.single() && kept.size() != 1) {
            return;
        }
        put(player, where, items.key(), new ColonySettings.Value.Items(kept));
    }

    static List<ItemFilter> keptItems(Schema.Setting.Items items, List<ItemFilter> filters) {
        return SettingChanges.keptItems(items, filters);
    }

    static List<ItemFilter> itemsOf(Player player, Scope where, Schema.Setting.Items items) {
        return filled(player, where).map(held -> itemsOf(held, items)).orElse(items.byDefault());
    }

    private static List<ItemFilter> itemsOf(ColonySettings held, Schema.Setting.Items items) {
        return held.valueOf(items.key()).orElse(null) instanceof ColonySettings.Value.Items set
            ? set.value() : items.byDefault();
    }

    static void setFlag(Player player, Scope where, Schema.Setting.Flag flag, boolean on) {
        put(player, where, flag.key(), new ColonySettings.Value.Flag(on));
    }

    private static void put(Player player, Scope where, String key,
            ColonySettings.Value value) {
        ColonySettings held = filled(player, where).orElse(null);
        if (held == null || value.equals(held.valueOf(key).orElse(null))) {
            return;
        }
        Pages.colonyOf(player).ifPresent(colony -> write(colony, where, key, value));
    }

    static int countOf(Player player, Scope where, Schema.Setting.Count count) {
        return filled(player, where).map(held -> countOf(held, count)).orElse(count.byDefault());
    }

    static ResourceLocation choiceOf(Player player, Scope where, Schema.Setting.Choice choice) {
        return filled(player, where).map(held -> choiceOf(held, choice)).orElse(choice.byDefault());
    }

    static boolean flagOf(Player player, Scope where, Schema.Setting.Flag flag) {
        return filled(player, where).map(held -> flagOf(held, flag)).orElse(flag.byDefault());
    }

    private static Optional<ColonySettings> filled(Player player, Scope where) {
        return Pages.colonyOf(player).flatMap(colony -> switch (where) {
            case Scope.AtColony at -> Optional.of(ColonyFront.of(colony).settings(at.scope()));
            case Scope.OnZone on -> zoneOf(colony, on.zone()).map(ColonyZone::settings);
            case Scope.OnPath on -> ColonyFront.of(colony).path(on.path()).map(io.github.izakyl.folkways.core.front.engine.colony.ColonyPath::settings);
        });
    }

    private static void write(Colony colony, Scope where, String key, ColonySettings.Value value) {
        switch (where) {
            case Scope.AtColony at -> SettingChanges.set(colony, at.scope(), Optional.empty(), key, value);
            case Scope.OnPath on -> SettingChanges.set(colony, on.delegation(), Optional.of(on.path()), key, value);
            case Scope.OnZone on -> SettingChanges.set(colony, on.delegation(), Optional.of(on.zone()), key, value);
        }
    }

    static Optional<ColonyZone> zoneOf(Colony colony, UUID id) {
        return ColonyFront.of(colony).zone(id);
    }

    private static boolean flagOf(ColonySettings held, Schema.Setting.Flag flag) {
        return held.valueOf(flag.key()).orElse(null) instanceof ColonySettings.Value.Flag set
            ? set.value() : flag.byDefault();
    }

    private static int countOf(ColonySettings held, Schema.Setting.Count count) {
        return held.valueOf(count.key()).orElse(null) instanceof ColonySettings.Value.Count set
            ? set.value() : count.byDefault();
    }

    private static ResourceLocation choiceOf(ColonySettings held, Schema.Setting.Choice choice) {
        return held.valueOf(choice.key()).orElse(null) instanceof ColonySettings.Value.Choice set
            ? set.value() : choice.byDefault();
    }

    static ItemStack iconOf(ResourceLocation id) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id).orElse(Items.BARRIER));
    }
}
