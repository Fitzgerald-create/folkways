package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.feed.api.FeedLedger;
import io.github.izakyl.folkways.core.feed.api.FeedQuality;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.plan.api.Produce;
import io.github.izakyl.folkways.core.plan.api.Refinement;
import io.github.izakyl.folkways.core.plan.api.Workshop;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class PastureQualityFeedGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PastureQualityFeedGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 120)
    public static void allPremiumPenGuaranteesPremiumMainOutputsWithoutChangingCounts(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        Body body = PersonBody.RESIDENT.get().create(fixture.level);
        try {
            Pen pen = fixture.addPen("premium", 2, "sheep", EntityType.SHEEP, true, premiumWheat(8));
            fixture.day(0);
            fixture.refresh();
            FeedLedger ledger = fixture.presence.ledger(pen.zoneId).orElseThrow();
            helper.assertTrue(ledger.quality() == FeedQuality.PREMIUM, "all-premium feed records premium quality");
            helper.assertValueEqual(ledger.delivered(), 3, "a cow-sized demand is not used; sheep draws three");
            QualityFeedRule rule = fixture.presence.feedQualityRule(pen.zoneId);
            helper.assertTrue(rule.active(), "the all-premium pen activates its guarantee");
            assertCard(helper, fixture, pen, "premium", "active");

            Worker shearWorker = worker(body, new ItemStack(Items.SHEARS));
            BlockPos at = helper.absolutePos(new BlockPos(4, 2, 4));
            for (long seed = 0L; seed < 10L; seed++) {
                Sheep baseline = freshSheep(fixture.level, at);
                Outcome baselineOutcome = shear(fixture.level, shearWorker, baseline, pen.zoneId,
                    QualityFeedRule.inactive(), seed);
                baseline.discard();
                helper.assertTrue(baselineOutcome instanceof Outcome.Done,
                    "the baseline sheep is shorn: " + baselineOutcome);
                int baselineTotal = total(((Outcome.Done) baselineOutcome).made());
                helper.assertTrue(baselineTotal >= 1, "baseline wool is produced");

                Sheep sampled = freshSheep(fixture.level, at);
                Outcome sampledOutcome = shear(fixture.level, shearWorker, sampled, pen.zoneId, rule, seed);
                sampled.discard();
                helper.assertTrue(sampledOutcome instanceof Outcome.Done,
                    "the guaranteed sheep is shorn: " + sampledOutcome);
                List<ItemStack> made = ((Outcome.Done) sampledOutcome).made();
                helper.assertValueEqual(total(made), baselineTotal,
                    "the guarantee does not change the wool count for seed " + seed);
                for (ItemStack stack : made) {
                    helper.assertTrue(stack.is(ItemTags.WOOL), "only wool comes off the sheep: " + stack);
                    helper.assertTrue(isPremium(stack), "every guaranteed wool unit is premium: " + stack);
                }
                helper.assertTrue(fixture.level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(at).inflate(2.0D), item -> item.isAlive() && item.getItem().is(ItemTags.WOOL))
                    .isEmpty(), "no extra wool drops are spawned");
            }

            Worker gleanWorker = worker(body);
            for (long seed = 0L; seed < 10L; seed++) {
                Outcome outcome = glean(fixture.level, gleanWorker, at, pen.zoneId, rule, seed, 3);
                helper.assertTrue(outcome instanceof Outcome.Done, "the eggs are gleaned: " + outcome);
                List<ItemStack> made = ((Outcome.Done) outcome).made();
                helper.assertValueEqual(total(made), 3, "the guarantee keeps the three lying eggs");
                helper.assertTrue(made.stream().allMatch(stack -> stack.is(Items.EGG)),
                    "gleaning returns only eggs: " + made);
                helper.assertTrue(made.stream().allMatch(PastureQualityFeedGameTests::isPremium),
                    "every guaranteed egg is premium: " + made);
                helper.assertTrue(fixture.level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(at).inflate(2.0D), item -> item.isAlive() && item.getItem().is(Items.EGG))
                    .isEmpty(), "no duplicate egg drops remain");
            }
            int ordinaryEggs = 0;
            for (long seed = 0L; seed < 20L; seed++) {
                Outcome outcome = glean(fixture.level, gleanWorker, at, pen.zoneId, QualityFeedRule.inactive(),
                    seed, 3);
                for (ItemStack stack : ((Outcome.Done) outcome).made()) {
                    if (!isPremium(stack)) {
                        ordinaryEggs += stack.getCount();
                    }
                }
            }
            helper.assertTrue(ordinaryEggs > 0, "without the guarantee ordinary feed leaves eggs ordinary");

            Cow cow = freshCow(fixture.level, at);
            Worker milkWorker = worker(body);
            Outcome milk = milk(fixture.level, milkWorker, cow, pen.zoneId, rule, 4L);
            helper.assertTrue(milk instanceof Outcome.Done, "the cow gives milk: " + milk);
            List<ItemStack> milkMade = ((Outcome.Done) milk).made();
            helper.assertValueEqual(total(milkMade), 1, "milking still yields one bucket");
            helper.assertTrue(milkMade.getFirst().is(Items.MILK_BUCKET) && isPremium(milkMade.getFirst()),
                "the guaranteed milk bucket is premium: " + milkMade);
            cow.discard();

            PasturePresence reloaded = new PasturePresence(fixture.colony);
            helper.assertTrue(reloaded.feedQualityRule(pen.zoneId).active(),
                "the guarantee survives reload through the persisted ledger quality");
            helper.assertTrue(reloaded.ledger(pen.zoneId).orElseThrow().quality() == FeedQuality.PREMIUM,
                "the premium ledger quality survives reload");
        } finally {
            body.mob().discard();
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 120)
    public static void mixedOrdinaryAndExhaustedFeedEndTheGuarantee(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        Body body = PersonBody.RESIDENT.get().create(fixture.level);
        try {
            Pen pen = fixture.addPen("cow", 2, "cow", EntityType.COW, false, premiumWheat(8));
            fixture.day(0);
            fixture.refresh();
            helper.assertTrue(fixture.presence.ledger(pen.zoneId).orElseThrow().quality() == FeedQuality.PREMIUM,
                "day zero draws only premium feed");
            helper.assertTrue(fixture.presence.feedQualityRule(pen.zoneId).active(),
                "day zero activates the guarantee");
            assertCard(helper, fixture, pen, "premium", "active");

            MilkHost host = colonyMilkHost(fixture, pen.zoneId);
            helper.assertTrue(host.qualityRule().get().active(),
                "the published milking host carries the active guarantee");
            Node milkNode = milkNodeFrom(helper, host);
            helper.assertTrue(milkNode instanceof MilkNode, "the milk host still offers a milk node: " + milkNode);
            Cow cow = freshCow(fixture.level, helper.absolutePos(new BlockPos(4, 2, 4)));
            Worker worker = worker(body);
            fixture.level.random.setSeed(9L);
            Outcome milk = ((MilkNode) milkNode).work(fixture.level, worker, cow);
            cow.discard();
            helper.assertTrue(milk instanceof Outcome.Done, "premium-fed milking completes: " + milk);
            List<ItemStack> milkMade = ((Outcome.Done) milk).made();
            helper.assertValueEqual(total(milkMade), 1, "milking keeps one bucket");
            helper.assertTrue(milkMade.getFirst().is(Items.MILK_BUCKET) && isPremium(milkMade.getFirst()),
                "the guaranteed milk bucket is premium: " + milkMade);

            PasturePresence reloaded = new PasturePresence(fixture.colony);
            helper.assertTrue(reloaded.feedQualityRule(pen.zoneId).active(),
                "the guarantee is persisted with the reloaded colony");
            reloaded.refresh(fixture.level.getServer());
            helper.assertValueEqual(count(fixture.level, pen.chest, Items.WHEAT), 4,
                "a reloaded presence does not charge the same day again");

            fixture.day(1);
            fixture.fillChest(pen, premiumWheat(2), new ItemStack(Items.WHEAT, 2));
            reloaded.refresh(fixture.level.getServer());
            helper.assertTrue(reloaded.ledger(pen.zoneId).orElseThrow().quality() == FeedQuality.ORDINARY,
                "mixing ordinary feed records ordinary quality");
            helper.assertTrue(!reloaded.feedQualityRule(pen.zoneId).active(),
                "mixing ordinary feed ends the guarantee");
            assertCard(helper, fixture, reloaded, pen, "ordinary", "inactive");
            helper.assertTrue(presenceShearIsPremium(fixture.level, worker, pen.zoneId,
                reloaded.feedQualityRule(pen.zoneId), 3L) == false,
                "the mixed pen no longer guarantees premium wool");

            fixture.day(2);
            fixture.fillChest(pen, new ItemStack(Items.WHEAT, 8));
            reloaded.refresh(fixture.level.getServer());
            helper.assertTrue(reloaded.ledger(pen.zoneId).orElseThrow().quality() == FeedQuality.ORDINARY,
                "ordinary feed records ordinary quality");
            helper.assertTrue(!reloaded.feedQualityRule(pen.zoneId).active(),
                "ordinary feed never activates the guarantee");
            assertCard(helper, fixture, reloaded, pen, "ordinary", "inactive");

            fixture.day(3);
            fixture.fillChest(pen);
            reloaded.refresh(fixture.level.getServer());
            FeedLedger exhausted = reloaded.ledger(pen.zoneId).orElseThrow();
            helper.assertValueEqual(exhausted.delivered(), 0, "an empty store delivers nothing");
            helper.assertTrue(exhausted.quality() == FeedQuality.ORDINARY,
                "running out of feed records ordinary quality");
            helper.assertTrue(!reloaded.feedQualityRule(pen.zoneId).active(),
                "running out of feed ends the guarantee");
            assertCard(helper, fixture, reloaded, pen, "ordinary", "inactive");

            PasturePresence afterReload = new PasturePresence(fixture.colony);
            helper.assertTrue(!afterReload.feedQualityRule(pen.zoneId).active(),
                "the ended guarantee stays inactive after reload");
        } finally {
            body.mob().discard();
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 120)
    public static void pensKeepIndependentGuaranteesAndPenGoalsCarryTheRule(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper);
        Body body = PersonBody.RESIDENT.get().create(fixture.level);
        try {
            Pen premium = fixture.addPen("premium", 2, "sheep", EntityType.SHEEP, true, premiumWheat(8));
            Pen ordinary = fixture.addPen("ordinary", 8, "sheep", EntityType.SHEEP, true, new ItemStack(Items.WHEAT, 8));
            fixture.day(0);
            fixture.refresh();
            helper.assertTrue(fixture.presence.ledger(premium.zoneId).orElseThrow().quality() == FeedQuality.PREMIUM,
                "the premium pen uses only premium feed");
            helper.assertTrue(fixture.presence.ledger(ordinary.zoneId).orElseThrow().quality() == FeedQuality.ORDINARY,
                "the ordinary pen uses ordinary feed");
            helper.assertTrue(fixture.presence.feedQualityRule(premium.zoneId).active(),
                "the premium pen guarantee is active");
            helper.assertTrue(!fixture.presence.feedQualityRule(ordinary.zoneId).active(),
                "the ordinary pen guarantee is inactive");
            assertCard(helper, fixture, premium, "premium", "active");
            assertCard(helper, fixture, ordinary, "ordinary", "inactive");

            Worker worker = worker(body, new ItemStack(Items.SHEARS));
            BlockPos at = helper.absolutePos(new BlockPos(4, 2, 4));
            List<Node> nodes = fixture.presence.goals(fixture.colony.view(fixture.level)).stream()
                .flatMap(goal -> goal.nodes().stream()).toList();
            ShearNode premiumNode = shearNodeFor(helper, nodes, premium.zoneId);
            ShearNode ordinaryNode = shearNodeFor(helper, nodes, ordinary.zoneId);

            Sheep premiumSheep = freshSheep(fixture.level, at);
            fixture.level.random.setSeed(11L);
            premiumSheep.getRandom().setSeed(11L);
            Outcome premiumOutcome = premiumNode.work(fixture.level, worker, premiumSheep);
            premiumSheep.discard();
            helper.assertTrue(premiumOutcome instanceof Outcome.Done, "premium pen shearing completes");
            List<ItemStack> premiumWool = ((Outcome.Done) premiumOutcome).made();
            helper.assertTrue(!premiumWool.isEmpty() && premiumWool.stream().allMatch(PastureQualityFeedGameTests::isPremium),
                "the goal built for the premium pen guarantees premium wool: " + premiumWool);

            Sheep ordinarySheep = freshSheep(fixture.level, at);
            fixture.level.random.setSeed(11L);
            ordinarySheep.getRandom().setSeed(11L);
            Outcome ordinaryOutcome = ordinaryNode.work(fixture.level, worker, ordinarySheep);
            ordinarySheep.discard();
            helper.assertTrue(ordinaryOutcome instanceof Outcome.Done, "ordinary pen shearing completes");
            List<ItemStack> ordinaryWool = ((Outcome.Done) ordinaryOutcome).made();
            helper.assertTrue(!ordinaryWool.isEmpty() && ordinaryWool.stream().noneMatch(PastureQualityFeedGameTests::isPremium),
                "the goal built for the ordinary pen leaves wool ordinary: " + ordinaryWool);
            helper.assertValueEqual(total(premiumWool), total(ordinaryWool),
                "both pens keep the same shearing quantity");

            fixture.day(1);
            fixture.fillChest(premium, new ItemStack(Items.WHEAT, 8));
            fixture.fillChest(ordinary, premiumWheat(8));
            fixture.refresh();
            helper.assertTrue(!fixture.presence.feedQualityRule(premium.zoneId).active(),
                "switching the first pen to ordinary ends only its guarantee");
            helper.assertTrue(fixture.presence.feedQualityRule(ordinary.zoneId).active(),
                "switching the second pen to premium starts only its guarantee");
            assertCard(helper, fixture, premium, "ordinary", "inactive");
            assertCard(helper, fixture, ordinary, "premium", "active");
        } finally {
            body.mob().discard();
            fixture.close();
        }
        helper.succeed();
    }

    private static MilkHost colonyMilkHost(Fixture fixture, UUID zoneId) {
        for (Workshop workshop : fixture.colony.workshopsIn(fixture.level.dimension())) {
            if (workshop instanceof MilkHost host && host.facility().equals(zoneId)) {
                return host;
            }
        }
        throw new AssertionError("the pen publishes its milking host for " + zoneId);
    }

    private static Node milkNodeFrom(GameTestHelper helper, MilkHost host) {
        Produce intent = Produce.of(PastureContent.ID, host.site(), MilkHost.MILK, 1, Produce.UNBOUNDED);
        List<Refinement.Change> changes = host.options(intent, Grown.of(intent));
        helper.assertTrue(!changes.isEmpty(), "the milk host offers a milk expansion");
        List<Node> nodes = changes.getFirst().replacement().nodes();
        helper.assertTrue(nodes.size() == 1, "one milk node is offered: " + nodes);
        return nodes.getFirst();
    }

    private static ShearNode shearNodeFor(GameTestHelper helper, List<Node> nodes, UUID facility) {
        for (Node node : nodes) {
            if (node instanceof ShearNode shear && shear.spec().facility().equals(Optional.of(facility))) {
                return shear;
            }
        }
        throw new AssertionError("a shear goal is offered for the pen " + facility + ", got " + nodes);
    }

    private static boolean presenceShearIsPremium(ServerLevel level, Worker worker, UUID facility,
            QualityFeedRule rule, long seed) {
        BlockPos at = new BlockPos(4, 2, 4);
        Sheep sheep = freshSheep(level, at);
        Outcome outcome = shear(level, worker, sheep, facility, rule, seed);
        sheep.discard();
        if (!(outcome instanceof Outcome.Done done) || done.made().isEmpty()) {
            throw new AssertionError("shearing should complete: " + outcome);
        }
        return done.made().stream().allMatch(PastureQualityFeedGameTests::isPremium);
    }

    private static Outcome shear(ServerLevel level, Worker worker, Sheep sheep, UUID facility, QualityFeedRule rule,
            long seed) {
        level.random.setSeed(seed);
        sheep.getRandom().setSeed(seed);
        PenNode.Chore chore = new PenNode.Chore(UUID.randomUUID(),
            new Quarry(sheep.getUUID(), WorkSite.on(sheep), Stances.WHEREVER), () -> { }, new PastDay(),
            Optional.of(facility));
        return new ShearNode(chore, 1.0D, rule).work(level, worker, sheep);
    }

    private static Outcome glean(ServerLevel level, Worker worker, BlockPos at, UUID facility, QualityFeedRule rule,
            long seed, int eggs) {
        ItemEntity drop = new ItemEntity(level, at.getX() + 0.5D, at.getY(), at.getZ() + 0.5D,
            new ItemStack(Items.EGG, eggs));
        level.addFreshEntity(drop);
        PenNode.Chore chore = new PenNode.Chore(UUID.randomUUID(),
            new Quarry(drop.getUUID(), WorkSite.on(drop), Stances.WHEREVER), () -> { }, new PastDay(),
            Optional.of(facility));
        level.random.setSeed(seed);
        return new GleanNode(level, chore, rule).commit(level, worker);
    }

    private static Outcome milk(ServerLevel level, Worker worker, Cow cow, UUID facility, QualityFeedRule rule,
            long seed) {
        level.random.setSeed(seed);
        Herd herd = new Herd(() -> { }, new PastDay());
        MilkNode node = new MilkNode(WorkSite.on(cow), Stances.WHEREVER, cow.getUUID(), herd, Optional.of(facility),
            1.0D, rule);
        return node.work(level, worker, cow);
    }

    private static Sheep freshSheep(ServerLevel level, BlockPos at) {
        Sheep sheep = EntityType.SHEEP.create(level);
        sheep.moveTo(Vec3.atBottomCenterOf(at));
        sheep.setAge(0);
        return sheep;
    }

    private static Cow freshCow(ServerLevel level, BlockPos at) {
        Cow cow = EntityType.COW.create(level);
        cow.moveTo(Vec3.atBottomCenterOf(at));
        cow.setAge(0);
        return cow;
    }

    private static Worker worker(Body body, ItemStack... held) {
        ItemStack tool = held.length > 0 ? held[0] : ItemStack.EMPTY;
        return TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE)
            .held(need -> tool.isEmpty() ? ItemStack.EMPTY : tool.copy());
    }

    private static ItemStack premiumWheat(int count) {
        ItemStack stack = new ItemStack(Items.WHEAT, count);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        return stack;
    }

    private static boolean isPremium(ItemStack stack) {
        return QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
    }

    private static int total(List<ItemStack> stacks) {
        int total = 0;
        for (ItemStack stack : stacks) {
            total += stack.getCount();
        }
        return total;
    }

    private static void assertCard(GameTestHelper helper, Fixture fixture, Pen pen, String quality, String guarantee) {
        assertCard(helper, fixture, fixture.presence, pen, quality, guarantee);
    }

    private static void assertCard(GameTestHelper helper, Fixture fixture, PasturePresence presence, Pen pen,
            String quality, String guarantee) {
        List<Line> lines = presence.lines(fixture.held(pen), fixture.colony.view(fixture.level));
        Set<String> keys = lineKeys(lines);
        helper.assertTrue(keys.contains("folkways_vanilla.pasture.feed.quality"),
            "the card shows the feed quality line: " + keys);
        helper.assertTrue(keys.contains("folkways_vanilla.pasture.feed.quality." + quality),
            "the card shows the " + quality + " feed label: " + keys);
        helper.assertTrue(keys.contains("folkways_vanilla.pasture.feed.guarantee"),
            "the card shows the guarantee line: " + keys);
        helper.assertTrue(keys.contains("folkways_vanilla.pasture.feed.guarantee." + guarantee),
            "the card shows the " + guarantee + " guarantee label: " + keys);
        helper.assertTrue(!keys.contains("folkways_vanilla.pasture.feed.guarantee."
            + ("active".equals(guarantee) ? "inactive" : "active")),
            "the card shows only the current guarantee state: " + keys);
    }

    private static Set<String> lineKeys(List<Line> lines) {
        Set<String> keys = new HashSet<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text && text.component().getContents() instanceof TranslatableContents translated) {
                keys.add(translated.getKey());
                for (Object arg : translated.getArgs()) {
                    if (arg instanceof net.minecraft.network.chat.Component nested
                            && nested.getContents() instanceof TranslatableContents inner) {
                        keys.add(inner.getKey());
                    }
                }
            }
        }
        return keys;
    }

    private static int count(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
            throw new AssertionError("expected a chest at " + pos);
        }
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            ItemStack stack = chest.getItem(slot);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private record Pen(String name, UUID zoneId, ZoneView zone, BlockPos chest, Animal animal) {
    }

    private static final class Fixture implements AutoCloseable {

        final GameTestHelper helper;
        final ServerLevel level;
        final Colony colony;
        final ColonyFront front;
        final PasturePresence presence;
        final List<Animal> animals = new ArrayList<>();
        final List<Pen> pens = new ArrayList<>();

        Fixture(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.colony = Colonies.mint(level.getServer());
            this.front = ColonyFront.of(colony);
            this.presence = colony.service(PastureContent.ID, PasturePresence.class).orElseThrow(
                () -> new AssertionError("the pasture presence service is available"));
        }

        Pen addPen(String name, int zStart, String animalId, EntityType<? extends Animal> type, boolean shear,
                ItemStack... chestFill) {
            BlockPos origin = helper.absolutePos(new BlockPos(2, 1, zStart));
            Set<BlockPos> cells = new LinkedHashSet<>();
            Set<BlockPos> penCells = new LinkedHashSet<>();
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < 2; z++) {
                    BlockPos at = origin.offset(x, 0, z).immutable();
                    prepareFloor(at);
                    penCells.add(at);
                    cells.add(at);
                }
            }
            BlockPos chest = origin.offset(2, 0, 1).immutable();
            level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            fillChest(chest, chestFill);
            ColonySettings settings = ColonySettings.empty()
                .with(PastureContent.ANIMAL.key(),
                    new ColonySettings.Value.Choice(ResourceLocation.withDefaultNamespace(animalId)))
                .with(PastureContent.TARGET.key(), new ColonySettings.Value.Count(8))
                .with(PastureContent.SHEAR.key(), new ColonySettings.Value.Flag(shear));
            ColonyZone added = front.addZone(level, PastureContent.PASTURE, cells, settings).orElseThrow(
                () -> new AssertionError("the pasture zone is drawn"));
            front.addParcel(level, added.id(), new Parcel("pen_" + name, ParcelRoles.PEN, penCells,
                ParcelSettings.empty(), Optional.of(name))).orElseThrow(
                    () -> new AssertionError("the pen parcel is kept"));
            ZoneView zone = front.zonesIn(level).stream().filter(found -> found.id().equals(added.id()))
                .findFirst().orElseThrow(() -> new AssertionError("the pasture zone is visible in the front"));
            Animal beast = type.create(level);
            beast.setUUID(new UUID(added.id().getMostSignificantBits(), pens.size() + 1L));
            List<BlockPos> spots = zone.cells().stream().filter(cell -> !cell.equals(chest))
                .sorted(java.util.Comparator.comparingInt((BlockPos cell) -> cell.getX())
                    .thenComparingInt(cell -> cell.getZ())).toList();
            BlockPos spot = spots.getFirst();
            beast.moveTo(spot.getX() + 0.5D, spot.getY() + 1.0D, spot.getZ() + 0.5D);
            beast.setAge(0);
            level.addFreshEntity(beast);
            animals.add(beast);
            Pen pen = new Pen(name, added.id(), zone, chest, beast);
            pens.add(pen);
            return pen;
        }

        private void prepareFloor(BlockPos at) {
            level.setBlockAndUpdate(at, Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(at.above(2), Blocks.AIR.defaultBlockState());
        }

        void fillChest(Pen pen, ItemStack... stacks) {
            fillChest(pen.chest, stacks);
        }

        void fillChest(BlockPos chest, ItemStack... stacks) {
            if (level.getBlockEntity(chest) instanceof ChestBlockEntity blockEntity) {
                for (int slot = 0; slot < blockEntity.getContainerSize(); slot++) {
                    blockEntity.setItem(slot, ItemStack.EMPTY);
                }
                for (int slot = 0; slot < stacks.length; slot++) {
                    if (stacks[slot] != null && !stacks[slot].isEmpty()) {
                        blockEntity.setItem(slot, stacks[slot].copy());
                    }
                }
            }
        }

        void day(long day) {
            level.setDayTime(day * 24_000L + 1_000L);
        }

        void refresh() {
            presence.refresh(level.getServer());
        }

        HoldingKind.Held held(Pen pen) {
            return new HoldingKind.Held(colony, pen.zoneId, PastureContent.PASTURE,
                pen.zone.at(pen.zone.cells().iterator().next()), Optional.of(pen.zone), Optional.empty(),
                pen.zone.settings());
        }

        @Override
        public void close() {
            animals.forEach(Animal::discard);
            ColonyFront.forget(colony.id());
            colony.raze();
        }
    }
}
