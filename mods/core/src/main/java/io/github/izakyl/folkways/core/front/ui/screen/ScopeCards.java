package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import io.github.izakyl.folkways.core.card.client.CardView;
import io.github.izakyl.folkways.core.card.client.ClientCards;
import io.github.izakyl.folkways.core.card.net.CardStatus;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.CoreSettings;
import io.github.izakyl.folkways.core.front.api.ui.Pages;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyScopes;
import io.github.izakyl.folkways.core.vocation.api.Vocations;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/**
 * The colony's settings, scope by scope, each its card: the colony's own, then each module's, then each trade's
 * tools. The scopes stand as a list; pressing one opens its card on a full screen of its own under a Back button
 * and a breadcrumb, and only the open scope's card is watched. The colony's own scope is no longer opened in the
 * list: every scope is opened the same way.
 */
final class ScopeCards {
    enum Group { COLONY, MODULES, TRADES }

    // The scope the player last walked into stays so for the session, across reopening the book.
    private static UUID SAVED_OPEN;

    private final Drilldown nav = new Drilldown();
    private final Map<Group, UIElement> groups = new LinkedHashMap<>();
    private final Map<UUID, Scope> scopes = new LinkedHashMap<>();
    private UUID colony;
    private UUID openScope;
    private UIElement rootView;
    private CompoundTag lastTag;

    private static final class Scope {
        private final UUID id;
        private final Component title;
        private final Button row;
        private final UIElement card = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100));
        private Object drawn;
        private CardView view;

        Scope(UUID id, Component title, Runnable open) {
            this.id = id;
            this.title = title;
            row = Drilldown.openRow("folkways.book.scope." + id, title, Optional.empty(), null);
            row.setOnClick(event -> open.run());
            card.setDisplay(false);
            Tokens.name(card, "folkways.book.scope.card." + id);
        }
    }

    UIElement build(Player player, UIElement extra) {
        UIElement page = nav.frame();
        UIElement groupsHost = new UIElement()
            .layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100).gapAll(2).flexShrink(0));
        Tokens.name(groupsHost, "folkways.book.scopes");
        for (Group group : Group.values()) {
            UIElement list = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.COLUMN)
                .widthPercent(100).gapAll(1).flexShrink(0));
            list.addChildren(Rows.heading(Component.translatable("folkways.book.settings."
                + group.name().toLowerCase(java.util.Locale.ROOT))));
            list.setDisplay(false);
            groups.put(group, list);
            groupsHost.addChildren(list);
        }
        UIElement rootContent = Rows.page().addChildren(groupsHost);
        if (extra != null) {
            rootContent.addChildren(extra);
        }
        ScrollerView scroller = Rows.fills(Rows.box());
        scroller.addScrollViewChild(rootContent);
        rootView = Rows.page().addChildren(scroller);
        rootView.layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100)
            .flexGrow(1).flexShrink(1).minHeight(0));
        openScope = SAVED_OPEN;
        nav.showRoot(rootView);
        page.addSyncValue(DataBindingBuilder.tagS2C(() -> tag(player))
            .onSyncReceived(tag -> listed(player, tag))
            .build()
            .getSyncValue());
        page.addEventListener(UIEvents.TICK, event -> draw());
        return page;
    }

    private static Tag tag(Player player) {
        Optional<Colony> colony = Pages.colonyOf(player);
        if (colony.isEmpty()) {
            return new CompoundTag();
        }
        CompoundTag tag = new CompoundTag();
        tag.putUUID("colony", colony.get().id());
        ListTag list = new ListTag();
        for (ColonyScopes.Scope scope : ColonyScopes.all(colony.get())) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", scope.id());
            entry.put("title", Pages.text(player.registryAccess(), scope.title()));
            entry.putString("group", (scope.scope().equals(CoreSettings.CORE) ? Group.COLONY
                : Vocations.of(scope.scope()).isPresent() ? Group.TRADES : Group.MODULES).name());
            list.add(entry);
        }
        tag.put("scopes", list);
        return tag;
    }

    private void listed(Player player, Tag tag) {
        CompoundTag data = tag instanceof CompoundTag compound ? compound : null;
        if (data != null && data.hasUUID("colony") && data.equals(lastTag)) {
            draw();
            return;
        }
        lastTag = data == null ? null : data.copy();
        scopes.clear();
        groups.values().forEach(list -> {
            UIElement heading = list.getChildren().getFirst();
            list.clearAllChildren();
            list.addChildren(heading);
            list.setDisplay(false);
        });
        if (data == null || !data.hasUUID("colony")) {
            openScope = null;
            SAVED_OPEN = null;
            nav.showRoot(rootView);
            return;
        }
        colony = data.getUUID("colony");
        for (Tag each : data.getList("scopes", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) each;
            UUID id = entry.getUUID("id");
            Group group;
            try {
                group = Group.valueOf(entry.getString("group"));
            } catch (IllegalArgumentException unknown) {
                group = Group.MODULES;
            }
            Scope scope = new Scope(id, Pages.readText(player.registryAccess(), entry.get("title")),
                () -> openScope(id));
            scopes.put(id, scope);
            UIElement list = groups.get(group);
            list.addChildren(scope.row);
            list.setDisplay(true);
            BookCards.want(scope.card, colony, List.of(id));
        }
        if (openScope != null && scopes.containsKey(openScope)) {
            showScope(openScope);
        } else {
            openScope = null;
            SAVED_OPEN = null;
            scopes.values().forEach(scope -> scope.card.setDisplay(false));
            nav.showRoot(rootView);
            draw();
        }
    }

    private void openScope(UUID id) {
        if (!scopes.containsKey(id)) {
            return;
        }
        showScope(id);
    }

    private void showScope(UUID id) {
        Scope scope = scopes.get(id);
        if (scope == null) {
            return;
        }
        openScope = id;
        SAVED_OPEN = id;
        scopes.values().forEach(each -> each.card.setDisplay(each == scope));
        UIElement cardPage = Rows.page().addChildren(scope.card);
        ScrollerView scroller = Rows.fills(Rows.box());
        scroller.addScrollViewChild(cardPage);
        UIElement screen = Rows.page().addChildren(scroller);
        screen.layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100)
            .flexGrow(1).flexShrink(1).minHeight(0));
        nav.show(List.of(
            new Drilldown.Step(Component.translatable("folkways.tab.colony_settings"),
                "folkways.tab.colony_settings", this::closeScope),
            new Drilldown.Step(scope.title, "folkways.book.scope." + scope.id, () -> {
            })), screen);
        draw();
    }

    private void closeScope() {
        openScope = null;
        SAVED_OPEN = null;
        scopes.values().forEach(scope -> scope.card.setDisplay(false));
        nav.showRoot(rootView);
    }

    private void draw() {
        if (openScope == null) {
            return;
        }
        Scope scope = scopes.get(openScope);
        if (scope == null || !scope.card.isDisplayed()) {
            return;
        }
        CardStatus status = ClientCards.status(scope.id).filter(told -> told.colony().equals(colony)).orElse(null);
        // Upstream holds a card still while its working hours are being dragged on the timeline.
        if (status == scope.drawn || scope.view != null && scope.view.draggingHours()) {
            return;
        }
        scope.drawn = status;
        if (status != null && scope.view != null) {
            scope.view = scope.view.refresh(status);
        } else {
            scope.view = status == null ? null : CardView.of(status, BookCards.INLINE);
            scope.card.clearAllChildren();
            scope.card.addChildren(scope.view == null
                ? Rows.note(Component.translatable("folkways.rts.facility.waiting"))
                : scope.view.card());
        }
    }
}
