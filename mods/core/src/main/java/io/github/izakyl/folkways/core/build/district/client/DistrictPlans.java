package io.github.izakyl.folkways.core.build.district.client;

import io.github.izakyl.folkways.core.front.api.ui.Picker;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * How a parcel's crop plan reads on the district card, the subarea menu and the plan editor: its kind, ordered
 * crops (with a resting step named in words), trigger, period, and the current rotation cycle and progress. All
 * crop names come from the game's own item and block names through {@link Picker}.
 */
final class DistrictPlans {

    static final String KEY = "folkways.district.plan.";
    private static final String ARROW = " → ";
    private static final String SLASH = " / ";

    private DistrictPlans() {
    }

    static Component kindName(String kind) {
        String key = kind == null ? "" : kind.toLowerCase(Locale.ROOT);
        return Component.translatableWithFallback(KEY + "kind." + key, kind == null ? "" : kind);
    }

    static Component triggerName(String trigger) {
        String key = trigger == null ? "harvest" : trigger.toLowerCase(Locale.ROOT);
        return Component.translatableWithFallback(KEY + "trigger." + key, trigger == null ? "" : trigger);
    }

    /** One crop of a plan: the resting step is named in words, every other crop by its item or block name. */
    static Component cropName(String id) {
        if (id == null || id.isEmpty()) {
            return Component.translatable(KEY + "fallow_step");
        }
        if (CropPlan.FALLOW_CROP.toString().equals(id)) {
            return Component.translatable(KEY + "fallow_step");
        }
        ResourceLocation crop = ResourceLocation.tryParse(id);
        return crop == null ? Component.literal(id) : Picker.labelOf(crop);
    }

    static ItemStack cropIcon(String id) {
        ResourceLocation crop = id == null ? null : ResourceLocation.tryParse(id);
        return crop == null ? ItemStack.EMPTY : Picker.iconOf(crop);
    }

    /** The plan in one line: what it grows, and for a rotation its trigger and period. */
    static Component summary(DistrictData.CropPlan plan) {
        return switch (plan.kind()) {
            case "SINGLE" -> Component.translatable(KEY + "summary.single", firstCrop(plan));
            case "NURSERY" -> Component.translatable(KEY + "summary.nursery", firstCrop(plan));
            case "MIX_STRIPES" -> Component.translatable(KEY + "summary.mix_stripes",
                sequence(plan.crops(), SLASH));
            case "MIX_CHECKER" -> Component.translatable(KEY + "summary.mix_checker",
                sequence(plan.crops(), SLASH));
            case "FALLOW" -> Component.translatable(KEY + "summary.fallow");
            case "ROTATION" -> Component.translatable(KEY + "summary.rotation",
                sequence(plan.crops(), ARROW), triggerName(plan.trigger()), periodText(plan));
            default -> kindName(plan.kind());
        };
    }

    /** How far a rotation has got now, or that the parcel rests; empty when the summary already says it all. */
    static Optional<Component> progress(DistrictData.CropPlan plan) {
        if (plan.rotation()) {
            Component growing = plan.growing().map(DistrictPlans::cropName)
                .orElseGet(() -> Component.translatable(KEY + "fallow_step"));
            return Optional.of(Component.translatable(KEY + "progress.rotation", growing,
                plan.cycle() + 1, plan.progress(), plan.period()));
        }
        if (plan.resting()) {
            return Optional.of(Component.translatable(KEY + "resting"));
        }
        return Optional.empty();
    }

    private static Component periodText(DistrictData.CropPlan plan) {
        String unit = "DAYS".equals(plan.trigger()) ? KEY + "period.days" : KEY + "period.harvest";
        return Component.translatable(unit, plan.period());
    }

    private static Component firstCrop(DistrictData.CropPlan plan) {
        List<String> crops = plan.crops();
        return crops.isEmpty() ? Component.empty() : cropName(crops.getFirst());
    }

    private static Component sequence(List<String> crops, String separator) {
        MutableComponent line = Component.empty();
        for (int index = 0; index < crops.size(); index++) {
            if (index > 0) {
                line.append(Component.literal(separator));
            }
            line.append(cropName(crops.get(index)));
        }
        return line;
    }
}
