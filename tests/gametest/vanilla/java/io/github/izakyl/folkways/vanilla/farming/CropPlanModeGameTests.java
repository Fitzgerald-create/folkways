package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class CropPlanModeGameTests {

    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(CropPlanModeGameTests.class);
    }

    private static CompoundTag entry(UUID zone, String parcel, CompoundTag plan) {
        CompoundTag entry = new CompoundTag();
        entry.putUUID("zone", zone);
        entry.putString("parcel", parcel);
        entry.put("plan", plan);
        return entry;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void farmPlanStoreKeepsOnePlanPerSubareaAndDropsBadEntries(GameTestHelper helper) {
        UUID zone = UUID.randomUUID();
        FarmPlans store = new FarmPlans();
        CropPlan first = CropPlan.single(WHEAT).withPreferPremium(true);
        CropPlan second = CropPlan.single(CARROTS);
        store.putPlan(zone, "a", first);
        store.putPlan(zone, "a", second);
        CompoundTag saved = store.save();
        helper.assertValueEqual(saved.getInt("format"), 3, "the plan store saves as format three");
        ListTag entries = saved.getList("plans", Tag.TAG_COMPOUND);
        helper.assertValueEqual(entries.size(), 1, "writing the same parcel twice leaves one plan");
        helper.assertValueEqual(entries.getCompound(0).getCompound("plan").getString("kind"), "SINGLE",
            "the replacement plan is kept");
        FarmPlans reloaded = FarmPlans.load(saved);
        helper.assertValueEqual(reloaded.plan(zone, "a"), second, "reload reads the last stored plan");

        CompoundTag legacy = new CompoundTag();
        legacy.putInt("format", 1);
        ListTag duplicated = new ListTag();
        duplicated.add(entry(zone, "a", CropPlan.single(WHEAT).save()));
        duplicated.add(entry(zone, "a", second.save()));
        CompoundTag bad = new CompoundTag();
        bad.putInt("format", 3);
        bad.putString("kind", "nursery");
        duplicated.add(entry(zone, "b", bad));
        CropPlan mixed = CropPlan.mixStripes(List.of(WHEAT, CARROTS)).withPreferPremium(true);
        duplicated.add(entry(zone, "c", mixed.save()));
        legacy.put("plans", duplicated);
        legacy.put("rotations", new ListTag());
        FarmPlans loaded = FarmPlans.load(legacy);
        helper.assertValueEqual(loaded.plan(zone, "a"), second, "duplicate entries keep the last");
        helper.assertTrue(loaded.plan(zone, "b") == null, "an unreadable plan entry is dropped without failing");
        helper.assertValueEqual(loaded.plan(zone, "c"), mixed,
            "other entries still load with their premium-first flag");
        CompoundTag resaved = loaded.save();
        helper.assertValueEqual(resaved.getInt("format"), 3, "a legacy store is rewritten as format three");
        helper.assertValueEqual(resaved.getList("plans", Tag.TAG_COMPOUND).size(), 2,
            "only the valid, deduplicated plans are written back");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void farmCropPlanEffectsPublishKindAndAddSceneryOncePerParcel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1)).atY(100);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 2; z++) {
                BlockPos cell = origin.offset(x, 0, z);
                level.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(cell.above(), Blocks.AIR.defaultBlockState());
                cells.add(cell.immutable());
            }
        }
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("plot", ParcelRoles.CROP_PLOT, cells,
                ParcelSettings.empty(), Optional.of("Plot"))).orElseThrow();
            ZoneView view = ColonyFront.of(colony).zone(zone.id()).orElseThrow();

            helper.assertTrue(Math.abs(FarmCropPlanEffects.growth(CropPlan.Kind.MIX_CHECKER) - 0.05D) < 1.0E-9D,
                "checker adds the configured 5% growth");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.growth(CropPlan.Kind.SINGLE)) < 1.0E-9D,
                "single adds no growth");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.scenery(CropPlan.Kind.MIX_STRIPES) - 0.5D) < 1.0E-9D,
                "stripes adds the configured 0.5 scenery");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.premium(CropPlan.Kind.ROTATION) - 0.01D) < 1.0E-9D,
                "rotation adds the configured 1pp premium chance");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.output(CropPlan.Kind.ROTATION)) < 1.0E-9D,
                "rotation adds no output by default");

            FarmPlans plans = new FarmPlans();
            plans.putPlan(zone.id(), "plot", CropPlan.single(WHEAT));
            FarmCropPlanEffects.publish(zone.id(), Map.of("plot", CropPlan.Kind.SINGLE));
            helper.assertValueEqual(FarmCropPlanEffects.kind(zone.id(), Optional.of("plot")).orElseThrow(),
                CropPlan.Kind.SINGLE, "the published parcel mode is readable");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.premium(zone.id(), Optional.of("plot"))) < 1.0E-9D,
                "a single plan adds no premium chance to its parcel");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.premium(zone.id(), Optional.of("missing"))) < 1.0E-9D,
                "a parcel without a published mode reads zero");

            FarmStyles styles = new FarmStyles();
            FacilityDetail plain = styles.sceneryDetail(level, view, plans, FarmStyles.Neighborhood.NONE);
            helper.assertTrue(plain.scenery().isPresent(), "a planned farm yields a scenery reading: " + plain);
            double base = plain.scenery().orElseThrow();
            helper.assertTrue(Math.abs(base) < 1.0E-9D, "a single plan adds no scenery: " + base);
            plans.putPlan(zone.id(), "plot", CropPlan.mixStripes(List.of(WHEAT, CARROTS)));
            FacilityDetail striped = styles.sceneryDetail(level, view, plans, FarmStyles.Neighborhood.NONE);
            helper.assertTrue(striped.scenery().isPresent(), "a striped farm yields a scenery reading");
            helper.assertTrue(Math.abs(striped.scenery().orElseThrow() - 0.5D) < 1.0E-9D,
                "the striped parcel adds its configured 0.5 scenery: " + striped);
            plans.putPlan(zone.id(), "plot", CropPlan.fallow());
            FacilityDetail fallow = styles.sceneryDetail(level, view, plans, FarmStyles.Neighborhood.NONE);
            helper.assertTrue(Math.abs(fallow.scenery().orElse(0.0D) - base) < 1.0E-9D,
                "a fallow parcel keeps the base scenery: " + fallow);
        } finally {
            FarmCropPlanEffects.clear();
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    private record Assigned(BlockPos cell, ResourceLocation crop, String parcel) { }

    private static FarmPresence presence(Colony colony) {
        return colony.service(FarmingContent.ID, FarmPresence.class).orElseThrow(
            () -> new AssertionError("the farming presence service is available"));
    }

    private static FarmNode.Chore choreOf(Node node) throws ReflectiveOperationException {
        var held = FarmNode.class.getDeclaredField("chore");
        held.setAccessible(true);
        return (FarmNode.Chore) held.get(node);
    }

    private static List<Assigned> workOf(FarmPresence presence, Colony colony, ServerLevel level)
            throws ReflectiveOperationException {
        List<Assigned> work = new ArrayList<>();
        for (Grown goal : presence.goals(colony.view(level))) {
            for (Node node : goal.nodes()) {
                FarmNode.Chore chore = choreOf(node);
                work.add(new Assigned(chore.job().cell(), chore.crop().id(), chore.job().parcelId()));
            }
        }
        return work;
    }

    private static Map<BlockPos, ResourceLocation> layoutOf(CropPlan plan, Set<BlockPos> cells) {
        Map<BlockPos, ResourceLocation> expected = new HashMap<>();
        plan.assignments(cells).forEach((cell, index) -> expected.put(cell, plan.crops().get(index)));
        return expected;
    }

    /** The checker rule written out again here: (dx + dz) mod crops from the box corner. */
    private static Map<BlockPos, ResourceLocation> expectedChecker(CropPlan plan, Set<BlockPos> cells) {
        int minX = cells.stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int minZ = cells.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        Map<BlockPos, ResourceLocation> expected = new HashMap<>();
        for (BlockPos cell : cells) {
            int index = Math.floorMod((cell.getX() - minX) + (cell.getZ() - minZ), plan.crops().size());
            expected.put(cell, plan.crops().get(index));
        }
        return expected;
    }

    /** The stripe rule written out again here: equal bands across the longer side, remainder on the first bands. */
    private static Map<BlockPos, ResourceLocation> expectedStripes(CropPlan plan, Set<BlockPos> cells) {
        int minX = cells.stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int minZ = cells.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        int maxX = cells.stream().mapToInt(BlockPos::getX).max().orElseThrow();
        int maxZ = cells.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
        boolean alongX = maxX - minX >= maxZ - minZ;
        int span = alongX ? maxX - minX + 1 : maxZ - minZ + 1;
        int count = plan.crops().size();
        Map<BlockPos, ResourceLocation> expected = new HashMap<>();
        for (BlockPos cell : cells) {
            int offset = alongX ? cell.getX() - minX : cell.getZ() - minZ;
            int index = span >= count ? (int) ((long) offset * count / span) : offset;
            expected.put(cell, plan.crops().get(index));
        }
        return expected;
    }

    private static void assertCheckerAlternates(GameTestHelper helper, Map<BlockPos, ResourceLocation> layout,
            Set<BlockPos> cells, String label) {
        List<BlockPos> list = new ArrayList<>(cells);
        for (int first = 0; first < list.size(); first++) {
            for (int second = first + 1; second < list.size(); second++) {
                BlockPos one = list.get(first);
                BlockPos other = list.get(second);
                if (one.getY() == other.getY()
                        && Math.abs(one.getX() - other.getX()) + Math.abs(one.getZ() - other.getZ()) == 1) {
                    helper.assertTrue(!layout.get(one).equals(layout.get(other)),
                        label + " neighbours " + one + " and " + other + " grow different crops");
                }
            }
        }
    }

    private static Map<BlockPos, ResourceLocation> uniform(Set<BlockPos> cells, ResourceLocation crop) {
        Map<BlockPos, ResourceLocation> expected = new HashMap<>();
        for (BlockPos cell : cells) {
            expected.put(cell, crop);
        }
        return expected;
    }

    private static void assertCovered(GameTestHelper helper, List<Assigned> work, String parcel,
            Set<BlockPos> cells, Map<BlockPos, ResourceLocation> expected, String label) {
        List<Assigned> rows = work.stream().filter(row -> parcel.equals(row.parcel())).toList();
        helper.assertValueEqual(rows.size(), cells.size(), label + " has one job per actual cell");
        Map<BlockPos, ResourceLocation> seen = new HashMap<>();
        for (Assigned row : rows) {
            helper.assertTrue(cells.contains(row.cell()), label + " job stays inside its parcel: " + row.cell());
            helper.assertTrue(seen.put(row.cell(), row.crop()) == null, label + " assigns each cell once");
            helper.assertValueEqual(row.crop(), expected.get(row.cell()),
                label + " cell crop follows the actual-cell layout");
        }
        helper.assertTrue(seen.keySet().equals(cells), label + " covers every actual parcel cell");
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 400)
    public static void fallowPlanOffersNoTillageOrSowingWork(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1)).atY(100);
        // One bed of bare dirt needs tilling; one bed of farmland with nothing standing needs sowing.
        Set<BlockPos> tillCells = new LinkedHashSet<>();
        Set<BlockPos> sowCells = new LinkedHashSet<>();
        for (int z = 0; z < 2; z++) {
            for (int x = 0; x < 3; x++) {
                BlockPos tilled = origin.offset(x, 0, z);
                level.getChunkAt(tilled);
                level.setBlockAndUpdate(tilled, Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(tilled.above(), Blocks.AIR.defaultBlockState());
                tillCells.add(tilled.immutable());
                BlockPos sown = origin.offset(x + 4, 0, z);
                level.getChunkAt(sown);
                level.setBlockAndUpdate(sown, Blocks.FARMLAND.defaultBlockState());
                level.setBlockAndUpdate(sown.above(), Blocks.AIR.defaultBlockState());
                sowCells.add(sown.immutable());
            }
        }
        Set<BlockPos> cells = new LinkedHashSet<>();
        cells.addAll(tillCells);
        cells.addAll(sowCells);
        Parcel tillBed = new Parcel("tillbed", ParcelRoles.CROP_PLOT, tillCells, ParcelSettings.empty(),
            Optional.of("Till bed"));
        Parcel sowBed = new Parcel("sowbed", ParcelRoles.CROP_PLOT, sowCells, ParcelSettings.empty(),
            Optional.of("Sow bed"));
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), tillBed).orElseThrow();
            front.addParcel(level, zone.id(), sowBed).orElseThrow();
            FarmPresence presence = presence(colony);
            presence.setPlan(zone.id(), "tillbed", CropPlan.single(WHEAT));
            presence.setPlan(zone.id(), "sowbed", CropPlan.single(WHEAT));
            presence.refresh(level.getServer());
            List<Assigned> worked = workOf(presence, colony, level);
            helper.assertTrue(worked.stream().anyMatch(row -> "tillbed".equals(row.parcel())),
                "single wheat on bare dirt offers tillage work");
            helper.assertTrue(worked.stream().anyMatch(row -> "sowbed".equals(row.parcel())),
                "single wheat on empty farmland offers sowing work");
            helper.assertTrue(!presence.sowingPlans(level).isEmpty(),
                "single wheat wants seed for its sowing plans");

            Map<BlockPos, net.minecraft.world.level.block.state.BlockState> before = new HashMap<>();
            for (BlockPos cell : cells) {
                before.put(cell, level.getBlockState(cell));
            }
            presence.setPlan(zone.id(), "tillbed", CropPlan.fallow());
            presence.setPlan(zone.id(), "sowbed", CropPlan.fallow());
            presence.refresh(level.getServer());
            List<Assigned> resting = workOf(presence, colony, level);
            helper.assertTrue(resting.isEmpty(),
                "a fallow subarea offers no tillage, sowing, harvest or fertilizing work: " + resting);
            helper.assertTrue(presence.sowingPlans(level).isEmpty(),
                "a fallow subarea asks for no seed to sow");
            ZoneView view = ColonyFront.of(colony).zone(zone.id()).orElseThrow();
            presence.completeSubareas(level, view, List.of(tillBed, sowBed));
            for (BlockPos cell : cells) {
                helper.assertValueEqual(level.getBlockState(cell), before.get(cell),
                    "a fallow subarea prints no field on its ground: " + cell);
            }

            presence.setPlan(zone.id(), "tillbed", CropPlan.single(WHEAT));
            presence.refresh(level.getServer());
            helper.assertTrue(workOf(presence, colony, level).stream()
                    .anyMatch(row -> "tillbed".equals(row.parcel())),
                "leaving fallow for a single crop resumes ground work");
        } finally {
            FarmCropPlanEffects.clear();
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void irregularSubareasGiveEveryCellOneModeAndCrop(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1)).atY(100);
        // An L-shape striped plot.
        Set<BlockPos> stripesCells = new LinkedHashSet<>();
        for (int x = 0; x <= 4; x++) {
            stripesCells.add(origin.offset(x, 0, 0));
        }
        for (int z = 1; z <= 3; z++) {
            stripesCells.add(origin.offset(0, 0, z));
        }
        // A checkerboard plot with a hole and a missing corner.
        Set<BlockPos> checkerCells = new LinkedHashSet<>();
        for (int x = 6; x <= 9; x++) {
            for (int z = 0; z <= 3; z++) {
                if ((x == 7 && z == 1) || (x == 9 && z == 3)) {
                    continue;
                }
                checkerCells.add(origin.offset(x, 0, z));
            }
        }
        // A plot cut in two by a one-cell road.
        Set<BlockPos> cutCells = new LinkedHashSet<>();
        for (int z = 5; z <= 6; z++) {
            for (int x : new int[] {0, 1, 4, 5}) {
                cutCells.add(origin.offset(x, 0, z));
            }
        }
        // An L-shaped fallow plot.
        Set<BlockPos> fallowCells = new LinkedHashSet<>();
        fallowCells.add(origin.offset(7, 0, 5));
        fallowCells.add(origin.offset(8, 0, 5));
        fallowCells.add(origin.offset(7, 0, 6));
        // An L-shaped rotation plot.
        Set<BlockPos> rotationCells = new LinkedHashSet<>();
        rotationCells.add(origin.offset(10, 0, 0));
        rotationCells.add(origin.offset(11, 0, 0));
        rotationCells.add(origin.offset(12, 0, 0));
        rotationCells.add(origin.offset(10, 0, 1));
        rotationCells.add(origin.offset(10, 0, 2));
        // One cell with two named crops: only the crop a cell gets is real.
        Set<BlockPos> tinyCells = Set.of(origin.offset(11, 0, 5));
        Set<BlockPos> zoneCells = new LinkedHashSet<>();
        zoneCells.addAll(stripesCells);
        zoneCells.addAll(checkerCells);
        zoneCells.addAll(cutCells);
        zoneCells.addAll(fallowCells);
        zoneCells.addAll(rotationCells);
        zoneCells.addAll(tinyCells);
        for (BlockPos cell : zoneCells) {
            level.getChunkAt(cell);
            level.setBlockAndUpdate(cell, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(cell.above(), Blocks.AIR.defaultBlockState());
        }
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, zoneCells, settings).orElseThrow();
            for (Map.Entry<String, Set<BlockPos>> part : Map.of(
                    "stripes", stripesCells, "checker", checkerCells, "cut", cutCells,
                    "fallow", fallowCells, "rotation", rotationCells, "tiny", tinyCells).entrySet()) {
                helper.assertTrue(front.addParcel(level, zone.id(), new Parcel(part.getKey(),
                        ParcelRoles.CROP_PLOT, part.getValue(), ParcelSettings.empty(),
                        Optional.of(part.getKey()))).isPresent(),
                    "the irregular parcel is accepted: " + part.getKey());
            }
            ResourceLocation potatoes = ResourceLocation.withDefaultNamespace("potatoes");
            CropPlan stripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS, potatoes));
            CropPlan checker = CropPlan.mixChecker(List.of(WHEAT, CARROTS, potatoes));
            CropPlan cut = CropPlan.mixStripes(List.of(WHEAT, CARROTS));
            CropPlan rotation = CropPlan.rotation(List.of(WHEAT, CARROTS), 7, CropPlan.Trigger.DAYS,
                List.of(1, 2));
            CropPlan tiny = CropPlan.mixChecker(List.of(WHEAT, CARROTS));
            FarmPresence presence = presence(colony);
            presence.setPlan(zone.id(), "stripes", stripes);
            presence.setPlan(zone.id(), "checker", checker);
            presence.setPlan(zone.id(), "cut", cut);
            presence.setPlan(zone.id(), "fallow", CropPlan.fallow());
            presence.setPlan(zone.id(), "rotation", rotation);
            presence.setPlan(zone.id(), "tiny", tiny);
            presence.refresh(level.getServer());
            List<Assigned> work = workOf(presence, colony, level);
            int actualCells = stripesCells.size() + checkerCells.size() + cutCells.size()
                + rotationCells.size() + tinyCells.size();
            helper.assertValueEqual(work.size(), actualCells,
                "jobs cover only the actual cells, never a bounding box around holes or gaps");
            Map<BlockPos, ResourceLocation> expectedStripes = expectedStripes(stripes, stripesCells);
            Map<BlockPos, ResourceLocation> expectedChecker = expectedChecker(checker, checkerCells);
            Map<BlockPos, ResourceLocation> expectedCut = expectedStripes(cut, cutCells);
            Map<BlockPos, ResourceLocation> expectedTiny = expectedChecker(tiny, tinyCells);
            assertCovered(helper, work, "stripes", stripesCells, expectedStripes, "stripes");
            assertCheckerAlternates(helper, expectedChecker, checkerCells, "checker");
            assertCovered(helper, work, "checker", checkerCells, expectedChecker, "checker");
            assertCovered(helper, work, "cut", cutCells, expectedCut, "cut");
            assertCovered(helper, work, "tiny", tinyCells, expectedTiny, "tiny");
            assertCovered(helper, work, "rotation", rotationCells, uniform(rotationCells, WHEAT), "rotation");
            helper.assertTrue(work.stream().noneMatch(row -> "fallow".equals(row.parcel())),
                "a fallow parcel has no planting or harvesting work");
            helper.assertTrue(stripes.assignedCrops(stripesCells).size() == 3,
                "the striped L-shape gives all three crops cells");
            helper.assertTrue(checker.assignedCrops(checkerCells).size() == 3,
                "the holed checkerboard gives all three crops cells");
            helper.assertTrue(tiny.assignedCrops(tinyCells).size() == 1,
                "a one-cell mix counts only the crop that really gets its cell");

            long today = level.getDayTime() / 24000L;
            level.setDayTime((today + 1L) * 24000L);
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.rotationCycle(zone.id(), 7), 1,
                "one day turns the rotation's first step");
            List<Assigned> afterOne = workOf(presence, colony, level);
            assertCovered(helper, afterOne, "rotation", rotationCells, uniform(rotationCells, CARROTS),
                "rotation after one day");
            helper.assertValueEqual(afterOne.size(), actualCells,
                "the turned rotation still covers every cell with one job each");
            level.setDayTime((today + 3L) * 24000L);
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.rotationCycle(zone.id(), 7), 2,
                "the two-day second step turns the rotation on its own length");
            List<Assigned> afterThree = workOf(presence, colony, level);
            assertCovered(helper, afterThree, "rotation", rotationCells, uniform(rotationCells, WHEAT),
                "rotation after three days");
        } finally {
            FarmCropPlanEffects.clear();
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }
}
