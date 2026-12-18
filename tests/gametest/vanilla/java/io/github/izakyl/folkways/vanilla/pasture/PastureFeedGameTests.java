package io.github.izakyl.folkways.vanilla.pasture;

import com.mojang.authlib.GameProfile;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.facility.api.DefinedFacilities;
import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedConfig;
import io.github.izakyl.folkways.core.feed.api.FeedDraw;
import io.github.izakyl.folkways.core.feed.api.FeedLedger;
import io.github.izakyl.folkways.core.feed.api.FeedProfiles;
import io.github.izakyl.folkways.core.feed.api.FeedQuality;
import io.github.izakyl.folkways.core.feed.api.FeedSource;
import io.github.izakyl.folkways.core.feed.api.FeedTags;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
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
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class PastureFeedGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PastureFeedGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void dailyLedgerChargesOnceAndPersistsAcrossReloadAndDays(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 0, 1, new ItemStack(Items.WHEAT, 16));
        try {
            fixture.day(0);
            fixture.refresh();
            FeedLedger first = fixture.presence.ledger(fixture.zoneId).orElseThrow(
                () -> new AssertionError("a pen with animals settles a feed ledger"));
            helper.assertTrue(first.day() == 0L, "settled on day zero: " + first.day());
            helper.assertValueEqual(first.heads(), 1, "one head counted");
            helper.assertTrue(Math.abs(first.dailyDemand() - 4.0D) < 1.0E-9D, "cow demand is four");
            helper.assertValueEqual(first.deliveryRequired(), 4, "confined cow requires four delivered");
            helper.assertValueEqual(first.delivered(), 4, "four are drawn from the pen chest");
            helper.assertTrue(first.fed(), "the cow is fed");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 12,
                "the chest loses four once");

            fixture.refresh();
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 12,
                "refreshing again on the same day does not charge twice");
            helper.assertValueEqual(fixture.presence.ledger(fixture.zoneId).orElseThrow(), first,
                "the settled day's ledger is unchanged");

            PasturePresence reloaded = new PasturePresence(fixture.colony);
            helper.assertValueEqual(reloaded.ledger(fixture.zoneId).orElseThrow(), first,
                "the ledger is read back from colony storage");
            reloaded.refresh(fixture.level.getServer());
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 12,
                "a reloaded presence does not charge the same day again");

            fixture.day(1);
            reloaded.refresh(fixture.level.getServer());
            FeedLedger next = reloaded.ledger(fixture.zoneId).orElseThrow();
            helper.assertTrue(next.day() == 1L, "the next game day settles a new ledger: " + next.day());
            helper.assertValueEqual(next.delivered(), 4, "the next day charges again");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 8,
                "one day's feed is charged per day across reloads");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void grazingReducesFacilityDeliveryComparedWithConfinement(GameTestHelper helper) {
        Fixture confined = new Fixture(helper, 0, 1, new ItemStack(Items.WHEAT, 16));
        FeedLedger confinedLedger;
        try {
            confined.day(0);
            confined.refresh();
            confinedLedger = confined.presence.ledger(confined.zoneId).orElseThrow();
            helper.assertValueEqual(confinedLedger.grazingCells(), 0, "a pen without grazing has no grazing cells");
            helper.assertValueEqual(confinedLedger.deliveryRequired(), 4, "confinement requires the full demand");
            helper.assertValueEqual(confinedLedger.delivered(), 4, "confinement delivers the full demand");
            helper.assertTrue(Math.abs(confinedLedger.grazingSupply()) < 1.0E-9D, "no grazing supply");
        } finally {
            confined.close();
        }

        Fixture grazed = new Fixture(helper, 10, 1, new ItemStack(Items.WHEAT, 16));
        try {
            grazed.day(0);
            grazed.refresh();
            FeedLedger ledger = grazed.presence.ledger(grazed.zoneId).orElseThrow();
            helper.assertValueEqual(ledger.grazingCells(), 10, "ten grazing cells are counted from the parcel");
            helper.assertTrue(Math.abs(ledger.dailyDemand() - confinedLedger.dailyDemand()) < 1.0E-9D,
                "the same head has the same total demand");
            helper.assertTrue(ledger.deliveryRequired() < confinedLedger.deliveryRequired(),
                "grazing lowers the delivered requirement: " + ledger.deliveryRequired());
            helper.assertValueEqual(ledger.deliveryRequired(), 2, "ten cells for one head falls to the 0.35 tier");
            helper.assertTrue(ledger.grazingSupply() > 0.0D, "the pasture supplies part of the day's feed");
            helper.assertTrue(Math.abs(ledger.grazingSupply() - 2.6D) < 1.0E-9D, "grazing supplies 2.6");
            helper.assertValueEqual(ledger.delivered(), 2, "the pen chest is drawn down by less");
            helper.assertValueEqual(count(grazed.level, grazed.chest, Items.WHEAT), 14,
                "grazing saves two wheat a day");
            helper.assertTrue(ledger.fed(), "grazing plus delivery feeds the cow");
            helper.assertTrue(Math.abs(ledger.intake() - 4.0D) < 1.0E-9D, "grazing and delivery add to full intake");
        } finally {
            grazed.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void shortageNeverKillsOrConsumesOtherGoodsAndNeverGoesNegative(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 0, 2,
            new ItemStack(Items.WHEAT, 2), new ItemStack(Items.CARROT, 4), new ItemStack(Items.EGG, 5));
        try {
            float health = fixture.animals.getFirst().getHealth();
            fixture.day(0);
            fixture.refresh();
            FeedLedger ledger = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(ledger.heads(), 2, "two heads are counted");
            helper.assertValueEqual(ledger.deliveryRequired(), 8, "two cows need eight");
            helper.assertValueEqual(ledger.delivered(), 2, "only the two wheat in the chest can be drawn");
            helper.assertTrue(Math.abs(ledger.intake() - 2.0D) < 1.0E-9D, "intake equals what was delivered");
            helper.assertTrue(!ledger.fed(), "two wheat for two cows leaves the pen underfed");
            helper.assertTrue(Math.abs(ledger.fedRatio() - 0.25D) < 1.0E-9D, "fed ratio is 0.25");
            helper.assertTrue(Math.abs(ledger.outputFactor(FeedConfig.DEFAULT) - 0.4375D) < 1.0E-9D,
                "shortage trims the main output towards the floor");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 0, "wheat is drawn to zero");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.CARROT), 4,
                "a cow's diet does not consume carrots");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.EGG), 5,
                "existing goods in storage are never swallowed");
            helper.assertTrue(fixture.animals.stream().allMatch(animal -> animal.isAlive()), "shortage does not kill animals");
            helper.assertTrue(Math.abs(fixture.animals.getFirst().getHealth() - health) < 1.0E-6F,
                "shortage does not hurt animals");

            fixture.day(1);
            fixture.refresh();
            FeedLedger starved = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            helper.assertTrue(starved.day() == 1L, "the next day settles again");
            helper.assertValueEqual(starved.delivered(), 0, "an empty chest delivers nothing");
            helper.assertTrue(Math.abs(starved.intake()) < 1.0E-9D, "no feed means no intake without grazing");
            helper.assertTrue(Math.abs(starved.fedRatio()) < 1.0E-9D, "no feed means zero fed ratio");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 0,
                "an empty chest never goes negative");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.EGG), 5,
                "goods remain through further hungry days");
            helper.assertTrue(fixture.animals.stream().allMatch(animal -> animal.isAlive()), "a second hungry day is not fatal");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void shortageScalesMainOutputCountAtTheNode(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(3, 2, 3));
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE)
                .held(need -> new ItemStack(Items.SHEARS));
            long seed = -1L;
            for (long candidate = 0L; candidate < 256L && seed < 0L; candidate++) {
                Sheep sheep = EntityType.SHEEP.create(level);
                sheep.moveTo(Vec3.atBottomCenterOf(at));
                Outcome outcome = shear(level, worker, sheep, 1.0D, candidate);
                if (outcome instanceof Outcome.Done done && total(done.made()) == 3) {
                    seed = candidate;
                }
                sheep.discard();
            }
            helper.assertTrue(seed >= 0L, "a seed shears the full three wool");

            Sheep fullSheep = EntityType.SHEEP.create(level);
            fullSheep.moveTo(Vec3.atBottomCenterOf(at));
            Outcome full = shear(level, worker, fullSheep, 1.0D, seed);
            fullSheep.discard();
            helper.assertTrue(full instanceof Outcome.Done, "full feed shears wool: " + full);
            int fullTotal = total(((Outcome.Done) full).made());
            helper.assertValueEqual(fullTotal, 3, "well-fed shearing gives three wool");

            Sheep hungrySheep = EntityType.SHEEP.create(level);
            hungrySheep.moveTo(Vec3.atBottomCenterOf(at));
            Outcome hungry = shear(level, worker, hungrySheep, 0.25D, seed);
            hungrySheep.discard();
            helper.assertTrue(hungry instanceof Outcome.Done, "starved shearing still gives its trimmed main output: "
                + hungry);
            int hungryTotal = total(((Outcome.Done) hungry).made());
            helper.assertTrue(hungryTotal < fullTotal, "the feed shortfall reduces the main output count: "
                + hungryTotal + " < " + fullTotal);
            helper.assertTrue(hungryTotal >= 0, "output never becomes negative");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void realTagsAndDataProfilesDriveAcceptance(GameTestHelper helper) {
        helper.assertTrue(new ItemStack(Items.WHEAT).is(FeedTags.ANIMAL_FEED), "wheat is animal feed");
        helper.assertTrue(new ItemStack(Items.WHEAT).is(FeedTags.FORAGE), "wheat is forage");
        helper.assertTrue(new ItemStack(Items.WHEAT).is(FeedTags.GRAIN), "wheat is grain");
        helper.assertTrue(new ItemStack(Items.HAY_BLOCK).is(FeedTags.ANIMAL_FEED), "hay is animal feed");
        helper.assertTrue(new ItemStack(Items.CARROT).is(FeedTags.VEGETABLE), "carrot is a vegetable feed");
        helper.assertTrue(new ItemStack(Items.GOLDEN_CARROT).is(FeedTags.TREAT), "golden carrot is a treat");
        helper.assertTrue(!new ItemStack(Items.DIAMOND).is(FeedTags.ANIMAL_FEED), "diamonds are not feed");

        helper.assertTrue(FeedProfiles.diagnostics().isEmpty(),
            "the vanilla feed data pack loads cleanly: " + FeedProfiles.diagnostics());
        ResourceLocation cow = BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.COW);
        DietProfile cowDiet = FeedProfiles.dietFor(cow).orElseThrow(
            () -> new AssertionError("the data pack defines a cow diet"));
        helper.assertTrue(Math.abs(cowDiet.dailyDemand() - 4.0D) < 1.0E-9D, "cow demand comes from cow.json");
        helper.assertTrue(cowDiet.accepts(new ItemStack(Items.WHEAT)), "cows accept grain");
        helper.assertTrue(cowDiet.accepts(new ItemStack(Items.APPLE)), "cows accept forage");
        helper.assertTrue(!cowDiet.accepts(new ItemStack(Items.CARROT)), "cows do not accept vegetable-only feed");

        DietProfile pig = FeedProfiles.dietFor(BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.PIG)).orElseThrow();
        helper.assertTrue(pig.accepts(new ItemStack(Items.CARROT)), "pigs accept vegetables");
        helper.assertTrue(pig.accepts(new ItemStack(Items.POTATO)), "pigs accept potatoes");
        helper.assertTrue(!pig.accepts(new ItemStack(Items.APPLE)), "pigs do not accept forage-only apples");

        DietProfile chicken = FeedProfiles.dietFor(
            BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.CHICKEN)).orElseThrow();
        helper.assertTrue(chicken.accepts(new ItemStack(Items.WHEAT_SEEDS)), "chickens accept grain seeds");

        DietProfile horse = FeedProfiles.dietFor(
            BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.HORSE)).orElseThrow();
        helper.assertTrue(horse.accepts(new ItemStack(Items.GOLDEN_CARROT)), "horses accept treats");
        helper.assertTrue(Math.abs(FeedProfiles.config().deliveryCoefficient(8, 1) - 0.35D) < 1.0E-9D,
            "the grazing coefficient comes from config.json");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void penCardShowsFeedLinesAndDepositActionUsesExistingStorage(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 0, 1);
        try {
            fixture.day(0);
            fixture.refresh();
            HoldingKind.Held held = fixture.held();
            Set<String> keys = lineKeys(fixture.presence.lines(held, fixture.colony.view(fixture.level)));
            for (String expected : List.of("folkways_vanilla.pasture.feed.demand",
                    "folkways_vanilla.pasture.feed.intake", "folkways_vanilla.pasture.feed.grazing",
                    "folkways_vanilla.pasture.feed.delivery", "folkways_vanilla.pasture.feed.stock",
                    "folkways_vanilla.pasture.feed.days", "folkways_vanilla.pasture.feed.source",
                    "folkways_vanilla.pasture.feed.quality", "folkways_vanilla.pasture.feed.underfed")) {
                helper.assertTrue(keys.contains(expected), "the pen card shows " + expected + ", got " + keys);
            }
            List<Line> lines = fixture.presence.lines(held, fixture.colony.view(fixture.level));
            helper.assertTrue(mentions(lines, "folkways_vanilla.pasture.feed.quality.ordinary"),
                "an unfed ordinary pen shows the ordinary quality label: " + lines);
            List<Card.Element> elements = fixture.presence.elements();
            helper.assertTrue(elements.size() == 2 && elements.getFirst() instanceof Card.Element.Button button
                && button.routine().equals("feed_deposit"), "the pasture card has the feed deposit button");
            HoldingKind apiary = PasturePresence.apiaryHolding(fixture.presence);
            helper.assertTrue(apiary.elements().isEmpty(), "the apiary card has no feed deposit button");
            helper.assertTrue(apiary.lines(held, fixture.colony.view(fixture.level)).isEmpty(),
                "the apiary holding refuses a pasture card");

            ServerPlayer player = FakePlayerFactory.get(fixture.level,
                new GameProfile(UUID.randomUUID(), "feeder"));
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 3));
            Optional<List<DefinedFacilities.Problem>> deposited = fixture.presence.act(held, player,
                "feed_deposit", Map.of());
            helper.assertTrue(deposited.isPresent() && deposited.get().isEmpty(),
                "depositing feed succeeds: " + deposited);
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 3,
                "the held feed is stored in the pen's existing chest");
            helper.assertTrue(player.getItemInHand(InteractionHand.MAIN_HAND).isEmpty(),
                "the deposited stack leaves the player's hand");

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 2));
            Optional<List<DefinedFacilities.Problem>> refused = fixture.presence.act(held, player,
                "feed_deposit", Map.of());
            helper.assertTrue(refused.isPresent() && !refused.get().isEmpty(),
                "a non-feed item is refused by the deposit action");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 3,
                "a refused deposit leaves the chest unchanged");
            helper.assertTrue(player.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 2,
                "the refused stack stays in the player's hand");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void storageSummaryRecognizesExistingStoresAndKeepsHumanFoodApart(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 4, 1,
            new ItemStack(Items.WHEAT, 16), new ItemStack(Items.CARROT, 4));
        try {
            BlockPos extra = helper.absolutePos(new BlockPos(6, 1, 2));
            fixture.level.setBlockAndUpdate(extra, Blocks.CHEST.defaultBlockState());
            if (fixture.level.getBlockEntity(extra) instanceof ChestBlockEntity chest) {
                ItemStack premium = new ItemStack(Items.WHEAT, 3);
                QualityApi.set(premium, QualityDefinitions.PREMIUM_ID);
                chest.setItem(0, premium);
                chest.setItem(1, new ItemStack(Items.COOKED_BEEF, 2));
            }
            DietProfile cowDiet = cowDiet();
            FacilityFeedStore store = new FacilityFeedStore(fixture.level, fixture.zone);
            Set<BlockPos> positions = store.storagePositions();
            helper.assertValueEqual(positions.size(), 2, "both existing chests are recognized: " + positions);
            helper.assertTrue(positions.contains(fixture.chest) && positions.contains(extra),
                "the recognized positions are the two chests inside the zone");
            FacilityFeedStore.StorageSummary summary = store.summary(cowDiet, 3);
            helper.assertValueEqual(summary.stores(), 2, "two unique stores");
            helper.assertValueEqual(summary.blocks(), 2, "two storage blocks");
            helper.assertValueEqual(summary.stored(), 19L, "matching feed totals both chests: 16 + 3");
            helper.assertValueEqual(summary.premium(), 3L, "premium feed is counted apart");
            helper.assertValueEqual(summary.other(), 6L, "carrots and cooked beef stay human/other goods: 4 + 2");
            helper.assertValueEqual(summary.capacity(), 3456L, "two chests hold 54 slots of 64");
            helper.assertValueEqual(summary.room(), 3309L, "free feed room accounts for the stored stacks");
            helper.assertValueEqual(summary.days(), 6, "19 stored feed covers 6 days of 3 delivered");
            helper.assertValueEqual(store.count(cowDiet), 19L, "count matches the diet only");
            helper.assertValueEqual(store.summary(cowDiet, 0).days(), -1, "no delivery means unlimited days");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void automationInsertionFiltersHumanFoodButPlayersKeepDirectAccess(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 0, 1);
        try {
            fixture.day(0);
            fixture.refresh();
            IItemHandler handler = fixture.level.getCapability(Capabilities.ItemHandler.BLOCK, fixture.chest, null);
            helper.assertTrue(handler != null, "the pen chest exposes an item handler capability");
            ItemStack beef = new ItemStack(Items.COOKED_BEEF, 5);
            ItemStack refused = handler.insertItem(0, beef, false);
            helper.assertValueEqual(refused.getCount(), 5, "human food is refused by guarded automation insertion");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.COOKED_BEEF), 0,
                "no human food lands in the pasture storage through the capability");
            helper.assertTrue(!handler.isItemValid(0, beef), "the guarded handler reports human food invalid");

            ItemStack wheat = new ItemStack(Items.WHEAT, 6);
            ItemStack accepted = handler.insertItem(0, wheat, false);
            helper.assertTrue(accepted.isEmpty(), "feed is admitted by the guarded handler: " + accepted);
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 6,
                "feed lands in the existing chest");

            if (fixture.level.getBlockEntity(fixture.chest) instanceof ChestBlockEntity chest) {
                chest.setItem(10, new ItemStack(Items.COOKED_BEEF, 1));
            }
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.COOKED_BEEF), 1,
                "direct player container access is not filtered");
            PastureFeedGuard.forget(fixture.colony.id());
            IItemHandler unguarded = fixture.level.getCapability(Capabilities.ItemHandler.BLOCK, fixture.chest, null);
            ItemStack afterForget = unguarded.insertItem(1, new ItemStack(Items.COOKED_BEEF, 2), false);
            helper.assertTrue(afterForget.isEmpty(),
                "after the colony is forgotten the position is no longer guarded: " + afterForget);
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void feedPointAndTaskDrawFromFacilityStorage(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 0, 1, new ItemStack(Items.WHEAT, 8));
        try {
            DietProfile cowDiet = cowDiet();
            FacilityFeedStore store = new FacilityFeedStore(fixture.level, fixture.zone);
            FacilityFeedPoint point = new FacilityFeedPoint(fixture.zoneId);
            FacilityFeedTask task = new FacilityFeedTask(fixture.zoneId, point, 4);
            helper.assertValueEqual(point.facility(), fixture.zoneId, "the feed point reports its facility");
            helper.assertTrue(point.source() == FeedSource.FACILITY, "the feed point source is facility storage");
            helper.assertValueEqual(point.available(store, cowDiet), 8L, "the point reads stored feed");
            helper.assertTrue(task.ready(store, cowDiet), "the task is ready while storage holds feed");
            helper.assertValueEqual(task.wanted(), 4L, "the task wants the day's delivery requirement");
            helper.assertValueEqual(task.facility(), fixture.zoneId, "the task reports its facility");
            helper.assertTrue(task.source() == FeedSource.FACILITY, "the task source is facility storage");

            FeedDraw draw = task.run(store, cowDiet);
            helper.assertValueEqual(draw.total(), 4L, "the task draws its wanted amount");
            helper.assertValueEqual(draw.premium(), 0L, "ordinary wheat draws no premium");
            helper.assertTrue(draw.quality() == FeedQuality.ORDINARY, "an ordinary draw is ordinary quality");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 4,
                "drawing removes the feed from the existing chest");

            FacilityFeedTask zero = new FacilityFeedTask(fixture.zoneId, point, 0);
            helper.assertTrue(!zero.ready(store, cowDiet), "a zero-want task is not ready");
            helper.assertTrue(zero.run(store, cowDiet).isEmpty(), "a zero-want task draws nothing");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 4,
                "a zero-want task leaves storage unchanged");

            FacilityFeedTask rest = new FacilityFeedTask(fixture.zoneId, point, 100);
            FeedDraw remaining = rest.run(store, cowDiet);
            helper.assertValueEqual(remaining.total(), 4L, "a draw is capped by remaining stock");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 0, "storage is drawn to zero");
            helper.assertTrue(!task.ready(store, cowDiet), "empty storage is not ready");
            helper.assertTrue(task.run(store, cowDiet).isEmpty(), "empty storage draws nothing");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void premiumFeedQualitySwitchesRecordsAndSurvivesReload(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper, 0, 1);
        try {
            ItemStack premium = new ItemStack(Items.WHEAT, 8);
            QualityApi.set(premium, QualityDefinitions.PREMIUM_ID);
            helper.assertTrue(FeedQuality.of(premium) == FeedQuality.PREMIUM,
                "premium wheat carrying the quality component counts as premium feed");
            helper.assertTrue(FeedQuality.of(new ItemStack(Items.WHEAT)) == FeedQuality.ORDINARY,
                "plain wheat counts as ordinary feed");
            helper.assertTrue(FeedQuality.of(new ItemStack(Items.GOLDEN_CARROT)) == FeedQuality.ORDINARY,
                "a quality-eligible feed without the component is ordinary");
            fixture.fillChest(premium);

            fixture.day(0);
            fixture.refresh();
            FeedLedger first = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            helper.assertTrue(first.quality() == FeedQuality.PREMIUM, "an all-premium draw records premium quality");
            helper.assertValueEqual(first.delivered(), 4, "four premium wheat drawn");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 4, "chest keeps four");
            HoldingKind.Held held = fixture.held();
            List<Line> lines = fixture.presence.lines(held, fixture.colony.view(fixture.level));
            helper.assertTrue(mentions(lines, "folkways_vanilla.pasture.feed.quality.premium"),
                "the premium pen card shows the premium quality label: " + lines);
            helper.assertTrue(mentions(lines, "folkways_vanilla.pasture.feed.stock"),
                "the pen card shows storage stock");
            helper.assertTrue(mentions(lines, "folkways_vanilla.pasture.feed.source"),
                "the pen card shows the feed source");
            helper.assertTrue(mentions(lines, "folkways_vanilla.pasture.feed.days"),
                "the pen card shows storage days");

            PasturePresence reloaded = new PasturePresence(fixture.colony);
            FeedLedger restarted = reloaded.ledger(fixture.zoneId).orElseThrow();
            helper.assertTrue(restarted.quality() == FeedQuality.PREMIUM,
                "premium quality is read back from colony storage");
            reloaded.refresh(fixture.level.getServer());
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 4,
                "a reloaded presence does not charge the same day again");

            fixture.day(1);
            fixture.fillChest(new ItemStack(Items.WHEAT, 8));
            reloaded.refresh(fixture.level.getServer());
            FeedLedger ordinary = reloaded.ledger(fixture.zoneId).orElseThrow();
            helper.assertTrue(ordinary.day() == 1L, "the next day settles a new ledger");
            helper.assertTrue(ordinary.quality() == FeedQuality.ORDINARY,
                "switching storage to ordinary wheat records ordinary quality");
            helper.assertValueEqual(ordinary.delivered(), 4, "ordinary day draws four");

            fixture.day(2);
            ItemStack premiumHalf = new ItemStack(Items.WHEAT, 2);
            QualityApi.set(premiumHalf, QualityDefinitions.PREMIUM_ID);
            fixture.fillChest(premiumHalf, new ItemStack(Items.WHEAT, 2));
            reloaded.refresh(fixture.level.getServer());
            FeedLedger mixed = reloaded.ledger(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(mixed.delivered(), 4, "a mixed draw delivers four");
            helper.assertTrue(mixed.quality() == FeedQuality.ORDINARY,
                "mixing ordinary feed into the draw records ordinary quality");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 0,
                "the mixed stack is fully drawn");

            PasturePresence afterReload = new PasturePresence(fixture.colony);
            helper.assertTrue(afterReload.ledger(fixture.zoneId).orElseThrow().quality() == FeedQuality.ORDINARY,
                "ordinary quality after a switch survives reload");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    private static Outcome shear(ServerLevel level, Worker worker, Sheep sheep, double factor, long seed) {
        level.random.setSeed(seed);
        sheep.getRandom().setSeed(seed);
        PenNode.Chore chore = new PenNode.Chore(UUID.randomUUID(),
            new Quarry(sheep.getUUID(), WorkSite.on(sheep), Stances.WHEREVER), () -> { }, new PastDay());
        return new ShearNode(chore, factor).work(level, worker, sheep);
    }

    private static int total(List<ItemStack> stacks) {
        int total = 0;
        for (ItemStack stack : stacks) {
            total += stack.getCount();
        }
        return total;
    }

    private static DietProfile cowDiet() {
        return FeedProfiles.dietFor(BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.COW)).orElseThrow(
            () -> new AssertionError("the data pack defines a cow diet"));
    }

    private static boolean mentions(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Text text && mentions(text.component().getContents(), key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentions(net.minecraft.network.chat.ComponentContents contents, String key) {
        if (contents instanceof TranslatableContents translated) {
            if (translated.getKey().equals(key)) {
                return true;
            }
            for (Object arg : translated.getArgs()) {
                if (arg instanceof net.minecraft.network.chat.Component nested
                        && mentions(nested.getContents(), key)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<String> lineKeys(List<Line> lines) {
        Set<String> keys = new HashSet<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text
                    && text.component().getContents() instanceof TranslatableContents translated) {
                keys.add(translated.getKey());
            }
        }
        return keys;
    }

    private static int count(ServerLevel level, BlockPos pos, Item item) {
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

    private static final class Fixture implements AutoCloseable {

        final GameTestHelper helper;
        final ServerLevel level;
        final Colony colony;
        final ColonyFront front;
        final UUID zoneId;
        final ZoneView zone;
        final PasturePresence presence;
        final BlockPos chest;
        final List<Animal> animals = new ArrayList<>();
        final int cowCount;

        Fixture(GameTestHelper helper, int grazingCells, int cowCount, ItemStack... chestFill) {
            this.cowCount = cowCount;
            this.helper = helper;
            this.level = helper.getLevel();
            BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
            Set<BlockPos> cells = new LinkedHashSet<>();
            Set<BlockPos> pen = new LinkedHashSet<>();
            Set<BlockPos> grazing = new LinkedHashSet<>();
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < 2; z++) {
                    BlockPos at = origin.offset(x, 0, z).immutable();
                    prepareFloor(at);
                    pen.add(at);
                    cells.add(at);
                }
            }
            chest = origin.offset(2, 0, 1).immutable();
            level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            if (level.getBlockEntity(chest) instanceof ChestBlockEntity blockEntity) {
                for (int slot = 0; slot < chestFill.length; slot++) {
                    if (chestFill[slot] != null && !chestFill[slot].isEmpty()) {
                        blockEntity.setItem(slot, chestFill[slot].copy());
                    }
                }
            }
            for (int index = 0; index < grazingCells; index++) {
                BlockPos at = origin.offset(3 + index, 0, 0).immutable();
                prepareFloor(at);
                grazing.add(at);
                cells.add(at);
            }
            colony = Colonies.mint(level.getServer());
            front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(PastureContent.ANIMAL.key(),
                    new ColonySettings.Value.Choice(ResourceLocation.withDefaultNamespace("cow")))
                .with(PastureContent.TARGET.key(), new ColonySettings.Value.Count(8))
                .with(PastureContent.SHEAR.key(), new ColonySettings.Value.Flag(false));
            ColonyZone added = front.addZone(level, PastureContent.PASTURE, cells, settings).orElseThrow(
                () -> new AssertionError("the pasture zone is drawn"));
            zoneId = added.id();
            front.addParcel(level, zoneId, new Parcel("pen", ParcelRoles.PEN, pen, ParcelSettings.empty(),
                Optional.of("Pen"))).orElseThrow(() -> new AssertionError("the pen parcel is kept"));
            if (!grazing.isEmpty()) {
                front.addParcel(level, zoneId, new Parcel("grazing", ParcelRoles.GRAZING, grazing,
                    ParcelSettings.empty(), Optional.of("Grazing"))).orElseThrow(
                        () -> new AssertionError("the grazing parcel is kept"));
            }
            zone = front.zonesIn(level).stream().filter(found -> found.id().equals(zoneId)).findFirst().orElseThrow(
                () -> new AssertionError("the pasture zone is visible in the front"));
            presence = colony.service(PastureContent.ID, PasturePresence.class).orElseThrow(
                () -> new AssertionError("the pasture presence service is available"));
            for (int index = 0; index < cowCount; index++) {
                addCow(index);
            }
        }

        void fillChest(ItemStack... stacks) {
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

        private void prepareFloor(BlockPos at) {
            level.setBlockAndUpdate(at, Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(at.above(2), Blocks.AIR.defaultBlockState());
        }

        void addCow(int index) {
            List<BlockPos> spots = zone.cells().stream().filter(cell -> !cell.equals(chest))
                .sorted(java.util.Comparator.comparingInt((BlockPos cell) -> cell.getX())
                    .thenComparingInt(cell -> cell.getZ())).toList();
            BlockPos spot = spots.get(index % spots.size());
            Cow cow = EntityType.COW.create(level);
            cow.setUUID(new UUID(zoneId.getMostSignificantBits(), index + 1L));
            cow.moveTo(spot.getX() + 0.5D, spot.getY() + 1.0D, spot.getZ() + 0.5D);
            cow.setAge(0);
            level.addFreshEntity(cow);
            animals.add(cow);
        }

        void day(long day) {
            level.setDayTime(day * 24_000L + 1_000L);
        }

        void refresh() {
            presence.refresh(level.getServer());
        }

        HoldingKind.Held held() {
            return new HoldingKind.Held(colony, zoneId, PastureContent.PASTURE,
                zone.at(zone.cells().iterator().next()), Optional.of(zone), Optional.empty(), zone.settings());
        }

        @Override
        public void close() {
            animals.forEach(Animal::discard);
            ColonyFront.forget(colony.id());
            colony.raze();
        }
    }
}
