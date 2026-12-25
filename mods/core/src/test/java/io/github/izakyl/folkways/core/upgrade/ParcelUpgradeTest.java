package io.github.izakyl.folkways.core.upgrade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.base.persist.upgrade.DataVersion;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.Test;

public final class ParcelUpgradeTest {

    @Test
    public void dataVersionIsBumpedByOneForEachUpgradeStep() {
        assertEquals(40, DataVersion.CURRENT);
        assertEquals(1, DataVersion.BASELINE);
        V9_ZoneParcels step = new V9_ZoneParcels();
        assertEquals(9, step.target());
        assertEquals(Surface.COLONY_REGISTRY, step.surface());
    }

    @Test
    public void versionNineInitializesEmptyParcelListsWhereFacilitiesAreKept() {
        CompoundTag raw = new CompoundTag();
        ListTag colonies = new ListTag();

        CompoundTag withFacilities = new CompoundTag();
        CompoundTag keeps = new CompoundTag();
        CompoundTag facilities = new CompoundTag();
        facilities.put("holdings", new CompoundTag());
        facilities.put("colony", new CompoundTag());
        keeps.put("folkways_core:facilities", facilities);
        withFacilities.put("keeps", keeps);
        colonies.add(withFacilities);

        CompoundTag withoutFacilities = new CompoundTag();
        withoutFacilities.put("keeps", new CompoundTag());
        colonies.add(withoutFacilities);

        CompoundTag alreadyParcelled = new CompoundTag();
        CompoundTag kept = new CompoundTag();
        CompoundTag existing = new CompoundTag();
        ListTag parcels = new ListTag();
        parcels.add(StringTag.valueOf("kept"));
        existing.put("parcels", parcels);
        kept.put("folkways_core:facilities", existing);
        alreadyParcelled.put("keeps", kept);
        colonies.add(alreadyParcelled);

        raw.put("colonies", colonies);

        V9_ZoneParcels step = new V9_ZoneParcels();
        step.apply(raw);
        step.apply(raw);

        CompoundTag upgraded = (CompoundTag) colonies.get(0);
        CompoundTag upgradedFacilities = upgraded.getCompound("keeps").getCompound("folkways_core:facilities");
        assertTrue(upgradedFacilities.contains("holdings", Tag.TAG_COMPOUND));
        assertTrue(upgradedFacilities.contains("colony", Tag.TAG_COMPOUND));
        assertTrue(upgradedFacilities.contains("parcels", Tag.TAG_LIST));
        assertEquals(0, upgradedFacilities.getList("parcels", Tag.TAG_COMPOUND).size());

        CompoundTag untouched = (CompoundTag) colonies.get(1);
        assertFalse(untouched.getCompound("keeps").contains("folkways_core:facilities"));

        CompoundTag keptFacilities = ((CompoundTag) colonies.get(2))
            .getCompound("keeps").getCompound("folkways_core:facilities");
        assertEquals(1, keptFacilities.getList("parcels", Tag.TAG_STRING).size());
        assertEquals("kept", keptFacilities.getList("parcels", Tag.TAG_STRING).getString(0));
    }
}
