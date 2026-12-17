package io.github.izakyl.folkways.core.quality.api;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Adds a stack's quality line to its tooltip. Ordinary stacks add nothing. */
public final class QualityTooltips {

    private QualityTooltips() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(ItemTooltipEvent.class, QualityTooltips::onTooltip);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        append(event.getItemStack(), event.getToolTip());
    }

    public static void append(ItemStack stack, List<Component> lines) {
        QualityApi.get(stack).ifPresent(definition -> lines.add(definition.tooltip()));
    }
}
