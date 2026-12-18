package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.forestry.stand.ForestryWork;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandInventory;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
public final class ForestryHarvestGameTests {

    private static final ResourceLocation OAK = ResourceLocation.withDefaultNamespace("oak_sapling");
    private static final ResourceLocation BIRCH = ResourceLocation.withDefaultNamespace("birch_sapling");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ForestryHarvestGameTests.class);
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

    private static BlockState oakLeaf() {
        return Blocks.OAK_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, false);
    }

    private static BlockState birchLeaf() {
        return Blocks.BIRCH_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, false);
    }

    private static void oakTree(ServerLevel level, BlockPos root) {
        level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(root.above(), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(2), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(3), oakLeaf());
    }

    private static void birchTree(ServerLevel level, BlockPos root) {
        level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(root.above(), Blocks.BIRCH_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(2), Blocks.BIRCH_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(3), birchLeaf());
    }

    private static ForestryPresence presence(Colony colony) {
        return colony.service(ForestryContent.ID, ForestryPresence.class).orElseThrow(
            () -> new AssertionError("the forestry presence service is available"));
    }

    private static Worker worker(Body body, ItemStack... supplied) {
        SimpleContainer pack = new SimpleContainer(9);
        for (int i = 0; i < supplied.length && i < 9; i++) {
            pack.setItem(i, supplied[i]);
        }
        return TestWorker.of(body).pack(pack).effects(Effects.NONE)
            .held(need -> new ItemStack(Items.IRON_AXE));
    }

    private static ForestryNode.Chore choreOf(Node node) {
        return ((ForestryNode) node).chore();
    }

    private static List<ForestryNode> nodes(ForestryPresence source, Colony colony, ServerLevel level) {
        List<ForestryNode> found = new ArrayList<>();
        for (Grown goal : source.goals(colony.view(level))) {
            for (Node node : goal.nodes()) {
                if (node instanceof ForestryNode forestry) {
                    found.add(forestry);
                }
            }
        }
        return found;
    }

    private static List<ForestryNode> nodes(Colony colony, ServerLevel level) {
        return nodes(presence(colony), colony, level);
    }

    private static <T extends ForestryNode> List<T> nodesOf(List<ForestryNode> nodes, Class<T> kind) {
        return nodes.stream().filter(kind::isInstance).map(kind::cast).toList();
    }

    private static Outcome runNode(ServerLevel level, Node node, BlockPos at, ItemStack... supplied) throws Exception {
        Body body = PersonBody.RESIDENT.get().create(level);
        body.mob().setPos(at.getX() + .5, at.getY() + 1, at.getZ() + .5);
        try {
            if (node.planned(level).isPresent()) {
                throw new AssertionError("the work can be planned: " + node.planned(level));
            }
            Outcome outcome = Commit.run(level, node, worker(body, supplied));
            if (outcome instanceof Outcome.Done) {
                node.ended(level, new Ending.Done());
            }
            return outcome;
        } finally {
            body.mob().discard();
        }
    }

    private static HoldingKind.Held held(Colony colony, ServerLevel level, ZoneView zone) {
        return new HoldingKind.Held(colony, zone.id(), zone.delegation(),
            WorldPos.of(level, zone.cells().iterator().next()), Optional.of(zone), Optional.empty(),
            ColonyFront.of(colony).drawn(zone.id()).orElseGet(ColonySettings::empty));
    }

    private static ZoneView viewOf(ColonyFront front, ServerLevel level, UUID zone) {
        return front.zonesIn(level).stream().filter(found -> found.id().equals(zone)).findFirst().orElseThrow();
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

    private static List<String> argsOf(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Text text
                    && text.component().getContents() instanceof TranslatableContents translated
                    && translated.getKey().equals(key)) {
                List<String> args = new ArrayList<>();
                for (Object arg : translated.getArgs()) {
                    args.add(String.valueOf(arg));
                }
                return args;
            }
        }
        return List.of();
    }

    private static ForestryPlans keptPlans(Colony colony) {
        CompoundTag blob = Reader.of(colony.kept(ForestryContent.ID)).blob("plans").orElseThrow(
            () -> new AssertionError("the forestry plan store is kept"));
        return ForestryPlans.load(blob);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void harvestSelectionRespectsTargetsRetentionIntensityAndNeverClearsTheStand(
            GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 5, 4, 8);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 3; z++) {
                BlockPos ground = origin.offset(x, 0, z);
                cells.add(ground);
                level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
            }
        }
        BlockPos oakA = origin.offset(0, 0, 0);
        BlockPos oakB = origin.offset(2, 0, 0);
        BlockPos birchA = origin.offset(0, 0, 2);
        BlockPos birchB = origin.offset(2, 0, 2);
        oakTree(level, oakA);
        oakTree(level, oakB);
        birchTree(level, birchA);
        birchTree(level, birchB);

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
                .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(50))
                .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
            helper.assertTrue(front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND,
                cells, ParcelSettings.empty(), Optional.of("Stand"))).isPresent(), "stand parcel kept");
            ForestryPresence presence = presence(colony);

            StandPlan targeted = new StandPlan(100, 0.5D, Set.of(OAK), Set.of(BIRCH),
                ForestryWork.SELECTION, ForestryWork.MIXED, Set.of(), 0.0D, StandPlan.PlantingPattern.MONOCULTURE_ROWS);
            presence.setPlan(zone.id(), targeted);
            presence.refresh(level.getServer());
            List<ForestryNode> planned = nodes(colony, level);
            List<LoggingNode> logs = nodesOf(planned, LoggingNode.class);
            helper.assertValueEqual(logs.size(), 2, "only the two target oaks are chosen under the plan");
            Set<BlockPos> cut = new LinkedHashSet<>();
            for (LoggingNode node : logs) {
                cut.add(choreOf(node).job().cell());
                helper.assertValueEqual(choreOf(node).job().parcelId(), "stand", "logging keeps its parcel id");
            }
            helper.assertTrue(cut.contains(oakA) && cut.contains(oakB), "both target oaks are chosen: " + cut);
            helper.assertTrue(!cut.contains(birchA) && !cut.contains(birchB),
                "retained species birches are never chosen: " + cut);
            helper.assertValueEqual(nodesOf(planned, SelectTree.class).size(), 2,
                "each chosen tree is offered a visible selection mark");
            ForestryPresence.Summary targetedSummary = presence.summary(zone.id());
            helper.assertValueEqual(targetedSummary.plannedHarvest(), 2, "the card plans two trees felled");
            helper.assertValueEqual(targetedSummary.plannedRetain(), 2, "the card plans two trees retained");
            helper.assertValueEqual(presence.standingPercent(zone.id()), 100,
                "an untouched stand shows full actual standing");

            StandPlan retained = new StandPlan(100, 0.6D, Set.of(), Set.of(),
                ForestryWork.SELECTION, ForestryWork.MIXED, Set.of(), 0.0D, StandPlan.PlantingPattern.MONOCULTURE_ROWS);
            presence.setPlan(zone.id(), retained);
            presence.refresh(level.getServer());
            List<LoggingNode> one = nodesOf(nodes(colony, level), LoggingNode.class);
            helper.assertValueEqual(one.size(), 1, "a sixty percent retention floor stops after one of four trees");
            helper.assertValueEqual(choreOf(one.getFirst()).job().cell(), oakA,
                "the chosen tree is the first in deterministic root order");

            StandPlan open = new StandPlan(100, 0.0D, Set.of(), Set.of(),
                ForestryWork.SELECTION, ForestryWork.MIXED, Set.of(), 0.0D, StandPlan.PlantingPattern.MONOCULTURE_ROWS);
            presence.setPlan(zone.id(), open);
            presence.refresh(level.getServer());
            List<LoggingNode> three = nodesOf(nodes(colony, level), LoggingNode.class);
            Set<BlockPos> cutThree = new LinkedHashSet<>();
            for (LoggingNode node : three) {
                cutThree.add(choreOf(node).job().cell());
            }
            helper.assertValueEqual(three.size(), 3, "zero retention still keeps the minimum standing tree");
            helper.assertTrue(!cutThree.contains(birchB), "the last tree in order is never felled: " + cutThree);
            helper.assertValueEqual(presence.summary(zone.id()).plannedHarvest(), 3, "three trees planned");
            helper.assertValueEqual(presence.summary(zone.id()).plannedRetain(), 1, "one tree kept standing");
            helper.assertTrue(!presence.inRecovery(zone.id()), "no felled site or sapling yet means no recovery");

            List<ForestryNode> markedNodes = nodes(colony, level);
            SelectTree mark = nodesOf(markedNodes, SelectTree.class).stream()
                .filter(node -> choreOf(node).job().cell().equals(oakA)).findFirst().orElseThrow();
            Outcome markOutcome = runNode(level, mark, oakA);
            helper.assertTrue(markOutcome instanceof Outcome.Done, "the tree is marked: " + markOutcome);
            helper.assertTrue(((Outcome.Done) markOutcome).made().isEmpty(), "marking yields no items");
            helper.assertTrue(presence.selectedTrees(zone.id()).contains(oakA),
                "the selected marker is record on the chosen tree");
            helper.assertTrue(keptPlans(colony).isSelected(zone.id(), oakA),
                "the selected marker is persisted with the plans");

            presence.refresh(level.getServer());
            List<ForestryNode> afterMark = nodes(colony, level);
            helper.assertValueEqual(nodesOf(afterMark, SelectTree.class).size(), 2,
                "the marked tree is not offered a second mark");
            helper.assertTrue(nodesOf(afterMark, SelectTree.class).stream()
                    .noneMatch(node -> choreOf(node).job().cell().equals(oakA)),
                "no selection job remains on the marked tree");
            helper.assertValueEqual(nodesOf(afterMark, LoggingNode.class).size(), 3,
                "the felling work carries on after marking");

            StandPlan thin = new StandPlan(50, 0.5D, Set.of(), Set.of(),
                ForestryWork.THINNING, ForestryWork.MIXED, Set.of(), 0.0D, StandPlan.PlantingPattern.MONOCULTURE_ROWS);
            presence.setPlan(zone.id(), thin);
            presence.refresh(level.getServer());
            List<ForestryNode> thinned = nodes(colony, level);
            List<ThinStand> thinNodes = nodesOf(thinned, ThinStand.class);
            List<LoggingNode> harvesting = nodesOf(thinned, LoggingNode.class);
            helper.assertValueEqual(thinNodes.size(), 2, "thinning picks two of four trees at fifty percent");
            helper.assertValueEqual(harvesting.size(), 2, "thinning remains a harvest work");
            helper.assertTrue(harvesting.stream().allMatch(node -> node instanceof ThinStand),
                "the thinning plan uses ThinStand rather than FellTree");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void fellingSettlesThroughM21StowsIntoExistingChestAndCardTracksActualStand(
            GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 3, 10);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            BlockPos ground = origin.offset(x, 0, 0);
            cells.add(ground);
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        }
        BlockPos tree = origin.offset(0, 0, 0);
        BlockPos chestPos = origin.offset(2, 1, 0);
        level.setBlockAndUpdate(tree, Blocks.DIRT.defaultBlockState());
        for (int y = 1; y <= 5; y++) {
            level.setBlockAndUpdate(tree.above(y), Blocks.OAK_LOG.defaultBlockState());
        }
        level.setBlockAndUpdate(tree.above(6), oakLeaf());
        level.setBlockAndUpdate(origin.offset(2, 0, 0), Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());

        Colony colony = Colonies.mint(level.getServer());
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
                .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(100))
                .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
            helper.assertTrue(front.addParcel(level, zone.id(), new Parcel("east", ParcelRoles.FOREST_STAND,
                cells, ParcelSettings.empty(), Optional.of("East"))).isPresent(), "stand parcel kept");
            ForestryPresence presence = presence(colony);
            StandPlan plan = new StandPlan(100, 0.5D, Set.of(OAK), Set.of(),
                ForestryWork.SELECTION, ForestryWork.PLANTING, Set.of(OAK), 0.25D,
                StandPlan.PlantingPattern.MONOCULTURE_ROWS);
            presence.setPlan(zone.id(), plan);

            BuildingProfile profile = BuildingProfiles.required(
                ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w24_harvest"));
            BuildingMetrics self = BuildingMetrics.builder().metric("tree_count", 1, 1).build();
            var evaluation = BuildingEvaluator.evaluate(profile, BuildingInput.builder(0).self(self)
                .mechanisms(List.of("M09", "M16", "M21")).build());

            presence.refresh(level.getServer());
            List<ForestryNode> planned = nodes(colony, level);
            List<LoggingNode> logging = nodesOf(planned, LoggingNode.class);
            helper.assertValueEqual(logging.size(), 1, "the single oak tree is offered for felling");
            ForestryNode.Chore logChore = choreOf(logging.getFirst());
            helper.assertValueEqual(logChore.job().cell(), tree, "felling is rooted at the tree cell");
            helper.assertValueEqual(logChore.job().cells().size(), 5,
                "all five trunk logs belong to the felling job: " + logChore.job().cells());
            helper.assertValueEqual(presence.standInventory(zone.id(), "east").orElseThrow()
                    .trees().getFirst().trunk().size(), 5, "the scanner reads a five-log trunk");
            helper.assertTrue(logChore.job().stores().contains(chestPos),
                "the existing chest inside the zone is discovered as haul storage: " + logChore.job().stores());
            ForestryPresence.Summary before = presence.summary(zone.id());
            helper.assertValueEqual(before.plannedHarvest(), 1, "card plans one felling");
            helper.assertValueEqual(before.plannedRetain(), 0, "card plans no retained tree");
            helper.assertValueEqual(before.plannedRenewal(), 0, "card plans no renewal before felling");
            helper.assertValueEqual(presence.standingPercent(zone.id()), 100, "actual standing is full");
            helper.assertTrue(!presence.inRecovery(zone.id()), "recovery is clear before felling");

            ZoneView view = viewOf(front, level, zone.id());
            List<Line> card = presence.lines(held(colony, level, view), colony.view(level));
            List<String> keys = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            collectKeys(card, keys, texts);
            helper.assertTrue(keys.contains("folkways.forestry.card.harvest_plan"),
                "card shows the harvest plan line: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.standing_percent"),
                "card shows the actual standing percentage: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.recovery_clear"),
                "card shows recovery clear: " + keys);
            helper.assertValueEqual(argsOf(card, "folkways.forestry.card.harvest_plan"),
                List.of("1", "0", "0"), "card harvest numbers match the plan");
            helper.assertValueEqual(argsOf(card, "folkways.forestry.card.standing_percent"),
                List.of("100"), "card standing percentage matches the stand");

            ForestryStyles.installSource();
            ForestryStyles.publish(zone.id(), evaluation);
            helper.assertValueEqual(choreOf(logging.getFirst()).job().parcelId(), "east", "job parcel id");
            helper.assertValueEqual(choreOf(logging.getFirst()).job().parcelRole(),
                ParcelRoles.FOREST_STAND.toString(), "job parcel role");
            helper.assertTrue(FacilityEffects.evaluation(zone.id(), ForestryContent.FORESTRY).isPresent(),
                "the forestry evaluation is published for the zone");
            Outcome outcome = runNode(level, logging.getFirst(), tree);
            helper.assertTrue(outcome instanceof Outcome.Done, "the oak tree is felled: " + outcome);
            helper.assertTrue(((Outcome.Done) outcome).made().isEmpty(),
                "logs stowed into the existing chest do not also enter the worker pack");
            Container chest = io.github.izakyl.folkways.core.item.api.Containers.at(level, chestPos)
                .orElseThrow(() -> new AssertionError("the existing chest is a container"));
            int storedLogs = 0;
            int storedOther = 0;
            for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                ItemStack stack = chest.getItem(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                if (stack.is(Items.OAK_LOG)) {
                    storedLogs += stack.getCount();
                } else {
                    storedOther += stack.getCount();
                }
            }
            helper.assertValueEqual(storedLogs, 7,
                "five felled logs settle through M21 with the east output effect capped at +40% and land in the chest");
            helper.assertValueEqual(storedOther, 0, "felling yields no secondary product");
            helper.assertTrue(keptPlans(colony).isFelled(zone.id(), tree),
                "the felled site is recorded in the plans");

            presence.refresh(level.getServer());
            List<ForestryNode> afterFell = nodes(colony, level);
            helper.assertTrue(nodesOf(afterFell, RenewalNode.class).stream()
                    .anyMatch(node -> choreOf(node).job().cell().equals(tree)),
                "the felled site asks for renewal");
            helper.assertTrue(nodesOf(afterFell, ReplantNode.class).stream()
                    .noneMatch(node -> choreOf(node).job().cell().equals(tree)),
                "replanting skips the felled site until renewal is done");
            ForestryPresence.Summary afterSummary = presence.summary(zone.id());
            helper.assertValueEqual(afterSummary.plannedHarvest(), 0, "no trees left to fell");
            helper.assertValueEqual(afterSummary.plannedRetain(), 0, "no standing trees left");
            helper.assertValueEqual(afterSummary.plannedRenewal(), 1, "one renewal slot is planned");
            helper.assertValueEqual(presence.standingPercent(zone.id()), 0,
                "actual standing drops after the only tree is felled");
            helper.assertTrue(presence.inRecovery(zone.id()), "a felled site puts the stand in recovery");
            List<Line> afterCard = presence.lines(held(colony, level, viewOf(front, level, zone.id())),
                colony.view(level));
            helper.assertValueEqual(argsOf(afterCard, "folkways.forestry.card.harvest_plan"),
                List.of("0", "0", "1"), "card numbers follow the felled stand");
            helper.assertValueEqual(argsOf(afterCard, "folkways.forestry.card.standing_percent"),
                List.of("0"), "card standing percentage drops to zero");
            List<String> afterKeys = new ArrayList<>();
            collectKeys(afterCard, afterKeys, new ArrayList<>());
            helper.assertTrue(afterKeys.contains("folkways.forestry.card.recovery_active"),
                "card shows recovery in progress: " + afterKeys);

            RenewalNode renewal = nodesOf(afterFell, RenewalNode.class).stream()
                .filter(node -> choreOf(node).job().cell().equals(tree)).findFirst().orElseThrow();
            Outcome renewed = runNode(level, renewal, tree, new ItemStack(Items.OAK_SAPLING));
            helper.assertTrue(renewed instanceof Outcome.Done, "renewal plants the site: " + renewed);
            helper.assertTrue(level.getBlockState(tree.above()).is(Blocks.OAK_SAPLING),
                "the felled site now holds an oak sapling");
            helper.assertTrue(!keptPlans(colony).isFelled(zone.id(), tree),
                "renewal clears the felled marker");

            presence.refresh(level.getServer());
            helper.assertTrue(presence.inRecovery(zone.id()),
                "a newly planted sapling keeps the stand in recovery");
            helper.assertValueEqual(presence.summary(zone.id()).plannedRenewal(), 0,
                "no renewal slot remains once the site is planted");
            helper.assertValueEqual(presence.standingPercent(zone.id()), 0,
                "the planted sapling is not yet a standing tree");

            level.setBlockAndUpdate(tree.above(), Blocks.OAK_LOG.defaultBlockState());
            level.setBlockAndUpdate(tree.above(2), Blocks.OAK_LOG.defaultBlockState());
            level.setBlockAndUpdate(tree.above(3), oakLeaf());
            presence.refresh(level.getServer());
            StandInventory grown = presence.standInventory(zone.id(), "east").orElseThrow();
            helper.assertValueEqual(grown.treeCount(), 1, "the regrown oak is read as a standing tree");
            helper.assertTrue(!presence.inRecovery(zone.id()),
                "a standing tree with no felled site clears recovery");
            helper.assertValueEqual(presence.standingPercent(zone.id()), 100,
                "actual standing is full again once the tree stands");
            List<Line> regrownCard = presence.lines(held(colony, level, viewOf(front, level, zone.id())),
                colony.view(level));
            helper.assertValueEqual(argsOf(regrownCard, "folkways.forestry.card.standing_percent"),
                List.of("100"), "card standing percentage recovers with the tree");
            List<String> regrownKeys = new ArrayList<>();
            collectKeys(regrownCard, regrownKeys, new ArrayList<>());
            helper.assertTrue(regrownKeys.contains("folkways.forestry.card.recovery_clear"),
                "card shows recovery clear again: " + regrownKeys);
        } finally {
            ForestryStyles.unpublish(zoneId(colony, level));
            FacilityEffects.source(previous);
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    private static UUID zoneId(Colony colony, ServerLevel level) {
        return ColonyFront.of(colony).zonesIn(level).stream().map(ZoneView::id).findFirst().orElse(new UUID(0L, 0L));
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void plantingFollowsPlanPatternDensityAndNurseryOnlyRaisesSaplings(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 4, 6);
        Set<BlockPos> standCells = new LinkedHashSet<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 2; z++) {
                BlockPos ground = origin.offset(x, 0, z);
                standCells.add(ground);
                level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
            }
        }
        Set<BlockPos> nurseryCells = new LinkedHashSet<>();
        for (int x = 0; x < 2; x++) {
            BlockPos ground = origin.offset(x, 0, 2);
            nurseryCells.add(ground);
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        }
        Set<BlockPos> cells = new LinkedHashSet<>(standCells);
        cells.addAll(nurseryCells);

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
                .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(50))
                .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND, standCells,
                ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("nursery", ParcelRoles.FOREST_NURSERY, nurseryCells,
                ParcelSettings.empty(), Optional.of("Nursery"))).orElseThrow();
            ForestryPresence presence = presence(colony);
            helper.assertTrue(StandPlan.economic().plantsByHand(), "timber economy plans plant by hand");
            helper.assertTrue(!StandPlan.scenic().plantsByHand(), "scenic plans leave natural regeneration");
            helper.assertTrue(StandPlan.defaults().plantsByHand(), "the default mixed plan plants by hand");
            helper.assertTrue(!StandPlan.defaults().withIntensity(30).plantsByHand(),
                "a low intensity mixed plan leans on natural regeneration");

            StandPlan strip = new StandPlan(50, 0.5D, Set.of(OAK), Set.of(), ForestryWork.SELECTION,
                ForestryWork.PLANTING, Set.of(OAK, BIRCH), 1.0D, StandPlan.PlantingPattern.STRIP_MIXED);
            presence.setPlan(zone.id(), strip);
            presence.refresh(level.getServer());
            List<ForestryNode> planned = nodes(colony, level);
            List<NurseryNode> nursery = nodesOf(planned, NurseryNode.class);
            helper.assertValueEqual(nursery.size(), 2, "the nursery parcel offers only nursery work");
            for (NurseryNode node : nursery) {
                helper.assertTrue(nurseryCells.contains(choreOf(node).job().cell()),
                    "nursery work stays on nursery cells");
                helper.assertValueEqual(choreOf(node).job().parcelId(), "nursery", "nursery parcel id");
                helper.assertValueEqual(choreOf(node).job().species(), OAK, "nursery raises the chosen sapling");
            }
            List<PlantSapling> planted = nodesOf(planned, PlantSapling.class);
            helper.assertValueEqual(planted.size(), 6, "full density plants every empty stand cell");
            Map<BlockPos, ResourceLocation> rows = new LinkedHashMap<>();
            for (PlantSapling node : planted) {
                ForestryJob job = choreOf(node).job();
                helper.assertTrue(standCells.contains(job.cell()), "planting stays on stand cells");
                helper.assertValueEqual(job.parcelId(), "stand", "planting keeps its parcel id");
                rows.put(job.cell(), job.species());
            }
            helper.assertValueEqual(rows.size(), 6, "every stand cell receives one slot");
            for (Map.Entry<BlockPos, ResourceLocation> entry : rows.entrySet()) {
                ResourceLocation expected = entry.getKey().getZ() == origin.getZ() ? BIRCH : OAK;
                helper.assertValueEqual(entry.getValue(), expected,
                    "strip mixed alternates species by z row");
            }
            helper.assertTrue(nodesOf(planned, LoggingNode.class).isEmpty(), "no tree is felled");
            helper.assertTrue(nodesOf(planned, RenewalNode.class).isEmpty(), "no felled site needs renewal");
            helper.assertTrue(planted.stream().noneMatch(node -> nurseryCells.contains(choreOf(node).job().cell())),
                "the nursery parcel never receives stand planting");

            presence.refresh(level.getServer());
            Map<BlockPos, ResourceLocation> again = new LinkedHashMap<>();
            for (PlantSapling node : nodesOf(nodes(colony, level), PlantSapling.class)) {
                again.put(choreOf(node).job().cell(), choreOf(node).job().species());
            }
            helper.assertValueEqual(again, rows, "repeated planning lays out the same slots without randomness");

            StandPlan mixedLow = new StandPlan(40, 0.5D, Set.of(OAK), Set.of(), ForestryWork.SELECTION,
                ForestryWork.MIXED, Set.of(OAK, BIRCH), 1.0D, StandPlan.PlantingPattern.MONOCULTURE_ROWS);
            presence.setPlan(zone.id(), mixedLow);
            presence.refresh(level.getServer());
            helper.assertValueEqual(nodesOf(nodes(colony, level), PlantSapling.class).size(), 0,
                "a mixed plan below the split leaves natural regeneration instead of hand planting");
            helper.assertValueEqual(nodesOf(nodes(colony, level), NurseryNode.class).size(), 2,
                "the nursery still raises saplings under natural regeneration");

            StandPlan plantedLow = mixedLow.withRegenerationMethod(ForestryWork.PLANTING);
            presence.setPlan(zone.id(), plantedLow);
            presence.refresh(level.getServer());
            List<PlantSapling> monoculture = nodesOf(nodes(colony, level), PlantSapling.class);
            helper.assertValueEqual(monoculture.size(), 6, "a planting plan plants at its full density");
            for (PlantSapling node : monoculture) {
                helper.assertValueEqual(choreOf(node).job().species(), BIRCH,
                    "single species rows use the first planned sapling everywhere");
            }

            StandPlan grouped = new StandPlan(50, 0.5D, Set.of(OAK), Set.of(), ForestryWork.SELECTION,
                ForestryWork.PLANTING, Set.of(OAK, BIRCH), 1.0D, StandPlan.PlantingPattern.GROUP_MIXED);
            presence.setPlan(zone.id(), grouped);
            presence.refresh(level.getServer());
            for (PlantSapling node : nodesOf(nodes(colony, level), PlantSapling.class)) {
                ForestryJob job = choreOf(node).job();
                int column = job.cell().getX() - origin.getX();
                helper.assertValueEqual(job.species(), column < 2 ? BIRCH : OAK,
                    "group mixed alternates species in two by two blocks");
            }

            StandPlan half = new StandPlan(50, 0.5D, Set.of(OAK), Set.of(), ForestryWork.SELECTION,
                ForestryWork.PLANTING, Set.of(OAK, BIRCH), 0.5D, StandPlan.PlantingPattern.STRIP_MIXED);
            presence.setPlan(zone.id(), half);
            presence.refresh(level.getServer());
            List<PlantSapling> halfPlanted = nodesOf(nodes(colony, level), PlantSapling.class);
            helper.assertValueEqual(halfPlanted.size(), 3, "half density plants half the six stand cells");
            Set<BlockPos> expectedCells = Set.of(origin.offset(0, 0, 0), origin.offset(1, 0, 0),
                origin.offset(2, 0, 0));
            Set<BlockPos> actualCells = new LinkedHashSet<>();
            for (PlantSapling node : halfPlanted) {
                actualCells.add(choreOf(node).job().cell());
                helper.assertValueEqual(choreOf(node).job().species(), BIRCH,
                    "the first strip row takes the first species");
            }
            helper.assertValueEqual(actualCells, expectedCells, "half density slots are deterministic cells");

            StandPlan natural = half.withRegenerationMethod(ForestryWork.NATURAL);
            presence.setPlan(zone.id(), natural);
            presence.refresh(level.getServer());
            helper.assertValueEqual(nodesOf(nodes(colony, level), PlantSapling.class).size(), 0,
                "a natural regeneration plan never plants by hand");
            helper.assertValueEqual(nodesOf(nodes(colony, level), NurseryNode.class).size(), 2,
                "the nursery keeps working on its own cells");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void plansMarkersPersistAndWorkContinuesAfterReload(GameTestHelper helper) throws Exception {
        UUID sampleZone = UUID.randomUUID();
        BlockPos sampleCell = new BlockPos(4, 5, 6);
        BlockPos otherCell = new BlockPos(8, 9, 10);
        StandPlan samplePlan = new StandPlan(45, 0.55D, Set.of(OAK), Set.of(BIRCH),
            ForestryWork.SELECTION, ForestryWork.PLANTING, Set.of(OAK), 0.2D,
            StandPlan.PlantingPattern.STRIP_MIXED);
        ForestryPlans raw = new ForestryPlans();
        raw.setPlan(sampleZone, samplePlan);
        raw.setSelected(sampleZone, sampleCell, true);
        raw.setSelected(sampleZone, otherCell, true);
        raw.setRetained(sampleZone, sampleCell, true);
        raw.setExcluded(sampleZone, otherCell, true);
        raw.markFelled(sampleZone, otherCell);
        ForestryPlans loaded = ForestryPlans.load(raw.save());
        helper.assertValueEqual(loaded.plan(sampleZone), samplePlan, "the plan survives save and load");
        helper.assertTrue(loaded.isSelected(sampleZone, sampleCell), "selection marker survives save and load");
        helper.assertTrue(loaded.isSelected(sampleZone, otherCell), "both selection markers survive save and load");
        helper.assertTrue(loaded.isRetained(sampleZone, sampleCell), "retained marker survives save and load");
        helper.assertTrue(loaded.isExcluded(sampleZone, otherCell), "exclusion marker survives save and load");
        helper.assertTrue(loaded.isFelled(sampleZone, otherCell), "felled site survives save and load");
        loaded.retainSelected(Map.of(sampleZone, Set.of(sampleCell)));
        helper.assertTrue(!loaded.isSelected(sampleZone, otherCell),
            "selection markers outside the present cells are dropped");
        loaded.clearSelected(sampleZone, sampleCell);
        helper.assertTrue(!loaded.isSelected(sampleZone, sampleCell), "selection can be cleared");

        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 3, 8);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            BlockPos ground = origin.offset(x, 0, 0);
            cells.add(ground);
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        }
        BlockPos oakA = origin.offset(0, 0, 0);
        BlockPos oakB = origin.offset(2, 0, 0);
        oakTree(level, oakA);
        oakTree(level, oakB);

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
                .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(50))
                .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND, cells,
                ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
            ForestryPresence presence = presence(colony);
            StandPlan plan = new StandPlan(50, 0.5D, Set.of(OAK), Set.of(), ForestryWork.SELECTION,
                ForestryWork.PLANTING, Set.of(OAK), 0.25D, StandPlan.PlantingPattern.MONOCULTURE_ROWS);
            presence.setPlan(zone.id(), plan);
            presence.refresh(level.getServer());

            List<ForestryNode> marked = nodes(colony, level);
            SelectTree mark = nodesOf(marked, SelectTree.class).getFirst();
            BlockPos chosen = choreOf(mark).job().cell();
            helper.assertValueEqual(chosen, oakA, "the first oak in deterministic order is chosen");
            Outcome markOutcome = runNode(level, mark, chosen);
            helper.assertTrue(markOutcome instanceof Outcome.Done, "the chosen tree is marked: " + markOutcome);
            helper.assertTrue(keptPlans(colony).isSelected(zone.id(), chosen),
                "the selection marker reaches the kept plan store");

            ForestryPresence reloaded = new ForestryPresence(colony, level.getServer());
            reloaded.refresh(level.getServer());
            helper.assertTrue(reloaded.selectedTrees(zone.id()).contains(chosen),
                "a reloaded presence reads the selected marker back");
            List<ForestryNode> reloadedGoals = nodes(reloaded, colony, level);
            helper.assertTrue(nodesOf(reloadedGoals, SelectTree.class).stream()
                    .noneMatch(node -> choreOf(node).job().cell().equals(chosen)),
                "a reloaded presence does not offer a second mark for the selected tree");
            List<LoggingNode> reloadedLogging = nodesOf(reloadedGoals, LoggingNode.class);
            helper.assertValueEqual(reloadedLogging.size(), 1, "the felling work is offered after reload");
            helper.assertValueEqual(choreOf(reloadedLogging.getFirst()).job().cell(), chosen,
                "the reloaded felling job targets the selected tree");

            Outcome felled = runNode(level, reloadedLogging.getFirst(), chosen);
            helper.assertTrue(felled instanceof Outcome.Done, "the selected oak is felled: " + felled);
            ForestryPlans afterFell = keptPlans(colony);
            helper.assertTrue(afterFell.isFelled(zone.id(), chosen), "the felled marker is kept");
            helper.assertTrue(!afterFell.isSelected(zone.id(), chosen),
                "felling clears the selection marker");

            reloaded.refresh(level.getServer());
            List<ForestryNode> afterFellGoals = nodes(reloaded, colony, level);
            List<RenewalNode> renewal = nodesOf(afterFellGoals, RenewalNode.class);
            helper.assertValueEqual(renewal.size(), 1, "the reloaded stand offers renewal at the felled site");
            helper.assertValueEqual(choreOf(renewal.getFirst()).job().cell(), chosen,
                "renewal targets the felled tree cell");
            helper.assertTrue(reloaded.inRecovery(zone.id()), "the reloaded stand is in recovery");
            helper.assertTrue(level.getBlockState(oakB.above()).is(Blocks.OAK_LOG),
                "the retained standing oak is untouched by the plan");
            StandInventory inventory = reloaded.standInventory(zone.id(), "stand").orElseThrow();
            helper.assertValueEqual(inventory.treeCount(), 1, "one oak still stands after the harvest");
            helper.assertValueEqual(inventory.trees().getFirst().root(), oakB,
                "the standing tree is the second oak in order");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }
}
