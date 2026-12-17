package io.github.izakyl.folkways.core.quality.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.jetbrains.annotations.Nullable;

/** Adds a stack's quality line, and the final food values when that quality changes what it restores. */
public final class QualityTooltips {

    private QualityTooltips() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(ItemTooltipEvent.class, QualityTooltips::onTooltip);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        append(event.getItemStack(), event.getEntity(), event.getToolTip());
    }

    public static void append(ItemStack stack, List<Component> lines) {
        append(stack, null, lines);
    }

    public static void append(ItemStack stack, @Nullable LivingEntity eater, List<Component> lines) {
        Optional<QualityDefinition> definition = QualityApi.get(stack);
        if (definition.isEmpty()) {
            return;
        }
        lines.add(definition.get().tooltip());
        QualityFoodBonus.of(stack, eater).ifPresent(restored -> lines.add(Component.translatable(
            "folkways.quality.food_bonus", number(restored.nutrition()), number(restored.saturation()))));
    }

    private static String number(double value) {
        if (value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
