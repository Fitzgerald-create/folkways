package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.PremiumChance;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class ForestryOutputsGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ForestryOutputsGameTests.class);
    }

    private static int sum(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).sum();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void forestryOutputsSettleThroughM21WithParcelScopedEffects(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6C22L);
        helper.assertValueEqual(FacilityOutputs.FORESTRY.facilityType(), ForestryContent.FORESTRY,
            "forestry output source serves the forestry facility type");

        BuildingProfile profile = BuildingProfiles.required(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w22_scope"));
        BuildingMetrics self = BuildingMetrics.builder().metric("tree_count", 1, 1).build();
        BuildingEvaluation evaluation = BuildingEvaluator.evaluate(profile, BuildingInput.builder(0).self(self)
            .mechanisms(List.of("M09", "M16", "M21")).build());
        helper.assertValueEqual(evaluation.contributions().size(), 2,
            "both parcel-scoped entries contribute for the fixture: " + evaluation.contributions());

        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        FacilityEffectSource previous = FacilityEffects.source();
        ForestryStyles.installSource();
        ForestryStyles.publish(facility, evaluation);
        try {
            List<ItemStack> east = FacilityOutputs.settle(level, FacilityOutputs.FORESTRY, Optional.of(facility), at,
                ForestryContent.LOGGING, Optional.of("folkways_core:forest_stand"), Optional.of("east"),
                List.of(new ItemStack(Items.OAK_LOG, 5)));
            helper.assertValueEqual(sum(east), 6, "east forest stand receives its +10% main output effect");
            List<ItemStack> west = FacilityOutputs.settle(level, FacilityOutputs.FORESTRY, Optional.of(facility), at,
                ForestryContent.LOGGING, Optional.of("folkways_core:forest_stand"), Optional.of("west"),
                List.of(new ItemStack(Items.OAK_LOG, 5)));
            helper.assertValueEqual(sum(west), 5, "west forest stand does not receive east's effect");
            List<ItemStack> farm = FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(facility), at,
                FarmingContent.HARVESTING, List.of(new ItemStack(Items.OAK_LOG, 5)));
            helper.assertValueEqual(sum(farm), 5,
                "the forestry evaluation is not served to the farm facility type");
            List<ItemStack> pasture = FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(facility), at,
                PastureContent.MILKING, List.of(new ItemStack(Items.OAK_LOG, 5)));
            helper.assertValueEqual(sum(pasture), 5,
                "the forestry evaluation is not served to the pasture facility type");

            WorkContext eastContext = new WorkContext(facility, ForestryContent.FORESTRY, Optional.empty(),
                Optional.of(ForestryContent.LOGGING), new OutputCycle(1),
                Optional.of("folkways_core:forest_stand"), Optional.of("east"));
            double eastChance = QualityRoll.forFacility(eastContext.premiumChanceContext(), 0,
                FacilityEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(eastChance - (PremiumChance.DEFAULT_LEVEL_BASELINES.get(0) + 0.05D))
                < 1.0E-9D, "east forest stand gets the parcel-scoped premium chance: " + eastChance);
            WorkContext westContext = new WorkContext(facility, ForestryContent.FORESTRY, Optional.empty(),
                Optional.of(ForestryContent.LOGGING), new OutputCycle(1),
                Optional.of("folkways_core:forest_stand"), Optional.of("west"));
            double westChance = QualityRoll.forFacility(westContext.premiumChanceContext(), 0,
                FacilityEffects.premiumChanceModifiers()).chance();
            helper.assertTrue(Math.abs(westChance - PremiumChance.DEFAULT_LEVEL_BASELINES.get(0)) < 1.0E-9D,
                "west forest stand keeps only its baseline premium chance: " + westChance);
            helper.assertTrue(FacilityEffects.evaluation(facility, ForestryContent.FORESTRY).isPresent(),
                "the forestry evaluation publishes through the effect source");
            helper.assertTrue(FacilityEffects.evaluation(facility, FarmingContent.PLOT).isEmpty(),
                "the forestry source answers no farm facility");
        } finally {
            ForestryStyles.unpublish(facility);
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }
}
