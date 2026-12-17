package io.github.izakyl.folkways.core.building.effect.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingFixture;
import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKey;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.OutputProfile;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.quality.api.PremiumChance;
import io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.After;
import org.junit.Test;

public final class FacilityEffectsTest {

    private static final ResourceLocation FACILITY_TYPE = ResourceLocation.fromNamespaceAndPath("folkways_test", "farm");
    private static final ResourceLocation AREA = ResourceLocation.fromNamespaceAndPath("folkways_test", "north");
    private static final ResourceLocation WORK = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest");
    private static final UUID FACILITY = new UUID(31L, 47L);

    @After
    public void resetSource() {
        FacilityEffects.resetSource();
    }

    private static BuildingEvaluation evaluation(String... effectJson) {
        String joined = String.join(",", effectJson);
        return BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field", "effects": [%s]}
              ]
            }
            """.formatted(joined));
    }

    private static Parcel parcel(String id, ResourceLocation role) {
        return new Parcel(id, role, Set.of(new BlockPos(0, 0, 0)), ParcelSettings.empty(), Optional.empty());
    }

    private static void assertBonus(double expected, double actual) {
        assertEquals(expected, actual, 1e-9D);
    }

    @Test
    public void builtInKeysAreRegisteredAndValidated() {
        FacilityEffectKey primary = FacilityEffectKeys.require(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT);
        FacilityEffectKey highTier = FacilityEffectKeys.require(FacilityEffectKeys.HIGH_TIER_CHANCE);
        FacilityEffectKey premium = FacilityEffectKeys.require(FacilityEffectKeys.PREMIUM_CHANCE);
        FacilityEffectKey scenery = FacilityEffectKeys.require(FacilityEffectKeys.SCENERY);
        assertEquals(FacilityEffectKey.Kind.BONUS, primary.kind());
        assertEquals(FacilityEffectKey.Kind.BONUS, highTier.kind());
        assertEquals(FacilityEffectKey.Kind.BONUS, premium.kind());
        assertEquals(FacilityEffectKey.Kind.POINTS, scenery.kind());
        assertTrue(FacilityEffectKeys.all().containsAll(List.of(primary, highTier, premium, scenery)));
        assertTrue(FacilityEffectKeys.find(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT).isPresent());
        assertFalse(FacilityEffectKeys.isRegistered(ResourceLocation.fromNamespaceAndPath("folkways_test", "missing_key")));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityEffectKeys.require(ResourceLocation.fromNamespaceAndPath("folkways_test", "missing_key")));

        FacilityEffectKeys.validate(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT, BuildingEffect.Operation.ADD, 0.10D);
        FacilityEffectKeys.validate(FacilityEffectKeys.PREMIUM_CHANCE, BuildingEffect.Operation.MULTIPLY, 1.10D);
        assertThrows(IllegalArgumentException.class,
            () -> FacilityEffectKeys.validate(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT, BuildingEffect.Operation.ADD,
                -0.10D));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityEffectKeys.validate(FacilityEffectKeys.SCENERY, BuildingEffect.Operation.MULTIPLY, 2.0D));
        assertThrows(IllegalArgumentException.class,
            () -> FacilityEffectKeys.validate(ResourceLocation.fromNamespaceAndPath("folkways_test", "missing_key"),
                BuildingEffect.Operation.ADD, 0.10D));
        assertThrows(IllegalStateException.class, () -> FacilityEffectKeys.register(
            new FacilityEffectKey(FacilityEffectKeys.PREMIUM_CHANCE, FacilityEffectKey.Kind.BONUS)));

        ResourceLocation custom = ResourceLocation.fromNamespaceAndPath("folkways_test", "custom_effect_key");
        FacilityEffectKeys.register(new FacilityEffectKey(custom, FacilityEffectKey.Kind.BONUS));
        FacilityEffectKeys.validate(custom, BuildingEffect.Operation.ADD, 0.05D);
        assertTrue(FacilityEffectKeys.isRegistered(custom));

        assertThrows(IllegalArgumentException.class, () -> BuildingFixture.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field",
                 "effects": [{"stat": "folkways_test:unknown_effect", "add": 0.05}]}
              ]
            }
            """));
        BuildingFixture.profile("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field",
                 "effects": [{"stat": "folkways_core:primary_output_count", "add": 0.05}]}
              ]
            }
            """);

        assertThrows(IllegalArgumentException.class, () -> new FacilityEffectSettings(-0.1D, 0.10D, 0.10D, 100.0D));
        assertThrows(IllegalArgumentException.class, () -> new FacilityEffectSettings(0.40D, 1.5D, 0.10D, 100.0D));
    }

    @Test
    public void parcelScopeOnlyAffectsTheDesignatedPen() {
        BuildingEvaluation evaluation = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.20,"
                + "\"scope\":{\"type\":\"parcel\",\"role\":\"folkways_core:pen\",\"id\":\"nursery\"}}");
        Parcel nursery = parcel("nursery", ParcelRoles.PEN);
        Parcel north = parcel("north", ParcelRoles.PEN);
        Parcel sameIdOtherRole = parcel("nursery", ParcelRoles.CROP_PLOT);

        assertBonus(0.0D, FacilityEffects.atFacility(evaluation).primaryOutputBonus());
        assertBonus(0.20D, FacilityEffects.atParcel(evaluation, nursery).primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atParcel(evaluation, north).primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atParcel(evaluation, sameIdOtherRole).primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atParcel(evaluation, "folkways_core:pen", "other").primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atParcel(evaluation, nursery.id(), null).primaryOutputBonus());
    }

    @Test
    public void cellScopeCoversOnlyCoveredCellsAndUnderstoryDoesNotSpill() {
        BuildingEvaluation evaluation = evaluation(
            "{\"stat\":\"folkways_core:high_tier_chance\",\"add\":0.04,"
                + "\"scope\":{\"type\":\"cell\",\"covered\":true}}",
            "{\"stat\":\"folkways_core:premium_chance\",\"add\":0.03,"
                + "\"scope\":{\"type\":\"cell\",\"understory\":true}}");
        Parcel coveredParcel = parcel("greenhouse", ParcelRoles.SHELTER);

        assertBonus(0.04D, FacilityEffects.atCell(evaluation, null, true, null).highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, null, true, null).premiumChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, null, false, null).highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, null, false, null).premiumChanceBonus());
        assertBonus(0.03D, FacilityEffects.atCell(evaluation, null, null, true).premiumChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, null, null, true).highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, null, null, false).premiumChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, "canopy", null, null).highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, "canopy", null, null).premiumChanceBonus());
        assertBonus(0.04D, FacilityEffects.atCell(evaluation, null, true, false).highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atCell(evaluation, null, true, false).premiumChanceBonus());
        assertBonus(0.0D, FacilityEffects.atFacility(evaluation).highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atFacility(evaluation).premiumChanceBonus());
        assertBonus(0.0D, FacilityEffects.atParcel(evaluation, coveredParcel).highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atParcel(evaluation, coveredParcel).premiumChanceBonus());
    }

    @Test
    public void entityAndWorkScopesStayWithinTheirOwnContext() {
        BuildingEvaluation evaluation = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.10,"
                + "\"scope\":{\"type\":\"entity\",\"role\":\"folkways_core:pen\",\"id\":\"nursery\"}}",
            "{\"stat\":\"folkways_core:high_tier_chance\",\"add\":0.05,"
                + "\"scope\":{\"type\":\"work\",\"id\":\"folkways_test:harvest\"}}",
            "{\"stat\":\"folkways_core:premium_chance\",\"add\":0.02,"
                + "\"scope\":{\"type\":\"parcel\",\"id\":\"folkways_test:nursery\"}}");

        assertBonus(0.10D, FacilityEffects.atEntity(evaluation, "folkways_core:pen", "nursery")
            .primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atEntity(evaluation, "folkways_core:pen", "nursery")
            .highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atEntity(evaluation, "folkways_core:pen", "north")
            .primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atEntity(evaluation, "folkways_core:crop_plot", "nursery")
            .primaryOutputBonus());
        assertBonus(0.05D, FacilityEffects.atWork(evaluation, "folkways_test:harvest").highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atWork(evaluation, "folkways_test:plant").highTierChanceBonus());
        assertBonus(0.0D, FacilityEffects.atFacility(evaluation).primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atFacility(evaluation).highTierChanceBonus());

        WorkContext harvest = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "nursery")), Optional.of(WORK), new OutputCycle(1));
        FacilityEffectLedger workLedger = FacilityEffects.atWorkContext(evaluation, harvest);
        assertBonus(0.05D, workLedger.highTierChanceBonus());
        assertBonus(0.02D, workLedger.premiumChanceBonus());
        assertBonus(0.0D, workLedger.primaryOutputBonus());

        WorkContext planting = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "nursery")),
            Optional.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "plant")), new OutputCycle(1));
        FacilityEffectLedger plantingLedger = FacilityEffects.atWorkContext(evaluation, planting);
        assertBonus(0.0D, plantingLedger.highTierChanceBonus());
        assertBonus(0.02D, plantingLedger.premiumChanceBonus());
    }

    @Test
    public void sameFacilityDifferentParcelsDoNotShareValues() {
        BuildingEvaluation evaluation = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.10,"
                + "\"scope\":{\"type\":\"parcel\",\"id\":\"folkways_test:north\"}}",
            "{\"stat\":\"folkways_core:premium_chance\",\"add\":0.05,"
                + "\"scope\":{\"type\":\"parcel\",\"id\":\"folkways_test:south\"}}",
            "{\"stat\":\"folkways_core:high_tier_chance\",\"add\":0.02}");
        Parcel north = parcel("folkways_test:north", ParcelRoles.PEN);
        Parcel south = parcel("folkways_test:south", ParcelRoles.PEN);

        FacilityEffectLedger northLedger = FacilityEffects.atParcel(evaluation, north);
        FacilityEffectLedger southLedger = FacilityEffects.atParcel(evaluation, south);
        assertBonus(0.10D, northLedger.primaryOutputBonus());
        assertBonus(0.0D, northLedger.premiumChanceBonus());
        assertBonus(0.02D, northLedger.highTierChanceBonus());
        assertBonus(0.0D, southLedger.primaryOutputBonus());
        assertBonus(0.05D, southLedger.premiumChanceBonus());
        assertBonus(0.02D, southLedger.highTierChanceBonus());
        assertFalse(northLedger.value(FacilityEffectKeys.PREMIUM_CHANCE).isPresent());
        assertFalse(southLedger.value(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT).isPresent());

        FacilityEffects.source(FacilityEffectSource.of(FACILITY, FACILITY_TYPE, evaluation));
        WorkContext northWork = new WorkContext(FACILITY, FACILITY_TYPE,
            Optional.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "north")), Optional.of(WORK),
            new OutputCycle(1));
        WorkContext southWork = new WorkContext(FACILITY, FACILITY_TYPE,
            Optional.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "south")), Optional.of(WORK),
            new OutputCycle(1));
        List<OutputModifier> northModifiers = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE,
            northWork);
        List<OutputModifier> southModifiers = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE,
            southWork);
        assertEquals(2, northModifiers.size());
        assertEquals(1, southModifiers.size());
        assertEquals(OutputModifier.Target.COUNT, northModifiers.get(0).target());
        assertEquals(OutputModifier.Target.HIGH_TIER_CHANCE, southModifiers.get(0).target());
        assertBonus(0.02D, southModifiers.get(0).value());
        assertBonus(0.05D, FacilityEffects.premiumChanceBonus(southWork.premiumChanceContext()));
        assertBonus(0.0D, FacilityEffects.premiumChanceBonus(northWork.premiumChanceContext()));
    }

    @Test
    public void explicitParcelContextTakesPrecedenceOverAreaAndStaysScoped() {
        BuildingEvaluation evaluation = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.10,"
                + "\"scope\":{\"type\":\"parcel\",\"role\":\"folkways_core:crop_plot\",\"id\":\"east\"}}",
            "{\"stat\":\"folkways_core:premium_chance\",\"add\":0.05,"
                + "\"scope\":{\"type\":\"parcel\",\"role\":\"folkways_core:crop_plot\"}}",
            "{\"stat\":\"folkways_core:high_tier_chance\",\"add\":0.02}");
        ResourceLocation north = ResourceLocation.fromNamespaceAndPath("folkways_test", "north");
        WorkContext east = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(north), Optional.of(WORK),
            new OutputCycle(1), Optional.of("folkways_core:crop_plot"), Optional.of("east"));
        WorkContext west = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(north), Optional.of(WORK),
            new OutputCycle(1), Optional.of("folkways_core:crop_plot"), Optional.of("west"));
        // The area names the old north parcel; explicit parcel fields must win and select east only.
        FacilityEffectLedger eastLedger = FacilityEffects.atWorkContext(evaluation, east);
        assertBonus(0.10D, eastLedger.primaryOutputBonus());
        assertBonus(0.05D, eastLedger.premiumChanceBonus());
        assertBonus(0.02D, eastLedger.highTierChanceBonus());
        FacilityEffectLedger westLedger = FacilityEffects.atWorkContext(evaluation, west);
        assertBonus(0.0D, westLedger.primaryOutputBonus());
        assertBonus(0.05D, westLedger.premiumChanceBonus());
        assertBonus(0.02D, westLedger.highTierChanceBonus());
        FacilityEffects.source(FacilityEffectSource.of(FACILITY, FACILITY_TYPE, evaluation));
        assertBonus(0.05D, FacilityEffects.premiumChanceBonus(east.premiumChanceContext()));
        assertBonus(0.05D, FacilityEffects.premiumChanceBonus(west.premiumChanceContext()));
        assertBonus(0.0D, FacilityEffects.atFacility(evaluation).primaryOutputBonus());
        assertBonus(0.02D, FacilityEffects.atFacility(evaluation).highTierChanceBonus());
        WorkContext noParcel = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(north), Optional.of(WORK),
            new OutputCycle(1));
        assertBonus(0.0D, FacilityEffects.atWorkContext(evaluation, noParcel).primaryOutputBonus());
        assertBonus(0.0D, FacilityEffects.atWorkContext(evaluation, noParcel).premiumChanceBonus());
    }

    @Test
    public void additiveAggregationAndCeilingsApply() {
        BuildingEvaluation evaluation = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "outputs", "style": "field", "effects": [
                  {"stat": "folkways_core:primary_output_count", "add": 0.15},
                  {"stat": "folkways_core:primary_output_count", "add": 0.20},
                  {"stat": "folkways_core:primary_output_count", "multiply": 1.10},
                  {"stat": "folkways_core:high_tier_chance", "add": 0.04},
                  {"stat": "folkways_core:high_tier_chance", "add": 0.04},
                  {"stat": "folkways_core:high_tier_chance", "multiply": 1.50},
                  {"stat": "folkways_core:premium_chance", "add": 0.05},
                  {"stat": "folkways_core:premium_chance", "add": 0.05}
                ]},
                {"id": "extras", "style": "field", "effects": [
                  {"stat": "folkways_core:premium_chance", "add": 0.02},
                  {"stat": "folkways_core:scenery", "add": 60},
                  {"stat": "folkways_core:scenery", "add": 50}
                ]}
              ]
            }
            """);
        FacilityEffectLedger ledger = FacilityEffects.atFacility(evaluation);
        FacilityEffectLedger.Value primary = ledger.value(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT).orElseThrow();
        assertEquals(0.35D, primary.added(), 1e-9D);
        assertEquals(1.10D, primary.multiplied(), 1e-9D);
        assertEquals(0.45D, primary.raw(), 1e-9D);
        assertEquals(0.40D, primary.applied(), 1e-9D);
        assertTrue(primary.capped());
        assertTrue(ledger.capped(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT));
        assertEquals(1.40D, ledger.outputCountFactor(), 1e-9D);

        FacilityEffectLedger.Value highTier = ledger.value(FacilityEffectKeys.HIGH_TIER_CHANCE).orElseThrow();
        assertEquals(0.58D, highTier.raw(), 1e-9D);
        assertEquals(0.10D, highTier.applied(), 1e-9D);
        assertTrue(highTier.capped());

        FacilityEffectLedger.Value premium = ledger.value(FacilityEffectKeys.PREMIUM_CHANCE).orElseThrow();
        assertEquals(0.12D, premium.raw(), 1e-9D);
        assertEquals(0.10D, premium.applied(), 1e-9D);
        assertTrue(premium.capped());

        FacilityEffectLedger.Value scenery = ledger.value(FacilityEffectKeys.SCENERY).orElseThrow();
        assertEquals(110.0D, scenery.raw(), 1e-9D);
        assertEquals(100.0D, scenery.applied(), 1e-9D);
        assertTrue(scenery.capped());

        FacilityEffectSettings custom = new FacilityEffectSettings(0.25D, 0.05D, 0.05D, 80.0D);
        FacilityEffectLedger tuned = FacilityEffects.query(evaluation, evaluationContext(), custom);
        assertBonus(0.25D, tuned.primaryOutputBonus());
        assertBonus(0.05D, tuned.highTierChanceBonus());
        assertBonus(0.05D, tuned.premiumChanceBonus());
        assertBonus(80.0D, tuned.scenery());
        assertTrue(tuned.capped(FacilityEffectKeys.SCENERY));

        FacilityEffectLedger parcelContext = FacilityEffects.atParcel(evaluation, parcel("north", ParcelRoles.PEN));
        assertBonus(0.40D, parcelContext.primaryOutputBonus());

        BuildingEvaluation scoped = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.10,"
                + "\"scope\":{\"type\":\"parcel\",\"id\":\"north\"}}");
        FacilityEffectLedger empty = FacilityEffects.atParcel(scoped, parcel("other", ParcelRoles.FALLOW));
        assertBonus(0.0D, empty.primaryOutputBonus());
        assertTrue(empty.values().isEmpty());
        assertFalse(empty.capped(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT));
        assertBonus(0.0D, FacilityEffects.atWork(scoped, "folkways_test:none").primaryOutputBonus());
    }

    @Test
    public void levelBaselinesScaleMainOutputWithinTheSharedCap() {
        FacilityEffectSettings settings = FacilityEffectSettings.defaults();
        FacilityEffectLedger zero = FacilityEffects.query(0, evaluationContext(), settings);
        assertBonus(0.0D, zero.primaryOutputBonus());
        assertTrue(zero.values().isEmpty());

        FacilityEffectLedger one = FacilityEffects.query(1, evaluationContext(), settings);
        assertBonus(0.10D, one.primaryOutputBonus());
        assertBonus(1.10D, one.outputCountFactor());
        assertEquals(BuildingEvaluation.Layer.GRADE, one.contributions().getFirst().layer());

        FacilityEffectLedger two = FacilityEffects.query(2, evaluationContext(), settings);
        assertBonus(0.20D, two.primaryOutputBonus());
        assertBonus(1.20D, two.outputCountFactor());
    }

    @Test
    public void levelAndEntriesCombineAndClampTogether() {
        String style = """
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field", "effects": [
                  {"stat": "folkways_core:primary_output_count", "add": 0.15}
                ]}
              ]
            }
            """;
        BuildingEvaluation grade0 = BuildingFixture.evaluation(style, 0);
        BuildingEvaluation grade1 = BuildingFixture.evaluation(style, 1);
        BuildingEvaluation grade2 = BuildingFixture.evaluation(style, 2);
        assertBonus(0.15D, FacilityEffects.atFacility(grade0).primaryOutputBonus());
        assertBonus(0.25D, FacilityEffects.atFacility(grade1).primaryOutputBonus());
        assertBonus(0.35D, FacilityEffects.atFacility(grade2).primaryOutputBonus());

        String heavy = """
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field", "effects": [
                  {"stat": "folkways_core:primary_output_count", "add": 0.30}
                ]}
              ]
            }
            """;
        FacilityEffectLedger combined = FacilityEffects.atFacility(BuildingFixture.evaluation(heavy, 2));
        assertBonus(0.40D, combined.primaryOutputBonus());
        assertTrue(combined.capped(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT));

        assertBonus(0.25D, FacilityEffects.query(grade0, 1, evaluationContext(),
            FacilityEffectSettings.defaults()).primaryOutputBonus());
    }

    @Test
    public void explicitLevelDrivesOutputModifiersWithoutDoubleCounting() {
        WorkContext context = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(AREA), Optional.of(WORK),
            new OutputCycle(1));
        FacilityEffects.resetSource();
        assertTrue(FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, 0).isEmpty());
        List<OutputModifier> level1 = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, 1);
        assertEquals(1, level1.size());
        assertEquals(OutputModifier.Target.COUNT, level1.getFirst().target());
        assertEquals(OutputModifier.Operation.MULTIPLY, level1.getFirst().operation());
        assertBonus(1.10D, level1.getFirst().value());
        List<OutputModifier> level2 = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, 2);
        assertEquals(1, level2.size());
        assertBonus(1.20D, level2.getFirst().value());

        BuildingEvaluation style = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.15}");
        FacilityEffects.source(FacilityEffectSource.of(FACILITY, FACILITY_TYPE, style));
        List<OutputModifier> combined = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, 1);
        assertEquals(1, combined.size());
        assertBonus(1.25D, combined.getFirst().value());

        BuildingEvaluation graded = BuildingFixture.evaluation("""
            {
              "facility": "folkways_test:farm",
              "styles": [{"id": "field", "when": {"metric": "flag", "at_least": 1}}],
              "nodes": [
                {"id": "entry", "style": "field", "effects": [
                  {"stat": "folkways_core:primary_output_count", "add": 0.15}
                ]}
              ]
            }
            """, 2);
        FacilityEffects.source(FacilityEffectSource.of(FACILITY, FACILITY_TYPE, graded));
        List<OutputModifier> existing = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context);
        assertEquals(1, existing.size());
        assertBonus(1.35D, existing.getFirst().value());
    }

    @Test
    public void premiumBaselineFollowsTheMappedLevelAndAddsEntryModifiers() {
        WorkContext context = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(AREA), Optional.of(WORK),
            new OutputCycle(1));
        FacilityEffects.resetSource();
        for (int level = 0; level <= 2; level++) {
            double baseline = PremiumChance.DEFAULT_LEVEL_BASELINES.get(level);
            assertEquals(baseline, QualityRoll.forFacility(context.premiumChanceContext(), level, List.of()).chance(),
                1e-9D);
            assertEquals(baseline + 0.02D, QualityRoll.forFacility(context.premiumChanceContext(), level,
                List.of(context1 -> 0.02D)).chance(), 1e-9D);
        }
        BuildingEvaluation premium = evaluation(
            "{\"stat\":\"folkways_core:premium_chance\",\"add\":0.02}");
        double chance = QualityRoll.forFacility(context.premiumChanceContext(), 1,
            List.of(FacilityEffects.premiumChanceModifier(premium))).chance();
        assertEquals(0.04D, chance, 1e-9D);
    }

    private static EffectContext evaluationContext() {
        return EffectContext.facility();
    }

    @Test
    public void outputAndPremiumAdaptersFeedW4AndW5() {
        BuildingEvaluation evaluation = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.30}",
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.30}",
            "{\"stat\":\"folkways_core:high_tier_chance\",\"add\":0.25}",
            "{\"stat\":\"folkways_core:premium_chance\",\"add\":0.25}");
        FacilityEffects.source(FacilityEffectSource.of(FACILITY, FACILITY_TYPE, evaluation));
        WorkContext context = new WorkContext(FACILITY, FACILITY_TYPE, Optional.of(AREA), Optional.of(WORK),
            new OutputCycle(1));

        List<OutputModifier> modifiers = FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context);
        assertEquals(2, modifiers.size());
        OutputModifier count = modifiers.get(0);
        assertEquals(OutputModifier.Target.COUNT, count.target());
        assertEquals(OutputModifier.Operation.MULTIPLY, count.operation());
        assertEquals(1.40D, count.value(), 1e-9D);
        OutputModifier highTier = modifiers.get(1);
        assertEquals(OutputModifier.Target.HIGH_TIER_CHANCE, highTier.target());
        assertEquals(OutputModifier.Operation.ADD, highTier.operation());
        assertEquals(0.10D, highTier.value(), 1e-9D);

        double countResult = OutputModifier.apply(OutputModifier.Target.COUNT, 10.0D, modifiers, context, null, 0.0D,
            OutputProfile.MAX_COUNT);
        assertEquals(14.0D, countResult, 1e-9D);
        double highTierResult = OutputModifier.apply(OutputModifier.Target.HIGH_TIER_CHANCE, 0.20D, modifiers, context,
            null, 0.0D, 1.0D);
        assertEquals(0.30D, highTierResult, 1e-9D);

        WorkContext otherArea = new WorkContext(FACILITY, FACILITY_TYPE,
            Optional.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "other")), Optional.of(WORK),
            new OutputCycle(1));
        assertEquals(10.0D, OutputModifier.apply(OutputModifier.Target.COUNT, 10.0D, modifiers, otherArea, null, 0.0D,
            OutputProfile.MAX_COUNT), 1e-9D);

        List<PremiumChanceModifier> premiumModifiers = FacilityEffects.premiumChanceModifiers();
        double chance = PremiumChance.resolve(PremiumChance.Settings.defaults(), 0, premiumModifiers,
            context.premiumChanceContext());
        assertEquals(0.105D, chance, 1e-9D);
        double capped = PremiumChance.resolve(new PremiumChance.Settings(List.of(0.20D), 0.10D, 0.25D), 0,
            premiumModifiers, context.premiumChanceContext());
        assertEquals(0.25D, capped, 1e-9D);
        assertEquals(0.105D, PremiumChance.resolve(PremiumChance.Settings.defaults(), 0,
            List.of(FacilityEffects.premiumChanceModifier(evaluation)), context.premiumChanceContext()), 1e-9D);

        BuildingEvaluation scoped = evaluation(
            "{\"stat\":\"folkways_core:primary_output_count\",\"add\":0.10,"
                + "\"scope\":{\"type\":\"parcel\",\"id\":\"north\"}}");
        FacilityEffectLedger emptyLedger = FacilityEffects.atWork(scoped, "folkways_test:harvest");
        assertTrue(FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, emptyLedger, context).isEmpty());
    }
}
