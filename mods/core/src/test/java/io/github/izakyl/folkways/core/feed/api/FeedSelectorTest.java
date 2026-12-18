package io.github.izakyl.folkways.core.feed.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.item.api.ItemSpec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

public final class FeedSelectorTest {

    @BeforeClass
    public static void bootstrap() {
        FeedTestSupport.bootstrap();
    }

    @Test
    public void parsesItemAndTagSelectors() {
        FeedSelector item = FeedSelector.parse("minecraft:wheat");
        assertFalse(item.isTag());
        assertEquals(ResourceLocation.withDefaultNamespace("wheat"), item.item().orElseThrow());
        assertTrue(item.tag().isEmpty());
        assertEquals("minecraft:wheat", item.raw());
        assertEquals(ItemSpec.of(ResourceLocation.withDefaultNamespace("wheat")), item.spec());

        FeedSelector tag = FeedSelector.parse(" #folkways_vanilla:animal_feed/grain ");
        assertTrue(tag.isTag());
        assertEquals("folkways_vanilla:animal_feed/grain", tag.tag().orElseThrow().location().toString());
        assertTrue(tag.item().isEmpty());
        assertEquals(FeedSelector.parse("#folkways_vanilla:animal_feed/grain"), tag);
        assertEquals(FeedSelector.parse("#folkways_vanilla:animal_feed/grain").hashCode(), tag.hashCode());
    }

    @Test
    public void matchesItemSelectorsAgainstStacks() {
        FeedSelector wheat = FeedSelector.parse("minecraft:wheat");
        assertTrue(wheat.matches(new ItemStack(Items.WHEAT)));
        assertTrue(wheat.matches(new ItemStack(Items.WHEAT, 7)));
        assertFalse(wheat.matches(new ItemStack(Items.CARROT)));
        assertFalse(wheat.matches(ItemStack.EMPTY));
        assertFalse(wheat.matches(null));
    }

    @Test
    public void rejectsBlankOrMalformedSelectors() {
        assertThrows(IllegalArgumentException.class, () -> FeedSelector.parse(null));
        assertThrows(IllegalArgumentException.class, () -> FeedSelector.parse("   "));
        assertThrows(IllegalArgumentException.class, () -> FeedSelector.parse("#"));
        assertThrows(IllegalArgumentException.class, () -> FeedSelector.parse("bad id !"));
    }
}
