package io.github.izakyl.folkways.core.build.district;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

/** The outline a field district stands in is its own choice: a style, or none at all. */
public final class FieldFenceStyleTest {

    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");

    private static final String CHOOSING = """
        layer = "base"
        field = "folkways_vanilla:farm"
        fence = "district_field_fence"
        crossings = {"street": "district_field_gate"}
        knobs = [choice("fence", [
            option("folkways_vanilla:district_field_fence", icon = "minecraft:oak_fence"),
            option("folkways_vanilla:district_field_wall", icon = "minecraft:stone_brick_wall"),
            option("folkways_core:none", icon = "minecraft:barrier"),
        ], default = "folkways_vanilla:district_field_fence", icon = "minecraft:oak_fence")]
        """;

    private static final String PLAIN = """
        layer = "base"
        field = "folkways_vanilla:farm"
        fence = "district_field_fence"
        """;

    private static CompoundTag knobs(String style) {
        CompoundTag tag = new CompoundTag();
        tag.putString("fence", style);
        return tag;
    }

    @Test
    public void aKindThatOffersTheChoiceTakesTheStyleItsDistrictChose() {
        DistrictKind kind = DistrictKind.parse(FARM, CHOOSING);
        assertEquals("folkways_vanilla:district_field_fence",
            FieldFence.style(kind, knobs("folkways_vanilla:district_field_fence")));
        assertEquals("folkways_vanilla:district_field_wall",
            FieldFence.style(kind, knobs("folkways_vanilla:district_field_wall")));
        assertTrue(FieldFence.fenced(kind, knobs("folkways_vanilla:district_field_wall")));
    }

    @Test
    public void theNoneOptionLeavesTheFieldOpen() {
        DistrictKind kind = DistrictKind.parse(FARM, CHOOSING);
        assertEquals("", FieldFence.style(kind, knobs(FieldFence.NONE)));
        assertFalse(FieldFence.fenced(kind, knobs(FieldFence.NONE)));
    }

    @Test
    public void aDistrictPaintedBeforeTheChoiceFallsBackToTheKindsOwnPattern() {
        DistrictKind kind = DistrictKind.parse(FARM, CHOOSING);
        assertEquals("district_field_fence", FieldFence.style(kind, new CompoundTag()));
        assertEquals("district_field_fence", FieldFence.style(kind, (CompoundTag) null));
    }

    @Test
    public void aKindWithoutTheChoiceKeepsItsOwnPattern() {
        DistrictKind kind = DistrictKind.parse(FARM, PLAIN);
        assertEquals("district_field_fence", FieldFence.style(kind, knobs(FieldFence.NONE)));
    }
}
