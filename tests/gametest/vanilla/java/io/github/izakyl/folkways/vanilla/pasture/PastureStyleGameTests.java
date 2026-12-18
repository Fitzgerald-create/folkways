package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class PastureStyleGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PastureStyleGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void pastureStyleThresholdsSplitAtHalfCoverAndFortyPercentGrass(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        try {
            Set<BlockPos> cells = rectangle(helper, 1, 1, 5, 2);
            prepareGrass(level, cells);
            UUID id = fixture.addZone(cells, PastureContent.PASTURE, pastureSettings("cow", false));
            ZoneView zone = fixture.zone(id);
            List<BlockPos> ordered = new ArrayList<>(cells);

            for (int i = 0; i < 5; i++) {
                level.setBlockAndUpdate(ordered.get(i).above(), Blocks.GLASS.defaultBlockState());
            }
            PastureStyles.Reading half = PastureStyles.read(level, zone, 0, PastureStyles.MECHANISMS);
            assertMetric(helper, half.metrics().self(), "sheltered_ratio", 0.5D,
                "five of ten covered cells are exactly half sheltered");
            assertMetric(helper, half.metrics().self(), "open_grass_ratio", 0.5D,
                "the five open grass cells are half the zone");
            helper.assertValueEqual(half.evaluation().style().status(), BuildingEvaluation.AxisStatus.MATCHED,
                "half shelter determines a style");
            helper.assertValueEqual(half.evaluation().style().matched().orElseThrow(), "stable",
                "half shelter matches the stable style");
            helper.assertValueEqual(half.evaluation().style().candidates().size(), 1,
                "only one style root matches at half cover");

            level.setBlockAndUpdate(ordered.get(4).above(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(ordered.get(8), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(ordered.get(9), Blocks.STONE.defaultBlockState());
            PastureStyles.Reading forty = PastureStyles.read(level, zone, 0, PastureStyles.MECHANISMS);
            assertMetric(helper, forty.metrics().self(), "sheltered_ratio", 0.4D,
                "four of ten covered cells are below half");
            assertMetric(helper, forty.metrics().self(), "open_grass_ratio", 0.4D,
                "four of ten open grass cells are exactly two fifths");
            helper.assertValueEqual(forty.evaluation().style().matched().orElseThrow(), "pasture",
                "below half shelter with two fifths open grass matches the pasture style");
            helper.assertValueEqual(forty.evaluation().style().candidates().size(), 1,
                "the style roots never match together");
            List<String> pastureKeys = new ArrayList<>();
            List<String> pastureTexts = new ArrayList<>();
            collectKeys(PastureCardLines.lines(forty.profile(), forty.evaluation(), forty.metrics().self(),
                forty.grade()), pastureKeys, pastureTexts);
            helper.assertTrue(pastureKeys.contains("folkways.pasture.card.style_active"),
                "the card names the active style: " + pastureKeys);
            helper.assertTrue(pastureKeys.contains("folkways.pasture.style.pasture"),
                "the pasture root name is shown: " + pastureKeys);
            helper.assertTrue(pastureKeys.contains("folkways.pasture.card.entry_grade"),
                "nodes below their grade show the grade requirement: " + pastureKeys);
            helper.assertTrue(pastureKeys.contains("folkways.pasture.card.entry_unsatisfied"),
                "unmet craft shows current values: " + pastureKeys);
            helper.assertTrue(pastureKeys.contains("folkways.pasture.metric.pen_species_kinds"),
                "metric labels are translated: " + pastureKeys);

            level.setBlockAndUpdate(ordered.get(7), Blocks.STONE.defaultBlockState());
            PastureStyles.Reading mixed = PastureStyles.read(level, zone, 0, PastureStyles.MECHANISMS);
            assertMetric(helper, mixed.metrics().self(), "sheltered_ratio", 0.4D,
                "mixed pasture is still below half sheltered");
            assertMetric(helper, mixed.metrics().self(), "open_grass_ratio", 0.3D,
                "mixed pasture has less than two fifths open grass");
            helper.assertValueEqual(mixed.evaluation().style().status(),
                BuildingEvaluation.AxisStatus.UNDETERMINED, "below both thresholds leaves the style undetermined");
            helper.assertTrue(mixed.evaluation().contributions().isEmpty(),
                "an undetermined style contributes no effects");
            List<String> mixedKeys = new ArrayList<>();
            collectKeys(PastureCardLines.lines(mixed.profile(), mixed.evaluation(), mixed.metrics().self(),
                mixed.grade()), mixedKeys, new ArrayList<>());
            helper.assertTrue(mixedKeys.contains("folkways.pasture.card.style_undetermined"),
                "the card reports the undetermined style: " + mixedKeys);

            Set<BlockPos> shelterZoneCells = rectangle(helper, 1, 5, 3, 3);
            prepareGrass(level, shelterZoneCells);
            UUID shelterId = fixture.addZone(shelterZoneCells, PastureContent.PASTURE,
                pastureSettings("cow", false));
            List<BlockPos> shelterOrdered = new ArrayList<>(shelterZoneCells);
            fixture.parcel(shelterId, "shelter", ParcelRoles.SHELTER,
                new LinkedHashSet<>(shelterOrdered.subList(0, 5)));
            ZoneView shelterZone = fixture.zone(shelterId);
            PastureStyles.Reading sheltered = PastureStyles.read(level, shelterZone, 0, PastureStyles.MECHANISMS);
            assertMetric(helper, sheltered.metrics().self(), "sheltered_cells", 5.0D,
                "five cells in a shelter parcel count as sheltered");
            assertMetric(helper, sheltered.metrics().self(), "sheltered_ratio", 5.0D / 9.0D,
                "five of nine shelter cells is over half");
            helper.assertValueEqual(sheltered.evaluation().style().matched().orElseThrow(), "stable",
                "a shelter parcel covering over half matches the stable style");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void hysteresisKeepsConfirmedStyleUntilStableSamples(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        PastureStyles styles = new PastureStyles();
        try {
            Set<BlockPos> cells = rectangle(helper, 1, 1, 5, 2);
            prepareGrass(level, cells);
            UUID id = fixture.addZone(cells, PastureContent.PASTURE, pastureSettings("cow", false));
            ZoneView zone = fixture.zone(id);
            List<BlockPos> ordered = new ArrayList<>(cells);

            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(id).style().matched().orElseThrow(), "pasture",
                "the first sample confirms the pasture style immediately");

            for (int i = 0; i < 5; i++) {
                level.setBlockAndUpdate(ordered.get(i).above(), Blocks.GLASS.defaultBlockState());
            }
            styles.markDirty(id);
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(id).style().matched().orElseThrow(), "pasture",
                "one stable sample keeps the confirmed pasture style");
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(id).style().matched().orElseThrow(), "stable",
                "a second consecutive stable sample switches the style");

            level.setBlockAndUpdate(ordered.get(4).above(), Blocks.AIR.defaultBlockState());
            styles.markDirty(id);
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(id).style().matched().orElseThrow(), "stable",
                "one pasture sample does not switch back immediately");
            level.setBlockAndUpdate(ordered.get(4).above(), Blocks.GLASS.defaultBlockState());
            styles.markDirty(id);
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(id).style().matched().orElseThrow(), "stable",
                "returning to the confirmed style drops the pending switch");
            level.setBlockAndUpdate(ordered.get(4).above(), Blocks.AIR.defaultBlockState());
            styles.markDirty(id);
            styles.observe(level, zone);
            helper.assertValueEqual(styles.published(id).style().matched().orElseThrow(), "stable",
                "a single toggled sample still does not switch");
        } finally {
            styles.close();
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void reloadingPastureProfileForcesAFreshSample(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        PastureStyles styles = new PastureStyles();
        try {
            Set<BlockPos> cells = rectangle(helper, 1, 1, 5, 2);
            prepareGrass(level, cells);
            UUID id = fixture.addZone(cells, PastureContent.PASTURE, pastureSettings("cow", false));
            ZoneView zone = fixture.zone(id);
            styles.observe(level, zone);
            BuildingEvaluation first = styles.published(id);
            helper.assertTrue(first != null, "the first sample publishes the pasture evaluation");
            BuildingProfile before = BuildingProfiles.required(PastureStyles.PROFILE);
            BuildingProfiles.reload(level.getServer().getResourceManager());
            BuildingProfile after = BuildingProfiles.required(PastureStyles.PROFILE);
            helper.assertTrue(before != after, "reload replaces the loaded pasture profile");
            styles.observe(level, zone);
            BuildingEvaluation second = styles.published(id);
            helper.assertTrue(second != first,
                "a reloaded profile triggers a fresh sample without any block change");
            helper.assertValueEqual(second.style().matched().orElseThrow(), "pasture",
                "the resampled evaluation still reads the open grass pasture");
        } finally {
            styles.close();
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void largePenActivatesAtGradeOneThroughW17GrassAndWaterFacts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        FacilityEffectSource previous = FacilityEffects.source();
        PastureStyles.installSource();
        UUID zoneId = null;
        try {
            Set<BlockPos> cells = rectangle(helper, 1, 1, 5, 4);
            prepareGrass(level, cells);
            Set<BlockPos> pen = rectangle(helper, 1, 1, 2, 2);
            Set<BlockPos> grazing = new LinkedHashSet<>(cells);
            grazing.removeAll(pen);
            UUID id = fixture.addZone(cells, PastureContent.PASTURE, pastureSettings("cow", false));
            zoneId = id;
            fixture.parcel(id, "pen", ParcelRoles.PEN, pen);
            fixture.parcel(id, "grass", ParcelRoles.GRAZING, grazing);
            fixture.spawn(EntityType.COW, pen.iterator().next());
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(0, 1, 1)),
                Blocks.OAK_FENCE_GATE.defaultBlockState());
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(0, 1, 2)), Blocks.WATER.defaultBlockState());
            ZoneView zone = fixture.zone(id);

            PastureStyles.Reading reading = PastureStyles.read(level, zone, 1, PastureStyles.MECHANISMS);
            helper.assertValueEqual(reading.evaluation().style().matched().orElseThrow(), "pasture",
                "an open grass pen with one roof-free zone is a pasture");
            assertMetric(helper, reading.metrics().self(), "heads", 1.0D, "the cow in the pen parcel is one head");
            assertMetric(helper, reading.metrics().self(), "grazing_cells", (double) grazing.size(),
                "the grazing parcel is read by W17");
            assertMetric(helper, reading.metrics().self(), "grazing_area_per_head", (double) grazing.size(),
                "grazing area per head divides grazing cells by heads");
            assertMetric(helper, reading.metrics().self(), "open_grass_ratio", 1.0D,
                "the whole unsheltered grass zone is open grass");
            helper.assertTrue(reading.metrics().self().of("gates").orElseThrow().value() >= 1.0D,
                "the fence gate inside the probe reaches the gate count");
            helper.assertTrue(reading.metrics().self().of("water_sources").orElseThrow().value() >= 1.0D,
                "the water block inside the probe reaches the water count");
            helper.assertValueEqual(reading.evaluation().entry("large_pen").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "one head with enough grass, gate and water activates large pen");
            helper.assertValueEqual(reading.evaluation().contributions().size(), 1,
                "only large pen contributes at grade one: " + reading.evaluation().contributions());
            helper.assertValueEqual(reading.evaluation().contributions().getFirst().sourceId(), "large_pen",
                "large pen is the source of the active effect");
            helper.assertTrue(Math.abs(FacilityEffects.query(reading.evaluation().contributions(),
                    EffectContext.facility(), FacilityEffects.settings()).primaryOutputBonus() - 0.05D)
                    < 1.0E-9D, "large pen adds 5% main output");

            PastureStyles.publish(id, reading.evaluation());
            helper.assertTrue(FacilityEffects.evaluation(id, PastureContent.PASTURE).isPresent(),
                "the pasture evaluation is published to FacilityEffects");
            BlockPos at = cells.iterator().next();
            int settled = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(id), at,
                PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            helper.assertValueEqual(settled, 42, "large pen adds 5% main output through M21: " + settled);
            int other = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE,
                Optional.of(new UUID(0L, 0x5721L)), at, PastureContent.SHEARING,
                List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            helper.assertValueEqual(other, 40, "another pasture does not receive this facility's large pen effect");
            helper.assertValueEqual(reading.evaluation().entry("concentrate").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "the stable node does not apply on a pasture");
        } finally {
            if (zoneId != null) {
                PastureStyles.unpublish(zoneId);
            }
            FacilityEffects.source(previous);
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 120)
    public static void concentrateFollowsAllPremiumFeedAndKeepsW18Guarantee(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        FacilityEffectSource previous = FacilityEffects.source();
        PastureStyles.installSource();
        UUID zoneId = null;
        try {
            Set<BlockPos> cells = rectangle(helper, 1, 1, 5, 2);
            prepareGrass(level, cells);
            BlockPos chest = helper.absolutePos(new BlockPos(2, 1, 2));
            level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            fillChest(level, chest, premiumWheat(8));
            zoneId = fixture.addZone(cells, PastureContent.PASTURE, pastureSettings("sheep", true));
            Set<BlockPos> pen = rectangle(helper, 1, 1, 2, 2);
            Set<BlockPos> shelter = new LinkedHashSet<>(cells);
            shelter.removeAll(pen);
            fixture.parcel(zoneId, "pen", ParcelRoles.PEN, pen);
            fixture.parcel(zoneId, "shelter", ParcelRoles.SHELTER, shelter);
            fixture.spawn(EntityType.SHEEP, helper.absolutePos(new BlockPos(1, 1, 1)));
            ZoneView zone = fixture.zone(zoneId);

            fixture.day(0);
            fixture.refresh();
            helper.assertTrue(fixture.presence.feedQualityRule(zoneId).active(),
                "the all-premium pen activates its W18 guarantee");
            PastureStyles.Reading reading = PastureStyles.read(level, zone, 1, PastureStyles.MECHANISMS,
                fixture.presence::feedQualityRule, PastureStyles.Neighborhood.NONE);
            helper.assertValueEqual(reading.evaluation().style().matched().orElseThrow(), "stable",
                "half shelter with roofed cells is a stable");
            helper.assertTrue(reading.metrics().self().of("feed_stores").orElseThrow().value() >= 1.0D,
                "the chest inside the zone is a feed store");
            assertMetric(helper, reading.metrics().self(), "premium_feed_pens", 1.0D,
                "the all-premium pen is counted");
            assertMetric(helper, reading.metrics().self(), "premium_feed_ratio", 1.0D,
                "the all-premium pen has a full premium feed share");
            helper.assertValueEqual(reading.evaluation().entry("concentrate").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE,
                "a feed store and all-premium pen activate concentrate at grade one");
            helper.assertValueEqual(reading.evaluation().contributions().size(), 1,
                "only concentrate contributes: " + reading.evaluation().contributions());
            helper.assertValueEqual(reading.evaluation().contributions().getFirst().sourceId(), "concentrate",
                "concentrate is the source of the active effect");
            helper.assertTrue(Math.abs(FacilityEffects.query(reading.evaluation().contributions(),
                    EffectContext.facility(), FacilityEffects.settings()).primaryOutputBonus())
                    < 1.0E-9D, "concentrate does not change main output counts");
            helper.assertTrue(Math.abs(FacilityEffects.atFacility(reading.evaluation()).premiumChanceBonus()
                    - 0.05D) < 1.0E-9D, "concentrate adds 5% premium chance");

            PastureStyles.publish(zoneId, reading.evaluation());
            double baseline = premiumChance(zoneId, List.of());
            double boosted = premiumChance(zoneId, FacilityEffects.premiumChanceModifiers());
            helper.assertTrue(Math.abs(boosted - (baseline + 0.05D)) < 1.0E-9D,
                "concentrate reaches the premium roll through M21: " + boosted + " vs " + baseline);
            double other = premiumChance(new UUID(0L, 0x5722L), FacilityEffects.premiumChanceModifiers());
            helper.assertTrue(Math.abs(other - baseline) < 1.0E-9D,
                "another pasture keeps only its baseline premium chance");
            int settled = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(zoneId),
                cells.iterator().next(), PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            helper.assertValueEqual(settled, 40, "concentrate leaves settled main output counts unchanged");
            List<ItemStack> guaranteed = FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(zoneId),
                cells.iterator().next(), PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40)),
                1.0D, fixture.presence.feedQualityRule(zoneId));
            helper.assertTrue(!guaranteed.isEmpty() && guaranteed.stream()
                    .allMatch(stack -> QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)),
                "an all-premium pen guarantees every wool unit is premium: " + guaranteed);

            fillChest(level, chest, premiumWheat(2), new ItemStack(Items.WHEAT, 2));
            fixture.day(1);
            fixture.refresh();
            helper.assertTrue(!fixture.presence.feedQualityRule(zoneId).active(),
                "mixing ordinary feed ends the W18 guarantee");
            PastureStyles.Reading mixed = PastureStyles.read(level, zone, 1, PastureStyles.MECHANISMS,
                fixture.presence::feedQualityRule, PastureStyles.Neighborhood.NONE);
            assertMetric(helper, mixed.metrics().self(), "premium_feed_pens", 0.0D,
                "mixed feed no longer counts an all-premium pen");
            assertMetric(helper, mixed.metrics().self(), "premium_feed_ratio", 0.0D,
                "mixed feed has no premium feed share");
            helper.assertValueEqual(mixed.evaluation().entry("concentrate").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.UNSATISFIED, "mixed ordinary feed turns concentrate off");
            helper.assertTrue(mixed.evaluation().contributions().isEmpty(),
                "an inactive concentrate contributes no effects");
        } finally {
            if (zoneId != null) {
                PastureStyles.unpublish(zoneId);
            }
            FacilityEffects.source(previous);
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 120)
    public static void mixedSpeciesActivatesFromPenParcelsAndStaysScoped(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        FacilityEffectSource previous = FacilityEffects.source();
        PastureStyles.installSource();
        UUID id = null;
        UUID otherId = null;
        try {
            Set<BlockPos> cells = rectangle(helper, 1, 1, 9, 2);
            prepareGrass(level, cells);
            id = fixture.addZone(cells, PastureContent.PASTURE, pastureSettings("cow", false));
            Set<BlockPos> penCow = rectangle(helper, 1, 1, 3, 2);
            Set<BlockPos> penSheep = rectangle(helper, 4, 1, 3, 2);
            Set<BlockPos> penPig = rectangle(helper, 7, 1, 3, 2);
            fixture.parcel(id, "pen_cow", ParcelRoles.PEN, penCow);
            fixture.parcel(id, "pen_sheep", ParcelRoles.PEN, penSheep);
            fixture.parcel(id, "pen_pig", ParcelRoles.PEN, penPig);
            fixture.spawn(EntityType.COW, penCow.iterator().next());
            fixture.spawn(EntityType.SHEEP, penSheep.iterator().next());
            fixture.spawn(EntityType.PIG, penPig.iterator().next());

            Set<BlockPos> otherCells = rectangle(helper, 1, 5, 3, 2);
            prepareGrass(level, otherCells);
            otherId = fixture.addZone(otherCells, PastureContent.PASTURE, pastureSettings("cow", false));
            fixture.parcel(otherId, "pen", ParcelRoles.PEN, otherCells);

            fixture.refresh();
            Optional<BuildingEvaluation> published = FacilityEffects.evaluation(id, PastureContent.PASTURE);
            helper.assertTrue(published.isPresent(), "the mixed-species pasture is published");
            BuildingEvaluation evaluation = published.get();
            helper.assertValueEqual(evaluation.entry("multi_species").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE,
                "three livestock species in pen parcels activate mixed species");
            helper.assertValueEqual(evaluation.contributions().size(), 1,
                "only mixed species contributes: " + evaluation.contributions());
            helper.assertValueEqual(evaluation.contributions().getFirst().sourceId(), "multi_species",
                "mixed species is the source of the active effect");
            helper.assertTrue(Math.abs(FacilityEffects.atFacility(evaluation).primaryOutputBonus() - 0.05D)
                    < 1.0E-9D, "mixed species adds 5% main output");
            Optional<BuildingEvaluation> other = FacilityEffects.evaluation(otherId, PastureContent.PASTURE);
            helper.assertTrue(other.isPresent(), "the second pasture is published");
            helper.assertTrue(other.get().contributions().isEmpty(),
                "the second pasture does not inherit mixed species: " + other.get().contributions());
            BlockPos at = cells.iterator().next();
            int mixedOut = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(id), at,
                PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            helper.assertValueEqual(mixedOut, 42, "mixed species adds 5% main output through M21");
            int otherOut = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(otherId), at,
                PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            helper.assertValueEqual(otherOut, 40, "the second pasture keeps its plain count");
        } finally {
            if (id != null) {
                PastureStyles.unpublish(id);
            }
            if (otherId != null) {
                PastureStyles.unpublish(otherId);
            }
            FacilityEffects.source(previous);
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 120)
    public static void apiaryCraftUsesOwnHiveOrLinkedApiaryAndStaysScoped(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        FacilityEffectSource previous = FacilityEffects.source();
        PastureStyles.installSource();
        UUID ownId = null;
        UUID linkedId = null;
        UUID apiaryId = null;
        try {
            Set<BlockPos> ownCells = rectangle(helper, 1, 1, 4, 2);
            prepareGrass(level, ownCells);
            ownId = fixture.addZone(ownCells, PastureContent.PASTURE, pastureSettings("cow", false));
            fixture.parcel(ownId, "pen", ParcelRoles.PEN, ownCells);
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(0, 1, 1)), Blocks.BEEHIVE.defaultBlockState());
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(1, 1, 0)), Blocks.POPPY.defaultBlockState());

            Set<BlockPos> linkedCells = rectangle(helper, 1, 6, 3, 2);
            prepareGrass(level, linkedCells);
            linkedId = fixture.addZone(linkedCells, PastureContent.PASTURE, pastureSettings("cow", false));
            fixture.parcel(linkedId, "pen", ParcelRoles.PEN, linkedCells);
            Set<BlockPos> apiaryCells = rectangle(helper, 5, 6, 2, 2);
            prepareGrass(level, apiaryCells);
            apiaryId = fixture.addZone(apiaryCells, PastureContent.APIARY, ColonySettings.empty());

            fixture.refresh();
            Optional<BuildingEvaluation> own = FacilityEffects.evaluation(ownId, PastureContent.PASTURE);
            helper.assertTrue(own.isPresent(), "the pasture with its own hive is published");
            helper.assertValueEqual(own.get().entry("apiary").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "a hive and flowers activate the apiary craft");
            helper.assertValueEqual(own.get().contributions().size(), 1,
                "the apiary craft contributes once even with a linked apiary nearby: "
                    + own.get().contributions());
            helper.assertTrue(Math.abs(FacilityEffects.atFacility(own.get()).premiumChanceBonus() - 0.05D)
                    < 1.0E-9D, "the apiary craft adds 5% premium chance");
            helper.assertTrue(Math.abs(FacilityEffects.atFacility(own.get()).primaryOutputBonus()) < 1.0E-9D,
                "the apiary craft leaves main output counts unchanged");

            PastureStyles.Reading ownFacts = PastureStyles.read(level, fixture.zone(ownId), 0, PastureStyles.MECHANISMS);
            helper.assertTrue(ownFacts.metrics().self().of("bee_hives").orElseThrow().value() >= 1.0D,
                "the hive inside the probe is counted");
            helper.assertTrue(ownFacts.metrics().self().of("flower_cells").orElseThrow().value() >= 1.0D,
                "the flowers inside the probe are counted");

            Optional<BuildingEvaluation> linked = FacilityEffects.evaluation(linkedId, PastureContent.PASTURE);
            helper.assertTrue(linked.isPresent(), "the pasture near the apiary is published");
            helper.assertValueEqual(linked.get().entry("apiary").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "a nearby apiary activates the apiary craft as evidence");
            helper.assertValueEqual(linked.get().contributions().size(), 1,
                "linked evidence contributes the apiary craft once: " + linked.get().contributions());
            helper.assertTrue(Math.abs(FacilityEffects.atFacility(linked.get()).premiumChanceBonus() - 0.05D)
                    < 1.0E-9D, "the linked apiary craft adds 5% premium chance");

            PastureStyles.Reading linkedOwn = PastureStyles.read(level, fixture.zone(linkedId), 0,
                PastureStyles.MECHANISMS);
            assertMetric(helper, linkedOwn.metrics().self(), "bee_hives", 0.0D,
                "the linked pasture has no hive of its own");
            assertMetric(helper, linkedOwn.metrics().self(), "flower_cells", 0.0D,
                "the linked pasture has no flowers of its own");
            helper.assertValueEqual(linkedOwn.evaluation().entry("apiary").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.UNSATISFIED,
                "without neighbor facts the linked pasture has no apiary craft");

            helper.assertTrue(FacilityEffects.evaluation(apiaryId, PastureContent.PASTURE).isEmpty(),
                "the apiary facility does not receive pasture evaluations");
            double baseline = premiumChance(ownId, List.of());
            double ownChance = premiumChance(ownId, FacilityEffects.premiumChanceModifiers());
            double linkedChance = premiumChance(linkedId, FacilityEffects.premiumChanceModifiers());
            double unrelated = premiumChance(new UUID(0L, 0x5723L), FacilityEffects.premiumChanceModifiers());
            helper.assertTrue(Math.abs(ownChance - (baseline + 0.05D)) < 1.0E-9D,
                "own hive reaches premium chance through M21");
            helper.assertTrue(Math.abs(linkedChance - (baseline + 0.05D)) < 1.0E-9D,
                "linked apiary reaches the linked pasture's premium chance through M21");
            helper.assertTrue(Math.abs(unrelated - baseline) < 1.0E-9D,
                "unrelated facilities keep the baseline premium chance");
            BlockPos at = ownCells.iterator().next();
            int ownOut = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(ownId), at,
                PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            int linkedOut = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(linkedId), at,
                PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            helper.assertValueEqual(ownOut, 40, "the apiary craft leaves own main output counts unchanged");
            helper.assertValueEqual(linkedOut, 40, "neighbor apiary evidence leaves main output counts unchanged");
        } finally {
            if (ownId != null) {
                PastureStyles.unpublish(ownId);
            }
            if (linkedId != null) {
                PastureStyles.unpublish(linkedId);
            }
            if (apiaryId != null) {
                PastureStyles.unpublish(apiaryId);
            }
            FacilityEffects.source(previous);
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 120)
    public static void compostReturnReadsNeighborFarmFactsAndStaysScoped(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Fixture fixture = new Fixture(helper);
        FacilityEffectSource previous = FacilityEffects.source();
        PastureStyles.installSource();
        UUID grassyId = null;
        UUID stonyId = null;
        UUID farmId = null;
        try {
            Set<BlockPos> grassyCells = rectangle(helper, 1, 1, 5, 2);
            prepareGrass(level, grassyCells);
            grassyId = fixture.addZone(grassyCells, PastureContent.PASTURE, pastureSettings("cow", false));
            fixture.parcel(grassyId, "pen", ParcelRoles.PEN, grassyCells);
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(0, 1, 1)),
                Blocks.COMPOSTER.defaultBlockState());

            Set<BlockPos> stonyCells = rectangle(helper, 1, 4, 3, 3);
            prepareStone(level, stonyCells);
            stonyId = fixture.addZone(stonyCells, PastureContent.PASTURE, pastureSettings("cow", false));
            List<BlockPos> stonyOrdered = new ArrayList<>(stonyCells);
            fixture.parcel(stonyId, "shelter", ParcelRoles.SHELTER,
                new LinkedHashSet<>(stonyOrdered.subList(0, 5)));
            fixture.parcel(stonyId, "pen", ParcelRoles.PEN,
                new LinkedHashSet<>(stonyOrdered.subList(5, 9)));
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(0, 1, 4)),
                Blocks.COMPOSTER.defaultBlockState());

            Set<BlockPos> farmCells = rectangle(helper, 7, 1, 3, 2);
            for (BlockPos ground : farmCells) {
                level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.WHEAT.defaultBlockState()
                    .setValue(CropBlock.AGE, 7));
            }
            farmId = fixture.addZone(farmCells, FarmingContent.PLOT, ColonySettings.empty());

            fixture.refresh();
            Optional<BuildingEvaluation> grassy = FacilityEffects.evaluation(grassyId, PastureContent.PASTURE);
            helper.assertTrue(grassy.isPresent(), "the pasture with open grass and a composter is published");
            helper.assertValueEqual(grassy.get().style().matched().orElseThrow(), "pasture",
                "open grass keeps the pasture style");
            helper.assertValueEqual(grassy.get().entry("compost_return").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE,
                "a composter with a nearby farm and open grass activates compost return");
            helper.assertValueEqual(grassy.get().contributions().size(), 1,
                "only compost return contributes: " + grassy.get().contributions());
            helper.assertValueEqual(grassy.get().contributions().getFirst().sourceId(), "compost_return",
                "compost return is the source of the active effect");
            helper.assertTrue(Math.abs(FacilityEffects.atFacility(grassy.get()).primaryOutputBonus() - 0.05D)
                    < 1.0E-9D, "compost return adds 5% main output");
            helper.assertTrue(Math.abs(FacilityEffects.atFacility(grassy.get()).premiumChanceBonus())
                    < 1.0E-9D, "compost return leaves premium chance unchanged");

            Optional<BuildingEvaluation> stony = FacilityEffects.evaluation(stonyId, PastureContent.PASTURE);
            helper.assertTrue(stony.isPresent(), "the stone pasture is published");
            helper.assertValueEqual(stony.get().style().matched().orElseThrow(), "stable",
                "a shelter parcel keeps the stone pasture stable");
            helper.assertValueEqual(stony.get().entry("compost_return").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE,
                "neighbor crop cells satisfy the crop evidence without own open grass");
            PastureStyles.Reading stonyFacts = PastureStyles.read(level, fixture.zone(stonyId), 0,
                PastureStyles.MECHANISMS);
            assertMetric(helper, stonyFacts.metrics().self(), "open_grass_cells", 0.0D,
                "the stone pasture has no open grass cells");
            helper.assertValueEqual(stonyFacts.evaluation().entry("compost_return").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.UNSATISFIED,
                "without neighbor facts the stone pasture has no compost return");

            helper.assertTrue(FacilityEffects.evaluation(farmId, FarmingContent.PLOT).isEmpty(),
                "the neighboring farm is not given the pasture's evaluation");
            BlockPos at = grassyCells.iterator().next();
            int grassyOut = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(grassyId), at,
                PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            int stonyOut = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE, Optional.of(stonyId), at,
                PastureContent.SHEARING, List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            int farmOut = sum(FacilityOutputs.settle(level, FacilityOutputs.FARM, Optional.of(farmId), at,
                FarmingContent.HARVESTING, List.of(new ItemStack(Items.WHEAT, 40))));
            int unrelated = sum(FacilityOutputs.settle(level, FacilityOutputs.PASTURE,
                Optional.of(new UUID(0L, 0x5724L)), at, PastureContent.SHEARING,
                List.of(new ItemStack(Items.WHITE_WOOL, 40))));
            helper.assertValueEqual(grassyOut, 42, "compost return adds 5% main output through M21");
            helper.assertValueEqual(stonyOut, 42, "neighbor crop evidence adds 5% main output to the stone pasture");
            helper.assertValueEqual(farmOut, 40, "the neighboring farm keeps its plain count");
            helper.assertValueEqual(unrelated, 40, "an unrelated pasture keeps its plain count");
        } finally {
            if (grassyId != null) {
                PastureStyles.unpublish(grassyId);
            }
            if (stonyId != null) {
                PastureStyles.unpublish(stonyId);
            }
            if (farmId != null) {
                PastureStyles.unpublish(farmId);
            }
            FacilityEffects.source(previous);
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void entryThresholdsSlotsAndMechanismNotReadyAreEnforced(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(PastureStyles.PROFILE);
        helper.assertTrue(BuildingProfiles.staticConflicts(profile).isEmpty(),
            "the pasture style roots are mutually exclusive statically");
        helper.assertTrue(BuildingProfiles.diagnostics().stream()
                .noneMatch(item -> item.source().equals(PastureStyles.PROFILE.toString())),
            "the pasture profile loads without diagnostics: " + BuildingProfiles.diagnostics());
        helper.assertValueEqual(profile.styles().size(), 2, "the pasture profile has two style roots");
        helper.assertValueEqual(profile.nodes().size(), 2, "the pasture profile has two style nodes");
        helper.assertValueEqual(profile.craft().size(), 3, "the pasture profile has three crafts");
        helper.assertValueEqual(profile.beauty().size(), 2, "the pasture profile has two beauty entries");
        helper.assertValueEqual(profile.craftSlots(), 2, "crafts keep the configured two slots");
        helper.assertValueEqual(profile.beautySlots(), 1, "beauty keeps the configured one slot");
        helper.assertValueEqual(profile.sampling().stableSamples(), 2, "style switches keep two stable samples");
        helper.assertValueEqual(profile.intParameter("neighbor_radius", 0), 16,
            "the neighbor radius is read from profile parameters");

        BuildingMetrics pen = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.0D, 9)
            .metric("open_grass_ratio", 0.6D, 9)
            .metric("heads", 1, 1)
            .metric("grazing_area_per_head", 10.0D, 1)
            .metric("gates", 1, 1)
            .metric("water_sources", 1, 1)
            .build();
        BuildingEvaluation large = PastureStyles.evaluate(profile, pen, 1, PastureStyles.MECHANISMS);
        helper.assertValueEqual(large.entry("large_pen").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "ten grass cells per head and 60% grass meet large pen");
        BuildingMetrics tight = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.0D, 9)
            .metric("open_grass_ratio", 0.6D, 9)
            .metric("heads", 1, 1)
            .metric("grazing_area_per_head", 9.9D, 1)
            .metric("gates", 1, 1)
            .metric("water_sources", 1, 1)
            .build();
        helper.assertValueEqual(PastureStyles.evaluate(profile, tight, 1, PastureStyles.MECHANISMS)
                .entry("large_pen").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "one head just under ten grass cells misses large pen");
        BuildingMetrics sparse = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.0D, 9)
            .metric("open_grass_ratio", 0.59D, 9)
            .metric("heads", 1, 1)
            .metric("grazing_area_per_head", 12.0D, 1)
            .metric("gates", 1, 1)
            .metric("water_sources", 1, 1)
            .build();
        helper.assertValueEqual(PastureStyles.evaluate(profile, sparse, 1, PastureStyles.MECHANISMS)
                .entry("large_pen").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "less than 60% grass misses large pen");
        BuildingEvaluation noWater = PastureStyles.evaluate(profile, BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.0D, 9)
            .metric("open_grass_ratio", 0.8D, 9)
            .metric("heads", 1, 1)
            .metric("grazing_area_per_head", 12.0D, 1)
            .metric("gates", 1, 1)
            .metric("water_sources", 0, 1)
            .build(), 1, PastureStyles.MECHANISMS);
        helper.assertValueEqual(noWater.entry("large_pen").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "a pen without water misses large pen");

        BuildingMetrics stable = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.5D, 9)
            .metric("feed_stores", 1, 1)
            .metric("premium_feed_pens", 1, 1)
            .metric("premium_feed_ratio", 1.0D, 1)
            .build();
        BuildingEvaluation concentrate = PastureStyles.evaluate(profile, stable, 1, PastureStyles.MECHANISMS);
        helper.assertValueEqual(concentrate.entry("concentrate").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "a feed store and a full premium ratio meet concentrate");
        helper.assertTrue(Math.abs(FacilityEffects.atFacility(concentrate).premiumChanceBonus() - 0.05D)
                < 1.0E-9D, "concentrate contributes premium chance");
        BuildingMetrics mixedFeed = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.5D, 9)
            .metric("feed_stores", 1, 1)
            .metric("premium_feed_pens", 1, 1)
            .metric("premium_feed_ratio", 0.99D, 1)
            .build();
        helper.assertValueEqual(PastureStyles.evaluate(profile, mixedFeed, 1, PastureStyles.MECHANISMS)
                .entry("concentrate").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "less than a full premium ratio misses concentrate");

        BuildingMetrics mixed = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.0D, 9)
            .metric("open_grass_ratio", 1.0D, 9)
            .metric("pen_species_kinds", 3, 1)
            .metric("pen_species_min", 1, 1)
            .metric("bee_hives", 1, 1)
            .metric("flower_cells", 1, 1)
            .metric("compost_bins", 1, 1)
            .metric("open_grass_cells", 9, 1)
            .build();
        BuildingMetrics linked = BuildingMetrics.builder()
            .metric("apiary_neighbors", 0, 1)
            .metric("farm_neighbors", 1, 1)
            .metric("neighbor_crop_cells", 9, 1)
            .build();
        BuildingEvaluation crafts = PastureStyles.evaluate(profile, mixed, linked, 0, PastureStyles.MECHANISMS);
        helper.assertValueEqual(crafts.entry("multi_species").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "three species with one of each meet mixed species");
        helper.assertValueEqual(crafts.entry("apiary").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "a hive and flowers meet the apiary craft");
        helper.assertValueEqual(crafts.entry("compost_return").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.OVER_LIMIT, "a third ready craft exceeds the two craft slots");
        helper.assertTrue(crafts.contributions().stream().noneMatch(contribution ->
                contribution.sourceId().equals("compost_return")),
            "the over-limit craft contributes no effects: " + crafts.contributions());

        BuildingMetrics scarce = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.0D, 9)
            .metric("open_grass_ratio", 0.8D, 9)
            .metric("pen_species_kinds", 2, 1)
            .metric("pen_species_min", 1, 1)
            .build();
        helper.assertValueEqual(PastureStyles.evaluate(profile, scarce, 0, PastureStyles.MECHANISMS)
                .entry("multi_species").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "two species miss mixed species");
        BuildingMetrics noHive = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.0D, 9)
            .metric("open_grass_ratio", 0.8D, 9)
            .metric("flower_cells", 1, 1)
            .metric("compost_bins", 1, 1)
            .build();
        helper.assertValueEqual(PastureStyles.evaluate(profile, noHive, BuildingMetrics.empty(), 0,
                PastureStyles.MECHANISMS).entry("apiary").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.UNSATISFIED, "flowers without a hive miss the apiary craft");
        helper.assertValueEqual(PastureStyles.evaluate(profile, noHive, BuildingMetrics.builder()
                .metric("apiary_neighbors", 1, 1).metric("farm_neighbors", 0, 1)
                .metric("neighbor_crop_cells", 0, 1).build(), 0, PastureStyles.MECHANISMS)
                .entry("apiary").orElseThrow().status(), BuildingEvaluation.EntryStatus.ACTIVE,
            "a neighbor apiary meets the apiary craft without own hives");
        helper.assertValueEqual(PastureStyles.evaluate(profile, noHive, BuildingMetrics.builder()
                .metric("apiary_neighbors", 0, 1).metric("farm_neighbors", 1, 1)
                .metric("neighbor_crop_cells", 1, 1).build(), 0, PastureStyles.MECHANISMS)
                .entry("compost_return").orElseThrow().status(), BuildingEvaluation.EntryStatus.ACTIVE,
            "a composter, neighboring farm and neighbor crop cells meet compost return");
        helper.assertValueEqual(PastureStyles.evaluate(profile, noHive, BuildingMetrics.builder()
                .metric("apiary_neighbors", 0, 1).metric("farm_neighbors", 0, 1)
                .metric("neighbor_crop_cells", 0, 1).build(), 0, PastureStyles.MECHANISMS)
                .entry("compost_return").orElseThrow().status(), BuildingEvaluation.EntryStatus.UNSATISFIED,
            "a composter without a neighboring farm misses compost return");

        List<String> mechanisms = List.of("M01", "M16", "M21");
        BuildingEvaluation waitingLarge = PastureStyles.evaluate(profile, pen, 1, mechanisms);
        helper.assertValueEqual(waitingLarge.entry("large_pen").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "large pen waits for M08");
        helper.assertValueEqual(waitingLarge.entry("large_pen").orElseThrow().missingMechanisms(),
            List.of("M08"), "the missing mechanism is named");
        helper.assertTrue(waitingLarge.contributions().isEmpty(),
            "a mechanism-not-ready node contributes no effects: " + waitingLarge.contributions());
        List<String> waitingKeys = new ArrayList<>();
        List<String> waitingTexts = new ArrayList<>();
        collectKeys(PastureCardLines.lines(profile, waitingLarge, pen, 1), waitingKeys, waitingTexts);
        helper.assertTrue(waitingKeys.contains("folkways.pasture.card.entry_not_ready"),
            "mechanism-not-ready entries are labelled: " + waitingKeys);
        helper.assertTrue(waitingTexts.contains("M08"), "missing mechanisms are named on the card: " + waitingTexts);

        BuildingEvaluation waitingConcentrate = PastureStyles.evaluate(profile, stable, 1,
            List.of("M01", "M06", "M16", "M21"));
        helper.assertValueEqual(waitingConcentrate.entry("concentrate").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "concentrate waits for M07");
        helper.assertValueEqual(waitingConcentrate.entry("concentrate").orElseThrow().missingMechanisms(),
            List.of("M07"), "the missing feed mechanism is named");
        helper.assertTrue(waitingConcentrate.contributions().isEmpty(),
            "a mechanism-not-ready concentrate contributes no effects");

        BuildingMetrics beauty = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.5D, 9)
            .metric("sheltered_cells", 5, 1)
            .metric("workstations", 1, 1)
            .metric("signs_or_lamps", 1, 1)
            .metric("border_deco_kinds", 2, 9)
            .metric("border_deco_run", 2, 9)
            .build();
        BuildingEvaluation beauties = PastureStyles.evaluate(profile, beauty, 0, PastureStyles.MECHANISMS);
        helper.assertValueEqual(beauties.entry("shed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "shelter, workstation and sign meet the shed beauty");
        helper.assertValueEqual(beauties.entry("flower_fence").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.OVER_LIMIT, "a second ready beauty exceeds the one beauty slot");
        helper.assertTrue(Math.abs(beauties.scenery() - 1.0D) < 1.0E-9D,
            "only the selected beauty contributes scenery: " + beauties.scenery());
        BuildingMetrics fenceOnly = BuildingMetrics.builder()
            .metric("sheltered_ratio", 0.5D, 9)
            .metric("border_deco_kinds", 2, 9)
            .metric("border_deco_run", 2, 9)
            .build();
        BuildingEvaluation fence = PastureStyles.evaluate(profile, fenceOnly, 0, PastureStyles.MECHANISMS);
        helper.assertValueEqual(fence.entry("flower_fence").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "two border decoration kinds and a run meet the flower fence");
        helper.assertTrue(Math.abs(FacilityEffects.atFacility(fence).scenery() - 1.0D) < 1.0E-9D,
            "flower fence contributes one scenery");
        helper.assertTrue(Math.abs(FacilityEffects.atFacility(fence).primaryOutputBonus()) < 1.0E-9D
                && Math.abs(FacilityEffects.atFacility(fence).premiumChanceBonus()) < 1.0E-9D,
            "beauty contributes neither main output nor premium chance");
        helper.succeed();
    }

    private static double premiumChance(UUID facility, List<io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier>
            modifiers) {
        WorkContext context = new WorkContext(facility, PastureContent.PASTURE, Optional.empty(),
            Optional.of(PastureContent.SHEARING), new OutputCycle(1));
        return QualityRoll.forFacility(context.premiumChanceContext(), 0, modifiers).chance();
    }

    private static final class Fixture implements AutoCloseable {

        final GameTestHelper helper;
        final ServerLevel level;
        final Colony colony;
        final ColonyFront front;
        final PasturePresence presence;
        final List<Animal> animals = new ArrayList<>();
        UUID lastZone;
        private int serial;

        Fixture(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.colony = Colonies.mint(level.getServer());
            this.front = ColonyFront.of(colony);
            this.presence = colony.service(PastureContent.ID, PasturePresence.class).orElseThrow(
                () -> new AssertionError("the pasture presence service is available"));
        }

        UUID addZone(Set<BlockPos> cells, ResourceLocation delegation, ColonySettings settings) {
            ColonyZone added = front.addZone(level, delegation, cells, settings).orElseThrow(
                () -> new AssertionError("the " + delegation + " zone is drawn"));
            lastZone = added.id();
            return added.id();
        }

        void parcel(UUID zoneId, String id, ResourceLocation role, Set<BlockPos> cells) {
            front.addParcel(level, zoneId, new Parcel(id, role, cells, ParcelSettings.empty(), Optional.of(id)))
                .orElseThrow(() -> new AssertionError("the parcel " + id + " is kept"));
        }

        ZoneView zone(UUID id) {
            return front.zonesIn(level).stream().filter(found -> found.id().equals(id)).findFirst()
                .orElseThrow(() -> new AssertionError("the zone " + id + " is visible in the front"));
        }

        Animal spawn(EntityType<? extends Animal> type, BlockPos ground) {
            Animal beast = type.create(level);
            if (beast == null) {
                throw new AssertionError("could not create " + type);
            }
            beast.setUUID(new UUID(0x5A57_0000_0000_0000L, ++serial));
            BlockPos spot = ground.above();
            beast.moveTo(spot.getX() + 0.5D, spot.getY(), spot.getZ() + 0.5D);
            beast.setAge(0);
            level.addFreshEntity(beast);
            animals.add(beast);
            return beast;
        }

        void day(long day) {
            level.setDayTime(day * 24_000L + 1_000L);
        }

        void refresh() {
            presence.refresh(level.getServer());
        }

        @Override
        public void close() {
            animals.forEach(Animal::discard);
            ColonyFront.forget(colony.id());
            colony.raze();
        }
    }

    private static ColonySettings pastureSettings(String animalId, boolean shear) {
        return ColonySettings.empty()
            .with(PastureContent.ANIMAL.key(),
                new ColonySettings.Value.Choice(ResourceLocation.withDefaultNamespace(animalId)))
            .with(PastureContent.TARGET.key(), new ColonySettings.Value.Count(8))
            .with(PastureContent.SHEAR.key(), new ColonySettings.Value.Flag(shear));
    }

    private static Set<BlockPos> rectangle(GameTestHelper helper, int x, int z, int width, int depth) {
        BlockPos origin = helper.absolutePos(new BlockPos(x, 1, z));
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < depth; dz++) {
                cells.add(origin.offset(dx, 0, dz).immutable());
            }
        }
        return cells;
    }

    private static void prepareGrass(ServerLevel level, Set<BlockPos> cells) {
        for (BlockPos cell : cells) {
            level.setBlockAndUpdate(cell, Blocks.GRASS_BLOCK.defaultBlockState());
            clearAbove(level, cell);
        }
    }

    private static void prepareStone(ServerLevel level, Set<BlockPos> cells) {
        for (BlockPos cell : cells) {
            level.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
            clearAbove(level, cell);
        }
    }

    private static void clearAbove(ServerLevel level, BlockPos cell) {
        for (int dy = 1; dy <= 4; dy++) {
            level.setBlockAndUpdate(cell.above(dy), Blocks.AIR.defaultBlockState());
        }
    }

    private static void fillChest(ServerLevel level, BlockPos pos, ItemStack... stacks) {
        if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
            throw new AssertionError("expected a chest at " + pos);
        }
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            chest.setItem(slot, ItemStack.EMPTY);
        }
        for (int slot = 0; slot < stacks.length; slot++) {
            if (stacks[slot] != null && !stacks[slot].isEmpty()) {
                chest.setItem(slot, stacks[slot].copy());
            }
        }
    }

    private static ItemStack premiumWheat(int count) {
        ItemStack stack = new ItemStack(Items.WHEAT, count);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        return stack;
    }

    private static int sum(List<ItemStack> stacks) {
        int total = 0;
        for (ItemStack stack : stacks) {
            total += stack.getCount();
        }
        return total;
    }

    private static void assertMetric(GameTestHelper helper, BuildingMetrics metrics, String name, double expected,
            String message) {
        double actual = metrics.of(name).orElseThrow(() -> new AssertionError("missing metric " + name)).value();
        helper.assertTrue(Math.abs(actual - expected) < 1.0E-9D,
            message + ": " + name + "=" + actual + ", expected " + expected);
    }

    private static void collectKeys(List<Line> lines, List<String> keys, List<String> texts) {
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys, texts);
            }
        }
    }

    private static void walk(Component component, List<String> keys, List<String> texts) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys, texts);
                } else if (arg != null) {
                    texts.add(arg.toString());
                }
            }
        } else {
            texts.add(component.getString());
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys, texts);
        }
    }
}
