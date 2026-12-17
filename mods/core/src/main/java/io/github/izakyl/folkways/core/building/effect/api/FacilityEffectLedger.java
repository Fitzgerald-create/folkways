package io.github.izakyl.folkways.core.building.effect.api;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKey;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * The clamped totals of one facility's effects for one scope query. Only contributions whose scope matches the
 * query context take part; a parcel, cell, entity or work scope never leaks into another context or upward to the
 * facility. Adds are summed, multipliers are multiplied as factors around 1, and the total is held between zero
 * and the key's ceiling from {@link FacilityEffectSettings}.
 */
public final class FacilityEffectLedger {

    /** The aggregate of one key: its parts, unclamped total, clamped total and ceiling. */
    public record Value(FacilityEffectKey key, double added, double multiplied, double raw, double applied,
            double cap, boolean capped) {

        public Value {
            Objects.requireNonNull(key, "key");
            if (!Double.isFinite(added) || !Double.isFinite(multiplied) || !Double.isFinite(applied)
                    || Double.isNaN(cap) || (!Double.isFinite(cap) && cap != Double.POSITIVE_INFINITY)) {
                throw new IllegalArgumentException("facility effect values must be finite");
            }
        }
    }

    private final EffectContext context;
    private final FacilityEffectSettings settings;
    private final Map<ResourceLocation, Value> values;
    private final List<BuildingEvaluation.Contribution> contributions;

    FacilityEffectLedger(EffectContext context, FacilityEffectSettings settings, Map<ResourceLocation, Value> values,
            List<BuildingEvaluation.Contribution> contributions) {
        this.context = Objects.requireNonNull(context, "context");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        this.contributions = List.copyOf(contributions);
    }

    /** The context this ledger was queried for. */
    public EffectContext context() {
        return context;
    }

    public FacilityEffectSettings settings() {
        return settings;
    }

    /** Every key present in the matching contributions, in first-seen order. */
    public Map<ResourceLocation, Value> values() {
        return values;
    }

    /** The matching contributions that were aggregated. */
    public List<BuildingEvaluation.Contribution> contributions() {
        return contributions;
    }

    public Optional<Value> value(FacilityEffectKey key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(values.get(key.id()));
    }

    public Optional<Value> value(ResourceLocation key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(values.get(key));
    }

    /** The clamped total for a key; a key with no matching effect is zero. */
    public double applied(FacilityEffectKey key) {
        return value(key).map(Value::applied).orElse(0.0D);
    }

    public double applied(ResourceLocation key) {
        return value(key).map(Value::applied).orElse(0.0D);
    }

    /** Whether the raw total exceeded the key's ceiling. */
    public boolean capped(FacilityEffectKey key) {
        return value(key).map(Value::capped).orElse(false);
    }

    public boolean capped(ResourceLocation key) {
        return value(key).map(Value::capped).orElse(false);
    }

    /** The clamped output-count bonus as a fraction: 0.40 is +40%. */
    public double primaryOutputBonus() {
        return applied(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT);
    }

    /** The clamped high-tier chance bonus as a fraction: 0.10 is +10 percentage points. */
    public double highTierChanceBonus() {
        return applied(FacilityEffectKeys.HIGH_TIER_CHANCE);
    }

    /** The clamped premium-chance bonus as a fraction: 0.10 is +10 percentage points. */
    public double premiumChanceBonus() {
        return applied(FacilityEffectKeys.PREMIUM_CHANCE);
    }

    /** The clamped scenery value contributed by the matching effects. */
    public double scenery() {
        return applied(FacilityEffectKeys.SCENERY);
    }

    /** The multiplier applied to output counts: 1 plus the clamped count bonus. */
    public double outputCountFactor() {
        return 1.0D + primaryOutputBonus();
    }
}
