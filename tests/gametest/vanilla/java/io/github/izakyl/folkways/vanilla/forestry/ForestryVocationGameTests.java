package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.item.api.Goods;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.resident.api.WorkPriorities;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.vocation.api.Keenness;
import io.github.izakyl.folkways.core.vocation.api.Vocation;
import io.github.izakyl.folkways.core.vocation.api.VocationGroup;
import io.github.izakyl.folkways.core.vocation.api.Vocations;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.forestry.stand.ForestryWork;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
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
public final class ForestryVocationGameTests {

    private static final ResourceLocation OAK = ResourceLocation.withDefaultNamespace("oak_sapling");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ForestryVocationGameTests.class);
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

    private static void oakTree(ServerLevel level, BlockPos root) {
        level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(root.above(), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(2), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(3), leaf());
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

    private static <T extends ForestryNode> List<T> nodesOf(List<ForestryNode> nodes, Class<T> kind) {
        return nodes.stream().filter(kind::isInstance).map(kind::cast).toList();
    }

    private static HoldingKind.Held held(Colony colony, ServerLevel level, ZoneView zone) {
        return new HoldingKind.Held(colony, zone.id(), zone.delegation(),
            WorldPos.of(level, zone.cells().iterator().next()), Optional.of(zone), Optional.empty(),
            ColonyFront.of(colony).drawn(zone.id()).orElseGet(ColonySettings::empty));
    }

    private static ZoneView viewOf(ColonyFront front, ServerLevel level, java.util.UUID id) {
        return front.zonesIn(level).stream().filter(found -> found.id().equals(id)).findFirst().orElseThrow();
    }

    private static void collectKeys(List<Line> lines, List<String> keys) {
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys);
            }
        }
    }

    private static void walk(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys);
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

    private static ColonyZone stand(ColonyFront front, ServerLevel level, Set<BlockPos> cells, int intensity)
            throws Exception {
        ColonySettings settings = ColonySettings.empty()
            .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
            .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(intensity))
            .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
        ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings).orElseThrow();
        front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND,
            cells, ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
        return zone;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void forestryVocationOwnsForestryWorkAndOutranksFarming(GameTestHelper helper) throws Exception {
        Vocation forestry = ForestryContent.trade();
        helper.assertValueEqual(forestry.id(), ForestryContent.VOCATION, "forestry trade has its own id");
        helper.assertTrue(!forestry.id().equals(FarmingContent.VOCATION),
            "forestry no longer reuses the farming trade");
        helper.assertValueEqual(forestry.group(), VocationGroup.GATHERING, "forestry sits under gathering");
        helper.assertValueEqual(forestry.defaultPriority(), Keenness.SECOND,
            "forestry starts ahead of the usual third rank");
        Vocation farming = Vocations.required(FarmingContent.VOCATION);
        helper.assertTrue(forestry.defaultPriority().ordinal() < farming.defaultPriority().ordinal(),
            "a resident licensed for both prefers forestry over farming");
        WorkPriorities.Rule usual = WorkPriorities.defaults(ForestryContent.VOCATION);
        helper.assertTrue(usual.allowed() && usual.priority() == Keenness.SECOND,
            "new residents take forestry at the second rank by default");
        helper.assertTrue(forestry.kit().stream().anyMatch(spec -> Goods.matches(new ItemStack(Items.IRON_AXE), spec)),
            "the forestry kit carries axes");

        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 2, 2, 5);
        BlockPos root = origin;
        oakTree(level, root);
        Set<BlockPos> cells = Set.of(root);
        Colony colony = io.github.izakyl.folkways.core.colony.api.Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = stand(front, level, cells, 100);
            ForestryPresence presence = presence(colony);
            presence.refresh(level.getServer());
            List<ForestryNode> offered = nodes(colony, level);
            helper.assertTrue(!offered.isEmpty(), "the forest offers work");
            for (ForestryNode node : offered) {
                helper.assertValueEqual(node.spec().vocation().orElseThrow().id(), ForestryContent.VOCATION,
                    "every forestry node belongs to the forester vocation: " + node.getClass().getSimpleName());
            }
            List<LoggingNode> logging = nodesOf(offered, LoggingNode.class);
            helper.assertValueEqual(logging.size(), 1, "one oak is offered for felling");
            List<InspectStandNode> inspecting = nodesOf(offered, InspectStandNode.class);
            helper.assertValueEqual(inspecting.size(), 1, "a forester patrol of the stand is offered");
            helper.assertValueEqual(presence.visibility(zone.id()).harvest(), ForestryPresence.HarvestLimit.ACTIVE,
                "the active harvest plan reports ready trees");

            SelectTree mark = nodesOf(offered, SelectTree.class).stream()
                .filter(node -> choreOf(node).job().cell().equals(root)).findFirst().orElseThrow();
            Outcome marked = runNode(level, mark, root);
            helper.assertTrue(marked instanceof Outcome.Done, "marking the chosen tree finishes: " + marked);
            helper.assertValueEqual(((Outcome.Done) marked).xp().orElseThrow().vocation().id(),
                ForestryContent.VOCATION, "marking accrues forestry experience");
            Outcome patrol = runNode(level, inspecting.getFirst(), root);
            helper.assertTrue(patrol instanceof Outcome.Done, "the patrol finishes: " + patrol);
            Xp xp = ((Outcome.Done) patrol).xp().orElseThrow();
            helper.assertValueEqual(xp.vocation().id(), ForestryContent.VOCATION, "patrol accrues forestry experience");

            List<Line> card = presence.lines(held(colony, level, viewOf(front, level, zone.id())),
                colony.view(level));
            List<String> keys = new ArrayList<>();
            collectKeys(card, keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.current_work"),
                "card shows the current work line: " + keys);
            helper.assertTrue(keys.contains("folkways.doing.folkways_vanilla.inspecting"),
                "card names the forester's patrol among current work: " + keys);
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void cardShowsHealthProgressAtmosphereReasonsAndForesterPrompt(GameTestHelper helper)
            throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 5, 2, 5);
        BlockPos treeA = origin;
        BlockPos treeB = origin.offset(3, 0, 0);
        BlockPos trail = origin.offset(4, 0, 0);
        oakTree(level, treeA);
        oakTree(level, treeB);
        level.setBlockAndUpdate(trail, Blocks.GRAVEL.defaultBlockState());
        level.setBlockAndUpdate(trail.above(), Blocks.AIR.defaultBlockState());
        Set<BlockPos> cells = new LinkedHashSet<>(List.of(treeA, treeB, trail));
        Colony colony = io.github.izakyl.folkways.core.colony.api.Colonies.mint(level.getServer());
        Body resident = null;
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = stand(front, level, cells, 50);
            ForestryPresence presence = presence(colony);
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.health(zone.id()), 90, "a full mono-species stand starts healthy");
            helper.assertValueEqual(presence.progress(zone.id()), 0, "the planned felling has not started");
            ForestryPresence.Visibility before = presence.visibility(zone.id());
            helper.assertTrue(!before.foresterAvailable(), "no loaded resident is a forester yet");
            helper.assertValueEqual(before.replant(), ForestryPresence.ReplantLimit.NO_OPEN_GROUND,
                "gravel is no planting ground and the plan has no open slot");

            ZoneView view = viewOf(front, level, zone.id());
            List<Line> card = presence.lines(held(colony, level, view), colony.view(level));
            List<String> keys = new ArrayList<>();
            collectKeys(card, keys);
            helper.assertValueEqual(argsOf(card, "folkways.forestry.card.health").getFirst(), "90",
                "card health starts at 90");
            helper.assertTrue(keys.contains("folkways.forestry.card.health_good"), "card calls 90 good");
            helper.assertValueEqual(argsOf(card, "folkways.forestry.card.plan_progress").getFirst(), "0",
                "card progress starts at 0");
            helper.assertValueEqual(argsOf(card, "folkways.forestry.card.atmosphere"), List.of("0", "0", "0", "1"),
                "card reports one trail cell and no gaps, logs or retained markers");
            helper.assertTrue(keys.contains("folkways.forestry.card.why_harvest"),
                "card explains the felling state: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.reason.harvest.active"),
                "felling is ready: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.reason.replant.no_open_ground"),
                "replanting waits for open ground: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.no_forester"),
                "card warns that no resident is a forester: " + keys);

            List<LoggingNode> logging = nodesOf(nodes(colony, level), LoggingNode.class);
            helper.assertValueEqual(logging.size(), 1, "one of the two oaks is planned for felling");
            BlockPos felledCell = choreOf(logging.getFirst()).job().cell();
            Outcome felled = runNode(level, logging.getFirst(), felledCell);
            helper.assertTrue(felled instanceof Outcome.Done, "the planned oak is felled: " + felled);
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.summary(zone.id()).felledSites(), 1, "one felled site is recorded");
            helper.assertValueEqual(presence.standingPercent(zone.id()), 50, "half the stand is standing");
            helper.assertValueEqual(presence.health(zone.id()), 55, "the felled site lowers stand health");
            helper.assertValueEqual(presence.progress(zone.id()), 50, "half the planned work is done");
            helper.assertValueEqual(presence.visibility(zone.id()).harvest(),
                ForestryPresence.HarvestLimit.INTENSITY_QUOTA, "one standing tree at half intensity waits on quota");

            List<Line> afterCard = presence.lines(held(colony, level, viewOf(front, level, zone.id())),
                colony.view(level));
            List<String> afterKeys = new ArrayList<>();
            collectKeys(afterCard, afterKeys);
            helper.assertValueEqual(argsOf(afterCard, "folkways.forestry.card.health").getFirst(), "55",
                "card health drops after felling");
            helper.assertTrue(afterKeys.contains("folkways.forestry.card.health_fair"), "55 is fair");
            helper.assertValueEqual(argsOf(afterCard, "folkways.forestry.card.plan_progress").getFirst(), "50",
                "card progress counts the felled site and queued renewal");
            helper.assertValueEqual(argsOf(afterCard, "folkways.forestry.card.atmosphere"), List.of("0", "1", "0", "1"),
                "card reports the gap and stump with the trail");
            helper.assertTrue(afterKeys.contains("folkways.forestry.reason.harvest.intensity_quota"),
                "felling waits on the intensity quota");
            helper.assertTrue(afterKeys.contains("folkways.forestry.reason.replant.active"),
                "replanting has a renewal slot");
            helper.assertTrue(afterKeys.contains("folkways.forestry.doing.folkways_vanilla.inspecting")
                    || afterKeys.contains("folkways.forestry.card.current_work"),
                "card shows current work");

            List<RenewalNode> renewal = nodesOf(nodes(colony, level), RenewalNode.class);
            helper.assertValueEqual(renewal.size(), 1, "the felled site offers renewal");
            Outcome planted = runNode(level, renewal.getFirst(), felledCell, new ItemStack(Items.OAK_SAPLING));
            helper.assertTrue(planted instanceof Outcome.Done, "the felled site is renewed: " + planted);
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.health(zone.id()), 75, "a renewed site eases health back up");
            helper.assertValueEqual(presence.progress(zone.id()), 100, "the planned cycle completes");
            helper.assertValueEqual(presence.standingPercent(zone.id()), 50, "the sapling is not yet a standing tree");

            resident = PersonBody.RESIDENT.get().create(level);
            resident.mob().setPos(treeA.getX() + .5D, treeA.getY() + 1, treeA.getZ() + .5D);
            level.addFreshEntity(resident.mob());
            colony.hold(PersonBody.ID, Claimed.Entity.of(resident.mob())).orElseThrow();
            resident.joinColony(colony.id());
            colony.entered(resident);
            var trade = resident.licences().trade(ForestryContent.trade()).orElseThrow();
            resident.licences().allow(trade, true);
            presence.refresh(level.getServer());
            helper.assertTrue(presence.visibility(zone.id()).foresterAvailable(),
                "a loaded resident licensed for forestry answers the prompt");
            List<String> withForester = new ArrayList<>();
            collectKeys(presence.lines(held(colony, level, viewOf(front, level, zone.id())), colony.view(level)),
                withForester);
            helper.assertTrue(!withForester.contains("folkways.forestry.card.no_forester"),
                "the no-forester prompt clears once a forester is present");
        } finally {
            if (resident != null) {
                resident.mob().discard();
            }
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 40)
    public static void workVisibilityReasonsCoverFellingAndReplantingLimits(GameTestHelper helper) {
        StandPlan modern = new StandPlan(100, 0.5D, Set.of(OAK), Set.of(), ForestryWork.SELECTION,
            ForestryWork.MIXED, Set.of(), 0.05D, StandPlan.PlantingPattern.MONOCULTURE_ROWS);
        helper.assertValueEqual(ForestryPresence.harvestLimit(modern, 4, 2),
            ForestryPresence.HarvestLimit.ACTIVE, "planned trees mean active felling");
        StandPlan zero = modern.withIntensity(0);
        helper.assertValueEqual(ForestryPresence.harvestLimit(zero, 4, 0),
            ForestryPresence.HarvestLimit.INTENSITY_ZERO, "zero intensity explains no felling");
        StandPlan half = modern.withIntensity(50);
        helper.assertValueEqual(ForestryPresence.harvestLimit(half, 1, 0),
            ForestryPresence.HarvestLimit.INTENSITY_QUOTA, "one tree below the quota rounds to none");
        helper.assertValueEqual(ForestryPresence.harvestLimit(modern, 0, 0),
            ForestryPresence.HarvestLimit.NO_TREES, "an empty stand has no trees to fell");
        StandPlan keepAll = modern.withRetention(1.0D);
        helper.assertValueEqual(ForestryPresence.harvestLimit(keepAll, 2, 0),
            ForestryPresence.HarvestLimit.RETENTION_FLOOR, "full retention reaches the floor");
        helper.assertValueEqual(ForestryPresence.harvestLimit(modern, 4, 0),
            ForestryPresence.HarvestLimit.NO_TARGET_TREES, "no chosen candidate explains the rest");

        helper.assertValueEqual(ForestryPresence.replantLimit(modern, 2),
            ForestryPresence.ReplantLimit.ACTIVE, "queued replanting is active");
        StandPlan natural = modern.withRegenerationMethod(ForestryWork.NATURAL);
        helper.assertValueEqual(ForestryPresence.replantLimit(natural, 0),
            ForestryPresence.ReplantLimit.NATURAL_REGENERATION, "natural regeneration explains no replanting");
        StandPlan sparse = modern.withPlantingDensity(0.0D);
        helper.assertValueEqual(ForestryPresence.replantLimit(sparse, 0),
            ForestryPresence.ReplantLimit.DENSITY_ZERO, "zero density explains no replanting");
        helper.assertValueEqual(ForestryPresence.replantLimit(modern, 0),
            ForestryPresence.ReplantLimit.NO_OPEN_GROUND, "no open ground explains no replanting");

        helper.assertValueEqual(ForestryPresence.health(2, 1, 0, 0, 100, 2, 0, 0), 90,
            "a full mono-species stand is healthy");
        helper.assertValueEqual(ForestryPresence.health(1, 1, 0, 1, 50, 2, 0, 0), 55,
            "a felled site lowers health");
        helper.assertValueEqual(ForestryPresence.health(1, 1, 1, 0, 50, 2, 0, 1), 75,
            "a renewed site recovers health");
        helper.assertValueEqual(ForestryPresence.health(0, 0, 0, 0, 0, 0, 1, 1), 100,
            "a stocked nursery reads healthy");
        helper.assertValueEqual(ForestryPresence.progress(1, 0, 0, 0), 0, "queued felling is no progress yet");
        helper.assertValueEqual(ForestryPresence.progress(0, 1, 0, 1), 50, "one felled site of two steps is half");
        helper.assertValueEqual(ForestryPresence.progress(0, 0, 0, 0), 100, "nothing queued is complete");
        helper.succeed();
    }
}
