package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.api.FacilityLevels;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSettings;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier;
import io.github.izakyl.folkways.core.work.api.Workload;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * The merged trait-effect query for a farm: the facility's own evaluation (area traits) and, when the context names
 * a subarea, that subarea's evaluation are summed per key and clamped once by {@link FacilityEffectSettings}. The
 * subarea's current style is put on the context so a scope limited to one subarea style only reaches that subarea.
 * All effect consumers — output settlement, premium chance, work ticks, seeds, deposits, mood, moisture, irrigation
 * and roads — read through here so no key is capped twice or leaked across layers.
 */
public final class FarmTraitEffects {

    private FarmTraitEffects() {
    }

    /** The merged ledger for one settlement context. */
    public static FacilityEffectLedger ledger(WorkContext work) {
        return merged(work.facility(), work.facilityType(), work.parcelRole(), work.parcelId(), work.work(), null);
    }

    /** The merged ledger for one premium-chance context. */
    public static FacilityEffectLedger ledger(PremiumChanceModifier.Context context) {
        return merged(context.facility(), context.facilityType(), context.parcelRole(), context.parcelId(),
            context.work(), null);
    }

    /** The merged ledger for a farm zone, parcel and work activity; empty when no facility is named. */
    public static FacilityEffectLedger ledger(Optional<UUID> facility, ResourceLocation facilityType,
            Optional<String> parcelRole, Optional<String> parcelId, Optional<ResourceLocation> work) {
        if (facility.isEmpty()) {
            return FacilityEffects.query(List.of(), context(parcelRole, parcelId, work, Optional.empty()),
                FacilityEffects.settings());
        }
        return merged(facility.get(), facilityType, parcelRole, parcelId, work, null);
    }

    /** The merged ledger of a named facility. */
    public static FacilityEffectLedger ledger(UUID facility, ResourceLocation facilityType,
            Optional<String> parcelRole, Optional<String> parcelId, Optional<ResourceLocation> work) {
        return merged(facility, facilityType, parcelRole, parcelId, work, null);
    }

    /** The area evaluation's ledger alone, for area-wide queries such as roads and irrigation reach. */
    public static FacilityEffectLedger ledgerAtFacility(UUID facility, ResourceLocation facilityType) {
        return FacilityEffects.evaluation(facility, facilityType)
            .map(FacilityEffects::atFacility)
            .orElseGet(() -> FacilityEffects.query(List.of(), EffectContext.facility(), FacilityEffects.settings()));
    }

    /** One subarea evaluation's ledger alone, for per-subarea daily grants such as its first-harvest deposit. */
    public static FacilityEffectLedger subareaLedger(UUID facility, ResourceLocation facilityType,
            Optional<String> parcelRole, String parcelId, Optional<ResourceLocation> work) {
        FacilityEffectSettings settings = FacilityEffects.settings();
        BuildingEvaluation subarea = FacilityEffects.subareaEvaluation(facility, facilityType, parcelId).orElse(null);
        Optional<String> style = styleOf(subarea);
        EffectContext context = context(parcelRole, Optional.of(parcelId), work, style);
        if (subarea == null) {
            return FacilityEffects.query(List.of(), context, settings);
        }
        return FacilityEffects.query(subarea.contributions(), context, settings, subarea.grade());
    }

    /**
     * The output modifiers of a farm settlement with the level's baseline applied once across both layers. A
     * parcel's crop-plan output joins the buildings' output bonus before the one configured count cap cuts the
     * total, so the combined multiplier never exceeds the cap.
     */
    public static List<OutputModifier> outputModifiers(ResourceLocation source, WorkContext work, int level) {
        FacilityEffectLedger ledger = merged(work.facility(), work.facilityType(), work.parcelRole(), work.parcelId(),
            work.work(), level);
        double planOutput = FarmCropPlanEffects.output(work.facility(), work.parcelId())
            + FarmEventEffects.output(work.facility());
        if (planOutput <= 0.0D) {
            return FacilityEffects.outputModifiers(source, ledger, work);
        }
        OutputModifier.Scope scope = new OutputModifier.Scope(Optional.of(work.facilityType()), work.area(),
            work.work(), Optional.empty());
        List<OutputModifier> modifiers = new ArrayList<>(2);
        double countBonus = Math.min(ledger.primaryOutputBonus() + planOutput,
            ledger.settings().primaryOutputCountCap());
        if (countBonus > 0.0D) {
            modifiers.add(OutputModifier.multiply(source, OutputModifier.Target.COUNT, 1.0D + countBonus, scope));
        }
        double highTierBonus = ledger.highTierChanceBonus();
        if (highTierBonus > 0.0D) {
            modifiers.add(OutputModifier.add(source, OutputModifier.Target.HIGH_TIER_CHANCE, highTierBonus, scope));
        }
        return List.copyOf(modifiers);
    }

    /** The premium-chance modifiers passing the merged, clamped trait bonus to the quality roll. */
    public static List<PremiumChanceModifier> premiumChanceModifiers() {
        return List.of(FarmTraitEffects::premiumChanceBonus);
    }

