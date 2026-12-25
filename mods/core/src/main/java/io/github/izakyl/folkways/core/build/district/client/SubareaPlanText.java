package io.github.izakyl.folkways.core.build.district.client;

import com.google.gson.JsonElement;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * What a subarea's crop plan reads as on the facility detail shell: the summary of its planting mode, the configured
 * effects of that mode, how far a rotation has got and whether premium crops are preferred. The parsing and wording
 * stay with the district pages, so the detail shell shows exactly what the overhead subarea menu shows.
 */
public final class SubareaPlanText {

    /** One plan in words: its summary, its mode's effects, rotation progress and premium-first flag. */
    public record Lines(Component summary, Component effects, Optional<Component> progress, boolean premium) {

        public Lines {
            progress = progress == null ? Optional.empty() : progress;
        }
    }

    private SubareaPlanText() {
    }

    public static Optional<Lines> read(JsonElement element) {
        return DistrictData.cropPlan(element).map(SubareaPlanText::of);
    }

    private static Lines of(DistrictData.CropPlan plan) {
        return new Lines(DistrictPlans.summary(plan), DistrictPlans.effectsLine(plan),
            DistrictPlans.progress(plan), plan.preferPremium());
    }
}
