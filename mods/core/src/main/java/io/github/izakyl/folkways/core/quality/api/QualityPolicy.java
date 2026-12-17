package io.github.izakyl.folkways.core.quality.api;

import com.mojang.serialization.Codec;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;

/**
 * How a recipe decides whether quality passes from its ingredients to its output. Only
 * {@link #ALL_ELIGIBLE} is active by default; the other values are reserved for later policies and per-recipe data.
 */
public enum QualityPolicy implements StringRepresentable {
    /** The default: every consumed premium-ingredient input is premium, and at least one such input exists. */
    ALL_ELIGIBLE("all_eligible"),
    /** Every consumed input, including non-ingredient items, is premium, and there is at least one input. */
    ALL("all"),
    /** More than half of the consumed premium-ingredient inputs are premium, with at least one such input. */
    MAJORITY("majority"),
    /** At least one consumed premium-ingredient input is premium. */
    ANY("any"),
    /** Reserved: a recipe supplies its own policy; without one, nothing propagates. */
    PER_RECIPE("per_recipe"),
    /** Never propagates quality. */
    NONE("none");

    public static final Codec<QualityPolicy> CODEC = StringRepresentable.fromEnum(QualityPolicy::values);

    private final String name;

    QualityPolicy(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    public static QualityPolicy fromName(String name) {
        String normalized = name.toLowerCase(Locale.ROOT);
        for (QualityPolicy policy : values()) {
            if (policy.name.equals(normalized)) {
                return policy;
            }
        }
        throw new IllegalArgumentException("unknown quality policy: " + name);
    }
}
