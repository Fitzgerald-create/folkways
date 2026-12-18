package io.github.izakyl.folkways.core.upgrade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.Test;

public final class HouseFreezeUpgradeTest {

    @Test
    public void versionTwentyFourInitializesEmptyHouseFreezeBagsWhereBuildIsKept() {
        CompoundTag raw = new CompoundTag();
        ListTag colonies = new ListTag();

        CompoundTag withBuild = new CompoundTag();
        CompoundTag keeps = new CompoundTag();
        keeps.put("folkways_core:build", new CompoundTag());
        withBuild.put("keeps", keeps);
        colonies.add(withBuild);

        CompoundTag withoutBuild = new CompoundTag();
        CompoundTag otherKeeps = new CompoundTag();
        otherKeeps.put("folkways_vanilla:other", new CompoundTag());
        withoutBuild.put("keeps", otherKeeps);
        colonies.add(withoutBuild);

        CompoundTag withHouses = new CompoundTag();
        CompoundTag kept = new CompoundTag();
        kept.put("folkways_core:build", new CompoundTag());
        CompoundTag houses = new CompoundTag();
        houses.putInt("version", 1);
        ListTag existing = new ListTag();
        existing.add(StringTag.valueOf("kept"));
        houses.put("houses", existing);
        kept.put("folkways_core:houses", houses);
        withHouses.put("keeps", kept);
        colonies.add(withHouses);

        raw.put("colonies", colonies);

        V24_HouseFreezes step = new V24_HouseFreezes();
        assertEquals(24, step.target());
        assertEquals(Surface.COLONY_REGISTRY, step.surface());
        step.apply(raw);
        step.apply(raw);

        CompoundTag upgraded = ((CompoundTag) colonies.get(0)).getCompound("keeps");
        assertTrue(upgraded.contains("folkways_core:houses", Tag.TAG_COMPOUND));
        CompoundTag bag = upgraded.getCompound("folkways_core:houses");
        assertEquals(1, bag.getInt("version"));
        assertTrue(bag.contains("houses", Tag.TAG_LIST));
        assertEquals(0, bag.getList("houses", Tag.TAG_COMPOUND).size());

        CompoundTag untouched = ((CompoundTag) colonies.get(1)).getCompound("keeps");
        assertFalse(untouched.contains("folkways_core:houses"));

        CompoundTag keptHouses = ((CompoundTag) colonies.get(2)).getCompound("keeps")
            .getCompound("folkways_core:houses");
        assertEquals(1, keptHouses.getList("houses", Tag.TAG_STRING).size());
        assertEquals("kept", keptHouses.getList("houses", Tag.TAG_STRING).getString(0));
    }
}
