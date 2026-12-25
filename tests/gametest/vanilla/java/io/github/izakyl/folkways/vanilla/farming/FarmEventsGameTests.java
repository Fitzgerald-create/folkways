package io.github.izakyl.folkways.vanilla.farming;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.base.persist.upgrade.DataVersion;
import io.github.izakyl.folkways.core.base.persist.upgrade.Surface;
import io.github.izakyl.folkways.core.base.persist.upgrade.Upgrades;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.output.FacilityProductionDays;
import io.github.izakyl.folkways.vanilla.upgrade.V40_FarmEvents;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The farm events: configuration grading and validation, the separate persisted event state, each event's trigger
 * and reward, the event hint lines staying outside the trait row cap and trait chains, the effect consumers reading
 * the published bonuses, and the version-40 migration.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmEventsGameTests {

    private static final String FARMING = "folkways_vanilla:farming";
    private static final List<String> MECHANISMS = List.of("M01", "M03", "M16", "M21");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmEventsGameTests.class);
    }

    private static final class Rewards implements FarmEvents.Rewards {
        int produce;
        int bonemeal;

        @Override
        public void produce(int count) {
            produce += count;
        }

        @Override
        public void bonemeal(int count) {
            bonemeal += count;
        }
    }

    private static final class FactBuilder {
        int grade;
        BuildingEvaluation area;
        final Map<String, BuildingEvaluation> subareas = new LinkedHashMap<>();
        final Map<String, FarmTraitMetrics.SubareaScan> scans = new LinkedHashMap<>();
        final List<Parcel> parcels = new ArrayList<>();
        BuildingMetrics self = BuildingMetrics.builder().metric("crop_cells", 0, 1).build();
        int apiary;
        int livestock;
        int pasture;
        int other;
        int producing;
        int busy;
        int lamps;
        int fences;
        int lit;
        boolean road;
        boolean produced;
        double baseScenery;
        long today;
        long time;

        FarmEvents.Facts build() {
            return new FarmEvents.Facts(grade, area, subareas, scans, parcels, self, apiary, livestock, pasture,
                other, producing, road, busy, produced, baseScenery, lamps, fences, lit, today, time, 0L);
        }
    }

    private static void reset(GameTestHelper helper) {
        Cleanup.on(helper, () -> {
            FarmEventConfig.reset();
            FarmEventEffects.clear();
            FacilityProductionDays.clear();
        });
        FarmEventConfig.reset();
        FarmEventEffects.clear();
        FacilityProductionDays.clear();
    }

    private static BuildingEvaluation area(int grade, boolean bees, boolean livestock, boolean hedge) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        BuildingMetrics.Builder self = BuildingMetrics.builder();
        self.metric("crop_cells", 0, 1);
        if (bees) {
            self.metric("bee_hives", 2, 1);
            self.metric("flower_cells", 1, 1);
        }
        if (livestock) {
            self.metric("compost_bins", 2, 1);
            self.metric("hay_storage", 1, 1);
        }
        if (hedge) {
            self.metric("border_deco_kinds", 2, 1);
            self.metric("border_deco_run", 2, 1);
        }
        BuildingMetrics linked = BuildingMetrics.builder()
            .metric("nearby_livestock", livestock ? 1 : 0, 1)
            .metric("apiary_neighbors", 0, 1)
            .build();
        BuildingInput input = BuildingInput.builder(grade).self(self.build()).linked(linked)
            .mechanisms(MECHANISMS).build();
        return BuildingEvaluator.evaluate(profile, input);
    }

    private static BuildingEvaluation greenhouseSubarea(int grade) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        BuildingMetrics metrics = BuildingMetrics.builder()
            .metric("canopy_ratio", 0.85, 9)
            .metric("crop_cells", 20, 20)
            .metric("heat_sources", 1, 1)
            .metric("light_level", 8, 9)
            .metric("water_sources", 1, 1)
            .metric("path_cells", 2, 9)
            .build();
        return BuildingEvaluator.evaluateSubarea(profile, BuildingInput.builder(grade).self(metrics)
            .mechanisms(MECHANISMS).build());
    }

    private static BuildingEvaluation fieldSubarea(int grade) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        BuildingMetrics metrics = BuildingMetrics.builder()
            .metric("crop_cells", 200, 200)
            .metric("canopy_ratio", 0.1, 9)
            .metric("contiguous_cells", 200, 9)
            .metric("crop_coverage", 1.0, 9)
            .metric("path_cells", 6, 9)
            .build();
        return BuildingEvaluator.evaluateSubarea(profile, BuildingInput.builder(grade).self(metrics)
            .mechanisms(MECHANISMS).build());
    }

    private static Parcel parcel(String id, ResourceLocation kind, int x) {
        Parcel base = new Parcel(id, ParcelRoles.CROP_PLOT, Set.of(new BlockPos(x, 64, 0)),
            ParcelSettings.empty(), Optional.empty());
        return base.withKind(Optional.of(kind));
    }

    private static FarmTraitMetrics.SubareaScan scan(Parcel parcel, boolean warm, int covered, int workstation,
            int container, int sign, double contiguous) {
        Map<String, BuildingMetrics.Sample> values = new LinkedHashMap<>();
        values.put("subarea_cells", new BuildingMetrics.Sample(parcel.cells().size(), 1));
        values.put("contiguous_cells", new BuildingMetrics.Sample(contiguous, 9));
        values.put("crop_cells", new BuildingMetrics.Sample(20, 20));
        return new FarmTraitMetrics.SubareaScan(parcel, warm, covered, workstation, container, sign, values);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void configUnlocksByGradeAndRejectsUnknownKeys(GameTestHelper helper) {
        reset(helper);
        FarmEventConfig.Settings defaults = FarmEventConfig.defaults();
        helper.assertTrue(defaults.unlocked(0, "C-01") && defaults.unlocked(0, "C-09")
            && defaults.unlocked(0, "C-17"), "grade zero unlocks harvest, milestone and watch");
        helper.assertFalse(defaults.unlocked(0, "C-14"), "grade zero keeps the apiary day locked");
        helper.assertTrue(defaults.unlocked(1, "C-14") && defaults.unlocked(1, "C-15")
            && defaults.unlocked(1, "C-16") && defaults.unlocked(1, "C-18") && defaults.unlocked(1, "C-19")
            && defaults.unlocked(1, "C-20") && defaults.unlocked(1, "C-22"), "grade one unlocks its seven events");
        helper.assertFalse(defaults.unlocked(1, "C-13"), "grade one keeps the shed ceremony locked");
        helper.assertTrue(defaults.unlocked(2, "C-13") && defaults.unlocked(2, "C-21")
            && defaults.unlocked(2, "C-01"), "grade two adds its two events and keeps the lower ones");
        helper.assertValueEqual(defaults.minGrade("C-13"), 2, "the shed ceremony needs grade two");
        helper.assertValueEqual(defaults.minGrade("C-09"), 0, "the anniversary needs no grade");
        helper.assertTrue(Math.abs(defaults.params("C-01").number("harvest_share", -1.0D) - 0.8D) < 1.0E-9D,
            "the harvest share default is eighty percent");
        helper.assertValueEqual(defaults.params("C-18").integer("min_contiguous", 0), 192,
            "the field inspection needs 192 contiguous cells");
        helper.assertValueEqual(defaults.params("C-20").integer("light_min", 0), 8,
            "the lamp night uses light level eight");

        FarmEventConfig.Settings parsed = FarmEventConfig.parse("test", FarmEventConfig.defaultJson());
        helper.assertTrue(parsed.unlocked(2, "C-21") && !parsed.unlocked(1, "C-21"),
            "the default JSON round-trips the cumulative unlocks");
        helper.assertTrue(Math.abs(parsed.params("C-16").number("scenery", -1.0D) - 2.0D) < 1.0E-9D,
            "the fair keeps its two scenery default");

        JsonObject custom = FarmEventConfig.defaultJson();
        custom.getAsJsonObject("unlocks").add("0", JsonParser.parseString("[\"C-01\", \"C-13\"]"));
        FarmEventConfig.Settings changed = FarmEventConfig.parse("custom", custom);
        helper.assertTrue(changed.unlocked(0, "C-13"), "a data pack can move an event to a lower grade");
        boolean refused = false;
        try {
            JsonParser.parseString("{\"events\":{\"C-01\":{\"bogus\":1}}}");
            JsonObject bad = JsonParser.parseString("{\"events\":{\"C-01\":{\"bogus\":1}}}")
                .getAsJsonObject();
            FarmEventConfig.parse("bad", bad);
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        helper.assertTrue(refused, "an unknown event key is rejected");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void eventStateRoundTripsAndAlignsZones(GameTestHelper helper) {
        reset(helper);
        UUID zoneId = new UUID(0L, 0xE401L);
        FarmEventState state = new FarmEventState();
        FarmEventState.Zone zone = state.zone(zoneId);
        zone.firstHarvestDay = 3L;
        zone.done.add("C-09");
        zone.trigger("C-14", 5L);
        zone.harvestedCells = 7;
        zone.dayCropCells = 10;
        zone.moodToday = 2.5D;
        zone.sceneryToday = 0.5D;
        zone.permanentScenery = 1.0D;
        zone.permanentOutput = 0.01D;
        zone.premiumToday = 0.01D;
        zone.workToday = 0.05D;
        zone.nextDay = 9L;
        zone.nextOutput = 0.02D;
        zone.nextWork = 0.05D;
        zone.nextBonemeal = 4;
        zone.pendingC21Day = 12L;
        zone.touch();
        helper.assertTrue(state.changed(), "a touched zone marks the state changed");

        CompoundTag saved = state.save();
        FarmEventState loaded = FarmEventState.load(saved);
        helper.assertFalse(loaded.changed(), "a loaded state starts clean");
        FarmEventState.Zone copy = loaded.get(zoneId);
        helper.assertTrue(copy != null, "the zone survives the round trip");
        helper.assertValueEqual(copy.firstHarvestDay, 3L, "the first harvest day is kept");
        helper.assertTrue(copy.done.contains("C-09"), "the one-time events are kept");
        helper.assertValueEqual(copy.lastTriggerDay.get("C-14"), 5L, "the last trigger day is kept");
        helper.assertValueEqual(copy.harvestedCells, 7, "the day harvest count is kept");
        helper.assertValueEqual(copy.dayCropCells, 10, "the day crop denominator is kept");
        helper.assertTrue(Math.abs(copy.moodToday - 2.5D) < 1.0E-9D, "the mood bonus is kept");
        helper.assertTrue(Math.abs(copy.permanentOutput - 0.01D) < 1.0E-9D, "the permanent output is kept");
        helper.assertValueEqual(copy.nextDay, 9L, "the queued next day is kept");
        helper.assertValueEqual(copy.nextBonemeal, 4, "the queued bone meal is kept");
        helper.assertValueEqual(copy.pendingC21Day, 12L, "the pending celebration day is kept");

        loaded.retain(Set.of(new UUID(0L, 0xE402L)));
        helper.assertTrue(loaded.get(zoneId) == null, "a vanished zone drops its event record");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void dailyPeriodicEventsTriggerAndReward(GameTestHelper helper) {
        reset(helper);
        FarmEventConfig.Settings config = FarmEventConfig.current();

        // C-14: apiary day adds one premium point during the day.
        BuildingEvaluation bees = area(1, true, false, false);
        helper.assertTrue(FarmEvents.active(bees, "bee_pollination"), "the apiary craft fixture is active");
        UUID zone14 = new UUID(0L, 0xE410L);
        FarmEventState state = new FarmEventState();
        FarmEventState.Zone z14 = state.zone(zone14);
        FactBuilder f = new FactBuilder();
        f.grade = 1;
        f.area = bees;
        f.apiary = 1;
        f.today = 5L;
        f.time = 100L;
        FarmEvents.settle(z14, config, f.build(), new Rewards());
        helper.assertTrue(Math.abs(z14.premiumToday - 0.01D) < 1.0E-9D, "C-14 grants one premium point");
        helper.assertTrue(z14.triggeredToday("C-14", 5L), "C-14 fires once that day");
        helper.assertTrue(Math.abs(FarmEvents.active(z14).premium() - 0.01D) < 1.0E-9D,
            "the published premium bonus reads the event");

        // C-15: every third day, when both sides produced, next day work and bone meal.
        BuildingEvaluation livestock = area(1, false, true, false);
        helper.assertTrue(FarmEvents.active(livestock, "crop_livestock"), "the crop-livestock craft is active");
        UUID zone15 = new UUID(0L, 0xE415L);
        FarmEventState.Zone z15 = state.zone(zone15);
        Rewards rewards15 = new Rewards();
        FactBuilder g = new FactBuilder();
        g.grade = 1;
        g.area = livestock;
        g.livestock = 1;
        g.other = 1;
        g.producing = 1;
        g.produced = true;
        g.today = 3L;
        g.time = 11000L;
        FarmEvents.settle(z15, config, g.build(), rewards15);
        helper.assertValueEqual(z15.nextDay, 4L, "C-15 queues the next day");
        helper.assertTrue(Math.abs(z15.nextWork - 0.05D) < 1.0E-9D, "C-15 queues a five percent reduction");
        helper.assertValueEqual(z15.nextBonemeal, 4, "C-15 queues four bone meal");
        g.today = 4L;
        g.time = 100L;
        FarmEvents.settle(z15, config, g.build(), rewards15);
        helper.assertTrue(Math.abs(z15.workToday - 0.05D) < 1.0E-9D, "the queued work reduction applies");
        helper.assertValueEqual(rewards15.bonemeal, 4, "the queued bone meal is granted once");

        // C-16: every fourteenth day a fair adds temporary scenery and mood.
        UUID zone16 = new UUID(0L, 0xE416L);
        FarmEventState.Zone z16 = state.zone(zone16);
        Parcel homestead = parcel("h1", FarmEvents.HOMESTEAD_KIND, 1);
        FarmTraitMetrics.SubareaScan hscan = scan(homestead, false, 1, 1, 1, 1, 0.0D);
        FactBuilder h = new FactBuilder();
        h.grade = 1;
        h.area = area(1, false, false, true);
        h.parcels.add(homestead);
        h.scans.put(homestead.id(), hscan);
        h.self = BuildingMetrics.builder().metric("crop_cells", 96, 1).build();
        h.today = 14L;
        h.time = 6000L;
        FarmEvents.settle(z16, config, h.build(), new Rewards());
        helper.assertTrue(Math.abs(z16.sceneryToday - 2.0D) < 1.0E-9D, "C-16 adds two temporary scenery");
        helper.assertTrue(Math.abs(z16.moodToday - 4.0D) < 1.0E-9D, "C-16 adds four mood");

        // C-17: neighbourly watch needs three scenery, an adjacent road and evening.
        UUID zone17 = new UUID(0L, 0xE417L);
        FarmEventState.Zone z17 = state.zone(zone17);
        FactBuilder r = new FactBuilder();
        r.grade = 0;
        r.road = true;
        r.baseScenery = 3.0D;
        r.today = 5L;
        r.time = 11000L;
        FarmEvents.settle(z17, config, r.build(), new Rewards());
        helper.assertTrue(Math.abs(z17.sceneryToday - 1.0D) < 1.0E-9D, "C-17 adds one temporary scenery");
        helper.assertTrue(Math.abs(z17.moodToday - 2.0D) < 1.0E-9D, "C-17 adds two mood");

        // C-20: lamp night queues next-day output and adds one mood.
        UUID zone20 = new UUID(0L, 0xE420L);
        FarmEventState.Zone z20 = state.zone(zone20);
        FactBuilder l = new FactBuilder();
        l.grade = 1;
        l.lamps = 4;
        l.fences = 1;
        l.lit = 4;
        l.today = 5L;
        l.time = 13000L;
        FarmEvents.settle(z20, config, l.build(), new Rewards());
        helper.assertValueEqual(z20.nextDay, 6L, "C-20 queues the next day");
        helper.assertTrue(Math.abs(z20.nextOutput - 0.02D) < 1.0E-9D, "C-20 queues two percent output");
        helper.assertTrue(Math.abs(z20.moodToday - 1.0D) < 1.0E-9D, "C-20 adds one mood tonight");
        l.today = 6L;
        l.time = 100L;
        FarmEvents.settle(z20, config, l.build(), new Rewards());
        helper.assertTrue(Math.abs(z20.outputToday - 0.02D) < 1.0E-9D, "the queued output applies next day");

        // C-22: greenhouse open day every seventh day needs two sheds, one warm and two scenery.
        UUID zone22 = new UUID(0L, 0xE422L);
        FarmEventState.Zone z22 = state.zone(zone22);
        Parcel shedA = parcel("s1", FarmShed.KIND, 10);
        Parcel shedB = parcel("s2", FarmShed.KIND, 20);
        FactBuilder s = new FactBuilder();
        s.grade = 1;
        s.area = area(1, false, false, false);
        s.parcels.add(shedA);
        s.parcels.add(shedB);
        s.scans.put(shedA.id(), scan(shedA, true, 0, 0, 0, 0, 0.0D));
        s.scans.put(shedB.id(), scan(shedB, false, 0, 0, 0, 0, 0.0D));
        s.baseScenery = 2.0D;
        s.today = 7L;
        s.time = 6000L;
        FarmEvents.settle(z22, config, s.build(), new Rewards());
        helper.assertTrue(Math.abs(z22.sceneryToday - 1.0D) < 1.0E-9D, "C-22 adds one temporary scenery");
        helper.assertTrue(Math.abs(z22.moodToday - 2.0D) < 1.0E-9D, "C-22 adds two mood");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void oneTimeAndMilestoneEventsEarnOnce(GameTestHelper helper) {
        reset(helper);
        FarmEventConfig.Settings config = FarmEventConfig.current();
        FarmEventState state = new FarmEventState();

        // C-09: thirty days after the first harvest.
        UUID zone09 = new UUID(0L, 0xE409L);
        FarmEventState.Zone z09 = state.zone(zone09);
        z09.firstHarvestDay = 0L;
        FactBuilder a = new FactBuilder();
        a.grade = 0;
        a.today = 29L;
        a.time = 100L;
        FarmEvents.settle(z09, config, a.build(), new Rewards());
        helper.assertFalse(z09.done.contains("C-09"), "C-09 waits for the thirtieth day");
        a.today = 30L;
        FarmEvents.settle(z09, config, a.build(), new Rewards());
        helper.assertTrue(z09.done.contains("C-09"), "C-09 fires on day thirty");
        helper.assertTrue(Math.abs(z09.permanentScenery - 1.0D) < 1.0E-9D, "C-09 adds one permanent scenery");
        helper.assertTrue(Math.abs(z09.permanentOutput - 0.01D) < 1.0E-9D, "C-09 adds one percent output");
        helper.assertTrue(Math.abs(FarmEvents.active(z09).scenery() - 1.0D) < 1.0E-9D,
            "the published permanent scenery reads the milestone");

        // C-13: grade two four-season shed sends twelve produce and three mood once.
        UUID zone13 = new UUID(0L, 0xE413L);
        FarmEventState.Zone z13 = state.zone(zone13);
        Parcel shed = parcel("shed", FarmShed.KIND, 30);
        BuildingEvaluation fourSeason = greenhouseSubarea(2);
        helper.assertTrue(FarmEvents.active(fourSeason, "four_season"), "the four-season fixture is active");
        FactBuilder b = new FactBuilder();
        b.grade = 2;
        b.area = area(2, false, false, false);
        b.parcels.add(shed);
        b.subareas.put(shed.id(), fourSeason);
        b.scans.put(shed.id(), scan(shed, true, 0, 0, 0, 0, 0.0D));
        b.today = 5L;
        b.time = 100L;
        Rewards rewards13 = new Rewards();
        FarmEvents.settle(z13, config, b.build(), rewards13);
        helper.assertTrue(z13.done.contains("C-13"), "C-13 fires when the four-season shed stands");
        helper.assertValueEqual(rewards13.produce, 12, "C-13 grants twelve produce");
        helper.assertTrue(Math.abs(z13.moodToday - 3.0D) < 1.0E-9D, "C-13 adds three mood");
        FarmEvents.settle(z13, config, b.build(), rewards13);
        helper.assertValueEqual(rewards13.produce, 12, "C-13 never grants twice");

        // C-18: a contiguous field of 192 cells is inspected on the next harvest.
        UUID zone18 = new UUID(0L, 0xE418L);
        FarmEventState.Zone z18 = state.zone(zone18);
        Parcel field = parcel("field", ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.field"), 40);
        BuildingEvaluation contiguous = fieldSubarea(1);
        helper.assertTrue(FarmEvents.active(contiguous, "contiguous"), "the contiguous field fixture is active");
        FactBuilder c = new FactBuilder();
        c.grade = 1;
        c.area = area(1, false, false, false);
        c.parcels.add(field);
        c.subareas.put(field.id(), contiguous);
        c.scans.put(field.id(), scan(field, false, 0, 0, 0, 0, 200.0D));
        c.today = 6L;
        c.time = 100L;
        Rewards rewards18 = new Rewards();
        FarmEvents.harvested(z18, config, c.build(), 4, rewards18);
        helper.assertTrue(z18.done.contains("C-18"), "C-18 fires on the harvest after the field qualifies");
        helper.assertValueEqual(rewards18.produce, 16, "C-18 grants sixteen produce");
        helper.assertTrue(Math.abs(z18.moodToday - 2.0D) < 1.0E-9D, "C-18 adds two mood");
        helper.assertValueEqual(z18.firstHarvestDay, 6L, "the first harvest day is recorded");
        FarmEvents.harvested(z18, config, c.build(), 4, rewards18);
        helper.assertValueEqual(rewards18.produce, 16, "C-18 never grants twice");

        // C-21: grade two with three entries and a neighbour facility celebrates at noon the next day.
        UUID zone21 = new UUID(0L, 0xE421L);
        FarmEventState.Zone z21 = state.zone(zone21);
        BuildingEvaluation three = area(2, true, true, true);
        helper.assertTrue(FarmEvents.active(three, "flower_hedge"), "the hedge fixture is active");
        FactBuilder d = new FactBuilder();
        d.grade = 2;
        d.area = three;
        d.other = 1;
        d.today = 10L;
        d.time = 5000L;
        Rewards rewards21 = new Rewards();
        FarmEvents.settle(z21, config, d.build(), rewards21);
        helper.assertValueEqual(z21.pendingC21Day, 11L, "C-21 queues the next day");
        helper.assertFalse(z21.done.contains("C-21"), "C-21 waits for the queued noon");
        d.today = 11L;
        d.time = 6000L;
        FarmEvents.settle(z21, config, d.build(), rewards21);
        helper.assertTrue(z21.done.contains("C-21"), "C-21 fires at noon on its queued day");
        helper.assertValueEqual(rewards21.produce, 8, "C-21 grants eight produce");
        helper.assertValueEqual(rewards21.bonemeal, 4, "C-21 grants four bone meal");
        helper.assertTrue(Math.abs(z21.sceneryToday - 2.0D) < 1.0E-9D, "C-21 adds two temporary scenery");
        helper.assertValueEqual(z21.nextDay, 12L, "C-21 queues next day work");
        d.today = 12L;
        d.time = 100L;
        FarmEvents.settle(z21, config, d.build(), rewards21);
        helper.assertTrue(Math.abs(z21.workToday - 0.05D) < 1.0E-9D, "C-21 next-day work reduction applies");
        helper.assertValueEqual(rewards21.produce, 8, "C-21 never grants twice");

        // C-01: a full-day harvest on a farm with an active homestead celebrates once.
        UUID zone01 = new UUID(0L, 0xE401L);
        FarmEventState.Zone z01 = state.zone(zone01);
        Parcel home = parcel("home", FarmEvents.HOMESTEAD_KIND, 50);
        FactBuilder e = new FactBuilder();
        e.grade = 0;
        e.area = area(0, false, false, false);
        e.parcels.add(home);
        e.scans.put(home.id(), scan(home, false, 1, 1, 1, 1, 0.0D));
        e.self = BuildingMetrics.builder().metric("crop_cells", 0, 1).build();
        e.today = 8L;
        e.time = 200L;
        FarmEvents.harvested(z01, config, e.build(), 8, new Rewards());
        helper.assertTrue(z01.triggeredToday("C-01", 8L), "C-01 fires when the day harvest reaches eighty percent");
        helper.assertTrue(Math.abs(z01.moodToday - 4.0D) < 1.0E-9D, "C-01 adds four mood");
        helper.assertTrue(Math.abs(z01.sceneryToday - 0.5D) < 1.0E-9D, "C-01 adds half a scenery point");
        FarmEvents.harvested(z01, config, e.build(), 8, new Rewards());
        helper.assertTrue(Math.abs(z01.moodToday - 4.0D) < 1.0E-9D, "C-01 fires at most once a day");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void borrowedHandsDayFiresOnBusySubareas(GameTestHelper helper) {
        reset(helper);
        FarmEventConfig.Settings config = FarmEventConfig.current();
        FarmEventState state = new FarmEventState();
        UUID zone = new UUID(0L, 0xE419L);
        FarmEventState.Zone z = state.zone(zone);
        Parcel home = parcel("home", FarmEvents.HOMESTEAD_KIND, 1);
        Parcel second = parcel("second", FarmEvents.HOMESTEAD_KIND, 2);
        FactBuilder f = new FactBuilder();
        f.grade = 1;
        f.area = area(1, false, false, false);
        f.parcels.add(home);
        f.parcels.add(second);
        f.scans.put(home.id(), scan(home, false, 1, 1, 1, 1, 0.0D));
        f.scans.put(second.id(), scan(second, false, 1, 0, 0, 0, 0.0D));
        f.busy = 2;
        f.other = 1;
        f.today = 5L;
        f.time = 6000L;
        FarmEvents.settle(z, config, f.build(), new Rewards());
        helper.assertTrue(Math.abs(z.workToday - 0.05D) < 1.0E-9D,
            "C-19 applies the pure numeric five percent work reduction");
        f.today = 6L;
        f.time = 100L;
        FarmEvents.settle(z, config, f.build(), new Rewards());
        helper.assertTrue(Math.abs(z.workToday) < 1.0E-9D, "the day bonus clears on the next day");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void eventEffectsFeedTheExistingConsumersAndKeepTraitFramework(GameTestHelper helper) {
        reset(helper);
        UUID facility = new UUID(0L, 0xE4F1L);
        FarmEventEffects.publish(facility, new FarmEventEffects.Active(4.0D, 0.5D, 0.02D, 0.01D, 0.05D));
        helper.assertTrue(Math.abs(FarmEventEffects.mood(facility) - 4.0D) < 1.0E-9D,
            "the published mood bonus is readable");
        WorkContext work = new WorkContext(facility, FarmingContent.PLOT, Optional.empty(),
            Optional.of(FarmingContent.HARVESTING), new OutputCycle(1));
        helper.assertValueEqual(FarmTraitEffects.workTicks(work, 20), 19,
            "twenty ticks at five percent reduction round up to nineteen");
        double premium = FarmTraitEffects.premiumChanceBonus(work.premiumChanceContext());
        helper.assertTrue(Math.abs(premium - 0.01D) < 1.0E-9D, "the premium bonus reaches the quality roll");
        double factor = 1.0D;
        for (OutputModifier modifier : FarmTraitEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, work, 0)) {
            if (modifier.target() == OutputModifier.Target.COUNT) {
                factor *= modifier.value();
            }
        }
        helper.assertTrue(Math.abs(factor - 1.02D) < 1.0E-9D, "the output bonus reaches settlement");

        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        helper.assertValueEqual(profile.chains().size(), 14, "the event layer adds no trait chain");
        helper.assertValueEqual(profile.nodes().size(), 36, "the event layer adds no trait node");
        int grade = 2;
        List<io.github.izakyl.folkways.core.card.api.notice.Line> rows = FarmEventLines.lines(grade,
            FarmEventConfig.current(), null, 5L);
        helper.assertValueEqual(rows.size(), 12, "every unlocked event shows one hint line at grade two");
        for (var line : rows) {
            String key = FacilityPanel.key(((io.github.izakyl.folkways.core.card.api.notice.Line.Text) line)
                .component()).orElse("");
            helper.assertTrue(key.startsWith("folkways.farm.card.event_"),
                "event hints use the event keys, never trait rows: " + key);
            helper.assertTrue(FacilityPanel.cardKey("folkways.farm", key),
                "the panel keeps the event hint key: " + key);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void v40AddsAnEmptyEventStoreOnce(GameTestHelper helper) {
        reset(helper);
        helper.assertValueEqual(DataVersion.CURRENT, 40, "farm events raise the data version to forty");
        CompoundTag farm1 = new CompoundTag();
        farm1.putInt("made_marker", 42);
        CompoundTag keeps1 = new CompoundTag();
        keeps1.put(FARMING, farm1);
        CompoundTag farm2 = new CompoundTag();
        CompoundTag existing = new CompoundTag();
        existing.putInt("format", 1);
        existing.putInt("marker", 9);
        farm2.put("events", existing);
        CompoundTag keeps2 = new CompoundTag();
        keeps2.put(FARMING, farm2);
        CompoundTag keeps3 = new CompoundTag();
        keeps3.put("folkways_vanilla:other", new CompoundTag());
        ListTag colonies = new ListTag();
        for (CompoundTag keeps : List.of(keeps1, keeps2, keeps3)) {
            CompoundTag colony = new CompoundTag();
            colony.put("keeps", keeps);
            colonies.add(colony);
        }
        CompoundTag raw = new CompoundTag();
        raw.put("colonies", colonies);

        new V40_FarmEvents().apply(raw);
        CompoundTag events = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0).getCompound("keeps")
            .getCompound(FARMING).getCompound("events");
        helper.assertValueEqual(events.getInt("format"), 1, "an existing farm gains an empty event store");
        helper.assertTrue(events.getList("zones", Tag.TAG_COMPOUND).isEmpty(), "no zones are invented");
        helper.assertValueEqual(raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0).getCompound("keeps")
            .getCompound(FARMING).getInt("made_marker"), 42, "existing farming state is preserved");
        CompoundTag secondEvents = raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(1)
            .getCompound("keeps").getCompound(FARMING).getCompound("events");
        helper.assertValueEqual(secondEvents.getInt("marker"), 9, "a farm with existing events keeps them");
        helper.assertFalse(raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(2).getCompound("keeps")
            .contains(FARMING), "colonies without farming gain nothing");
        FarmEventState loaded = FarmEventState.load(events);
        helper.assertFalse(loaded.changed() && loaded.get(new UUID(0L, 1L)) != null,
            "the migrated empty store loads cleanly");
        CompoundTag copy = events.copy();
        new V40_FarmEvents().apply(raw);
        helper.assertTrue(copy.equals(raw.getList("colonies", Tag.TAG_COMPOUND).getCompound(0)
            .getCompound("keeps").getCompound(FARMING).getCompound("events")),
            "running the step again changes nothing");
        helper.succeed();
    }
}
