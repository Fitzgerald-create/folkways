package io.github.izakyl.folkways.core;

import io.github.izakyl.folkways.core.build.district.DistrictContents;
import io.github.izakyl.folkways.core.build.district.DistrictKind;
import io.github.izakyl.folkways.core.build.district.DistrictKinds;
import io.github.izakyl.folkways.core.front.api.Category;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W86: the group a district content is filed under, which the district tool's build tree reads. A content keeps the
 * group it declares; one that declares none, and a kind with no content of its own, is a public tool.
 */
@EventBusSubscriber(modid = FolkwaysCoreMod.CORE_ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysCoreMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DistrictActionTreeGameTests {

    private static final ResourceLocation CUSTOM =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "test_grouped_district");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(DistrictActionTreeGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aContentKeepsItsGroupAndOneThatNamesNoneIsPublic(GameTestHelper helper) {
        DistrictContents.unregister(CUSTOM);
        try {
            helper.assertValueEqual(DistrictContents.category(CUSTOM), Category.PUBLIC,
                "a kind that names no group is a public tool");
            DistrictContents.register(new DistrictContents.Content(CUSTOM, CUSTOM,
                ResourceLocation.withDefaultNamespace("emerald"), DistrictContents.Stage.STANDARD,
                DistrictContents.Content.NO_LINES, Category.PRODUCTION));
            helper.assertValueEqual(DistrictContents.category(CUSTOM), Category.PRODUCTION,
                "a registered content keeps the group it declares");
            DistrictContents.register(new DistrictContents.Content(CUSTOM, CUSTOM,
                ResourceLocation.withDefaultNamespace("emerald"), DistrictContents.Stage.STANDARD));
            helper.assertValueEqual(DistrictContents.category(CUSTOM), Category.PUBLIC,
                "a content registered without a group is a public tool");
        } finally {
            DistrictContents.unregister(CUSTOM);
        }
        helper.assertValueEqual(DistrictContents.category(CUSTOM), Category.PUBLIC,
            "unregistering leaves it a public tool");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aLoadedKindWithNoContentOfItsOwnIsPublic(GameTestHelper helper) {
        DistrictKind kind = DistrictKinds.find(ResourceLocation.parse("folkways_core:testing_base")).orElseThrow();
        helper.assertTrue(DistrictContents.find(kind.id()).isEmpty(),
            "the testing kind registers no content of its own");
        helper.assertValueEqual(DistrictContents.category(kind.id()), Category.PUBLIC,
            "a loaded kind with no content of its own is a public tool");
        helper.succeed();
    }
}
