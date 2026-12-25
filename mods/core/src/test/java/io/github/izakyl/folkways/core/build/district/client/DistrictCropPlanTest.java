package io.github.izakyl.folkways.core.build.district.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.Test;

/**
 * The client reads a parcel's crop plan (kind, ordered crops, rotation group, trigger, per-step periods, cycle,
 * progress, offset and the crop growing now) from the district plan, a subarea entry and the subarea states menu,
 * leaving older servers' absent fields empty or spread into one period per step.
 */
public final class DistrictCropPlanTest {

    private static JsonObject rotationPlan(String parcel, int cycle, int progress, int offset, String growing) {
        JsonObject plan = new JsonObject();
        plan.addProperty("parcel", parcel);
        plan.addProperty("kind", "ROTATION");
        JsonArray crops = new JsonArray();
        crops.add("minecraft:wheat");
        crops.add("minecraft:carrots");
        plan.add("crops", crops);
        plan.addProperty("group", 3);
        plan.addProperty("trigger", "DAYS");
        JsonArray periods = new JsonArray();
        periods.add(4);
        periods.add(6);
        plan.add("periods", periods);
        plan.addProperty("cycle", cycle);
        plan.addProperty("progress", progress);
        plan.addProperty("offset", offset);
        if (growing != null) {
            plan.addProperty("growing", growing);
        }
        plan.addProperty("resting", false);
        return plan;
    }

    @Test
    public void planReadsCropPlansOfTheDistrictAndItsSubareas() {
        JsonObject view = new JsonObject();
        view.addProperty("kind", "folkways_vanilla:farm");
        view.add("crop_plan", rotationPlan("default", 2, 3, 0, "minecraft:wheat"));
        JsonArray parts = new JsonArray();
        JsonObject mixed = new JsonObject();
        mixed.addProperty("id", "subarea-1");
        mixed.addProperty("explicit", true);
        mixed.addProperty("role", "folkways_core:crop_plot");
        mixed.addProperty("area", 8);
        JsonArray cells = new JsonArray();
        cells.add(2);
        cells.add(2);
        mixed.add("cells", cells);
        JsonObject mixPlan = new JsonObject();
        mixPlan.addProperty("parcel", "subarea-1");
        mixPlan.addProperty("kind", "MIX_STRIPES");
        JsonArray mixCrops = new JsonArray();
        mixCrops.add("minecraft:wheat");
        mixCrops.add("minecraft:carrots");
        mixPlan.add("crops", mixCrops);
        mixPlan.addProperty("group", 0);
        mixPlan.addProperty("trigger", "HARVEST");
        mixPlan.add("periods", new JsonArray());
        mixPlan.addProperty("cycle", 0);
        mixPlan.addProperty("progress", 0);
        mixPlan.addProperty("offset", 0);
        mixPlan.addProperty("resting", false);
        mixed.add("crop_plan", mixPlan);
        parts.add(mixed);
        JsonObject bare = new JsonObject();
        bare.addProperty("id", "subarea-2");
        bare.addProperty("explicit", true);
        bare.addProperty("role", "folkways_core:fallow");
        bare.addProperty("area", 4);
        parts.add(bare);
        view.add("subareas", parts);

        DistrictData.Plan plan = DistrictData.plan(view, Optional.empty()).orElseThrow();
        DistrictData.CropPlan whole = plan.cropPlan().orElseThrow();
        assertTrue("the district-level plan is read", whole.rotation());
        assertEquals("default", whole.parcel());
        assertEquals("DAYS", whole.trigger());
        assertEquals(3, whole.group());
        assertEquals(List.of(4, 6), whole.periods());
        assertEquals(6, whole.stepPeriod(1));
        assertEquals(Optional.of("minecraft:wheat"), whole.growing());
        assertEquals(List.of("minecraft:wheat", "minecraft:carrots"), whole.crops());

        DistrictData.CropPlan mixedPlan = plan.subareas().getFirst().cropPlan().orElseThrow();
        assertEquals("subarea-1", mixedPlan.parcel());
        assertEquals("MIX_STRIPES", mixedPlan.kind());
        assertFalse("a mix is not a rotation", mixedPlan.rotation());
        assertEquals(List.of("minecraft:wheat", "minecraft:carrots"), mixedPlan.crops());
        assertTrue("an older server leaves a subarea's plan empty",
            plan.subareas().get(1).cropPlan().isEmpty());

        // An older server sends one period; the client spreads it over every step.
        JsonObject legacy = rotationPlan("legacy", 0, 0, 0, "minecraft:wheat");
        legacy.remove("periods");
        legacy.addProperty("period", 5);
        DistrictData.CropPlan legacyPlan = DistrictData.cropPlan(legacy).orElseThrow();
        assertEquals(List.of(5, 5), legacyPlan.periods());
        assertEquals(5, legacyPlan.stepPeriod(0));

        JsonObject maturity = new JsonObject();
        maturity.addProperty("minecraft:wheat", 11);
        maturity.addProperty("minecraft:carrots", 5);
        assertEquals(Map.of("minecraft:wheat", 11, "minecraft:carrots", 5),
            DistrictData.maturityDays(maturity));
        assertTrue(DistrictData.maturityDays(null).isEmpty());
    }