    /**
     * The merged, clamped premium-chance bonus for one settlement context: the trait layers' bonus plus the
     * crop-plan bonus of the settlement's parcel. Both travel as one modifier so the quality roll caps their sum
     * once, at the facility-side +10pp ceiling and the overall 25% ceiling.
     */
    public static double premiumChanceBonus(PremiumChanceModifier.Context context) {
        return ledger(context).premiumChanceBonus()
            + FarmCropPlanEffects.premium(context.facility(), context.parcelId())
            + FarmEventEffects.premium(context.facility());
    }

    /** The ticks one piece of farm work takes when its trait work-time reduction is applied, rounding up. */
    public static int workTicks(WorkContext work, int baseTicks) {
        if (baseTicks <= 0) {
            return 0;
        }
        return reducedTicks(baseTicks, ledger(work).applied(FacilityEffectKeys.WORK_TIME_REDUCTION)
            + FarmEventEffects.workReduction(work.facility()));
    }

    /** The work-time reduction of one farm work context, already clamped by the configured ceiling. */
    public static double workTimeReduction(Optional<UUID> facility, ResourceLocation facilityType,
            Optional<String> parcelRole, Optional<String> parcelId) {
        if (facility.isEmpty()) {
            return 0.0D;
        }
        return Math.clamp(ledger(facility.get(), facilityType, parcelRole, parcelId, Optional.empty())
            .applied(FacilityEffectKeys.WORK_TIME_REDUCTION) + FarmEventEffects.workReduction(facility.get()),
            0.0D, FolkwaysConfig.workTimeReductionCap());
    }

    /**
     * Wraps a one-shot farm workload so its wind-up is shortened by the trait work-time reduction of the chore's
     * facility and subarea before the worker's own haste is applied.
     */
    public static Workload reduced(Workload workload, Optional<UUID> facility, ResourceLocation facilityType,
            String parcelRole, String parcelId) {
        if (!(workload instanceof Workload.Once once) || once.baseTicks() <= 0 || facility.isEmpty()) {
            return workload;
        }
        int baseTicks = once.baseTicks();
        Workload.Haste haste = once.haste();
        Optional<String> role = Optional.ofNullable(parcelRole).filter(text -> !text.isBlank());
        Optional<String> parcel = Optional.ofNullable(parcelId).filter(text -> !text.isBlank());
        Workload.Haste adjusted = who -> {
            double reduction = Math.clamp(
                ledger(facility.get(), facilityType, role, parcel, Optional.empty())
                    .applied(FacilityEffectKeys.WORK_TIME_REDUCTION)
                    + FarmEventEffects.workReduction(facility.get()),
                0.0D, FolkwaysConfig.workTimeReductionCap());
            int ticks = reducedTicks(baseTicks, reduction);
            return haste.of(who) * ticks / (double) baseTicks;
        };
        return new Workload.Once(baseTicks, adjusted);
    }

    private static int reducedTicks(int baseTicks, double reduction) {
        double cap = Math.clamp(FolkwaysConfig.workTimeReductionCap(), 0.0D, 1.0D);
        double value = Math.clamp(reduction, 0.0D, cap);
        if (value <= 0.0D) {
            return baseTicks;
        }
        return (int) Math.max(1L, (long) Math.ceil(baseTicks * (1.0D - value)));
    }

    private static FacilityEffectLedger merged(UUID facility, ResourceLocation facilityType,
            Optional<String> parcelRole, Optional<String> parcelId, Optional<ResourceLocation> work,
            Integer explicitLevel) {
        FacilityEffectSettings settings = FacilityEffects.settings();
        BuildingEvaluation area = FacilityEffects.evaluation(facility, facilityType).orElse(null);
        Optional<String> wantedParcel = parcelId.filter(text -> !text.isBlank());
        BuildingEvaluation subarea = wantedParcel
            .map(id -> FacilityEffects.subareaEvaluation(facility, facilityType, id).orElse(null))
            .orElse(null);
        EffectContext context = context(parcelRole, parcelId, work, styleOf(subarea));
        int level = explicitLevel != null ? explicitLevel
            : area != null ? area.grade()
            : subarea != null ? subarea.grade()
            : FacilityLevels.MIN_LEVEL;
        if (area == null && subarea == null) {
            return FacilityEffects.query(level, context, settings);
        }
        List<BuildingEvaluation.Contribution> contributions = new ArrayList<>();
        if (area != null) {
            contributions.addAll(area.contributions());
        }
        if (subarea != null) {
            contributions.addAll(subarea.contributions());
        }
        return FacilityEffects.query(contributions, context, settings, level);
    }

    private static Optional<String> styleOf(BuildingEvaluation subarea) {
        if (subarea == null || subarea.style().status() != BuildingEvaluation.AxisStatus.MATCHED) {
            return Optional.empty();
        }
        return subarea.style().matched().filter(style -> !style.isBlank());
    }

    private static EffectContext context(Optional<String> parcelRole, Optional<String> parcelId,
            Optional<ResourceLocation> work, Optional<String> subareaStyle) {
        EffectContext.Builder builder = EffectContext.builder();
        work.ifPresent(id -> builder.work(id.toString()));
        parcelRole.filter(text -> !text.isBlank()).ifPresent(builder::parcelRole);
        parcelId.filter(text -> !text.isBlank()).ifPresent(builder::parcelId);
        subareaStyle.filter(text -> !text.isBlank()).ifPresent(builder::subareaStyle);
        return builder.build();
    }
}
