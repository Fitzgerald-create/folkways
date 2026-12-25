package io.github.izakyl.folkways.core.build.district.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

/**
 * W89: the client reads each subarea's target label and read-only current form (style id, name key and missing
 * structure flag) from the district plan and the subarea states menu, leaving older servers' absent fields empty.
 */
public final class DistrictSubareaFormTest {

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static JsonObject subarea(String id, int area, int cellX, int cellZ) {
        JsonObject entry = new JsonObject();
        entry.addProperty("id", id);
        entry.addProperty("explicit", true);
        entry.addProperty("role", "folkways_core:crop_plot");
        entry.addProperty("area", area);
        JsonArray cells = new JsonArray();
        cells.add(cellX);
        cells.add(cellZ);
        entry.add("cells", cells);
        return entry;
    }

    @Test
    public void planReadsSubareaTargetAndCurrentForm() {
        JsonObject view = new JsonObject();
        view.addProperty("kind", "folkways_vanilla:farm");
        JsonArray parts = new JsonArray();
        JsonObject shed = subarea("subarea-1", 25, 2, 2);
        shed.addProperty("kind", "folkways_vanilla:farm.shed");
        shed.addProperty("kind_label", "folkways.subarea.state.farm.shed");
        shed.addProperty("current_style", "garden");
        shed.addProperty("current_style_label", "folkways.farm.style.garden");
        shed.addProperty("missing_structure", true);
        shed.addProperty("under_construction", true);
        JsonArray shedTraits = new JsonArray();
        JsonObject gardenRow = new JsonObject();
        gardenRow.addProperty("chain", "garden_small");
        gardenRow.addProperty("node", "small_garden");
        gardenRow.addProperty("tier", 1);
        gardenRow.addProperty("total", 3);
        shedTraits.add(gardenRow);
        JsonObject malformed = new JsonObject();
        malformed.addProperty("chain", "garden_edge");
        malformed.addProperty("node", "flower_edge");
        malformed.addProperty("tier", 4);
        malformed.addProperty("total", 3);
        shedTraits.add(malformed);
        shed.add("traits", shedTraits);
        shed.addProperty("locked", 1);
        shed.addProperty("next", "flower_edge");
        parts.add(shed);
        JsonObject unset = subarea("subarea-2", 9, 7, 2);
        unset.addProperty("current_style", "garden");
        unset.addProperty("current_style_label", "folkways.farm.style.garden");
        unset.addProperty("missing_structure", false);
        unset.addProperty("under_construction", false);
        parts.add(unset);
        JsonObject legacy = subarea("auto-1", 4, 8, 8);
        parts.add(legacy);
        view.add("subareas", parts);

        DistrictData.Plan plan = DistrictData.plan(view, Optional.empty()).orElseThrow();
        assertEquals(3, plan.subareas().size());

        DistrictData.Subarea shedPart = plan.subareas().get(0);
        assertEquals("subarea-1", shedPart.id());
        assertTrue(shedPart.explicit());
        assertEquals(Optional.of(id("folkways_vanilla", "farm.shed")), shedPart.kind());
        assertEquals("folkways.subarea.state.farm.shed", shedPart.kindLabel());
        assertEquals(25, shedPart.area());
        assertEquals(Optional.of("garden"), shedPart.currentStyle());
        assertEquals(Optional.of("folkways.farm.style.garden"), shedPart.currentStyleLabel());
        assertTrue("the roof gap flag is read", shedPart.missingStructure());
        assertTrue("the under-construction flag is read", shedPart.underConstruction());
        assertEquals("a malformed trait row is skipped", 1, shedPart.traits().size());
        DistrictData.Trait trait = shedPart.traits().getFirst();
        assertEquals("garden_small", trait.chain());
        assertEquals("small_garden", trait.node());
        assertEquals(1, trait.tier());
        assertEquals(3, trait.total());
        assertEquals(1, shedPart.locked());
        assertEquals(Optional.of("flower_edge"), shedPart.next());

        DistrictData.Subarea unsetPart = plan.subareas().get(1);
        assertTrue(unsetPart.kind().isEmpty());
        assertTrue("an unset target has no label key", unsetPart.kindLabel().isEmpty());
        assertEquals(Optional.of("garden"), unsetPart.currentStyle());
        assertEquals(Optional.of("folkways.farm.style.garden"), unsetPart.currentStyleLabel());
        assertFalse(unsetPart.missingStructure());
        assertFalse(unsetPart.underConstruction());
        assertTrue("a subarea without traits lists none", unsetPart.traits().isEmpty());
        assertEquals(0, unsetPart.locked());
        assertTrue(unsetPart.next().isEmpty());

        DistrictData.Subarea legacyPart = plan.subareas().get(2);
        assertTrue("an older server leaves the current form empty", legacyPart.currentStyle().isEmpty());
        assertTrue(legacyPart.currentStyleLabel().isEmpty());
        assertFalse(legacyPart.missingStructure());
        assertFalse("an older server leaves the subarea not under construction", legacyPart.underConstruction());
        assertTrue("an older server leaves the subarea traits empty", legacyPart.traits().isEmpty());
        assertEquals(0, legacyPart.locked());
        assertTrue(legacyPart.next().isEmpty());
    }

