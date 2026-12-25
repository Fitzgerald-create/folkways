package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.street.api.RoadEnvironment;
import io.github.izakyl.folkways.core.street.api.StreetAdjacentBonus;
import io.github.izakyl.folkways.core.street.api.StreetAdjacentBonuses;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The trait effect consumers: the merged area and subarea ledger sums before each key is capped once, output count
 * and premium chance read that cap, work ticks shorten under it, extra seeds and the first-harvest deposit follow
 * the persisted daily limits in normal quality, moisture decay is skipped by its reduction, and an adjacent road
 * takes its scenery and crowd bonus.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmTraitEffectsGameTests {

    private static final ResourceLocation FIXTURE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w37_traits");
    private static final String ROLE = "folkways_core:crop_plot";
    private static final String PARCEL = "a1";

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmTraitEffectsGameTests.class);
    }

    private record Published(UUID facility, ResourceLocation type, BuildingEvaluation area,
            Map<String, BuildingEvaluation> subareas) implements FacilityEffectSource {

        @Override
        public Optional<BuildingEvaluation> evaluation(UUID found, ResourceLocation facilityType) {
            return found.equals(facility) && facilityType.equals(type) ? Optional.of(area) : Optional.empty();
        }

        @Override
        public Map<String, BuildingEvaluation> subareaEvaluations(UUID found, ResourceLocation facilityType) {
            return found.equals(facility) && facilityType.equals(type) ? subareas : Map.of();
        }
    }

    private static BuildingEvaluation areaEvaluation(BuildingProfile profile) {
        BuildingMetrics metrics = BuildingMetrics.builder().metric("flag", 0, 1).build();
        return BuildingEvaluator.evaluate(profile, BuildingInput.builder(0).self(metrics)
            .mechanisms(List.of("M03")).build());
    }

    private static BuildingEvaluation subareaEvaluation(BuildingProfile profile) {
        BuildingMetrics metrics = BuildingMetrics.builder().metric("flag", 2, 1).build();
        return BuildingEvaluator.evaluateSubarea(profile, BuildingInput.builder(0).self(metrics)
            .mechanisms(List.of("M03")).build());
    }

    private static int sum(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).sum();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void mergedLedgerCapsEachKeyOnceAcrossBothLayers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x37A1L);
        BuildingProfile profile = BuildingProfiles.required(FIXTURE);
        BuildingEvaluation area = areaEvaluation(profile);
        BuildingEvaluation subarea = subareaEvaluation(profile);
        helper.assertValueEqual(area.entry("area_one").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "the fixture area trait is active");
        helper.assertValueEqual(area.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "the area evaluation needs no style axis");
        helper.assertValueEqual(subarea.style().matched().orElse(""), "garden",
            "the subarea evaluation matches the garden style");
        helper.assertValueEqual(subarea.entry("garden_one").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "the fixture garden trait is active");
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FacilityEffects.source(new Published(facility, FarmingContent.PLOT, area, Map.of(PARCEL, subarea)));
            FacilityEffectLedger facilityOnly = FarmTraitEffects.ledgerAtFacility(facility, FarmingContent.PLOT);
            helper.assertValueEqual(facilityOnly.applied(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT), 0.30D,
                "the area trait alone keeps its output bonus");
            FacilityEffectLedger merged = FarmTraitEffects.ledger(facility, FarmingContent.PLOT,
                Optional.of(ROLE), Optional.of(PARCEL), Optional.of(FarmingContent.HARVESTING));
            helper.assertTrue(Math.abs(merged.applied(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT) - 0.40D) < 1.0E-9D,
                "area and subarea output bonuses sum to 0.60 then cap once at 0.40");
            helper.assertTrue(Math.abs(merged.applied(FacilityEffectKeys.PREMIUM_CHANCE) - 0.10D) < 1.0E-9D,
                "premium chance sums to 0.12 then caps once at 0.10");
            helper.assertTrue(Math.abs(merged.applied(FacilityEffectKeys.WORK_TIME_REDUCTION) - 0.50D) < 1.0E-9D,
                "work time reduction sums to 0.70 then caps once at 0.50");
            helper.assertValueEqual(merged.applied(FacilityEffectKeys.WORKER_MOOD), 5.0D,
                "worker mood sums across both layers");
            helper.assertValueEqual(merged.applied(FacilityEffectKeys.EXTRA_SEED), 2.0D,
                "extra seed sums to three portions and caps at the configured two");
            helper.assertValueEqual(merged.applied(FacilityEffectKeys.FIRST_HARVEST_DEPOSIT), 4.0D,
                "first harvest deposit sums to six portions and caps at four");
            helper.assertTrue(Math.abs(merged.applied(FacilityEffectKeys.MOISTURE_DECAY_REDUCTION) - 0.50D) < 1.0E-9D,
                "moisture decay reduction sums to 0.80 then caps once at 0.50");
            FacilityEffectLedger subareaOnly = FarmTraitEffects.subareaLedger(facility, FarmingContent.PLOT,
                Optional.of(ROLE), PARCEL, Optional.of(FarmingContent.HARVESTING));
            helper.assertValueEqual(subareaOnly.applied(FacilityEffectKeys.FIRST_HARVEST_DEPOSIT), 2.0D,
                "the subarea's own ledger carries only its two-portion deposit");

            int count = sum(FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility), null,
                FarmingContent.HARVESTING, Optional.of(ROLE), Optional.of(PARCEL),
                List.of(new ItemStack(Items.WHEAT, 10))));
            helper.assertValueEqual(count, 14, "ten wheat with the capped +40% output bonus settle to fourteen");

            WorkContext parcelWork = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
                Optional.of(FarmingContent.HARVESTING), new OutputCycle(1), Optional.of(ROLE), Optional.of(PARCEL));
            double parcelChance = QualityRoll.forFacility(parcelWork.premiumChanceContext(), 2,
                FarmTraitEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(parcelChance - 0.15D) < 1.0E-9D,
                "level two baseline 5% plus the capped 10pp trait bonus is 15%: " + parcelChance);
            WorkContext areaWork = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
                Optional.of(FarmingContent.HARVESTING), new OutputCycle(1));
            double areaChance = QualityRoll.forFacility(areaWork.premiumChanceContext(), 2,
                FarmTraitEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(areaChance - 0.11D) < 1.0E-9D,
                "without a subarea only the area's 6pp applies: " + areaChance);

            helper.assertValueEqual(FarmTraitEffects.workTicks(parcelWork, 20), 10,
                "twenty base ticks at the capped half reduction take ten");
            helper.assertValueEqual(FarmTraitEffects.workTicks(areaWork, 20), 13,
                "twenty base ticks at the area's 35% reduction round up to thirteen");
        } finally {
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void harvestExtrasFollowDailyLimitsInNormalQuality(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x37A2L);
        BuildingProfile profile = BuildingProfiles.required(FIXTURE);
        BuildingEvaluation area = areaEvaluation(profile);
        BuildingEvaluation subarea = subareaEvaluation(profile);
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FacilityEffects.source(new Published(facility, FarmingContent.PLOT, area, Map.of(PARCEL, subarea)));
            Crop crop = Crop.of(level, helper.absolutePos(new BlockPos(0, 1, 0)),
                ResourceLocation.withDefaultNamespace("wheat")).orElseThrow();
            FarmTraitState state = new FarmTraitState();
            state.ensureSubarea(PARCEL, level.getDayTime() / 24000L);
            List<ItemStack> harvested = List.of(new ItemStack(Items.WHEAT, 5));
            List<ItemStack> first = HarvestNode.traitExtras(level, crop, Optional.of(facility), ROLE, PARCEL,
                Optional.of(FarmingContent.HARVESTING), harvested, Optional.of(state));
            long wheat = first.stream().filter(stack -> stack.is(Items.WHEAT))
                .mapToInt(ItemStack::getCount).sum();
            long seeds = first.stream().filter(stack -> stack.is(Items.WHEAT_SEEDS))
                .mapToInt(ItemStack::getCount).sum();
            helper.assertValueEqual(wheat, 11L,
                "five harvested wheat keep five, the area deposit adds four and the subarea deposit adds two");
            helper.assertValueEqual(seeds, 2L,
                "the merged extra seed bonus grants the daily two seed portions");
            helper.assertTrue(first.stream().allMatch(stack -> QualityApi.id(stack).isEmpty()),
                "extra seeds and deposited produce are ordinary quality: " + first);
            helper.assertTrue(QualityRoll.of(1.0D).eligible(Items.WHEAT_SEEDS),
                "wheat seeds belong to the restored premium seed tag set");
            helper.assertTrue(SeparateSeedPremium.isSeparateSeed(crop, Items.WHEAT_SEEDS),
                "wheat seeds are this crop's separate seeds and the field settlement excludes them");
            helper.assertTrue(QualityRoll.of(1.0D).eligible(Items.WHEAT),
                "wheat itself stays premium eligible");
            List<ItemStack> second = HarvestNode.traitExtras(level, crop, Optional.of(facility), ROLE, PARCEL,
                Optional.of(FarmingContent.HARVESTING), harvested, Optional.of(state));
            helper.assertValueEqual(sum(second), 5,
                "a second harvest on the same day grants neither seeds nor a deposit");
            helper.assertValueEqual((long) second.stream().filter(stack -> stack.is(Items.WHEAT_SEEDS))
                .mapToInt(ItemStack::getCount).sum(), 0L, "no extra seeds are granted twice in one day");
        } finally {
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void moistureSkipHalvesAtItsReductionAndHonoursTheCeiling(GameTestHelper helper) {
        helper.assertTrue(FarmSoilMoisture.skipped(0.5D, 0.49D), "a 0.5 reduction skips rolls below half");
        helper.assertFalse(FarmSoilMoisture.skipped(0.5D, 0.5D), "a roll of one half is not skipped");
        helper.assertTrue(FarmSoilMoisture.skipped(0.8D, 0.5D - 1.0E-9D), "the 0.8 reduction is capped at 0.5");
        helper.assertFalse(FarmSoilMoisture.skipped(0.8D, 0.5D + 1.0E-9D), "rolls past the ceiling are never skipped");
        helper.assertFalse(FarmSoilMoisture.skipped(0.0D, 0.0D), "no reduction never skips");
        helper.assertFalse(FarmSoilMoisture.skipDecay(helper.getLevel(), helper.absolutePos(new BlockPos(0, 1, 0))),
            "farmland outside any farm subarea keeps its natural decay");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void streetAdjacentBonusRaisesSceneryAndCrowd(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        StreetAdjacentBonus previous = StreetAdjacentBonuses.current();
        Cleanup.on(helper, () -> {
            StreetAdjacentBonuses.install(previous);
            StreetCrowdPlans.forget();
            colony.raze();
        });
        Roads.Segment segment = new Roads.Segment(0, new Vec3(0, 64, 0), new Vec3(0, 64, 16), 16);
        StreetCrowdSettings settings = StreetCrowdSettings.current();
        StreetAdjacentBonuses.install((lvl, col, start, end) -> new StreetAdjacentBonus.Bonus(0.5D, 0.10D));
        double scenery = RoadEnvironment.scenery(level, colony, segment, settings, (lvl, from, to, samples) -> 0.2D);
        helper.assertTrue(Math.abs(scenery - 0.7D) < 1.0E-9D,
            "an adjacent farm adds its 0.5 road scenery to the 0.2 sampled reading: " + scenery);
        helper.assertTrue(Math.abs(StreetCrowdPlans.crowdDensity(0.4D, 0.10D) - 0.44D) < 1.0E-9D,
            "a 10% road crowd factor raises 0.40 density to 0.44");
        StreetAdjacentBonuses.install((lvl, col, start, end) -> new StreetAdjacentBonus.Bonus(1.0D, 0.25D));
        double capped = RoadEnvironment.scenery(level, colony, segment, settings, (lvl, from, to, samples) -> 0.2D);
        helper.assertTrue(Math.abs(capped - 1.0D) < 1.0E-9D, "the boosted reading never exceeds one: " + capped);
        helper.assertTrue(Math.abs(StreetCrowdPlans.crowdDensity(0.9D, 0.25D) - 1.0D) < 1.0E-9D,
            "crowd density stays within one");
        helper.succeed();
    }

    private static double countFactor(List<OutputModifier> modifiers) {
        double factor = 1.0D;
        for (OutputModifier modifier : modifiers) {
            if (modifier.target() == OutputModifier.Target.COUNT
                    && modifier.operation() == OutputModifier.Operation.MULTIPLY) {
                factor *= modifier.value();
            }
        }
        return factor;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void cropPlanEffectsJoinTraitsUnderTheOneOutputAndPremiumCaps(GameTestHelper helper) {
        UUID facility = new UUID(0L, 0x37A7L);
        BuildingProfile profile = BuildingProfiles.required(FIXTURE);
        BuildingEvaluation area = areaEvaluation(profile);
        BuildingEvaluation subarea = subareaEvaluation(profile);
        FacilityEffectSource previous = FacilityEffects.source();
        var rawValue = FolkwaysConfig.SPEC.getValues().get("crop_plan.kinds.rotation.output");
        helper.assertTrue(rawValue instanceof net.neoforged.neoforge.common.ModConfigSpec.ConfigValue<?>,
            "the rotation output config exists: " + rawValue);
        @SuppressWarnings("unchecked")
        net.neoforged.neoforge.common.ModConfigSpec.ConfigValue<Double> outputValue =
            (net.neoforged.neoforge.common.ModConfigSpec.ConfigValue<Double>) rawValue;
        double original = outputValue.get();
        try {
            FarmCropPlanEffects.publish(facility, Map.of(PARCEL, CropPlan.Kind.ROTATION));
            WorkContext parcelWork = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
                Optional.of(FarmingContent.HARVESTING), new OutputCycle(1), Optional.of(ROLE), Optional.of(PARCEL));
            helper.assertTrue(Math.abs(FarmCropPlanEffects.premium(facility, Optional.of(PARCEL)) - 0.01D)
                < 1.0E-9D, "the published rotation parcel adds its configured 1pp premium chance");

            FacilityEffects.source(new Published(facility, FarmingContent.PLOT, area, Map.of(PARCEL, subarea)));
            double mergedPremium = FarmTraitEffects.premiumChanceBonus(parcelWork.premiumChanceContext());
            helper.assertTrue(Math.abs(mergedPremium - 0.11D) < 1.0E-9D,
                "the trait 10pp and the plan 1pp sum before the cap: " + mergedPremium);
            double chance = QualityRoll.forFacility(parcelWork.premiumChanceContext(), 2,
                FarmTraitEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(chance - 0.15D) < 1.0E-9D,
                "level two 5% plus the capped 10pp facility bonus is 15%: " + chance);

            FacilityEffects.source(new Published(facility, FarmingContent.PLOT, area, Map.of()));
            double areaPremium = FarmTraitEffects.premiumChanceBonus(parcelWork.premiumChanceContext());
            helper.assertTrue(Math.abs(areaPremium - 0.07D) < 1.0E-9D,
                "the area trait 6pp plus the plan 1pp sums to 7pp: " + areaPremium);
            double areaChance = QualityRoll.forFacility(parcelWork.premiumChanceContext(), 2,
                FarmTraitEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(areaChance - 0.12D) < 1.0E-9D, "5% plus 7pp is 12%: " + areaChance);

            double plainFactor = countFactor(FarmTraitEffects.outputModifiers(FarmingContent.PLOT, parcelWork, 0));
            helper.assertTrue(Math.abs(plainFactor - 1.30D) < 1.0E-9D,
                "with the default zero plan output the area trait alone gives its 30%: " + plainFactor);

            outputValue.set(0.02D);
            helper.assertTrue(Math.abs(FolkwaysConfig.cropPlan().kind(CropPlan.Kind.ROTATION).output() - 0.02D)
                < 1.0E-9D, "the changed crop plan output takes effect");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.output(facility, Optional.of(PARCEL)) - 0.02D)
                < 1.0E-9D, "the published rotation parcel reads the configured output");
            double underFactor = countFactor(FarmTraitEffects.outputModifiers(FarmingContent.PLOT, parcelWork, 0));
            helper.assertTrue(Math.abs(underFactor - 1.32D) < 1.0E-9D,
                "the area trait 30% plus the plan 2% gives one 32% multiplier: " + underFactor);

            FacilityEffects.source(new Published(facility, FarmingContent.PLOT, area, Map.of(PARCEL, subarea)));
            double cappedFactor = countFactor(FarmTraitEffects.outputModifiers(FarmingContent.PLOT, parcelWork, 0));
            helper.assertTrue(Math.abs(cappedFactor - 1.40D) < 1.0E-9D,
                "the trait 40% plus the plan 2% is cut once at the 40% cap: " + cappedFactor);
        } finally {
            outputValue.set(original);
            FarmCropPlanEffects.clear();
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }
}