    @Test
    public void statesMenuReadsCropPlanAndCropCatalogue() {
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", true);
        reply.addProperty("subarea", "subarea-1");
        reply.addProperty("area", 8);
        JsonObject fallow = new JsonObject();
        fallow.addProperty("parcel", "subarea-1");
        fallow.addProperty("kind", "FALLOW");
        fallow.add("crops", new JsonArray());
        fallow.addProperty("group", 0);
        fallow.addProperty("trigger", "HARVEST");
        fallow.add("periods", new JsonArray());
        fallow.addProperty("cycle", 0);
        fallow.addProperty("progress", 0);
        fallow.addProperty("offset", 0);
        fallow.addProperty("resting", true);
        reply.add("crop_plan", fallow);
        JsonArray crops = new JsonArray();
        crops.add("minecraft:wheat");
        crops.add("minecraft:carrots");
        reply.add("crops", crops);

        DistrictStates.Menu menu = DistrictStates.menu(reply);
        DistrictData.CropPlan plan = menu.cropPlan().orElseThrow();
        assertEquals("FALLOW", plan.kind());
        assertTrue(plan.resting());
        assertTrue(plan.growing().isEmpty());
        assertEquals(List.of("minecraft:wheat", "minecraft:carrots"),
            DistrictData.crops(reply.get("crops")));

        JsonObject bare = new JsonObject();
        bare.addProperty("applied", true);
        bare.addProperty("subarea", "subarea-2");
        bare.addProperty("area", 4);
        assertTrue("an older server leaves the menu's crop plan empty",
            DistrictStates.menu(bare).cropPlan().isEmpty());
        assertTrue(DistrictData.cropPlan(null).isEmpty());
    }

    @Test
    public void statesMenuReadsTheActiveShedQuota() {
        JsonObject reply = new JsonObject();
        reply.addProperty("applied", true);
        reply.addProperty("subarea", "shed");
        JsonObject shed = new JsonObject();
        shed.addProperty("active", true);
        shed.addProperty("used", 2);
        shed.addProperty("cap", 4);
        reply.add("shed", shed);
        DistrictStates.Menu active = DistrictStates.menu(reply);
        assertTrue("an active shed reports its quota", active.shed().isPresent());
        assertTrue(active.shed().get().active());
        assertEquals(2, active.shed().get().used());
        assertEquals(4, active.shed().get().cap());

        JsonObject inactive = new JsonObject();
        inactive.addProperty("applied", true);
        inactive.addProperty("subarea", "shed");
        JsonObject off = new JsonObject();
        off.addProperty("active", false);
        off.addProperty("used", 0);
        off.addProperty("cap", 4);
        inactive.add("shed", off);
        assertTrue("an inactive shed reports no quota", DistrictStates.menu(inactive).shed().isEmpty());

        JsonObject bare = new JsonObject();
        bare.addProperty("applied", true);
        bare.addProperty("subarea", "shed");
        assertTrue("an older server leaves the shed quota empty", DistrictStates.menu(bare).shed().isEmpty());
    }
}

