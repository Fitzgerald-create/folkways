package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.gui.sync.bindings.IDataSource;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.core.front.api.ui.Draw;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import io.github.izakyl.folkways.core.front.api.ui.Windows;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/**
 * Every facility the colony has, whoever holds it: a group for each way the colony comes to have one that is drawn
 * or kept (zones, routes, what its services keep, what players defined), with a folder for each kind with more than
 * one inside it; blocks taken in stand at the top as folders of their own kind (beds, storage) between the routes
 * and what is kept, since a kind already says what a block is. Troubled ones come first everywhere. The default
 * filter is all facilities; a filter keeps one registered category or the troubled ones.
 *
 * <p>A group or kind opens its own screen inside the page, with a Back button and a breadcrumb home, rather than
 * unfolding in a tree; a facility's row still opens the unified detail shell beside the book, whose action opens
 * the facility's existing card, and its map shows the place from above. Build orders have their own page under
 * Build.
 */
final class FacilitiesPage implements Draw {

    private final BookFacilities.Reader reader = BookFacilities.Reader.without(BuildContent.ID);
    private final FacilityDetails details = new FacilityDetails();
    private final Drilldown nav = new Drilldown();
    private BookFacilities.Listing listing = BookFacilities.Listing.NONE;
    private FacilityCatalog.Category filter;
    private final List<Button> filterButtons = new ArrayList<>();
    private final List<FacilityCatalog.Category> filterKinds = new ArrayList<>();
    // The last detail request the client sent, as a sequence and facility id; the server opens what it names.
    private String openRequest = "";
    private int openSequence;

    private UIElement rootView;
    private UIElement table;
    private Label empty;
    private Label unmatched;
    private Label more;

    // The open sub-screen: a group, a kind, or a kind standing at the root (blocks taken in).
    private BookFacilities.Group openGroup;
    private ResourceLocation openKind;
    private Component openKindName;
    private String subShown;
    private UIElement subView;
    private UIElement subTable;
    private Label subEmpty;
    private Label subMore;

