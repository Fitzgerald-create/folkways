package io.github.izakyl.folkways.core;

import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictContents;
import io.github.izakyl.folkways.core.build.district.SubareaStates;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W87: subarea states are data. A parent facility offers only the states its own files declare, falls back to its
 * category's states when it declares none, and offers nothing when no file speaks of it; the testing files live in
 * this suite's own data pack so the assertions never depend on the vanilla data pack.
 */
@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysCoreMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SubareaKindConfigGameTests {

    private static final ResourceLocation FACILITY =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_facility");
    private static final ResourceLocation CATEGORY =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_category");
    private static final ResourceLocation OWN_ONE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test.own_one");
    private static final ResourceLocation OWN_TWO =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test.own_two");
    private static final ResourceLocation CATEGORY_FALLBACK =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test.category_fallback");
    private static final ResourceLocation TEST_KIND =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_kind");
    private static final List<ResourceLocation> FARM_STATES = List.of(
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.fallow"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.field"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.garden"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.homestead"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.shed"),
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.storage"));

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SubareaKindConfigGameTests.class);
    }

    private static void reload(GameTestHelper helper) {
        SubareaKindConfigs.reload(helper.getLevel().getServer().getResourceManager());
    }

    private static List<ResourceLocation> ids(List<SubareaKindConfig> states) {
        return states.stream().map(SubareaKindConfig::id).toList();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityWithItsOwnConfigOffersOnlyItsOwnStates(GameTestHelper helper) {
        reload(helper);
        helper.assertTrue(SubareaKindConfigs.diagnostics().isEmpty(),
            "the testing subarea states load cleanly: " + SubareaKindConfigs.diagnostics());
        helper.assertValueEqual(ids(SubareaKindConfigs.candidates(FACILITY, CATEGORY)),
            List.of(OWN_ONE, OWN_TWO), "a facility offers only the states its own files declare, in id order");
        helper.assertTrue(SubareaKindConfigs.of(OWN_TWO).orElseThrow().rectangleOnly(),
            "the data pack carries the rectangle-only shape rule");
        helper.assertTrue(!SubareaKindConfigs.of(OWN_ONE).orElseThrow().rectangleOnly(),
            "a state without the key takes any shape");
        helper.assertTrue(!SubareaKindConfigs.candidates(FACILITY, CATEGORY).stream()
            .anyMatch(state -> state.id().equals(CATEGORY_FALLBACK)),
            "the category fallback is not merged into the facility's own states");

        DistrictContents.register(new DistrictContents.Content(TEST_KIND, FACILITY,
            ResourceLocation.withDefaultNamespace("emerald"), DistrictContents.Stage.STANDARD));
        try {
            District district = new District(UUID.randomUUID(), TEST_KIND,
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"), new CompoundTag(), 0L, Set.of(),
                null, 0, null, Map.of(), Map.of(), false, false);
            helper.assertValueEqual(ids(SubareaStates.candidates(district)), List.of(OWN_ONE, OWN_TWO),
                "SubareaStates reads the same configured candidates for the district's parent facility");
        } finally {
            DistrictContents.unregister(TEST_KIND);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void facilityWithoutItsOwnConfigFallsBackToItsCategory(GameTestHelper helper) {
        reload(helper);
        ResourceLocation unconfigured =
            ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_unconfigured_facility");
        helper.assertValueEqual(ids(SubareaKindConfigs.candidates(unconfigured, CATEGORY)),
            List.of(CATEGORY_FALLBACK), "a facility with no files of its own inherits its category's states");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void parentWithNoConfigOffersNoStates(GameTestHelper helper) {
        reload(helper);
        ResourceLocation orphan = ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_orphan");
        ResourceLocation absentCategory =
            ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_absent_category");
        helper.assertTrue(SubareaKindConfigs.candidates(orphan, absentCategory).isEmpty(),
            "no configuration, no states");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aFacilityUnrelatedToFarmGetsNoFarmStates(GameTestHelper helper) {
        reload(helper);
        ResourceLocation unrelated =
            ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_unrelated_facility");
        ResourceLocation absentCategory =
            ResourceLocation.fromNamespaceAndPath("folkways_core", "subarea_test_absent_category");
        List<ResourceLocation> unrelatedStates = ids(SubareaKindConfigs.candidates(unrelated, absentCategory));
        helper.assertTrue(unrelatedStates.isEmpty(), "an unrelated parent offers nothing: " + unrelatedStates);
        helper.assertTrue(unrelatedStates.stream().noneMatch(FARM_STATES::contains),
            "an unrelated facility gets none of the farm states: " + unrelatedStates);
        List<ResourceLocation> configuredStates = ids(SubareaKindConfigs.candidates(FACILITY, CATEGORY));
        helper.assertTrue(configuredStates.stream().noneMatch(FARM_STATES::contains),
            "a facility with its own testing states gets none of the farm states: " + configuredStates);
        helper.succeed();
    }
}
