package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.vfyjxf.taffy.style.FlexDirection;
import io.github.izakyl.folkways.core.front.api.ui.Draw;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** The colony's own settings: every scope's card, then the actions that affect the whole colony. */
final class ColonySettingsPage implements Draw {

    private ColonySettingsPage() {
    }

    static ColonySettingsPage of() {
        return new ColonySettingsPage();
    }

    @Override
    public UIElement build(Player player) {
        Razing razing = new Razing();
        UIElement advanced = Rows.table();
        advanced.addChildren(Rows.row().addChildren(
            Rows.icon(ItemStack.EMPTY),
            Rows.name(Component.translatable("folkways.settings.colony")),
            razing.asker(player)));
        UIElement extra = Rows.page().addChildren(
            Rows.heading(Component.translatable("folkways.book.settings.advanced")), advanced);
        UIElement content = new ScopeCards().build(player, extra);
        UIElement page = Rows.page().addChildren(content, razing.confirmation(player, content));
        page.layout(layout -> layout.flexDirection(FlexDirection.COLUMN)
            .flexGrow(1).flexShrink(1).minHeight(0));
        return page;
    }
}