    @Override
    public UIElement build(Player player) {
        UIElement filters = Rows.strip();
        filters.layout(layout -> layout.flexWrap(FlexWrap.WRAP).gapAll(Rows.GAP));
        Tokens.name(filters, "folkways.book.facilities.filters");
        addFilter(filters, null, "all");
        for (FacilityCatalog.Category category : FacilityCatalog.Category.values()) {
            addFilter(filters, category, category.key());
        }
        syncFilters();

        table = Rows.table();
        Tokens.name(table, "folkways.book.facilities.list");
        empty = Rows.note(Component.translatable("folkways.book.facilities.empty"));
        Tokens.name(empty, "folkways.book.facilities.empty");
        unmatched = Rows.note(Component.translatable("folkways.book.facilities.unmatched"));
        unmatched.setDisplay(false);
        more = Rows.note(Component.empty());
        empty.setDisplay(false);
        more.setDisplay(false);
        ScrollerView scroller = Rows.fills(Rows.box());
        scroller.addScrollViewChild(Rows.page().addChildren(empty, unmatched, table, more));
        rootView = Rows.page().addChildren(filters, scroller);
        rootView.layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100)
            .flexGrow(1).flexShrink(1).minHeight(0));
        nav.showRoot(rootView);

        UIElement page = nav.frame();
        page.addSyncValue(DataBindingBuilder.tagS2C(() -> reader.tag(player))
            .onSyncReceived(tag -> {
                listing = BookFacilities.parse(player.registryAccess(), tag);
                show();
            }).build().getSyncValue());
        page.addSyncValue(DataBindingBuilder.tagS2C(() -> details.tag(player))
            .onSyncReceived(tag -> details.show(tag, player.registryAccess()))
            .build().getSyncValue());
        // One page-level value carries which row was pressed: rows are rebuilt on the client from the listing, so
        // their presses never go through a server event registered on the server's own element tree.
        var opener = DataBindingBuilder.stringC2S(this::openRequested).build();
        opener.setRemoteDataSource(IDataSource.of(ignored -> { }, () -> openRequest));
        page.addSyncValue(opener.getSyncValue());
        return page;
    }

    @Override
    public void windows(Player player, Windows desk) {
        details.windows(player, desk);
    }

    @Override
    public boolean titled() {
        return false;
    }

    /** Runs on the server when the client presses a row: shows that facility in the detail window. */
    private void openRequested(String request) {
        int split = request.indexOf(':');
        if (split <= 0 || split + 1 >= request.length()) {
            return;
        }
        try {
            details.open(UUID.fromString(request.substring(split + 1)));
        } catch (IllegalArgumentException malformed) {
            // Not a facility request; leave whatever the detail window shows.
        }
    }

    /** Runs on the client when a row is pressed: asks the server for that facility's details. */
    private void choose(BookFacilities.Entry entry) {
        openRequest = (++openSequence) + ":" + entry.id();
    }

    private void addFilter(UIElement strip, FacilityCatalog.Category category, String key) {
        Button button = new Button().setText(Component.translatable("folkways.book.facilities.filter." + key));
        button.layout(layout -> layout.widthAuto().flexShrink(0).height(18).paddingHorizontal(4));
        button.setOnClick(event -> {
            filter = category;
            syncFilters();
            backToRoot();
        });
        Tokens.name(button, "folkways.book.facilities.filter." + key);
        filterButtons.add(button);
        filterKinds.add(category);
        strip.addChildren(button);
    }

    private void syncFilters() {
        for (int index = 0; index < filterButtons.size(); index++) {
            Button button = filterButtons.get(index);
            if (Objects.equals(filterKinds.get(index), filter)) {
                button.addClass("folkways_chosen");
            } else {
                button.removeClass("folkways_chosen");
            }
        }
    }

    private void backToRoot() {
        openGroup = null;
        openKind = null;
        openKindName = null;
        show();
    }

    private Map<BookFacilities.Group, Map<ResourceLocation, List<BookFacilities.Entry>>> grouped() {
        // The listing comes troubled first, and each kind keeps that order.
        Map<BookFacilities.Group, Map<ResourceLocation, List<BookFacilities.Entry>>> grouped =
            new EnumMap<>(BookFacilities.Group.class);
        for (BookFacilities.Entry entry : listing.entries()) {
            if (filter == null || (entry.categories() & filter.bit()) != 0) {
                grouped.computeIfAbsent(entry.group(), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(entry.kind(), ignored -> new ArrayList<>()).add(entry);
            }
        }
        return grouped;
    }

    private void show() {
        Map<BookFacilities.Group, Map<ResourceLocation, List<BookFacilities.Entry>>> grouped = grouped();

        table.clearAllChildren();
        grouped.forEach((group, kinds) -> {
            if (group == BookFacilities.Group.BLOCKS) {
                ordered(kinds).forEach(entries -> table.addChildren(kindRow(null, entries)));
            } else {
                table.addChildren(groupRow(group, kinds));
            }
        });
        empty.setDisplay(listing.entries().isEmpty());
        unmatched.setDisplay(!listing.entries().isEmpty() && grouped.isEmpty());
        more.setDisplay(listing.more() > 0);
        more.setText(Component.translatable("folkways.book.facilities.more", listing.more()));

        if (openKind != null) {
            List<BookFacilities.Entry> entries = entriesOf(grouped, openGroup, openKind);
            if (entries == null || entries.isEmpty()) {
                if (openGroup != null && grouped.containsKey(openGroup)) {
                    openKind = null;
                    openKindName = null;
                } else {
                    openGroup = null;
                    openKind = null;
                    openKindName = null;
                    subShown = null;
                    nav.showRoot(rootView);
                    return;
                }
            }
        } else if (openGroup != null && !grouped.containsKey(openGroup)) {
            openGroup = null;
            subShown = null;
            nav.showRoot(rootView);
            return;
        }

        if (openKind == null && openGroup == null) {
            subShown = null;
            nav.showRoot(rootView);
            return;
        }
        String key = openKind != null
            ? "kind:" + (openGroup == null ? "" : openGroup.name()) + ":" + openKind
            : "group:" + openGroup.name();
        if (!key.equals(subShown)) {
            subShown = key;
            buildSubView();
        }
        nav.show(steps(), subView);
        fillSub(grouped);
    }

    private void buildSubView() {
        subTable = Rows.table();
        subEmpty = Rows.note(Component.translatable("folkways.book.facilities.unmatched"));
        subEmpty.setDisplay(false);
        subMore = Rows.note(Component.empty());
        subMore.setDisplay(false);
        ScrollerView scroller = Rows.fills(Rows.box());
        scroller.addScrollViewChild(Rows.page().addChildren(subEmpty, subTable, subMore));
        subView = Rows.page().addChildren(scroller);
        subView.layout(layout -> layout.flexDirection(FlexDirection.COLUMN).widthPercent(100)
            .flexGrow(1).flexShrink(1).minHeight(0));
    }

    private void fillSub(Map<BookFacilities.Group, Map<ResourceLocation, List<BookFacilities.Entry>>> grouped) {
        subTable.clearAllChildren();
        boolean any = false;
        if (openKind != null) {
            List<BookFacilities.Entry> entries = entriesOf(grouped, openGroup, openKind);
            if (entries != null) {
                for (BookFacilities.Entry entry : entries) {
                    subTable.addChildren(BookFacilities.row(listing.colony(), entry, this::choose));
                    any = true;
                }
            }
        } else if (openGroup != null) {
            Map<ResourceLocation, List<BookFacilities.Entry>> kinds = grouped.getOrDefault(openGroup, Map.of());
            List<List<BookFacilities.Entry>> ordered = ordered(kinds);
            for (List<BookFacilities.Entry> entries : ordered) {
                if (openGroup == BookFacilities.Group.DISTRICTS || entries.size() == 1 || ordered.size() == 1) {
                    for (BookFacilities.Entry entry : entries) {
                        subTable.addChildren(BookFacilities.row(listing.colony(), entry, this::choose));
                    }
                } else {
                    subTable.addChildren(kindRow(openGroup, entries));
                }
                any = true;
            }
        }
        subEmpty.setDisplay(!any);
        subMore.setDisplay(listing.more() > 0);
        subMore.setText(Component.translatable("folkways.book.facilities.more", listing.more()));
    }

    private static List<BookFacilities.Entry> entriesOf(
            Map<BookFacilities.Group, Map<ResourceLocation, List<BookFacilities.Entry>>> grouped,
            BookFacilities.Group group, ResourceLocation kind) {
        if (group != null) {
            return grouped.getOrDefault(group, Map.of()).get(kind);
        }
        List<BookFacilities.Entry> found = new ArrayList<>();
        for (Map<ResourceLocation, List<BookFacilities.Entry>> kinds : grouped.values()) {
            List<BookFacilities.Entry> entries = kinds.get(kind);
            if (entries != null) {
                found.addAll(entries);
            }
        }
        return found.isEmpty() ? null : found;
    }

    private Button groupRow(BookFacilities.Group group,
            Map<ResourceLocation, List<BookFacilities.Entry>> kinds) {
        List<BookFacilities.Entry> all = kinds.values().stream().flatMap(List::stream).toList();
        Button head = Drilldown.openRow("folkways.book.facilities.group." + group.key(), group.title(),
            Optional.of(group.icon()), countOf(all));
        head.setOnClick(event -> {
            openGroup = group;
            openKind = null;
            openKindName = null;
            show();
        });
        head.style(style -> style.tooltips(
            Component.translatable("folkways.book.facilities.count", all.size()),
            Component.translatable("folkways.action.open")));
        return head;
    }

    private Button kindRow(BookFacilities.Group parent, List<BookFacilities.Entry> entries) {
        BookFacilities.Entry first = entries.getFirst();
        Component name = first.kindName();
        Button head = Drilldown.openRow("folkways.book.facilities.kind." + Tokens.of(first.kind()), name,
            Optional.of(first.icon()), countOf(entries));
        head.setOnClick(event -> {
            openGroup = parent;
            openKind = first.kind();
            openKindName = name;
            show();
        });
        head.style(style -> style.tooltips(
            Component.translatable("folkways.book.facilities.count", entries.size()),
            Component.translatable("folkways.action.open")));
        return head;
    }

    private static List<List<BookFacilities.Entry>> ordered(Map<ResourceLocation, List<BookFacilities.Entry>> kinds) {
        return kinds.values().stream()
            .sorted(Comparator.comparing((List<BookFacilities.Entry> entries) -> !entries.getFirst().trouble())
                .thenComparing(entries -> entries.getFirst().kindName().getString()))
            .toList();
    }

    // How many a group or kind holds, at its end: the troubled ones in red before the whole count.
    private static Component countOf(List<BookFacilities.Entry> entries) {
        long troubled = entries.stream().filter(BookFacilities.Entry::trouble).count();
        return troubled == 0 ? Component.literal(String.valueOf(entries.size()))
            : Component.empty().append(Component.literal(String.valueOf(troubled))
                .withColor(BookFacilities.TROUBLE & 0xFFFFFF)).append(" / " + entries.size());
    }

    private List<Drilldown.Step> steps() {
        List<Drilldown.Step> steps = new ArrayList<>();
        steps.add(new Drilldown.Step(Component.translatable("folkways.tab.facilities"), "folkways.tab.facilities",
            () -> backToRoot()));
        if (openGroup != null) {
            BookFacilities.Group group = openGroup;
            steps.add(new Drilldown.Step(group.title(), "folkways.book.facilities.group." + group.key(), () -> {
                openKind = null;
                openKindName = null;
                show();
            }));
        }
        if (openKind != null) {
            Component name = openKindName == null ? Component.literal(Tokens.of(openKind)) : openKindName;
            steps.add(new Drilldown.Step(name, "folkways.book.facilities.kind." + Tokens.of(openKind), () -> {
            }));
        }
        return steps;
    }
}
