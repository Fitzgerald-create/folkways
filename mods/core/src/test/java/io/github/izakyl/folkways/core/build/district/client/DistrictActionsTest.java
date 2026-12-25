package io.github.izakyl.folkways.core.build.district.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.izakyl.folkways.core.front.api.Category;
import io.github.izakyl.folkways.core.front.api.Schema;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

/**
 * W86: the district tool's action tree as the tool asks for it, before any button is drawn.
 */
public class DistrictActionsTest {

    private static DistrictData.Kind kind(String path, String group) {
        return new DistrictData.Kind(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path),
            DistrictData.Layer.BASE, false, new DistrictData.Settings(Schema.none(), Map.of()), Map.of(),
            group == null ? null : group.indexOf(':') < 0
                ? ResourceLocation.fromNamespaceAndPath("folkways_core", group) : ResourceLocation.parse(group));
    }

    /** The eight builtin districts, and two kinds that name no group of the build tree. */
    private static List<DistrictData.Kind> kinds() {
        return List.of(
            kind("residential", "residential"),
            kind("farm", "production"),
            kind("forestry", "production"),
            kind("zoo", "leisure"),
            kind("road", "logistics"),
            kind("railway", "logistics"),
            kind("wall", "defense"),
            kind("groundwork", "public"),
            kind("ungrouped", null),
            kind("stranger", "some_other_mod:group"));
    }

    private static List<String> paths(List<DistrictData.Kind> kinds) {
        return kinds.stream().map(each -> each.id().getPath()).toList();
    }

    @Test
    public void theBuildTreeReadsTheBooksOwnFiveGroupsInOrder() {
        assertEquals(List.of(Category.RESIDENTIAL, Category.PRODUCTION, Category.LEISURE, Category.LOGISTICS,
            Category.DEFENSE), DistrictActions.groups());
        assertEquals(List.of("residential", "production", "leisure", "logistics", "defense"),
            DistrictActions.groups().stream().map(category -> category.id().getPath()).toList());
        assertTrue(DistrictActions.builds(Category.RESIDENTIAL));
        assertTrue(DistrictActions.builds(Category.DEFENSE));
        assertFalse(DistrictActions.builds(Category.PUBLIC));
        assertFalse(DistrictActions.builds(Category.TAKING));
        assertFalse(DistrictActions.builds(Category.DISTRICTS));
        assertFalse(DistrictActions.builds(Category.OTHER));
    }

    @Test
    public void aGroupHoldsTheKindsTheServerListsInItAndNothingElse() {
        List<DistrictData.Kind> kinds = kinds();
        assertEquals(List.of("residential"), paths(DistrictActions.leaves(kinds, Category.RESIDENTIAL)));
        assertEquals(List.of("farm", "forestry"), paths(DistrictActions.leaves(kinds, Category.PRODUCTION)));
        assertEquals(List.of("zoo"), paths(DistrictActions.leaves(kinds, Category.LEISURE)));
        assertEquals(List.of("railway", "road"), paths(DistrictActions.leaves(kinds, Category.LOGISTICS)));
        assertEquals(List.of("wall"), paths(DistrictActions.leaves(kinds, Category.DEFENSE)));
        // Clearing the ground is filed under the public tools, which the build tree's groups never are.
        assertEquals(List.of("groundwork"), paths(DistrictActions.leaves(kinds, Category.PUBLIC)));
        assertTrue("a facility with no district of its own has no leaf",
            DistrictActions.leaves(List.of(), Category.PRODUCTION).isEmpty());
    }

    @Test
    public void thePublicToolsHoldClearingAndWhateverNamesNoGroup() {
        assertEquals(List.of("groundwork", "stranger", "ungrouped"), paths(DistrictActions.tools(kinds())));
    }

    @Test
    public void whatIsOpenDecidesWhatCanBePainted() {
        List<DistrictData.Kind> kinds = kinds();
        assertEquals(List.of("farm", "forestry"),
            paths(DistrictActions.leaves(kinds, DistrictActions.Root.BUILD, Category.PRODUCTION)));
        assertEquals(List.of("groundwork", "stranger", "ungrouped"),
            paths(DistrictActions.leaves(kinds, DistrictActions.Root.CLEAR, Category.PRODUCTION)));
        assertTrue("a mark draws no district",
            DistrictActions.leaves(kinds, DistrictActions.Root.MARK, Category.PRODUCTION).isEmpty());
    }

    @Test
    public void theSettingsBelongToWhatIsOpen() {
        assertEquals(List.of(DistrictActions.Setting.PAINT, DistrictActions.Setting.ERASE,
                DistrictActions.Setting.SHAPE),
            DistrictActions.settings(DistrictActions.Root.MARK, true, true));
        assertEquals(List.of(DistrictActions.Setting.PAINT, DistrictActions.Setting.ERASE,
                DistrictActions.Setting.SHAPE, DistrictActions.Setting.KNOBS,
                DistrictActions.Setting.DAMAGE_CONTROL, DistrictActions.Setting.OVERRIDE),
            DistrictActions.settings(DistrictActions.Root.BUILD, true, false));
        assertEquals(List.of(DistrictActions.Setting.PAINT, DistrictActions.Setting.ERASE,
                DistrictActions.Setting.SHAPE, DistrictActions.Setting.DAMAGE_CONTROL),
            DistrictActions.settings(DistrictActions.Root.BUILD, false, false));
        assertEquals(List.of(DistrictActions.Setting.PAINT, DistrictActions.Setting.ERASE,
                DistrictActions.Setting.SHAPE, DistrictActions.Setting.KNOBS,
                DistrictActions.Setting.DAMAGE_CONTROL, DistrictActions.Setting.OVERRIDE,
                DistrictActions.Setting.COMPLETE),
            DistrictActions.settings(DistrictActions.Root.CLEAR, true, true));
    }

    @Test
    public void theGroupIsReadFromWhatTheServerTells() {
        JsonObject reply = new JsonObject();
        JsonArray listed = new JsonArray();
        JsonObject grouped = new JsonObject();
        grouped.addProperty("id", "folkways_vanilla:road");
        grouped.addProperty("layer", "right_of_way");
        grouped.addProperty("group", "folkways_core:logistics");
        listed.add(grouped);
        JsonObject bare = new JsonObject();
        bare.addProperty("id", "folkways_vanilla:groundwork");
        bare.addProperty("layer", "groundwork");
        listed.add(bare);
        reply.add("kinds", listed);

        List<DistrictData.Kind> read = DistrictData.kinds(reply);
        assertEquals(2, read.size());
        assertEquals(Category.LOGISTICS.id(), read.getFirst().group());
        assertEquals(DistrictData.Layer.RIGHT_OF_WAY, read.getFirst().layer());
        assertNull("a kind the server names no group for is a public tool", read.get(1).group());
        assertEquals(List.of("road"), paths(DistrictActions.leaves(read, Category.LOGISTICS)));
        assertEquals(List.of("groundwork"), paths(DistrictActions.tools(read)));
    }
}
