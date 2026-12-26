package io.github.izakyl.folkways.core.building.effect.api;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.EffectScope;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKey;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.api.FacilityLevels;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * The M16 service: queries a building evaluation's effects by {@link io.github.izakyl.folkways.core.building.api.EffectScope}
 * and aggregates them into clamped {@link FacilityEffectLedger} totals, then hands the totals to the M21 output
 * modifiers and the quality premium-chance modifiers. Nothing here touches resident {@code core.effect} stats.
 */
public final class FacilityEffects {

    /** The modifier source used for facility-side building effects in output settlements. */
    public static final ResourceLocation MODIFIER_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "building_effects");

    private static volatile FacilityEffectSource source = FacilityEffectSource.none();

    private FacilityEffects() {
    }

    /** Replaces the source that answers which evaluation a facility currently holds. */
    public static void source(FacilityEffectSource next) {
        source = Objects.requireNonNull(next, "source");
    }

    public static FacilityEffectSource source() {
        return source;
    }

    /** Goes back to knowing no facility; meant for tests and for a server that has not published evaluations. */
    public static void resetSource() {
        source = FacilityEffectSource.none();
    }

    /** The configured facility-side ceilings. */
    public static FacilityEffectSettings settings() {
        return FolkwaysConfig.facilityEffectSettings();
    }

    /** The current evaluation of a facility from the published source. */
    public static Optional<BuildingEvaluation> evaluation(UUID facility, ResourceLocation facilityType) {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        return source.evaluation(facility, facilityType);
    }

    /** Every subarea evaluation published for a facility, keyed by parcel id. */
    public static Map<String, BuildingEvaluation> subareaEvaluations(UUID facility, ResourceLocation facilityType) {
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(facilityType, "facilityType");
        Map<String, BuildingEvaluation> found = source.subareaEvaluations(facility, facilityType);
        return found == null ? Map.of() : found;
    }

    /** The current evaluation of one subarea of a facility, when it is published. */
    public static Optional<BuildingEvaluation> subareaEvaluation(UUID facility, ResourceLocation facilityType,
            String parcelId) {
        Objects.requireNonNull(parcelId, "parcelId");
        return Optional.ofNullable(subareaEvaluations(facility, facilityType).get(parcelId));
    }

    // ---- Scope contexts ----

    /** The context of a parcel query: its role and id, as the parcel itself reports them. */
    public static EffectContext context(Parcel parcel) {
        Objects.requireNonNull(parcel, "parcel");
        return EffectContext.builder().parcelRole(parcel.scopeRole()).parcelId(parcel.scopeId()).build();
    }

    /**
     * The context of a work context: its work activity plus its area when one is named. The area is compared to
     * both the parcel role and the parcel id, so a scope naming either matches and one naming both stays strict.
     */
    public static EffectContext context(WorkContext work) {
        Objects.requireNonNull(work, "work");
        EffectContext.Builder builder = EffectContext.builder();
        work.work().ifPresent(id -> builder.work(id.toString()));
        if (work.parcelRole().isPresent() || work.parcelId().isPresent()) {
            work.parcelRole().ifPresent(builder::parcelRole);
            work.parcelId().ifPresent(builder::parcelId);
        } else {
            work.area().ifPresent(area -> {
                String text = area.toString();
                builder.parcelRole(text).parcelId(text);
            });
        }
        return builder.build();
    }

    /** A work context narrowed to one explicit parcel. */
    public static EffectContext context(WorkContext work, Parcel parcel) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(parcel, "parcel");
        EffectContext.Builder builder = EffectContext.builder();
        work.work().ifPresent(id -> builder.work(id.toString()));
        builder.parcelRole(parcel.scopeRole()).parcelId(parcel.scopeId());
        return builder.build();
    }

    /** The context a premium-chance modifier receives: its work activity and area. */
    public static EffectContext context(PremiumChanceModifier.Context context) {
        Objects.requireNonNull(context, "context");
        EffectContext.Builder builder = EffectContext.builder();
        context.work().ifPresent(id -> builder.work(id.toString()));
        if (context.parcelRole().isPresent() || context.parcelId().isPresent()) {
            context.parcelRole().ifPresent(builder::parcelRole);
            context.parcelId().ifPresent(builder::parcelId);
        } else {
            context.area().ifPresent(area -> {
                String text = area.toString();
                builder.parcelRole(text).parcelId(text);
            });
        }
        return builder.build();
    }

    // ---- Scope queries ----

    public static FacilityEffectLedger atFacility(BuildingEvaluation evaluation) {
        return query(evaluation, EffectContext.facility(), settings());
    }

    public static FacilityEffectLedger atParcel(BuildingEvaluation evaluation, Parcel parcel) {
        return query(evaluation, context(parcel), settings());
    }

    /** A parcel query by role, id or both; a null field is left out. */
    public static FacilityEffectLedger atParcel(BuildingEvaluation evaluation, String role, String id) {
        EffectContext.Builder builder = EffectContext.builder();
        if (role != null) {
            builder.parcelRole(role);
        }
        if (id != null) {
            builder.parcelId(id);
        }
        return query(evaluation, builder.build(), settings());
    }

    /** A cell query; a null property is left out. */
    public static FacilityEffectLedger atCell(BuildingEvaluation evaluation, String predicate, Boolean covered,
            Boolean understory) {
        EffectContext.Builder builder = EffectContext.builder();
        if (predicate != null) {
            builder.cellPredicate(predicate);
        }
        if (covered != null) {
            builder.covered(covered);
        }
        if (understory != null) {
            builder.understory(understory);
        }
        return query(evaluation, builder.build(), settings());
    }

    /** An entity query by the parcel role, id or both the entity is kept in; a null field is left out. */
    public static FacilityEffectLedger atEntity(BuildingEvaluation evaluation, String parcelRole, String parcelId) {
        EffectContext.Builder builder = EffectContext.builder();
        if (parcelRole != null) {
            builder.entityParcelRole(parcelRole);
        }
        if (parcelId != null) {
            builder.entityParcelId(parcelId);
        }
        return query(evaluation, builder.build(), settings());
    }

    public static FacilityEffectLedger atWork(BuildingEvaluation evaluation, String work) {
        Objects.requireNonNull(work, "work");
        return query(evaluation, EffectContext.builder().work(work).build(), settings());
    }

    public static FacilityEffectLedger atWorkContext(BuildingEvaluation evaluation, WorkContext work) {
        return query(evaluation, context(work), settings());
    }

    public static FacilityEffectLedger atWorkContext(BuildingEvaluation evaluation, WorkContext work, Parcel parcel) {
        return query(evaluation, context(work, parcel), settings());
    }

    public static FacilityEffectLedger query(BuildingEvaluation evaluation, EffectContext context) {
        return query(evaluation, context, settings());
    }

    public static FacilityEffectLedger query(BuildingEvaluation evaluation, EffectContext context,
            FacilityEffectSettings settings) {
        Objects.requireNonNull(evaluation, "evaluation");
        return query(evaluation.contributions(), context, settings, evaluation.grade());
    }

    /** Queries an evaluation with an explicit facility level replacing its recorded grade. */
    public static FacilityEffectLedger query(BuildingEvaluation evaluation, int level, EffectContext context,
            FacilityEffectSettings settings) {
        Objects.requireNonNull(evaluation, "evaluation");
        return query(evaluation.contributions(), context, settings, level);
    }

    /** The ledger of one facility level alone, without a building evaluation. */
    public static FacilityEffectLedger query(int level, EffectContext context, FacilityEffectSettings settings) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(settings, "settings");
        return query(List.of(), context, settings, level);
    }

    /** Filters and aggregates raw contributions for one context; effects of other scopes are excluded. */
    public static FacilityEffectLedger query(List<BuildingEvaluation.Contribution> contributions,
            EffectContext context, FacilityEffectSettings settings) {
        return query(contributions, context, settings, FacilityLevels.MIN_LEVEL);
    }

    /** Filters and aggregates raw contributions for one context with an explicit facility level. */
    public static FacilityEffectLedger query(List<BuildingEvaluation.Contribution> contributions,
            EffectContext context, FacilityEffectSettings settings, int level) {
        Objects.requireNonNull(contributions, "contributions");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(settings, "settings");
        contributions = withLevel(contributions, level);
        List<BuildingEvaluation.Contribution> matching = new ArrayList<>();
        Map<ResourceLocation, Accumulator> accumulators = new LinkedHashMap<>();
        for (BuildingEvaluation.Contribution contribution : contributions) {
            Objects.requireNonNull(contribution, "contribution");
            BuildingEffect effect = contribution.effect();
            if (!effect.scope().matches(context)) {
                continue;
            }
            FacilityEffectKeys.validate(effect);
            FacilityEffectKey key = FacilityEffectKeys.require(effect.stat());
            matching.add(contribution);
            accumulators.computeIfAbsent(key.id(), id -> new Accumulator(key)).add(effect);
        }
        Map<ResourceLocation, FacilityEffectLedger.Value> values = new LinkedHashMap<>();
        for (Accumulator accumulator : accumulators.values()) {
            values.put(accumulator.key.id(), accumulator.value(settings));
        }
        return new FacilityEffectLedger(context, settings, values, matching);
    }

    /**
     * Aggregates only the contributions named by source ids, with no scope filtering and no level baseline: the
     * merged ledger a panel shows for its unlocked trait nodes. Each key is clamped once by the ceilings.
     */
    public static FacilityEffectLedger traitLedger(BuildingEvaluation evaluation, Collection<String> sourceIds) {
        return traitLedger(evaluation, sourceIds, settings());
    }

    public static FacilityEffectLedger traitLedger(BuildingEvaluation evaluation, Collection<String> sourceIds,
            FacilityEffectSettings settings) {
        Objects.requireNonNull(evaluation, "evaluation");
        Objects.requireNonNull(sourceIds, "sourceIds");
        Objects.requireNonNull(settings, "settings");
        Set<String> wanted = new HashSet<>(sourceIds);
        List<BuildingEvaluation.Contribution> matching = new ArrayList<>();
        Map<ResourceLocation, Accumulator> accumulators = new LinkedHashMap<>();
        for (BuildingEvaluation.Contribution contribution : evaluation.contributions()) {
            if (contribution == null || !wanted.contains(contribution.sourceId())) {
                continue;
            }
            BuildingEffect effect = contribution.effect();
            FacilityEffectKeys.validate(effect);
            FacilityEffectKey key = FacilityEffectKeys.require(effect.stat());
            matching.add(contribution);
            accumulators.computeIfAbsent(key.id(), id -> new Accumulator(key)).add(effect);
        }
        Map<ResourceLocation, FacilityEffectLedger.Value> values = new LinkedHashMap<>();
        for (Accumulator accumulator : accumulators.values()) {
            values.put(accumulator.key.id(), accumulator.value(settings));
        }
        return new FacilityEffectLedger(EffectContext.facility(), settings, values, matching);
    }

    // ---- Output (W4) and premium-chance (W5) adapters ----

    /** Output modifiers for one settlement, read from the published source for the context's facility. */
    public static List<OutputModifier> outputModifiers(ResourceLocation source, WorkContext work) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(work, "work");
        return evaluation(work.facility(), work.facilityType())
            .map(evaluation -> outputModifiers(source, query(evaluation, context(work)), work))
            .orElse(List.of());
    }

    /**
     * Output modifiers for one settlement with a facility level supplied by the caller. A published evaluation keeps
     * its own entries while this level supplies the grade baseline; without an evaluation the level baseline stands
     * alone.
     */
    public static List<OutputModifier> outputModifiers(ResourceLocation source, WorkContext work, int level) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(work, "work");
        return evaluation(work.facility(), work.facilityType())
            .map(evaluation -> outputModifiers(source, query(evaluation, level, context(work), settings()), work))
            .orElseGet(() -> outputModifiers(source, query(level, context(work), settings()), work));
    }

    /** Output modifiers for one settlement from an already queried ledger. */
    public static List<OutputModifier> outputModifiers(ResourceLocation source, FacilityEffectLedger ledger,
            WorkContext work) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(ledger, "ledger");
        Objects.requireNonNull(work, "work");
        OutputModifier.Scope scope = new OutputModifier.Scope(Optional.of(work.facilityType()), work.area(),
            work.work(), Optional.empty());
        List<OutputModifier> modifiers = new ArrayList<>(2);
        double countBonus = ledger.primaryOutputBonus();
        if (countBonus > 0.0D) {
            modifiers.add(OutputModifier.multiply(source, OutputModifier.Target.COUNT, 1.0D + countBonus, scope));
        }
        double highTierBonus = ledger.highTierChanceBonus();
        if (highTierBonus > 0.0D) {
            modifiers.add(OutputModifier.add(source, OutputModifier.Target.HIGH_TIER_CHANCE, highTierBonus, scope));
        }
        return List.copyOf(modifiers);
    }

    /** Output modifiers from an explicit evaluation and effect context. */
    public static List<OutputModifier> outputModifiers(ResourceLocation source, BuildingEvaluation evaluation,
            EffectContext context, WorkContext work, FacilityEffectSettings settings) {
        return outputModifiers(source, query(evaluation, context, settings), work);
    }

    /** The premium-chance modifiers a facility settlement passes to {@code QualityRoll.forFacility}. */
    public static List<PremiumChanceModifier> premiumChanceModifiers() {
        return List.of(FacilityEffects::premiumChanceBonus);
    }

    /** A premium-chance modifier backed by one evaluation, resolving each settlement context afresh. */
    public static PremiumChanceModifier premiumChanceModifier(BuildingEvaluation evaluation) {
        return premiumChanceModifier(evaluation, settings());
    }

    /** A premium-chance modifier backed by one evaluation and the given ceilings. */
    public static PremiumChanceModifier premiumChanceModifier(BuildingEvaluation evaluation,
            FacilityEffectSettings settings) {
        Objects.requireNonNull(evaluation, "evaluation");
        Objects.requireNonNull(settings, "settings");
        return context -> query(evaluation, context(context), settings).premiumChanceBonus();
    }

    /** The clamped premium-chance bonus for one settlement context, read from the published source. */
    public static double premiumChanceBonus(PremiumChanceModifier.Context context) {
        Objects.requireNonNull(context, "context");
        return evaluation(context.facility(), context.facilityType())
            .map(evaluation -> query(evaluation, context(context)).premiumChanceBonus())
            .orElse(0.0D);
    }

    /** Adds the facility level's own output-count baseline ahead of the evaluation's entries. */
    private static List<BuildingEvaluation.Contribution> withLevel(
            List<BuildingEvaluation.Contribution> contributions, int level) {
        double bonus = FacilityLevels.outputBonus(level);
        if (bonus <= 0.0D) {
            return contributions;
        }
        BuildingEffect effect = new BuildingEffect(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT,
            BuildingEffect.Operation.ADD, bonus, EffectScope.facility());
        List<BuildingEvaluation.Contribution> combined = new ArrayList<>(contributions.size() + 1);
        combined.add(new BuildingEvaluation.Contribution("level:" + FacilityLevels.clamp(level),
            BuildingEvaluation.Layer.GRADE, effect));
        combined.addAll(contributions);
        return List.copyOf(combined);
    }

    private static final class Accumulator {
        private final FacilityEffectKey key;
        private double added;
        private double multiplied = 1.0D;

        private Accumulator(FacilityEffectKey key) {
            this.key = key;
        }

        void add(BuildingEffect effect) {
            if (effect.operation() == BuildingEffect.Operation.ADD) {
                added += effect.value();
            } else {
                multiplied *= effect.value();
            }
        }

        FacilityEffectLedger.Value value(FacilityEffectSettings settings) {
            double cap = settings.capFor(key);
            double raw = key.kind() == FacilityEffectKey.Kind.POINTS ? added : added + (multiplied - 1.0D);
            boolean capped = raw > cap;
            double applied = capped ? cap : raw;
            if (!Double.isFinite(raw)) {
                if (!Double.isFinite(cap)) {
                    throw new IllegalStateException("facility effect " + key.id() + " has no finite ceiling");
                }
                raw = cap;
                capped = true;
                applied = cap;
            }
            if (!Double.isFinite(applied)) {
                throw new IllegalStateException("facility effect " + key.id() + " has no finite value");
            }
            return new FacilityEffectLedger.Value(key, added, multiplied, raw, Math.max(0.0D, applied), cap, capped);
        }
    }
}
