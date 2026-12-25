package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.card.client.CardView;
import io.github.izakyl.folkways.core.front.api.ui.Draw;
import io.github.izakyl.folkways.core.front.api.ui.Inks;
import io.github.izakyl.folkways.core.front.api.ui.Pages;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import io.github.izakyl.folkways.core.front.api.ui.Windows;
import io.github.izakyl.folkways.core.front.engine.operation.SettingsDraft;
import io.github.izakyl.folkways.core.front.engine.authority.ColonyAuthority;
import io.github.izakyl.folkways.core.colony.charter.Charters;
import io.github.izakyl.folkways.core.colony.charter.CurrentColony;
import io.github.izakyl.folkways.core.front.ui.UiRegistrations;
import io.github.izakyl.folkways.core.front.ui.screen.PageKinds.BookPage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.appliedenergistics.yoga.YogaJustify;

public final class ColonyShell
    implements FolkwaysUI, PlayerUIMenuType.PlayerUIHolder, ColonyAuthority.Panel {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, "colony");
    private static final Map<Player, ResourceLocation> REQUESTED_PAGE = new WeakHashMap<>();
    private static final Map<Player, UUID> REQUESTED_FOCUS = new WeakHashMap<>();

    private static final int PANEL_WIDTH = 620;
    private static final int PANEL_HEIGHT = 330;

    private static final int MIN_WIDTH = 320;
    private static final int MIN_HEIGHT = 200;

    private static final int NAV_WIDTH = 104;
    // Keep 360 units for page content plus a gap on each side, folding navigation at 480 GUI units.
    private static final int PAGE_MIN = 360 + 2 * Rows.GAP;

    private static final int MENU_SIZE = (int) Window.TITLE_HEIGHT - 4;
    private static final int MENU_BAR = Inks.TEXT;

    private static final int MARK_WIDTH = 2;
    private static final int MARK_ON = Inks.SELECTED;

    static final int CARD_WIDTH = 340;
    static final int CARD_HEIGHT = 320;

    private final Optional<UUID> colonyId;
    private final Optional<ResourceLocation> initialPage;
    private ColonyShell(Player player) {
        colonyId = CurrentColony.id(player);
        initialPage = Optional.ofNullable(REQUESTED_PAGE.remove(player));
    }

    public static void register() {
        PlayerUIMenuType.register(ID, ColonyShell::new);
    }

    @Override
    public Optional<UUID> colonyId() {
        return colonyId;
    }

    public static void open(ServerPlayer player) {
        PlayerUIMenuType.openUI(player, ID);
    }

    /** A requested main page still has to be declared, visible, and owned by the book's current holder. */
    public static void open(ServerPlayer player, ResourceLocation page) {
        open(player, page, Optional.empty());
    }

    public static void open(ServerPlayer player, ResourceLocation page, Optional<UUID> focus) {
        if (CurrentColony.of(player).isEmpty()
            || PageKinds.all().stream().noneMatch(kind -> kind.id().equals(page))) {
            return;
        }
        REQUESTED_PAGE.put(player, page);
        if (page.equals(PageKinds.CITIZENS.id())) {
            focus.ifPresent(id -> REQUESTED_FOCUS.put(player, id));
        }
        try {
            open(player);
        } finally {
            REQUESTED_PAGE.remove(player);
            REQUESTED_FOCUS.remove(player);
        }
    }

    static Optional<UUID> requestedFocus(Player player) {
        return Optional.ofNullable(REQUESTED_FOCUS.get(player));
    }

    // The panel again, for another colony: on the next tick, once the press that asked for it is done with this one.
    static void reopen(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        server.tell(new TickTask(server.getTickCount(), () -> {
            if (!player.hasDisconnected()) {
                open(player);
            }
        }));
    }

    @Override
    public ModularUI createUI(Player player) {
        Desk desk = new Desk();
        Window panel = desk.panel(Window.of("colony",
            Component.translatable("folkways.panel.title"),
            0f, 0f, PANEL_WIDTH, PANEL_HEIGHT, MIN_WIDTH, MIN_HEIGHT));
        // The title names the colony, and pressed, lists the others the player keeps in place of the pages.
        boolean[] choosing = {false};
        boolean[] settled = {false};
        Button heading = new Button().setText(Component.translatable("folkways.panel.title"));
        heading.layout(layout -> layout.widthAuto().flexShrink(1).minWidth(0).height(Window.TITLE_HEIGHT - 4));
        heading.addClass("folkways_chrome");
        heading.setOnClick(event -> choosing[0] = !choosing[0]);
        Tokens.name(heading, "folkways.charter.heading");
        Button menu = menu();
        panel.lead(new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.ROW).alignItems(AlignItems.CENTER)
                .gapAll(Rows.GAP).flexShrink(1).minWidth(0))
            .addChildren(menu, heading));
        panel.open();
        BookDraft draft = new BookDraft(desk.root());
        desk.draft(draft);
        panel.closing(() -> draft.leave(Desk::leave));

        Navigation navigation = new Navigation();
        // The four sections scroll together; the two tools stay at the foot, always reachable.
        UIElement sections = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100).gapAll(1));
        UIElement tools = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100).gapAll(1).flexShrink(0));
        ScrollerView sectionScroll = Rows.box();
        sectionScroll.layout(layout -> layout.flexGrow(1).flexShrink(1).minHeight(0));
        sectionScroll.addScrollViewChild(sections);
        UIElement nav = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.COLUMN).width(NAV_WIDTH).flexShrink(0).minHeight(0)
                .gapAll(Rows.GAP))
            .addChildren(sectionScroll, tools);
        Tokens.name(nav, "folkways.navigation");
        UIElement pane = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.COLUMN)
                .flexGrow(1).flexShrink(1).minWidth(0).minHeight(0));
        pane.setOverflowVisible(false);
        Tokens.name(pane, "folkways.page.content");
        NavFold fold = new NavFold(nav, pane);
        menu.setOnClick(event -> fold.toggle());
        for (BookSection section : BookSection.values()) {
            sections.addChildren(sectionEntry(section, navigation.sectionMarks, () -> {
                navigation.show(navigation.lastPages.get(section));
                fold.close();
            }));
        }

        Windows windows = (id, title, body, width, height) -> {
            Window window = desk.add(Window.of(id, title,
                0f, 0f, width, height, Math.min(220, width), Math.min(140, height)));
            window.body().addChildren(body);
            return window;
        };

        List<BookPage> listed = PageKinds.all();
        for (BookPage kind : listed) {
            UIElement page = titled(kind, player, windows, navigation, target -> {
                navigation.show(target);
                fold.close();
            });
            page.setDisplay(false);
            navigation.pages.put(kind.id(), page);
            pane.addChildren(page);
            if (kind.tool()) {
                tools.addChildren(entry(kind, navigation.toolMarks, () -> {
                    navigation.show(kind.id());
                    fold.close();
                }));
            }
        }
        navigation.show(listed.get(0).id());

        UIElement workspace = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.ROW)
                .flexGrow(1).flexShrink(1).minHeight(0).gapAll(Rows.GAP))
            .addChildren(nav, pane);
        Tokens.name(workspace, "folkways.workspace");
        workspace.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.LAYOUT_CHANGED,
            event -> fold.lay(workspace.getSizeWidth()));

        UIElement chooser = new Chooser().build(player, () -> choosing[0] = false);
        chooser.setDisplay(false);
        panel.body().addChildren(chooser, workspace, draft.element());
        desk.root().addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.TICK, event -> {
            if (!com.lowdragmc.lowdraglib2.LDLib2.isRemote()) {
                return;
            }
            chooser.setDisplay(!settled[0] || choosing[0]);
            workspace.setDisplay(!chooser.isDisplayed());
            menu.setDisplay(fold.folded && workspace.isDisplayed());
        });

        // A facility's card, pressed on any page, opens beside the panel; it follows the facility pressed last.
        Window card = desk.add(Window.of("book_card", Component.translatable(CardView.ID + "window"),
            0f, 0f, CARD_WIDTH, CARD_HEIGHT, 180f, 100f));
        if (com.lowdragmc.lowdraglib2.LDLib2.isRemote()) {
            BookCards.attach(desk.root(), card);
        }

        UIElement root = desk.root();
        root.addSyncValue(DataBindingBuilder.boolS2C(() -> Pages.colonyOf(player).isPresent())
            .onSyncReceived(kept -> {
                settled[0] = kept;
                workspace.setDisplay(kept && !choosing[0]);
                chooser.setDisplay(!kept || choosing[0]);
            })
            .build()
            .getSyncValue());
        root.addSyncValue(DataBindingBuilder.stringS2C(() -> initialPage
            .filter(page -> Pages.colonyOf(player).isPresent())
            .map(ResourceLocation::toString).orElse(""))
            .onSyncReceived(value -> {
                ResourceLocation target = ResourceLocation.tryParse(value);
                if (target != null && navigation.pages.containsKey(target)) {
                    navigation.show(target);
                }
            }).build().getSyncValue());
        root.addSyncValue(DataBindingBuilder.tagS2C(() -> SettingsDraft.status(player, Pages.colonyOf(player)))
            .onSyncReceived(tag -> draft.show(tag instanceof CompoundTag told ? told : new CompoundTag()))
            .build()
            .getSyncValue());
        root.addSyncValue(DataBindingBuilder.componentS2C(() -> heading(player))
            .onSyncReceived(title -> heading.setText(title))
            .build()
            .getSyncValue());
        desk.launchers();
        return new ModularUI(UI.of(root,
            List.of(StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.MC),
                StylesheetManager.INSTANCE.getStylesheetSafe(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("folkways_core", "lss/desk.lss"))),
            screen -> screen), player);
    }

    // Three bars at the head of the title bar, shown while the list of pages is folded away.
    private static Button menu() {
        Button menu = new Button().noText();
        menu.addClass("folkways_chrome");
        menu.layout(layout -> layout.flexDirection(FlexDirection.COLUMN).justifyContent(YogaJustify.CENTER)
            .alignItems(AlignItems.CENTER).gapAll(2).width(MENU_SIZE).height(MENU_SIZE).flexShrink(0));
        for (int bar = 0; bar < 3; bar++) {
            menu.addChildren(new UIElement()
                .layout(layout -> layout.width(MENU_SIZE - 8).height(2).flexShrink(0))
                .style(style -> style.background(new ColorRectTexture(MENU_BAR))));
        }
        menu.setDisplay(false);
        Tokens.name(menu, "folkways.navigation.menu");
        return menu;
    }

    // With less room than a page needs beside it, navigation and the selected page take turns using the workspace.
    // Hiding the page also removes its controls from input while the navigation is open. Choosing a page brings it
    // back; widening the workspace restores both columns. Room is counted in the interface's own units.
    private static final class NavFold {

        private final UIElement nav;
        private final UIElement pane;
        private boolean folded;
        private boolean open;

        private NavFold(UIElement nav, UIElement pane) {
            this.nav = nav;
            this.pane = pane;
        }

        private void lay(float width) {
            // A workspace put away for the colony chooser has no width to go by.
            if (width <= 0f) {
                return;
            }
            boolean narrow = width < NAV_WIDTH + Rows.GAP + PAGE_MIN;
            if (narrow == folded) {
                return;
            }
            folded = narrow;
            open = false;
            nav.layout(layout -> {
                if (folded) {
                    layout.widthPercent(100);
                } else {
                    layout.width(NAV_WIDTH);
                }
            });
            display();
        }

        private void toggle() {
            if (folded) {
                open = !open;
                display();
            }
        }

        private void close() {
            if (folded) {
                open = false;
                display();
            }
        }

        private void display() {
            nav.setDisplay(!folded || open);
            pane.setDisplay(!folded || !open);
        }
    }

    private static Button sectionEntry(BookSection section, Map<BookSection, UIElement> marks,
            Runnable chosen) {
        UIElement mark = new UIElement()
            .layout(layout -> layout.width(MARK_WIDTH).heightPercent(100).flexShrink(0))
            .style(style -> style.background(new ColorRectTexture(0)));
        marks.put(section, mark);

        Button entry = new Button().noText();
        entry.layout(layout -> layout.flexDirection(FlexDirection.ROW)
            .widthPercent(100).height(Rows.ROW_HEIGHT).flexShrink(0)
            .alignItems(AlignItems.CENTER).gapAll(Rows.GAP - 1).paddingAll(1));
        entry.addClass("folkways_nav");
        entry.setOverflowVisible(false);
        entry.addChildren(mark, Rows.icon(SettingsPage.iconOf(section.icon())),
            Rows.name(Component.translatable(section.nameKey())));
        entry.setOnClick(event -> chosen.run());
        Tokens.name(entry, section.nameKey());
        return entry;
    }

    private static Button entry(BookPage kind, Map<ResourceLocation, UIElement> marks,
            Runnable chosen) {
        UIElement mark = new UIElement()
            .layout(layout -> layout.width(MARK_WIDTH).heightPercent(100).flexShrink(0))
            .style(style -> style.background(new ColorRectTexture(0)));
        marks.put(kind.id(), mark);

        Button entry = new Button().noText();
        entry.layout(layout -> layout.flexDirection(FlexDirection.ROW)
            .widthPercent(100).height(Rows.ROW_HEIGHT).flexShrink(0)
            .alignItems(AlignItems.CENTER).gapAll(Rows.GAP - 1).paddingAll(1));
        entry.addClass("folkways_nav");
        entry.setOverflowVisible(false);
        entry.addChildren(mark, Rows.icon(SettingsPage.iconOf(kind.icon())),
            Rows.name(Component.translatable(kind.nameKey())));
        entry.setOnClick(event -> chosen.run());
        Tokens.name(entry, kind.nameKey());
        return entry;
    }

    private static void markBar(UIElement bar, boolean selected) {
        bar.style(style -> style.background(new ColorRectTexture(selected ? MARK_ON : 0)));
        if (selected) {
            bar.getParent().addClass("folkways_selected");
        } else {
            bar.getParent().removeClass("folkways_selected");
        }
    }

    // The pages of the open section, under its page title: only a section with more than one page has them.
    private static UIElement tabs(BookPage kind, Navigation navigation, Consumer<ResourceLocation> chosen) {
        List<BookPage> siblings = kind.section().map(PageKinds::pagesOf).orElse(List.of());
        if (siblings.size() < 2) {
            return null;
        }
        UIElement strip = Rows.strip();
        strip.layout(layout -> layout.flexShrink(0));
        for (BookPage sibling : siblings) {
            Button tab = new Button().setText(Component.translatable(sibling.nameKey()));
            tab.layout(layout -> layout.widthAuto().flexShrink(0).height(Rows.ROW_HEIGHT - 6)
                .paddingHorizontal(Rows.GAP));
            tab.setOnClick(event -> chosen.accept(sibling.id()));
            Tokens.name(tab, sibling.nameKey());
            navigation.tab(sibling, tab);
            strip.addChildren(tab);
        }
        return strip;
    }

    // The shell's navigation state: every page, the marks on sections and tools, the tabs, and each section's last
    // page. It lives with the open panel only; no part of it is saved.
    private static final class Navigation {
        private final Map<ResourceLocation, UIElement> pages = new LinkedHashMap<>();
        private final Map<BookSection, UIElement> sectionMarks = new LinkedHashMap<>();
        private final Map<ResourceLocation, UIElement> toolMarks = new LinkedHashMap<>();
        private final Map<ResourceLocation, List<Button>> tabs = new LinkedHashMap<>();
        private final Map<BookSection, ResourceLocation> lastPages = new LinkedHashMap<>();

        private Navigation() {
            for (BookSection section : BookSection.values()) {
                lastPages.put(section, PageKinds.defaultPage(section).id());
            }
        }

        private void show(ResourceLocation target) {
            pages.forEach((id, page) -> page.setDisplay(id.equals(target)));
            BookSection active = PageKinds.byId(target).flatMap(BookPage::section).orElse(null);
            if (active != null) {
                lastPages.put(active, target);
            }
            BookSection shownSection = active;
            sectionMarks.forEach((id, bar) -> markBar(bar, id == shownSection));
            toolMarks.forEach((id, bar) -> markBar(bar, id.equals(target)));
            tabs.forEach((id, buttons) -> {
                boolean selected = id.equals(target);
                for (Button button : buttons) {
                    if (selected) {
                        button.addClass("folkways_chosen");
                    } else {
                        button.removeClass("folkways_chosen");
                    }
                }
            });
        }

        private void tab(BookPage page, Button button) {
            tabs.computeIfAbsent(page.id(), ignored -> new ArrayList<>()).add(button);
        }
    }

    private static Component heading(Player player) {
        Component title = player instanceof ServerPlayer serverPlayer
            ? Pages.colonyOf(player)
                .map(colony -> Charters.title(serverPlayer.getServer(), Charters.of(serverPlayer.getServer(), colony)))
                .orElseGet(() -> Component.translatable("folkways.panel.title"))
            : Component.translatable("folkways.panel.title");
        return Component.translatable("folkways.charter.heading", title);
    }

    private static Draw drawOf(BookPage kind) {
        return UiRegistrations.draw(kind.id()).orElseThrow();
    }

    // A page in the panel: its name on the left of the title line, its figures and buttons on the right.
    private static UIElement titled(BookPage kind, Player player, Windows windows, Navigation navigation,
            Consumer<ResourceLocation> chosen) {
        Draw drawn = drawOf(kind);
        UIElement body = drawn.build(player);
        drawn.windows(player, windows);
        List<UIElement> actions = drawn.actions();
        UIElement page = Rows.page();
        if (drawn.titled()) {
            UIElement title = Rows.title(Component.translatable(kind.nameKey()));
            actions.forEach(title::addChildren);
            page.addChildren(title);
        } else if (!actions.isEmpty()) {
            page.addChildren(Rows.actions(actions.toArray(UIElement[]::new)));
        }
        UIElement tabs = tabs(kind, navigation, chosen);
        if (tabs != null) {
            page.addChildren(tabs);
        }
        page.addChildren(body);
        page.layout(layout -> layout.flexGrow(1).flexShrink(1).minHeight(0));
        return page;
    }
}
