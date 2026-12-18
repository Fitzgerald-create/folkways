package io.github.izakyl.folkways.core.base.persist;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.house.api.HouseGenerator;
import io.github.izakyl.folkways.core.house.api.HouseGeneratorSettings;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.Test;

public final class HouseFreezesTest {

    private static final Map<String, String> SELECTION = Map.of("roof", "hip", "wing", "left", "porch", "canopy",
        "facade", "trimmed", "detail", "chimney");

    @Test
    public void requestsCarrySeedAndOnlySupportedOverrides() {
        CompoundTag tag = HouseFreezes.requestTag(42L, Map.of("roof", "hip", "wing", "spire", "tower", "left"));
        HouseFreezes.Request request = HouseFreezes.readRequest(tag, 7L);
        assertEquals(42L, request.seed());
        assertEquals("timber", request.style());
        assertEquals(Map.of("roof", "hip"), request.overrides());
        HouseGeneratorSettings expected = HouseGeneratorSettings.current().overridden(Map.of("roof", "hip"));
        for (String slot : HouseGeneratorSettings.SLOTS) {
            for (String unit : HouseGeneratorSettings.SUPPORTED_UNITS.get(slot)) {
                assertEquals(slot + "." + unit, expected.weight(slot, unit),
                    request.weights().count(slot + "." + unit));
            }
        }

        HouseFreezes.Request fallback = HouseFreezes.readRequest(new CompoundTag(), 99L);
        assertEquals(99L, fallback.seed());
        assertTrue(fallback.overrides().isEmpty());
        HouseGeneratorSettings plain = HouseGeneratorSettings.current().overridden(Map.of());
        assertEquals(plain.weight("roof", "gable"), fallback.weights().count("roof.gable"));
        assertEquals(plain.weight("detail", "none"), fallback.weights().count("detail.none"));
        assertEquals("timber", fallback.style());

        CompoundTag jpTag = HouseFreezes.requestTag(11L, Map.of("roof", "hip"), "jp");
        HouseFreezes.Request jp = HouseFreezes.readRequest(jpTag, 3L);
        assertEquals("jp", jp.style());
        assertEquals("pattern:jp", jp.weights().choice("style").toString());
        assertEquals(1, jp.weights().count("roof.hip"));
        assertEquals(0, jp.weights().count("roof.gable"));
        HouseFreezes.Request unknown = HouseFreezes.readRequest(
            HouseFreezes.requestTag(11L, Map.of(), "byzantine"), 3L);
        assertEquals(HouseFreezes.defaultStyle(), unknown.style());
        assertEquals(1, unknown.weights().count("roof.gable"));
    }

    @Test
    public void frozenSettingsSelectExactlyTheRecordedUnits() {
        CompoundTag tag = new CompoundTag();
        tag.putLong(HouseFreezes.KEY_SEED, 77L);
        tag.putString(HouseFreezes.KEY_STYLE, "timber");
        tag.put(HouseFreezes.KEY_SELECTION, slots(SELECTION));
        HouseFreezes.Frozen frozen = HouseFreezes.frozen(tag).orElseThrow();
        assertEquals(77L, frozen.seed());
        for (String slot : HouseGeneratorSettings.SLOTS) {
            String picked = SELECTION.get(slot);
            for (String unit : HouseGeneratorSettings.SUPPORTED_UNITS.get(slot)) {
                assertEquals(slot + "." + unit, unit.equals(picked) ? 1 : 0,
                    frozen.weights().count(slot + "." + unit));
            }
        }

        CompoundTag incomplete = tag.copy();
        CompoundTag partial = new CompoundTag();
        partial.putString("roof", "hip");
        incomplete.put(HouseFreezes.KEY_SELECTION, partial);
        assertFalse(HouseFreezes.frozen(incomplete).isPresent());
        CompoundTag otherStyle = tag.copy();
        otherStyle.putString(HouseFreezes.KEY_STYLE, "med");
        HouseFreezes.Frozen med = HouseFreezes.frozen(otherStyle).orElseThrow();
        assertEquals("pattern:med", med.weights().choice("style").toString());
        CompoundTag unknownStyle = tag.copy();
        unknownStyle.putString(HouseFreezes.KEY_STYLE, "byzantine");
        assertFalse(HouseFreezes.frozen(unknownStyle).isPresent());
        CompoundTag noSeed = tag.copy();
        noSeed.remove(HouseFreezes.KEY_SEED);
        assertFalse(HouseFreezes.frozen(noSeed).isPresent());
    }

    @Test
    public void encodeDecodeRoundTripsAndSkipsMalformedRecords() {
        UUID order = UUID.randomUUID();
        HouseFreezes.Freeze freeze = new HouseFreezes.Freeze(order, HouseGenerator.PATTERN, "timber", 123L,
            "module-version", "settings-fingerprint", SELECTION, Map.of("roof", "hip"));
        CompoundTag encoded = HouseFreezes.encode(List.of(freeze));
        assertEquals(HouseFreezes.FORMAT, encoded.getInt(HouseFreezes.TAG_VERSION));
        assertEquals(List.of(freeze), HouseFreezes.decode(encoded));
        assertTrue(HouseFreezes.decode(new CompoundTag()).isEmpty());

        CompoundTag valid = encoded.getList(HouseFreezes.TAG_HOUSES, Tag.TAG_COMPOUND).getCompound(0).copy();
        CompoundTag broken = new CompoundTag();
        broken.putInt(HouseFreezes.TAG_VERSION, HouseFreezes.FORMAT);
        ListTag houses = new ListTag();
        houses.add(new CompoundTag());
        CompoundTag badSelection = valid.copy();
        CompoundTag wrong = new CompoundTag();
        wrong.putString("roof", "spire");
        badSelection.put("selection", wrong);
        houses.add(badSelection);
        houses.add(valid);
        broken.put(HouseFreezes.TAG_HOUSES, houses);
        assertEquals(List.of(freeze), HouseFreezes.decode(broken));
    }

    private static CompoundTag slots(Map<String, String> values) {
        CompoundTag tag = new CompoundTag();
        values.forEach(tag::putString);
        return tag;
    }
}
