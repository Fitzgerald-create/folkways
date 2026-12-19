package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.district.client.DistrictClient;
import io.github.izakyl.folkways.core.front.api.ui.Draw;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/**
 * The colony's standing build orders, moved out of the facilities page into Build. Each row opens the order's card
 * and its map shows the site, as it did among the facilities.
 */
final class ConstructionPage implements Draw {

    private final BookFacilities.Reader reader = new BookFacilities.Reader(BuildContent.ID);
    private BookFacilities.Listing listing = BookFacilities.Listing.NONE;

    private UIElement table;
    private Label empty;
    private Label more;

    private ConstructionPage() {
    }

    static ConstructionPage of() {
        return new ConstructionPage();
    }

    @Override
    public UIElement build(Player player) {
        table = Rows.table();
        Tokens.name(table, "folkways.book.construction.list");
        empty = Rows.note(Component.translatable("folkways.page.build.empty"));
        Tokens.name(empty, "folkways.page.build.empty");
        more = Rows.note(Component.empty());
        empty.setDisplay(false);
        more.setDisplay(false);
        var paint = Drilldown.leafRow("folkways.page.build.districts",
            Component.translatable("folkways.page.build.districts"),
            Optional.of(ResourceLocation.withDefaultNamespace("filled_map")));
        if (LDLib2.isRemote()) {
            paint.setOnClick(event -> DistrictClient.open());
        }
        ScrollerView scroller = Rows.fills(Rows.box());
        scroller.addScrollViewChild(Rows.page().addChildren(empty, table, more));
        UIElement page = Rows.page().addChildren(paint, scroller);
        page.layout(layout -> layout.flexGrow(1).flexShrink(1).minHeight(0));
        page.addSyncValue(DataBindingBuilder.tagS2C(() -> reader.tag(player))
            .onSyncReceived(tag -> {
                listing = BookFacilities.parse(player.registryAccess(), tag);
                show();
            }).build().getSyncValue());
        return page;
    }

    private void show() {
        table.clearAllChildren();
        listing.entries().forEach(entry -> table.addChildren(BookFacilities.row(listing.colony(), entry)));
        empty.setDisplay(listing.entries().isEmpty());
        more.setDisplay(listing.more() > 0);
        more.setText(Component.translatable("folkways.book.facilities.more", listing.more()));
    }
}
