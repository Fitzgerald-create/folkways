package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.forestry.stand.ForestryWork;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandInventory;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandScanner;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeRef;
import io.github.izakyl.folkways.vanilla.forestry.stand.TreeSpecies;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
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
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class ForestryStandGameTests {

    private static final ResourceLocation OAK = ResourceLocation.withDefaultNamespace("oak");
    private static final ResourceLocation BIRCH = ResourceLocation.withDefaultNamespace("birch");
    private static final ResourceLocation SPRUCE = ResourceLocation.withDefaultNamespace("spruce");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ForestryStandGameTests.class);
    }

    private record Fixture(ServerLevel level, Colony colony, ColonyFront front, ColonyZone zone, BlockPos origin,
            Set<BlockPos> cells, BlockPos oakRoot, BlockPos birchRoot, BlockPos houseA, BlockPos houseB) {
    }

    private static void clearArea(ServerLevel level, BlockPos origin, int radiusX, int radiusZ, int height) {
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-radiusX, 0, -radiusZ),
                origin.offset(radiusX, 0, radiusZ))) {
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            for (int dy = 1; dy <= height; dy++) {
                level.setBlockAndUpdate(floor.above(dy), Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static BlockState leaf(int distance) {
        return Blocks.OAK_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.DISTANCE, distance).setValue(LeavesBlock.PERSISTENT, false);
    }

    private static BlockState birchLeaf() {
        return Blocks.BIRCH_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, false);
    }

    private static Fixture fixture(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(3, 2, 3));
        clearArea(level, origin, 6, 5, 10);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 4; z++) {
                BlockPos ground = origin.offset(x, 0, z);
                cells.add(ground);
                level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
            }
        }
        BlockPos oakRoot = origin.offset(0, 0, 0);
        BlockPos birchRoot = origin.offset(2, 0, 0);
        BlockPos saplingCell = origin.offset(4, 0, 0);
        BlockPos houseA = origin.offset(3, 0, 2);
        BlockPos houseB = origin.offset(4, 0, 2);

        level.setBlockAndUpdate(oakRoot.above(1), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(oakRoot.above(2), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(oakRoot.above(3), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(oakRoot.above(4), leaf(1));
        level.setBlockAndUpdate(oakRoot.above(5), leaf(2));

        level.setBlockAndUpdate(birchRoot.above(1), Blocks.BIRCH_LOG.defaultBlockState());
        level.setBlockAndUpdate(birchRoot.above(2), Blocks.BIRCH_LOG.defaultBlockState());
        level.setBlockAndUpdate(birchRoot.above(3), birchLeaf());

        level.setBlockAndUpdate(saplingCell.above(), Blocks.OAK_SAPLING.defaultBlockState());

        level.setBlockAndUpdate(origin.offset(0, 0, 2).above(), Blocks.FERN.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(1, 0, 2).above(), Blocks.POPPY.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(2, 0, 2).above(), Blocks.SWEET_BERRY_BUSH.defaultBlockState());

        // A wooden house: rooted log walls with plank roofs but no natural leaf canopy.
        level.setBlockAndUpdate(houseA.above(1), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(houseB.above(1), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(houseA.above(2), Blocks.OAK_PLANKS.defaultBlockState());
        level.setBlockAndUpdate(houseB.above(2), Blocks.OAK_PLANKS.defaultBlockState());

        Colony colony = Colonies.mint(level.getServer());
        ColonyFront front = ColonyFront.of(colony);
        ColonySettings settings = ColonySettings.empty()
            .with(ForestryContent.CROP, new ColonySettings.Value.Choice(ForestryContent.OAK_SAPLING))
            .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(50))
            .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
        ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
        if (front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND, cells,
                ParcelSettings.empty(), Optional.of("Stand"))).isEmpty()) {
            throw new AssertionError("the stand parcel is kept");
        }
        return new Fixture(level, colony, front, zone, origin, cells, oakRoot, birchRoot, houseA, houseB);
    }

    private static ForestryPresence presence(Colony colony) {
        return colony.service(ForestryContent.ID, ForestryPresence.class).orElseThrow(
            () -> new AssertionError("the forestry presence service is available"));
    }

    private static StandInventory scan(Fixture fixture) {
        ForestryPresence presence = presence(fixture.colony());
        presence.refresh(fixture.level().getServer());
        return presence.standInventory(fixture.zone().id(), "stand").orElseThrow(
            () -> new AssertionError("the stand parcel has an inventory"));
    }

    private static void raze(Fixture fixture) {
        ColonyFront.forget(fixture.colony().id());
        fixture.colony().raze();
    }

    private static TreeRef treeOf(Fixture fixture, StandInventory inventory, ResourceLocation species) {
        for (TreeRef tree : inventory.trees()) {
            if (tree.species().matches(species)) {
                return tree;
            }
        }
        throw new AssertionError("no tree of species " + species + " in " + inventory.speciesComposition());
    }

    private static void collectKeys(CompoundTag tag, Set<String> keys) {
        for (String key : tag.getAllKeys()) {
            keys.add(key);
            Tag value = tag.get(key);
            if (value instanceof CompoundTag child) {
                collectKeys(child, keys);
            } else if (value instanceof ListTag list) {
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i) instanceof CompoundTag child) {
                        collectKeys(child, keys);
                    }
                }
            }
        }
    }

    private static void assertNoAgeFields(Set<String> keys, String what) {
        List<String> forbidden = List.of("maturity", "mature", "growth", "dbh", "diameter", "survival");
        for (String key : keys) {
            String lower = key.toLowerCase(java.util.Locale.ROOT);
            if (lower.equals("age") || lower.contains("_age") || lower.startsWith("age_")
                    || lower.equals("treeage") || lower.equals("agegroup")) {
                throw new AssertionError(what + " stores a forbidden field: " + key);
            }
            for (String token : forbidden) {
                if (lower.contains(token)) {
                    throw new AssertionError(what + " stores a forbidden field: " + key);
                }
            }
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void fixtureForestScanReadsCompositionDensityHeightUnderstoryAndIgnoresWoodenHouse(
            GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        try {
            StandInventory inventory = scan(fixture);
            helper.assertTrue(inventory.complete(), "the small fixture stand scan completes in one refresh");
            helper.assertValueEqual(inventory.parcelId(), "stand", "the inventory belongs to the forest_stand parcel");
            helper.assertValueEqual(inventory.standCells(), 20, "twenty stand cells are recorded");
            helper.assertValueEqual(inventory.scannedCells(), 20, "all twenty stand cells are scanned");
            helper.assertValueEqual(inventory.treeCount(), 2,
                "only the rooted oak and birch are trees; the wooden house is not");
            helper.assertValueEqual(inventory.speciesKinds(), 2, "two species are present");
            helper.assertValueEqual(inventory.speciesComposition(), Map.of(OAK, 1, BIRCH, 1),
                "species composition counts one oak and one birch");
            helper.assertTrue(Math.abs(inventory.density() - 0.1D) < 1.0E-9D,
                "density is two trees over twenty cells: " + inventory.density());
            helper.assertTrue(Math.abs(inventory.averageHeight() - 4.0D) < 1.0E-9D,
                "average approximate height is four: " + inventory.averageHeight());
            helper.assertValueEqual(inventory.maxHeight(), 5, "the oak reaches five blocks above its root");
            helper.assertValueEqual(inventory.canopyLayers(), 3, "three relative canopy levels are read");
            helper.assertValueEqual(inventory.saplingCount(), 1, "one planted sapling is counted");
            helper.assertValueEqual(inventory.saplingComposition(), Map.of(OAK, 1), "the sapling is an oak");
            helper.assertValueEqual(inventory.understoryKinds(), 3, "fern, poppy and berry bush are three kinds");
            helper.assertValueEqual(inventory.understoryCount(), 3, "three understory plants are counted");
            helper.assertTrue(inventory.hasLogs() && inventory.hasCanopy() && inventory.hasSaplings(),
                "logs, canopy and saplings are all present");
            helper.assertValueEqual(inventory.harvestableCount(), 1,
                "the plan seeded from the zone crop targets only the oak");
            helper.assertTrue(inventory.harvestable().getFirst().species().matches(OAK),
                "the seeded target species oak is the harvest candidate");

            TreeRef oak = treeOf(fixture, inventory, OAK);
            helper.assertValueEqual(oak.trunkHeight(), 3, "the oak trunk is three logs tall");
            helper.assertValueEqual(oak.height(), 5, "the oak tree height includes its canopy");
            helper.assertValueEqual(oak.canopyLayers(), 2, "the oak canopy has two leaf levels");
            helper.assertTrue(oak.hasRoot() && oak.hasCanopy(), "a tree has a root and a canopy");
            helper.assertTrue(!oak.retained(), "no tree is retained by default");
            helper.assertTrue(inventory.trees().stream().noneMatch(tree -> tree.root().equals(fixture.houseA())
                || tree.root().equals(fixture.houseB())), "the wooden house roots are not trees");
            helper.assertTrue(!inventory.trees().stream().anyMatch(tree -> tree.trunk().contains(fixture.houseA().above())),
                "the house log wall is not part of any tree");

            ForestryPresence presence = presence(fixture.colony());
            helper.assertValueEqual(presence.standInventories(fixture.zone().id()).size(), 1,
                "one stand parcel reports one inventory");
            helper.assertValueEqual(presence.plan(fixture.zone().id()).harvestIntensity(), 50,
                "the seeded facility plan keeps the default fifty percent intensity");
        } finally {
            raze(fixture);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void excludedCellsAndRetainedMarkersFilterHarvestCandidates(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        try {
            ForestryPresence presence = presence(fixture.colony());
            presence.setPlan(fixture.zone().id(), StandPlan.defaults());
            StandInventory base = scan(fixture);
            helper.assertValueEqual(base.harvestableCount(), 2,
                "both trees are candidates under the default plan with no target filter");

            StandPlan birchOnly = StandPlan.defaults()
                .withTargetSpecies(Set.of(ResourceLocation.withDefaultNamespace("birch_sapling")));
            presence.setPlan(fixture.zone().id(), birchOnly);
            StandInventory targeted = scan(fixture);
            helper.assertValueEqual(targeted.treeCount(), 2, "target species do not remove trees from the inventory");
            helper.assertValueEqual(targeted.harvestableCount(), 1, "only the target birch is a harvest candidate");
            helper.assertTrue(targeted.harvestable().getFirst().species().matches(BIRCH), "the candidate is birch");

            StandPlan keepOak = StandPlan.defaults().withRetainedSpecies(Set.of(OAK));
            presence.setPlan(fixture.zone().id(), keepOak);
            StandInventory kept = scan(fixture);
            helper.assertValueEqual(kept.harvestableCount(), 1, "the retained species oak is not a harvest candidate");
            helper.assertTrue(kept.harvestable().getFirst().species().matches(BIRCH), "birch remains a candidate");

            presence.setPlan(fixture.zone().id(), StandPlan.defaults());
            presence.setExcluded(fixture.zone().id(), fixture.oakRoot(), true);
            StandInventory excluded = scan(fixture);
            helper.assertValueEqual(excluded.treeCount(), 1, "the excluded oak cell is not scanned as a tree");
            helper.assertTrue(excluded.excludedCells().contains(fixture.oakRoot()), "the exclusion marker is reported");
            helper.assertTrue(excluded.harvestable().getFirst().species().matches(BIRCH), "only birch is left");

            presence.setExcluded(fixture.zone().id(), fixture.oakRoot(), false);
            presence.setRetained(fixture.zone().id(), fixture.birchRoot().above(2), true);
            StandInventory retained = scan(fixture);
            helper.assertValueEqual(retained.treeCount(), 2, "retaining a tree keeps it in the stand");
            helper.assertValueEqual(retained.retainedTreeCount(), 1, "one tree is marked retained");
            TreeRef birch = treeOf(fixture, retained, BIRCH);
            helper.assertTrue(birch.retained(), "the retained marker on a trunk cell keeps the birch");
            helper.assertValueEqual(retained.harvestableCount(), 1, "the retained tree is not a harvest candidate");
            helper.assertTrue(retained.harvestable().getFirst().species().matches(OAK), "oak is still a candidate");
            StandPlan oakOnly = StandPlan.defaults().withTargetSpecies(Set.of(OAK));
            helper.assertValueEqual(retained.harvestable(oakOnly).size(), 1,
                "re-evaluating a plan filters species without rescanning");
            helper.assertTrue(retained.harvestable(oakOnly).getFirst().species().matches(OAK),
                "the oak-only target plan leaves the oak harvestable while the retained birch stays kept");
        } finally {
            raze(fixture);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void standScanIsIncrementalWithinCellBudgetByStandParcel(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        try {
            Parcel parcel = fixture.front().zonesIn(fixture.level()).stream()
                .filter(zone -> zone.id().equals(fixture.zone().id())).findFirst().orElseThrow()
                .parts().explicitParcels().getFirst();
            StandPlan plan = StandPlan.defaults();
            StandScanner scanner = new StandScanner();
            int budget = 4;
            int expectedScanned = 0;
            StandInventory step = null;
            for (int run = 1; run <= 5; run++) {
                step = scanner.scan(fixture.level(), parcel, plan, Set.of(), Set.of(), budget);
                expectedScanned += budget;
                helper.assertTrue(scanner.processedLastCall() <= budget,
                    "no call examines more cells than its budget: " + scanner.processedLastCall());
                if (run < 5) {
                    helper.assertTrue(!step.complete(), "the scan is still partial after " + run + " budget calls");
                    helper.assertValueEqual(step.scannedCells(), expectedScanned,
                        "each call advances the cursor by one budget");
                }
            }
            helper.assertTrue(step.complete(), "the fifth budget call completes the twenty-cell stand");
            helper.assertValueEqual(step.scannedCells(), 20, "all twenty cells are read across the calls");
            helper.assertValueEqual(step.treeCount(), 2, "the incremental reading matches the full fixture");
            helper.assertTrue(scanner.complete(new UUID(0L, 0L), "stand"), "the synthetic scan is complete");

            StandInventory full = scanner.scanComplete(fixture.level(), parcel, plan, Set.of(), Set.of());
            helper.assertTrue(full.complete(), "scanComplete finishes the parcel");
            helper.assertValueEqual(full.treeCount(), 2, "scanComplete reads the same trees");

            Set<BlockPos> firstHalf = new LinkedHashSet<>();
            Set<BlockPos> secondHalf = new LinkedHashSet<>();
            List<BlockPos> ordered = new ArrayList<>(fixture.cells());
            ordered.sort(java.util.Comparator.comparingInt((BlockPos pos) -> pos.getY())
                .thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ));
            for (int i = 0; i < ordered.size(); i++) {
                if (i < ordered.size() / 2) {
                    firstHalf.add(ordered.get(i));
                } else {
                    secondHalf.add(ordered.get(i));
                }
            }
            Parcel left = new Parcel("left", ParcelRoles.FOREST_STAND, firstHalf, ParcelSettings.empty(),
                Optional.of("Left"));
            Parcel right = new Parcel("right", ParcelRoles.FOREST_STAND, secondHalf, ParcelSettings.empty(),
                Optional.of("Right"));
            UUID facility = UUID.randomUUID();
            StandScanner shared = new StandScanner();
            List<StandInventory> readings = shared.advance(fixture.level(), facility, List.of(left, right), plan,
                Set.of(), Set.of(), 4);
            helper.assertTrue(shared.processedLastCall() <= 4, "advance shares one budget across stand parcels");
            helper.assertValueEqual(readings.size(), 2, "both stand parcels have a reading");
            int scanned = readings.stream().mapToInt(StandInventory::scannedCells).sum();
            helper.assertValueEqual(scanned, 4, "only four cells across both stands are scanned by the budget");
            helper.assertTrue(readings.stream().noneMatch(StandInventory::complete),
                "neither stand is fully scanned under the four-cell budget");
        } finally {
            raze(fixture);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void standPlanPresetsRoundTripPersistAndHoldNoAgeFields(GameTestHelper helper) {
        StandPlan defaults = StandPlan.defaults();
        helper.assertValueEqual(defaults.harvestIntensity(), 50, "default harvest intensity is fifty percent");
        helper.assertTrue(Math.abs(defaults.retentionRate() - 0.5D) < 1.0E-9D, "default retention is one half");
        helper.assertValueEqual(defaults.harvestMethod(), ForestryWork.SELECTION, "default harvest is selection");
        helper.assertValueEqual(defaults.regenerationMethod(), ForestryWork.MIXED, "default regeneration is mixed");
        helper.assertTrue(defaults.targetSpecies().isEmpty() && defaults.retainedSpecies().isEmpty(),
            "default species lists are empty");
        helper.assertValueEqual(defaults.plantingPattern(), StandPlan.PlantingPattern.MONOCULTURE_ROWS,
            "default planting pattern is single-species rows");
        StandPlan economic = StandPlan.economic();
        StandPlan scenic = StandPlan.scenic();
        helper.assertTrue(economic.harvestIntensity() >= 50, "economic preset sits at or above the fifty percent split");
        helper.assertTrue(scenic.harvestIntensity() < 50, "scenic preset sits below the fifty percent split");
        helper.assertTrue(economic.retentionRate() > 0.0D && scenic.retentionRate() > 0.0D,
            "presets do not clear-cut the whole stand");
        helper.assertTrue(scenic.retentionRate() > economic.retentionRate(),
            "scenic keeps a larger share of the stand than economic");
        helper.assertValueEqual(StandPlan.preset(StandPlan.Preset.ECONOMIC), economic, "the preset enum matches");
        helper.assertValueEqual(StandPlan.preset(StandPlan.Preset.SCENIC), scenic, "the preset enum matches scenic");

        StandPlan custom = new StandPlan(42, 0.6D, Set.of(OAK, BIRCH), Set.of(BIRCH), ForestryWork.THINNING,
            ForestryWork.PLANTING, Set.of(SPRUCE), 0.12D, StandPlan.PlantingPattern.STRIP_MIXED);
        CompoundTag savedPlan = custom.save();
        helper.assertValueEqual(StandPlan.load(savedPlan), custom, "a stand plan survives save and load");
        helper.assertValueEqual(StandPlan.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, savedPlan)
            .result().orElseThrow(), custom, "the stand plan codec round-trips");
        Set<String> planKeys = new LinkedHashSet<>();
        collectKeys(savedPlan, planKeys);
        helper.assertTrue(planKeys.containsAll(List.of("harvest_intensity", "retention_rate", "target_species",
            "retained_species", "harvest_method", "regeneration_method", "planting_species", "planting_density",
            "planting_pattern")), "every stand plan field is written: " + planKeys);

        Fixture fixture = fixture(helper);
        try {
            ForestryPresence presence = presence(fixture.colony());
            presence.refresh(fixture.level().getServer());
            presence.setPlan(fixture.zone().id(), custom);
            presence.setExcluded(fixture.zone().id(), fixture.oakRoot(), true);
            presence.setRetained(fixture.zone().id(), fixture.birchRoot(), true);
            helper.assertValueEqual(presence.plan(fixture.zone().id()), custom, "the facility plan is stored");
            helper.assertValueEqual(fixture.front().zonesIn(fixture.level()).stream()
                .filter(zone -> zone.id().equals(fixture.zone().id())).findFirst().orElseThrow()
                .parcelSettings().count(ForestryContent.INTENSITY), 42,
                "setting the plan keeps the facility intensity setting in step");

            CompoundTag keptPlans = Reader.of(fixture.colony().kept(ForestryContent.ID)).blob("plans").orElseThrow();
            ForestryPlans reloaded = ForestryPlans.load(keptPlans);
            helper.assertValueEqual(reloaded.plan(fixture.zone().id()), custom,
                "the facility plan survives a colony keep save and load");
            helper.assertTrue(reloaded.isExcluded(fixture.zone().id(), fixture.oakRoot()),
                "the exclusion marker survives save and load");
            helper.assertTrue(reloaded.isRetained(fixture.zone().id(), fixture.birchRoot()),
                "the retained tree marker survives save and load");

            Set<String> allKeys = new LinkedHashSet<>();
            collectKeys(savedPlan, allKeys);
            collectKeys(keptPlans, allKeys);
            assertNoAgeFields(allKeys, "stand plan persistence");
            for (Class<?> type : List.of(StandPlan.class, StandInventory.class, TreeRef.class, TreeSpecies.class)) {
                for (RecordComponent component : type.getRecordComponents()) {
                    assertNoAgeFields(Set.of(component.getName()), type.getSimpleName());
                }
            }
        } finally {
            raze(fixture);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void treeSpeciesTagsResolveAndReload(GameTestHelper helper) {
        BlockState oakLog = Blocks.OAK_LOG.defaultBlockState();
        BlockState oakLeaves = Blocks.OAK_LEAVES.defaultBlockState();
        BlockState oakSapling = Blocks.OAK_SAPLING.defaultBlockState();
        helper.assertTrue(oakLog.is(TreeSpecies.TREE_SPECIES), "the reloadable tree_species tag includes oak logs");
        helper.assertTrue(TreeSpecies.isLog(oakLog), "oak logs are tree logs");
        helper.assertTrue(TreeSpecies.isLeaf(oakLeaves), "oak leaves are tree leaves");
        helper.assertTrue(TreeSpecies.isSapling(oakSapling), "oak saplings are tree saplings");
        helper.assertTrue(!TreeSpecies.isLog(Blocks.OAK_PLANKS.defaultBlockState()), "planks are never tree logs");
        helper.assertTrue(TreeSpecies.isUnderstory(Blocks.FERN.defaultBlockState()), "fern is understory");
        helper.assertTrue(TreeSpecies.isUnderstory(Blocks.RED_MUSHROOM.defaultBlockState()), "mushroom is understory");
        helper.assertTrue(TreeSpecies.isUnderstory(Blocks.SWEET_BERRY_BUSH.defaultBlockState()),
            "berry bush is understory");

        TreeSpecies oak = TreeSpecies.ofLog(oakLog).orElseThrow();
        helper.assertValueEqual(oak.id(), OAK, "the oak log resolves to the oak species");
        helper.assertValueEqual(oak.sapling(), ResourceLocation.withDefaultNamespace("oak_sapling"),
            "the oak species names its sapling");
        TreeSpecies mangrove = TreeSpecies.ofSapling(Blocks.MANGROVE_PROPAGULE.defaultBlockState()).orElseThrow();
        helper.assertValueEqual(mangrove.id(), ResourceLocation.withDefaultNamespace("mangrove"),
            "the mangrove propagule resolves to mangrove");
        helper.assertTrue(oak.matches(ResourceLocation.withDefaultNamespace("oak_sapling")),
            "a legacy sapling setting matches the oak species");

        long before = TreeSpecies.revision();
        TreeSpecies.reload();
        helper.assertTrue(TreeSpecies.revision() > before, "a data-pack reload clears the species cache");
        helper.assertValueEqual(TreeSpecies.ofLog(oakLog).orElseThrow().id(), OAK,
            "the oak species still resolves from live tags after reload");
        helper.assertTrue(oakLog.is(TreeSpecies.TREE_SPECIES), "the tree_species tag stays readable after reload");

        ForestryWork extension = ForestryWork.register(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "test_harvest_extension"),
            ForestryWork.Category.HARVEST, "folkways.forestry.work.test");
        helper.assertValueEqual(ForestryWork.byId(extension.id()).orElseThrow(), extension,
            "mods can register an extra harvest method");
        helper.assertTrue(ForestryWork.harvestMethods().contains(extension),
            "registered harvest methods join the harvest method list");
        helper.succeed();
    }
}
