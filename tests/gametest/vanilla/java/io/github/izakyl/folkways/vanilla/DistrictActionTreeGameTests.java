package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.district.DistrictContents;
import io.github.izakyl.folkways.core.build.district.DistrictKinds;
import io.github.izakyl.folkways.core.front.api.Category;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W86: the eight builtin districts are still there to be painted, each filed under the group of the colony book's
 * five that the district tool's build tree reads, and clearing the ground a public tool of its own.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class DistrictActionTreeGameTests {

    private static final Map<String, Category> GROUPS = new LinkedHashMap<>();

    static {
        GROUPS.put("residential", Category.RESIDENTIAL);
        GROUPS.put("farm", Category.PRODUCTION);
        GROUPS.put("forestry", Category.PRODUCTION);
        GROUPS.put("zoo", Category.LEISURE);
        GROUPS.put("road", Category.LOGISTICS);
        GROUPS.put("railway", Category.LOGISTICS);
        GROUPS.put("wall", Category.DEFENSE);
        GROUPS.put("groundwork", Category.PUBLIC);
    }

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(DistrictActionTreeGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void builtinDistrictsAreFiledUnderTheBooksGroups(GameTestHelper helper) {
        for (Map.Entry<String, Category> entry : GROUPS.entrySet()) {
            ResourceLocation kind = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, entry.getKey());
            helper.assertTrue(DistrictKinds.find(kind).isPresent(),
                "the " + entry.getKey() + " district kind is loaded");
            helper.assertTrue(DistrictContents.find(kind).isPresent(),
                "the " + entry.getKey() + " district kind has its content");
            helper.assertValueEqual(DistrictContents.category(kind), entry.getValue(),
                entry.getKey() + " is filed under its group");
        }
        for (Category group : List.of(Category.RESIDENTIAL, Category.PRODUCTION, Category.LEISURE,
                Category.LOGISTICS, Category.DEFENSE)) {
            helper.assertTrue(GROUPS.values().stream().anyMatch(group::equals),
                "the build tree's " + group.id().getPath() + " group holds a builtin district");
        }
        helper.assertValueEqual(GROUPS.values().stream().filter(Category.PUBLIC::equals).count(), 1L,
            "clearing the ground is the one builtin public tool, in no group of the build tree");
        helper.assertValueEqual(DistrictContents.category(
            ResourceLocation.fromNamespaceAndPath("folkways_core", "no_such_district")), Category.PUBLIC,
            "a kind that names no group is a public tool");
        helper.succeed();
    }
}
