package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.Schema;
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
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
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
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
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
public final class ForestryGameTests {

    private static final ResourceLocation OAK = ResourceLocation.withDefaultNamespace("oak_sapling");
    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ForestryGameTests.class);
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

    private static BlockState leaf() {
        return Blocks.OAK_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, false);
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

    private static List<ForestryNode> nodes(Colony colony, ServerLevel level) {
        List<ForestryNode> found = new ArrayList<>();
        for (Grown goal : presence(colony).goals(colony.view(level))) {
            for (Node node : goal.nodes()) {
                if (node instanceof ForestryNode forestry) {
                    found.add(forestry);
                }
            }
        }
        return found;
    }

    private static <T extends ForestryNode> List<T> nodesOf(Colony colony, ServerLevel level, Class<T> kind) {
        return nodes(colony, level).stream().filter(kind::isInstance).map(kind::cast).toList();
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

    private static HoldingKind.Held held(Colony colony, ServerLevel level, ZoneView zone) {
        return new HoldingKind.Held(colony, zone.id(), zone.delegation(),
            WorldPos.of(level, zone.cells().iterator().next()), Optional.of(zone), Optional.empty(),
            ColonyFront.of(colony).drawn(zone.id()).orElseGet(ColonySettings::empty));
    }

    private static void collectTagKeys(CompoundTag tag, Set<String> keys) {
        for (String key : tag.getAllKeys()) {
            keys.add(key);
            Tag value = tag.get(key);
            if (value instanceof CompoundTag child) {
                collectTagKeys(child, keys);
            } else if (value instanceof ListTag list) {
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i) instanceof CompoundTag child) {
                        collectTagKeys(child, keys);
                    }
                }
            }
        }
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void nurseryReplantingLoggingAndRenewalWorkOnOneStand(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 3, 2, 5);
        BlockPos treeCell = origin.offset(0, 0, 0);
        BlockPos emptyCell = origin.offset(1, 0, 0);
        BlockPos saplingCell = origin.offset(2, 0, 0);
        BlockPos skidCell = origin.offset(3, 0, 0);
        BlockPos nurseryCell = origin.offset(0, 0, 1);
        for (BlockPos ground : List.of(treeCell, emptyCell, saplingCell, skidCell, nurseryCell)) {
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(treeCell.above(), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(treeCell.above(2), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(treeCell.above(3), leaf());
        level.setBlockAndUpdate(saplingCell.above(), Blocks.OAK_SAPLING.defaultBlockState());
        Set<BlockPos> standCells = new LinkedHashSet<>(List.of(treeCell, emptyCell, saplingCell, skidCell));
        Set<BlockPos> cells = new LinkedHashSet<>(standCells);
        cells.add(nurseryCell);

        Colony colony = io.github.izakyl.folkways.core.colony.api.Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
                .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(100))
                .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
            helper.assertTrue(front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND,
                standCells, ParcelSettings.empty(), Optional.of("Stand"))).isPresent(), "stand parcel kept");
            helper.assertTrue(front.addParcel(level, zone.id(), new Parcel("nursery", ParcelRoles.FOREST_NURSERY,
                Set.of(nurseryCell), ParcelSettings.empty(), Optional.of("Nursery"))).isPresent(),
                "nursery parcel kept");

            ForestryPresence presence = presence(colony);
            presence.refresh(level.getServer());
            ZoneView view = ColonyFront.of(colony).zonesIn(level).stream()
                .filter(found -> found.id().equals(zone.id())).findFirst().orElseThrow();

            ForestryStyles.Reading reading = ForestryStyles.read(level, view, 0, ForestryStyles.MECHANISMS);
            helper.assertValueEqual(reading.metrics().treeCount(), 1, "one rooted oak tree is counted");
            helper.assertValueEqual(reading.metrics().saplingCount(), 1, "one planted sapling is counted");
            helper.assertValueEqual(reading.metrics().nurseryCells(), 1, "one nursery cell is counted");
            helper.assertTrue(Math.abs(reading.metrics().self().of("stand_cells").orElseThrow().value() - 4.0D)
                < 1.0E-9D, "four stand cells are counted");
            helper.assertValueEqual(reading.evaluation().style().matched().orElseThrow(), "economic",
                "full intensity matches the economic forest style");
            Set<String> metricNames = new LinkedHashSet<>(reading.metrics().self().all().keySet());
            helper.assertTrue(metricNames.equals(Set.of("intensity_ratio", "tree_count", "species_kinds",
                "species_min_count", "sapling_count", "nursery_cells", "stand_cells", "canopy_layers",
                "understory_kinds", "light_gap_cells", "trail_cells", "trail_run", "trail_amenities",
                "birdhouse_mix")), "only the forestry style metrics exist: " + metricNames);

            List<NurseryNode> nursery = nodesOf(colony, level, NurseryNode.class);
            List<ReplantNode> replanting = nodesOf(colony, level, ReplantNode.class);
            List<LoggingNode> logging = nodesOf(colony, level, LoggingNode.class);
            helper.assertValueEqual(nursery.size(), 1, "one nursery job is offered");
            helper.assertValueEqual(choreOf(nursery.getFirst()).job().cell(), nurseryCell, "nursery cell");
            helper.assertValueEqual(choreOf(nursery.getFirst()).job().parcelId(), "nursery", "nursery parcel id");
            helper.assertTrue(choreOf(nursery.getFirst()).job().parcelRole()
                .equals(ParcelRoles.FOREST_NURSERY.toString()), "nursery uses the forest nursery role");
            helper.assertTrue(replanting.stream().anyMatch(node -> choreOf(node).job().cell().equals(emptyCell)),
                "the empty stand cell asks for replanting: " + replanting.size());
            helper.assertValueEqual(logging.size(), 1, "the matching oak tree is offered for logging");
            ForestryNode.Chore logChore = choreOf(logging.getFirst());
            helper.assertValueEqual(logChore.job().cell(), treeCell, "logging is rooted at the tree cell");
            helper.assertValueEqual(logChore.job().cells().size(), 2, "both oak logs belong to the trunk");
            helper.assertValueEqual(logChore.job().canopy().size(), 1, "the oak leaf is the canopy");
            helper.assertValueEqual(logChore.job().parcelId(), "stand", "logging keeps its parcel id");
            helper.assertTrue(logChore.job().parcelRole().equals(ParcelRoles.FOREST_STAND.toString()),
                "logging keeps its forest stand role");

            // Nursery: plant the target sapling into the nursery cell.
            NurseryNode nurseryNode = nursery.getFirst();
            Body nurseryBody = PersonBody.RESIDENT.get().create(level);
            nurseryBody.mob().setPos(nurseryCell.getX() + .5, nurseryCell.getY() + 1, nurseryCell.getZ() + .5);
            try {
                helper.assertTrue(nurseryNode.planned(level).isEmpty(), "nursery work can be planned");
                Outcome outcome = Commit.run(level, nurseryNode,
                    worker(nurseryBody, new ItemStack(Items.OAK_SAPLING)));
                helper.assertTrue(outcome instanceof Outcome.Done, "the nursery sapling is planted: " + outcome);
                nurseryNode.ended(level, new Ending.Done());
            } finally {
                nurseryBody.mob().discard();
            }
            helper.assertTrue(level.getBlockState(nurseryCell.above()).is(Blocks.OAK_SAPLING),
                "the nursery cell now holds an oak sapling");

            // Replanting: fill the empty stand cell.
            ReplantNode replantNode = replanting.stream()
                .filter(node -> choreOf(node).job().cell().equals(emptyCell)).findFirst().orElseThrow();
            Body replantBody = PersonBody.RESIDENT.get().create(level);
            replantBody.mob().setPos(emptyCell.getX() + .5, emptyCell.getY() + 1, emptyCell.getZ() + .5);
            try {
                helper.assertTrue(replantNode.planned(level).isEmpty(), "replanting can be planned");
                Outcome outcome = Commit.run(level, replantNode,
                    worker(replantBody, new ItemStack(Items.OAK_SAPLING)));
                helper.assertTrue(outcome instanceof Outcome.Done, "the empty stand cell is replanted: " + outcome);
                replantNode.ended(level, new Ending.Done());
            } finally {
                replantBody.mob().discard();
            }
            helper.assertTrue(level.getBlockState(emptyCell.above()).is(Blocks.OAK_SAPLING),
                "the empty stand cell now holds an oak sapling");

            // Logging: cut the oak tree and settle its logs through M21.
            LoggingNode loggingNode = logging.getFirst();
            Body loggingBody = PersonBody.RESIDENT.get().create(level);
            loggingBody.mob().setPos(emptyCell.getX() + .5, emptyCell.getY() + 1, emptyCell.getZ() + .5);
            try {
                helper.assertTrue(loggingNode.planned(level).isEmpty(), "logging can be planned");
                Outcome outcome = Commit.run(level, loggingNode, worker(loggingBody));
                helper.assertTrue(outcome instanceof Outcome.Done, "the oak tree is felled: " + outcome);
                int oakLogs = ((Outcome.Done) outcome).made().stream()
                    .filter(stack -> stack.is(Items.OAK_LOG)).mapToInt(ItemStack::getCount).sum();
                helper.assertValueEqual(oakLogs, 2, "both oak logs come back from the felling");
                loggingNode.ended(level, new Ending.Done());
            } finally {
                loggingBody.mob().discard();
            }
            helper.assertTrue(level.getBlockState(treeCell.above()).isAir(), "the lower log is gone");
            helper.assertTrue(level.getBlockState(treeCell.above(2)).isAir(), "the upper log is gone");
            helper.assertTrue(level.getBlockState(treeCell.above(3)).isAir(), "the canopy leaf is gone");
            helper.assertTrue(colony.kept(ForestryContent.ID).contains("plans"),
                "the felled marker is written to the colony keep");

            presence.refresh(level.getServer());
            List<RenewalNode> renewal = nodesOf(colony, level, RenewalNode.class);
            helper.assertTrue(renewal.stream().anyMatch(node -> choreOf(node).job().cell().equals(treeCell)),
                "the felled site asks for renewal: " + renewal.size());
            helper.assertTrue(nodesOf(colony, level, ReplantNode.class).stream()
                .noneMatch(node -> choreOf(node).job().cell().equals(treeCell)),
                "replanting skips the felled site until renewal is done");
            RenewalNode renewalNode = renewal.stream()
                .filter(node -> choreOf(node).job().cell().equals(treeCell)).findFirst().orElseThrow();
            Body renewalBody = PersonBody.RESIDENT.get().create(level);
            renewalBody.mob().setPos(treeCell.getX() + .5, treeCell.getY() + 1, treeCell.getZ() + .5);
            try {
                helper.assertTrue(renewalNode.planned(level).isEmpty(), "renewal can be planned");
                Outcome outcome = Commit.run(level, renewalNode,
                    worker(renewalBody, new ItemStack(Items.OAK_SAPLING)));
                helper.assertTrue(outcome instanceof Outcome.Done, "the felled site is renewed: " + outcome);
                renewalNode.ended(level, new Ending.Done());
            } finally {
                renewalBody.mob().discard();
            }
            helper.assertTrue(level.getBlockState(treeCell.above()).is(Blocks.OAK_SAPLING),
                "renewal plants the target sapling on the felled site");

            // With a standing tree, lower intensity reads a quarter ratio and matches the scenic style.
            level.setBlockAndUpdate(treeCell.above(), Blocks.OAK_LOG.defaultBlockState());
            front.setDrawn(zone.id(), front.drawn(zone.id()).orElseThrow()
                .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(25)));
            ZoneView lowView = front.zonesIn(level).stream().filter(found -> found.id().equals(zone.id()))
                .findFirst().orElseThrow();
            ForestryStyles.Reading low = ForestryStyles.read(level, lowView, 0, ForestryStyles.MECHANISMS);
            helper.assertTrue(Math.abs(low.metrics().self().of("intensity_ratio").orElseThrow().value() - 0.25D)
                < 1.0E-9D, "intensity 25 reads as a quarter ratio");
            helper.assertValueEqual(low.evaluation().style().matched().orElseThrow(), "scenic",
                "low intensity with a standing tree matches the scenic forest style");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void skiddingCollectsFallenLogsAndTheCardShowsPlanStandAndWork(GameTestHelper helper)
            throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 2, 2, 5);
        BlockPos ground = origin.offset(0, 0, 0);
        level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        ItemEntity dropped = new ItemEntity(level, ground.getX() + .5, ground.getY() + 1.0, ground.getZ() + .5,
            new ItemStack(Items.OAK_LOG, 1));
        level.addFreshEntity(dropped);
        Set<BlockPos> cells = Set.of(ground);

        Colony colony = io.github.izakyl.folkways.core.colony.api.Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK));
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
            ForestryPresence presence = presence(colony);
            presence.refresh(level.getServer());
            List<SkidNode> skid = nodesOf(colony, level, SkidNode.class);
            helper.assertValueEqual(skid.size(), 1, "one fallen log offers skidding");
            ForestryNode.Chore chore = choreOf(skid.getFirst());
            helper.assertValueEqual(chore.job().cell(), ground, "skidding belongs to the ground cell");
            BlockPos itemPos = dropped.blockPosition();
            helper.assertTrue(chore.job().cells().contains(itemPos), "skidding targets the fallen log position");
            helper.assertTrue(chore.job().parcelId().equals(ParcelRoles.FOREST_STAND.toString())
                    || chore.job().parcelId().equals("default"),
                "skidding keeps its parcel scope: " + chore.job().parcelId());

            Body body = PersonBody.RESIDENT.get().create(level);
            body.mob().setPos(ground.getX() + .5, ground.getY() + 1, ground.getZ() + .5);
            try {
                helper.assertTrue(skid.getFirst().planned(level).isEmpty(), "skidding can be planned");
                Outcome outcome = Commit.run(level, skid.getFirst(), worker(body));
                helper.assertTrue(outcome instanceof Outcome.Done, "the fallen log is collected: " + outcome);
                int logs = ((Outcome.Done) outcome).made().stream()
                    .filter(stack -> stack.is(Items.OAK_LOG)).mapToInt(ItemStack::getCount).sum();
                helper.assertValueEqual(logs, 1, "the settled log enters the worker pack");
                skid.getFirst().ended(level, new Ending.Done());
            } finally {
                body.mob().discard();
            }
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(ground),
                entity -> entity.isAlive() && !entity.isRemoved()).isEmpty(), "the item entity is gone");

            // Observe and render the card lines.
            List<String> keys = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            ZoneView view = front.zonesIn(level).stream().filter(found -> found.id().equals(zone.id()))
                .findFirst().orElseThrow();
            presence.refresh(level.getServer());
            ZoneView refreshed = front.zonesIn(level).stream().filter(found -> found.id().equals(zone.id()))
                .findFirst().orElseThrow();
            collectKeys(presence.lines(held(colony, level, refreshed), colony.view(level)), keys, texts);
            helper.assertTrue(keys.contains("folkways.forestry.card.plan"), "card shows the plan: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.renew_on"), "card shows renewal on: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.stand"), "card shows the stand: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.work"), "card shows work counts: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.migrated_zone") == false,
                "a new forest is not marked as migrated");
            helper.assertTrue(keys.stream().anyMatch(key -> key.startsWith("folkways.forestry.card.")),
                "forestry card lines are translated");
            helper.assertTrue(view.cells().equals(cells), "zone cells stay unchanged");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void legacySaplingFarmMigratesOnceAndKeepsSettingsParcelsAndStorage(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 2, 5);
        BlockPos treeCell = origin.offset(0, 0, 0);
        BlockPos oldNurseryCell = origin.offset(1, 0, 0);
        BlockPos lateTreeCell = origin.offset(0, 0, 1);
        BlockPos wheatCell = origin.offset(2, 0, 0);
        for (BlockPos ground : List.of(treeCell, oldNurseryCell, lateTreeCell)) {
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(treeCell.above(), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(treeCell.above(2), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(treeCell.above(3), leaf());
        level.setBlockAndUpdate(wheatCell, Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(wheatCell.above(), Blocks.WHEAT.defaultBlockState()
            .setValue(net.minecraft.world.level.block.CropBlock.AGE, 7));
        Set<BlockPos> farmCells = new LinkedHashSet<>(List.of(treeCell, oldNurseryCell));
        Set<BlockPos> treeCells = Set.of(treeCell);
        Set<BlockPos> nurseryCells = Set.of(oldNurseryCell);
        Set<BlockPos> lateCells = Set.of(lateTreeCell);
        Set<BlockPos> wheatCells = Set.of(wheatCell);

        Colony colony = io.github.izakyl.folkways.core.colony.api.Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings oldSettings = ColonySettings.empty()
                .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
                .with("clear_grass", new ColonySettings.Value.Flag(false));
            ColonyZone oldZone = front.addZone(level, FarmingContent.PLOT, farmCells, oldSettings).orElseThrow();
            front.addParcel(level, oldZone.id(), new Parcel("old_stand", ParcelRoles.CROP_PLOT, treeCells,
                ParcelSettings.empty().withChoice(ForestryContent.CROP, OAK), Optional.of("Old Trees")))
                .orElseThrow();
            front.addParcel(level, oldZone.id(), new Parcel("old_nursery", ParcelRoles.PLANT_NURSERY,
                nurseryCells, ParcelSettings.empty(), Optional.of("Old Nursery"))).orElseThrow();
            ColonyZone lateZone = front.addZone(level, FarmingContent.PLOT, lateCells, oldSettings).orElseThrow();
            ColonyZone wheatZone = front.addZone(level, FarmingContent.PLOT, wheatCells,
                ColonySettings.empty().with(ForestryContent.CROP, new ColonySettings.Value.Choice(WHEAT)))
                .orElseThrow();

            ForestryPresence presence = presence(colony);
            presence.refresh(level.getServer());

            ZoneView migrated = front.zonesIn(level).stream().filter(zone -> zone.id().equals(oldZone.id()))
                .findFirst().orElseThrow();
            helper.assertValueEqual(migrated.delegation(), ForestryContent.FORESTRY,
                "the old sapling farm becomes a forestry zone");
            helper.assertTrue(migrated.cells().equals(farmCells), "the migrated zone keeps its bounds");
            helper.assertValueEqual(migrated.parcelSettings().choice(ForestryContent.CROP), OAK,
                "the tree species setting is kept");
            helper.assertTrue(!migrated.parcelSettings().flag("clear_grass"),
                "unknown legacy settings survive the move");
            helper.assertValueEqual(migrated.parcelSettings().count(ForestryContent.INTENSITY), 50,
                "new intensity setting takes its default");
            helper.assertTrue(migrated.parcelSettings().flag(ForestryContent.RENEW),
                "new renewal setting takes its default");
            List<Parcel> movedParcels = migrated.parts().explicitParcels();
            helper.assertValueEqual(movedParcels.size(), 2, "both explicit parcels are kept");
            Parcel movedStand = movedParcels.stream().filter(parcel -> parcel.id().equals("old_stand"))
                .findFirst().orElseThrow();
            helper.assertValueEqual(movedStand.role(), ParcelRoles.FOREST_STAND,
                "the crop plot parcel maps to a forest stand");
            helper.assertTrue(movedStand.cells().equals(treeCells), "the stand parcel keeps its cells");
            helper.assertValueEqual(movedStand.name(), Optional.of("Old Trees"), "the parcel name is kept");
            helper.assertValueEqual(movedStand.settings().choice(ForestryContent.CROP), OAK,
                "the parcel's own crop setting is kept");
            Parcel movedNursery = movedParcels.stream().filter(parcel -> parcel.id().equals("old_nursery"))
                .findFirst().orElseThrow();
            helper.assertValueEqual(movedNursery.role(), ParcelRoles.FOREST_NURSERY,
                "the plant nursery parcel maps to a forest nursery");
            helper.assertTrue(movedNursery.cells().equals(nurseryCells), "the nursery parcel keeps its cells");
            helper.assertValueEqual(movedNursery.name(), Optional.of("Old Nursery"), "the nursery name is kept");

            ZoneView late = front.zonesIn(level).stream().filter(zone -> zone.id().equals(lateZone.id()))
                .findFirst().orElseThrow();
            helper.assertValueEqual(late.delegation(), FarmingContent.PLOT,
                "a sapling farm with no tree stays a farm on the first migration");
            ZoneView wheat = front.zonesIn(level).stream().filter(zone -> zone.id().equals(wheatZone.id()))
                .findFirst().orElseThrow();
            helper.assertValueEqual(wheat.delegation(), FarmingContent.PLOT,
                "an ordinary wheat farm is untouched");

            Reader kept = Reader.of(colony.kept(ForestryContent.ID));
            CompoundTag savedPlans = kept.blob("plans").orElseThrow(
                () -> new AssertionError("the forestry plan store is kept"));
            Reader plans = Reader.of(savedPlans);
            helper.assertValueEqual(plans.integer("format").orElse(0), ForestryPlans.FORMAT,
                "the plan store carries the current forestry format");
            Reader migration = plans.child("migration").orElseThrow();
            helper.assertTrue(migration.flag("done").orElse(false), "the one-time migration is marked done");
            boolean playersOnline = !level.getServer().getPlayerList().getPlayers().isEmpty();
            helper.assertValueEqual(migration.flag("notified").orElse(false), playersOnline,
                "the migration notice stays pending until a player is online");
            List<Reader> migratedZones = migration.children("zones");
            helper.assertValueEqual(migratedZones.size(), 1, "only the tree-bearing sapling farm is recorded");
            Reader entry = migratedZones.getFirst();
            helper.assertValueEqual(entry.uuid("zone").orElseThrow(), oldZone.id(),
                "the migrated zone id is recorded");
            helper.assertValueEqual(entry.id("species").orElseThrow(), OAK, "the migrated species is recorded");
            helper.assertValueEqual(entry.integer("cells").orElse(0), farmCells.size(),
                "the migrated cell count is recorded");
            helper.assertValueEqual(entry.integer("parcels").orElse(0), 2, "the migrated parcel count is recorded");

            // Later planting a tree in another sapling farm must not trigger another migration.
            level.setBlockAndUpdate(lateTreeCell.above(), Blocks.OAK_LOG.defaultBlockState());
            presence.refresh(level.getServer());
            ZoneView stillFarm = front.zonesIn(level).stream().filter(zone -> zone.id().equals(lateZone.id()))
                .findFirst().orElseThrow();
            helper.assertValueEqual(stillFarm.delegation(), FarmingContent.PLOT,
                "a later tree does not re-run the one-time migration");
            Reader after = Reader.of(Reader.of(colony.kept(ForestryContent.ID)).blob("plans").orElseThrow());
            helper.assertValueEqual(after.child("migration").orElseThrow().children("zones").size(), 1,
                "the migration record still names only the original zone");

            // The migrated zone's card traces the migration.
            List<String> keys = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            collectKeys(presence.lines(held(colony, level, migrated), colony.view(level)), keys, texts);
            helper.assertTrue(keys.contains("folkways.forestry.card.migrated_zone"),
                "the migrated zone card names the migration: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.plan"), "the migrated card shows its plan");
            helper.assertTrue(keys.contains("folkways.forestry.card.stand"), "the migrated card shows its stand");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void noTreeAgeSurvivalOrDiameterFieldsExistAndPlansRoundTrip(GameTestHelper helper) {
        List<String> settingKeys = ForestryContent.schema().settings().stream().map(Schema.Setting::key).toList();
        helper.assertValueEqual(settingKeys, List.of("crop", "intensity", "renew"),
            "forestry settings keep only species, intensity and renewal");

        ForestryPlans fresh = new ForestryPlans();
        CompoundTag freshTag = fresh.save();
        Set<String> freshTop = Reader.of(freshTag).keys();
        helper.assertTrue(freshTop.contains("format") && freshTop.contains("migration")
            && freshTop.contains("felled") && freshTop.contains("configured_plans"),
            "a fresh plan store keeps only format, migration, felled and configured plans: " + freshTop);

        UUID zone = UUID.randomUUID();
        BlockPos site = new BlockPos(3, 4, 5);
        List<ForestryPlans.Migrated> entries = List.of(new ForestryPlans.Migrated(zone,
            ResourceLocation.withDefaultNamespace("overworld"), ForestryContent.OAK_SAPLING, 4, 2));
        ForestryPlans plans = new ForestryPlans();
        plans.markFelled(zone, site);
        plans.markConfigured(zone);
        plans.markMigrationDone(1234L, entries);
        CompoundTag saved = plans.save();
        ForestryPlans loaded = ForestryPlans.load(saved);
        helper.assertTrue(loaded.migrationDone(), "migration done survives save and load");
        helper.assertTrue(!loaded.notified(), "an unnotified migration stays pending");
        helper.assertValueEqual(loaded.migrationCount(), 1, "one migrated zone survives save and load");
        helper.assertTrue(loaded.migratedZone(zone), "the migrated zone id survives save and load");
        helper.assertValueEqual(loaded.migrationOf(zone).orElseThrow().species(), ForestryContent.OAK_SAPLING,
            "the migrated species survives save and load");
        helper.assertTrue(loaded.isFelled(zone, site), "the felled site survives save and load");
        helper.assertTrue(loaded.isConfigured(zone), "the configured management marker survives save and load");
        loaded.clearFelled(zone, site);
        helper.assertTrue(!loaded.isFelled(zone, site), "renewal clears the felled marker");
        loaded.markNotified();
        helper.assertTrue(loaded.notified(), "notifying marks the migration notified");
        loaded.retainFelled(Map.of());
        helper.assertTrue(!loaded.isFelled(zone, site), "stale felled markers are dropped");

        Set<String> allKeys = new LinkedHashSet<>();
        collectTagKeys(saved, allKeys);
        helper.assertTrue(allKeys.stream().noneMatch(key -> key.contains("age") || key.contains("survival")
            || key.contains("dbh") || key.contains("diameter")),
            "no tree age, survival rate or trunk diameter field is stored: " + allKeys);
        helper.succeed();
    }
}