    @Test
    public void statesMenuReadsCurrentFormAndRoofGap() {
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", true);
        reply.addProperty("subarea", "subarea-1");
        reply.addProperty("area", 25);
        reply.addProperty("under_construction", true);
        reply.addProperty("state", "folkways_vanilla:farm.shed");
        reply.addProperty("kind_label", "folkways.subarea.state.farm.shed");
        reply.addProperty("current_style", "garden");
        reply.addProperty("current_style_label", "folkways.farm.style.garden");
        reply.addProperty("missing_structure", true);
        reply.addProperty("stale", true);
        reply.addProperty("replaces_structure", true);
        JsonArray traits = new JsonArray();
        JsonObject row = new JsonObject();
        row.addProperty("chain", "garden_small");
        row.addProperty("node", "small_garden");
        row.addProperty("tier", 1);
        row.addProperty("total", 3);
        traits.add(row);
        reply.add("traits", traits);
        reply.addProperty("locked", 1);
        reply.addProperty("next", "flower_edge");
        JsonObject scenery = new JsonObject();
        scenery.addProperty("own", 1.5D);
        scenery.addProperty("farm_bonus", 2.5D);
        reply.add("scenery", scenery);
        JsonArray states = new JsonArray();
        JsonObject shed = new JsonObject();
        shed.addProperty("id", "folkways_vanilla:farm.shed");
        shed.addProperty("label", "folkways.subarea.state.farm.shed");
        shed.addProperty("build", true);
        shed.addProperty("files", true);
        shed.addProperty("structure", "folkways_vanilla:shed_frame");
        shed.addProperty("current", true);
        states.add(shed);
        reply.add("states", states);

        DistrictStates.Menu menu = DistrictStates.menu(reply);
        assertTrue(menu.applied());
        assertEquals("subarea-1", menu.subarea());
        assertEquals(25, menu.area());
        assertTrue(menu.underConstruction());
        assertEquals(Optional.of("folkways_vanilla:farm.shed"), menu.state());
        assertEquals(Optional.of("garden"), menu.currentStyle());
        assertEquals(Optional.of("folkways.farm.style.garden"), menu.currentStyleLabel());
        assertTrue(menu.missingStructure());
        assertTrue("the stale configuration flag is read", menu.stale());
        assertTrue("the replaces-structure flag is read", menu.replacesStructure());
        assertEquals(1, menu.states().size());
        assertEquals("folkways_vanilla:farm.shed", menu.states().getFirst().id());
        assertTrue(menu.states().getFirst().build());
        assertTrue(menu.states().getFirst().files());
        assertEquals(1, menu.traits().size());
        assertEquals("small_garden", menu.traits().getFirst().node());
        assertEquals(1, menu.locked());
        assertEquals(Optional.of("flower_edge"), menu.next());
        assertEquals(Optional.of(new DistrictStates.Scenery(1.5D, 2.5D)), menu.scenery());

        JsonObject malformedScenery = new JsonObject();
        malformedScenery.addProperty("applied", true);
        malformedScenery.addProperty("subarea", "subarea-3");
        malformedScenery.addProperty("area", 9);
        JsonObject broken = new JsonObject();
        broken.addProperty("own", "not-a-number");
        broken.addProperty("farm_bonus", 1.0D);
        malformedScenery.add("scenery", broken);
        assertTrue("unreadable subarea scenery reads as absent",
            DistrictStates.menu(malformedScenery).scenery().isEmpty());

        JsonObject empty = new JsonObject();
        empty.addProperty("applied", true);
        empty.addProperty("subarea", "subarea-2");
        empty.addProperty("area", 9);
        empty.addProperty("state", "folkways_vanilla:farm.garden");
        DistrictStates.Menu bare = DistrictStates.menu(empty);
        assertTrue(bare.currentStyle().isEmpty());
        assertTrue(bare.currentStyleLabel().isEmpty());
        assertFalse(bare.missingStructure());
        assertFalse("an older server leaves the stale flag false", bare.stale());
        assertFalse("an older server leaves the replaces-structure flag false", bare.replacesStructure());
        assertTrue("an older server leaves traits empty", bare.traits().isEmpty());
        assertEquals(0, bare.locked());
        assertTrue(bare.next().isEmpty());
        assertTrue("an older server leaves subarea scenery absent", bare.scenery().isEmpty());

        JsonObject refused = new JsonObject();
        refused.addProperty("applied", false);
        refused.addProperty("reason", "not_rectangle");
        DistrictStates.Menu none = DistrictStates.menu(refused);
        assertFalse(none.applied());
        assertEquals("not_rectangle", none.reason());
        assertTrue(none.currentStyle().isEmpty());
        assertTrue(none.currentStyleLabel().isEmpty());
        assertFalse(none.missingStructure());
        assertFalse(none.stale());
        assertFalse(none.replacesStructure());
        assertTrue(none.traits().isEmpty());
        assertEquals(0, none.locked());
        assertTrue(none.next().isEmpty());
        assertTrue(none.scenery().isEmpty());
    }
}
