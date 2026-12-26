package io.github.izakyl.folkways.core.front.api;

import io.github.izakyl.folkways.core.building.api.FacilityEffectKey;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Formats the merged trait effects a farm panel and the colony book show: one heading and one line per effect
 * key with its current clamped value, never per trait node. BONUS keys show as percentages and POINTS keys as
 * plain numbers.
 */
public final class TraitEffectText {

    /** The heading line that introduces the merged effects list. */
    public static final String HEADING = "folkways.farm.card.trait_effects";
    /** One effect line: its name and its current value. */
    public static final String LINE = "folkways.farm.card.trait_effect";
    /** The translation key prefix of one effect's name, followed by the key's path. */
    public static final String NAME_PREFIX = "folkways.farm.card.effect.";

    /** One merged effect as the panels show it: the key's path, its current value and how it reads. */
    public record Effect(String stat, double value, boolean percent) {

        public Effect {
            if (stat == null || stat.isBlank()) {
                throw new IllegalArgumentException("a trait effect names its stat");
            }
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("a trait effect value must be finite");
            }
        }
    }

    private TraitEffectText() {
    }

    /** The positive effects of one trait ledger, in first-seen order. */
    public static List<Effect> effects(FacilityEffectLedger ledger) {
        List<Effect> effects = new ArrayList<>();
        for (Map.Entry<ResourceLocation, FacilityEffectLedger.Value> entry : ledger.values().entrySet()) {
            FacilityEffectLedger.Value value = entry.getValue();
            if (value.applied() <= 0.0D) {
                continue;
            }
            FacilityEffectKey key = value.key();
            effects.add(new Effect(key.id().getPath(), value.applied(),
                key.kind() == FacilityEffectKey.Kind.BONUS));
        }
        return List.copyOf(effects);
    }

    /** The name of one effect. */
    public static Component name(Effect effect) {
        return Component.translatable(NAME_PREFIX + effect.stat());
    }

    /** The current value of one effect with its plus sign, such as +5% or +2. */
    public static String formatted(Effect effect) {
        return "+" + number(effect.value(), effect.percent());
    }

    private static String number(double value, boolean percent) {
        double shown = percent ? value * 100.0D : value;
        double rounded = Math.rint(shown * 10.0D) / 10.0D;
        if (rounded == Math.rint(rounded)) {
            return Long.toString((long) rounded);
        }
        return String.format(Locale.ROOT, "%.1f", rounded);
    }

    /** One effect as a panel line: its name and its current value. */
    public static Component line(Effect effect) {
        return Component.translatable(LINE, name(effect), formatted(effect));
    }

    /** The heading line plus one line per effect; empty when no effect applies. */
    public static List<Line> lines(List<Effect> effects) {
        if (effects == null || effects.isEmpty()) {
            return List.of();
        }
        List<Line> lines = new ArrayList<>(effects.size() + 1);
        lines.add(Line.text(Component.translatable(HEADING)));
        for (Effect effect : effects) {
            lines.add(Line.text(line(effect)));
        }
        return List.copyOf(lines);
    }
}
