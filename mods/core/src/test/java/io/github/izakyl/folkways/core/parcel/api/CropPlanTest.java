package io.github.izakyl.folkways.core.parcel.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class CropPlanTest {

    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");
    private static final ResourceLocation POTATOES = ResourceLocation.withDefaultNamespace("potatoes");

    @Test
    public void factoriesAndValidationCoverEveryKind() {
        assertEquals(CropPlan.Kind.SINGLE, CropPlan.single(WHEAT).kind());
        assertEquals(CropPlan.Kind.FALLOW, CropPlan.fallow().kind());
        assertTrue(CropPlan.fallow().rests());
        assertFalse(CropPlan.single(WHEAT).rests());
        assertTrue(CropPlan.fallow().crops().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CropPlan.single(WHEAT).equals(
            new CropPlan(CropPlan.Kind.SINGLE, List.of(WHEAT, CARROTS), 0, CropPlan.Trigger.HARVEST, 1)));
        assertThrows(IllegalArgumentException.class, () -> new CropPlan(CropPlan.Kind.FALLOW, List.of(WHEAT), 0,
            CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.mixStripes(List.of(WHEAT)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.mixChecker(List.of(WHEAT)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.mixStripes(List.of(WHEAT, WHEAT)));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(), 0, CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT), 64,
            CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT), 0,
            CropPlan.Trigger.HARVEST, 0));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(List.of(WHEAT, CARROTS, POTATOES,
            WHEAT), 0, CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.rotation(
            List.of(WHEAT, CARROTS, POTATOES, WHEAT, ResourceLocation.withDefaultNamespace("beetroots")), 0,
            CropPlan.Trigger.HARVEST, 1));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.Kind.parse("unknown"));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.Kind.parse("nursery"));
        assertThrows(IllegalArgumentException.class, () -> CropPlan.Trigger.parse("unknown"));
        assertEquals(5, CropPlan.Kind.values().length);
    }

    @Test
    public void stripesRunAlongTheLongAxisAndCheckerAlternatesCells() {
        CropPlan stripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS));
        assertEquals(0, stripes.patternIndex(0, 0, 4, 2));
        assertEquals(0, stripes.patternIndex(1, 1, 4, 2));
        assertEquals(1, stripes.patternIndex(2, 0, 4, 2));
        assertEquals(1, stripes.patternIndex(3, 1, 4, 2));
        // A parcel deeper than wide stripes along z.
        assertEquals(0, stripes.patternIndex(0, 0, 2, 4));
        assertEquals(0, stripes.patternIndex(1, 1, 2, 4));
        assertEquals(1, stripes.patternIndex(0, 2, 2, 4));
        assertEquals(1, stripes.patternIndex(1, 3, 2, 4));

        CropPlan checker = CropPlan.mixChecker(List.of(WHEAT, CARROTS, POTATOES));
        assertEquals(0, checker.patternIndex(0, 0, 3, 3));
        assertEquals(1, checker.patternIndex(1, 0, 3, 3));
        assertEquals(2, checker.patternIndex(2, 0, 3, 3));
        assertEquals(1, checker.patternIndex(0, 1, 3, 3));
        assertEquals(2, checker.patternIndex(1, 1, 3, 3));
        assertEquals(0, checker.patternIndex(2, 1, 3, 3));
    }

    @Test
    public void rotationCyclesWrapWithParcelOffsetsAndSkipFallowMarker() {
        CropPlan rotation = CropPlan.rotation(List.of(WHEAT, CARROTS, CropPlan.FALLOW_CROP), 4,
            CropPlan.Trigger.HARVEST, 3);
        assertEquals(List.of(WHEAT, CARROTS), rotation.grownCrops());
        assertEquals(WHEAT, rotation.rotationCrop(0, 0).orElseThrow());
        assertEquals(CARROTS, rotation.rotationCrop(1, 0).orElseThrow());
        assertTrue(rotation.rotationCrop(2, 0).isEmpty());
        assertEquals(WHEAT, rotation.rotationCrop(3, 0).orElseThrow());
        assertEquals(WHEAT, rotation.rotationCrop(2, 1).orElseThrow());
        assertEquals(CARROTS, rotation.rotationCrop(3, 1).orElseThrow());
        assertEquals(WHEAT, rotation.rotationCrop(1, 2).orElseThrow());
        assertEquals(POTATOES, CropPlan.rotation(List.of(POTATOES), 1, CropPlan.Trigger.DAYS, 30)
            .rotationCrop(2, 5).orElseThrow());
        assertTrue(CropPlan.single(WHEAT).rotationCrop(0, 0).isEmpty());
    }

    @Test
    public void plansSaveAndLoadWithFormatTwoAndLegacyFormatOne() {
        CropPlan original = CropPlan.rotation(List.of(WHEAT, CARROTS, CropPlan.FALLOW_CROP), 7,
            CropPlan.Trigger.DAYS, 30).withPreferPremium(true);
        CompoundTag saved = original.save();
        assertEquals(2, saved.getInt("format"));
        assertTrue(saved.getBoolean("prefer_premium"));
        assertEquals(2, CropPlan.FORMAT);
        assertEquals(original, CropPlan.load(saved));
        assertFalse(CropPlan.single(WHEAT).preferPremium());
        assertTrue(CropPlan.single(WHEAT).withPreferPremium(true).preferPremium());
        assertEquals(CropPlan.mixChecker(List.of(WHEAT, CARROTS)),
            CropPlan.load(CropPlan.mixChecker(List.of(WHEAT, CARROTS)).save()));
        assertEquals(CropPlan.fallow(), CropPlan.load(CropPlan.fallow().save()));

        CompoundTag legacy = original.save();
        legacy.putInt("format", 1);
        legacy.remove("prefer_premium");
        CropPlan read = CropPlan.load(legacy);
        assertEquals(CropPlan.Kind.ROTATION, read.kind());
        assertFalse("a legacy plan without the flag reads premium-first off", read.preferPremium());

        CompoundTag badFormat = original.save();
        badFormat.putInt("format", 3);
        assertThrows(IllegalArgumentException.class, () -> CropPlan.load(badFormat));
        CompoundTag legacyNursery = new CompoundTag();
        legacyNursery.putInt("format", 1);
        legacyNursery.putString("kind", "nursery");
        legacyNursery.put("crops", new net.minecraft.nbt.ListTag());
        assertThrows(IllegalArgumentException.class, () -> CropPlan.load(legacyNursery));
        CompoundTag badKind = new CompoundTag();
        badKind.putInt("format", 2);
        badKind.putString("kind", "missing");
        assertThrows(IllegalArgumentException.class, () -> CropPlan.load(badKind));
    }
}
