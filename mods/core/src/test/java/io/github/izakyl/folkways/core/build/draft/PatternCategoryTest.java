package io.github.izakyl.folkways.core.build.draft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.front.api.Category;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class PatternCategoryTest {

    private static final String BODY = "def draw(site):\n    return []\n";

    private static Category categoryOf(String path, String header) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path);
        return Pattern.parse(id, header + BODY).orElseThrow().category();
    }

    @Test
    public void stylesAreFiledUnderBookCategories() {
        assertEquals(Category.LOGISTICS, categoryOf("road", "category = \"logistics\"\n"));
        assertEquals(Category.DEFENSE, categoryOf("city_wall", "category = \"defense\"\n"));
        assertEquals(Category.PRODUCTION, categoryOf("terraced_field", "category = \"production\"\n"));
        assertEquals(Category.PRODUCTION, categoryOf("mine", "category = \"production\"\n"));
        assertEquals(Category.RESIDENTIAL, categoryOf("timber/house", ""));
        assertEquals(Category.PRODUCTION, categoryOf("orchard", ""));
        assertEquals(Category.LOGISTICS, categoryOf("arch_bridge", ""));
        assertEquals(Category.DEFENSE, categoryOf("rampart", ""));
        assertEquals(Category.PUBLIC, categoryOf("mine", ""));
        assertEquals(Category.PUBLIC, categoryOf("mystery", ""));
    }

    @Test
    public void unknownDeclaredCategoryFailsThePatternLoad() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "road");
        assertTrue(Pattern.parse(id, "category = \"not_a_category\"\n" + BODY).isEmpty());
    }

    @Test
    public void aCategoryTheBookNoLongerHasFailsThePatternLoad() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "terraced_field");
        assertTrue(Pattern.parse(id, "category = \"food\"\n" + BODY).isEmpty());
    }
}
