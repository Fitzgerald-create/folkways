package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The trait worker mood source and its mood step: the merged area and subarea worker mood points reach the
 * situation list, and a subarea-only trait adds nothing to a worker outside that subarea.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FacilityTraitMoodGameTests {

    private static final ResourceLocation FIXTURE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w37_traits");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityTraitMoodGameTests.class);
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

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void workerMoodReadsMergedAreaAndSubareaPoints(GameTestHelper helper) {
        UUID facility = new UUID(0L, 0x37B1L);
        BuildingProfile profile = BuildingProfiles.required(FIXTURE);
        BuildingEvaluation area = BuildingEvaluator.evaluate(profile, BuildingInput.builder(0)
            .self(BuildingMetrics.builder().metric("flag", 0, 1).build()).mechanisms(List.of("M03")).build());
        BuildingEvaluation subarea = BuildingEvaluator.evaluateSubarea(profile, BuildingInput.builder(0)
            .self(BuildingMetrics.builder().metric("flag", 2, 1).build()).mechanisms(List.of("M03")).build());
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FacilityEffects.source(new Published(facility, FarmingContent.PLOT, area, Map.of("a1", subarea)));
            helper.assertValueEqual(FacilityTraitMoodSource.amountFor(facility, Optional.empty()), 3,
                "a worker outside every subarea reads the area's three mood points");
            helper.assertValueEqual(FacilityTraitMoodSource.amountFor(facility, Optional.of("a1")), 5,
                "a worker inside the garden subarea reads area plus subarea: three plus two");
            Mood mood = new Mood();
            mood.step(0L, 20, 0, 0, 0.0D, false, 0.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0, 0, 1.0D, 5);
            helper.assertTrue(mood.situations.stream().anyMatch(part -> part.id().equals("worker_mood")
                && part.amount() == 5), "the mood step records the worker mood situation: " + mood.situations);
            helper.assertValueEqual(mood.reasons.getOrDefault("worker_mood", 0), 5,
                "the worker mood situation reaches the mood reasons");
            Mood plain = new Mood();
            plain.step(0L, 20, 0, 0, 0.0D, false, 0.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0, 0, 1.0D, 0);
            helper.assertTrue(plain.situations.stream().noneMatch(part -> part.id().equals("worker_mood")),
                "zero worker mood adds no situation");
        } finally {
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }
}
