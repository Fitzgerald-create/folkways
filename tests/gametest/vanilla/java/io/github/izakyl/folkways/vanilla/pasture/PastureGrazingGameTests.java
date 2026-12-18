package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.feed.api.FeedConfig;
import io.github.izakyl.folkways.core.feed.api.FeedLedger;
import io.github.izakyl.folkways.core.feed.api.FeedTags;
import io.github.izakyl.folkways.core.feed.api.GrazingStock;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class PastureGrazingGameTests {

    private static final double EPSILON = 1.0E-9D;

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PastureGrazingGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void forageIsConsumedByDailyGrazingAndGrowsBack(GameTestHelper helper) {
        helper.assertTrue(Blocks.GRASS_BLOCK.defaultBlockState().is(FeedTags.GRAZEABLE),
            "grass blocks are grazeable through the block tag");
        helper.assertTrue(Blocks.SHORT_GRASS.defaultBlockState().is(FeedTags.GRAZEABLE),
            "short grass is grazeable through the block tag");
        helper.assertTrue(!Blocks.STONE.defaultBlockState().is(FeedTags.GRAZEABLE),
            "stone is not grazeable");

        Fixture fixture = new Fixture(helper,
            List.of(Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.STONE, Blocks.STONE),
            1, new ItemStack(Items.WHEAT, 16));
        try {
            fixture.day(0);
            fixture.refresh();
            FeedLedger first = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(first.grazingCells(), 5, "five grazing parcel cells set the area share");
            helper.assertTrue(Math.abs(first.dailyDemand() - 4.0D) < EPSILON, "cow demand is four");
            helper.assertTrue(Math.abs(first.grazingSupply() - 1.8D) < EPSILON,
                "grazing supplies its 1.8 share from full grass");
            helper.assertValueEqual(first.deliveryRequired(), 3, "the facility is asked for the rest: ceil(4 - 1.8)");
            helper.assertValueEqual(first.delivered(), 3, "three wheat come from the chest");
            helper.assertTrue(fixture.animals.getFirst().isAlive(), "the cow is alive");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 13, "the chest loses three");
            GrazingStock stock = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(stock.day(), 0L, "the forage reading settles on day zero");
            helper.assertValueEqual(stock.cells(), 3, "only the three tag-matching parcel cells count");
            helper.assertTrue(Math.abs(stock.capacity() - 3.0D) < EPSILON, "three grazeable cells hold three forage");
            helper.assertTrue(Math.abs(stock.stock() - 1.2D) < EPSILON, "grazing takes 1.8 of the 3.0 forage");

            fixture.day(1);
            fixture.refresh();
            FeedLedger second = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            GrazingStock next = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(next.day(), 1L, "the second day settles its own reading");
            helper.assertTrue(Math.abs(next.stock() - 0.9D) < EPSILON,
                "regrowth adds min(room 1.8, 3 cells x 0.5 = 1.5) then grazing takes 1.8: " + next);
            helper.assertTrue(Math.abs(second.grazingSupply() - 1.8D) < EPSILON, "grazing still covers its share");
            helper.assertValueEqual(second.delivered(), 3, "the facility tops up the same requirement");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 10,
                "one more day draws three wheat");

            fixture.day(2);
            fixture.refresh();
            GrazingStock third = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(third.stock() - 0.6D) < EPSILON,
                "recovery is capped by each day's regrowth: " + third);
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 7, "a third day draws three");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void grazeableTagDrivesForageAndNewGrassStartsFull(GameTestHelper helper) {
        Fixture fixture = new Fixture(helper,
            List.of(Blocks.STONE, Blocks.STONE, Blocks.STONE, Blocks.STONE), 1, new ItemStack(Items.WHEAT, 16));
        try {
            fixture.day(0);
            fixture.refresh();
            FeedLedger bare = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            GrazingStock empty = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(empty.cells(), 0, "a grazing parcel of stone holds no grazeable cell");
            helper.assertTrue(Math.abs(empty.capacity()) < EPSILON, "no grazeable cell means no forage capacity");
            helper.assertTrue(Math.abs(empty.stock()) < EPSILON, "no capacity means no stock");
            helper.assertValueEqual(bare.grazingCells(), 4, "the parcel still counts four grazing cells for the share");
            helper.assertTrue(Math.abs(bare.grazingSupply()) < EPSILON, "no grass means no grazing supply");
            helper.assertValueEqual(bare.deliveryRequired(), 4, "the facility is asked for the whole demand");
            helper.assertValueEqual(bare.delivered(), 4, "four wheat are drawn");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 12, "chest loses four");

            fixture.place(fixture.grazingCells.getFirst(), Blocks.GRASS_BLOCK);
            fixture.refresh();
            GrazingStock unscanned = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(unscanned.cells(), 0,
                "the same game day reuses its reading and does not rescan blocks");

            fixture.day(1);
            fixture.refresh();
            GrazingStock grown = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            FeedLedger day1 = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(grown.day(), 1L, "the new day scans the grazing parcel again");
            helper.assertValueEqual(grown.cells(), 1, "one grass block is now grazeable");
            helper.assertTrue(Math.abs(grown.capacity() - 1.0D) < EPSILON, "one cell holds one forage");
            helper.assertTrue(Math.abs(day1.grazingSupply() - 1.0D) < EPSILON,
                "grazing supplies the 1.0 on hand instead of its 1.8 share");
            helper.assertValueEqual(day1.deliveryRequired(), 3, "the facility tops up ceil(4 - 1.0) = 3");
            helper.assertValueEqual(day1.delivered(), 3, "three wheat are drawn");
            helper.assertTrue(Math.abs(grown.stock()) < EPSILON, "the fresh cell is grazed down to zero, not below");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 9, "chest loses three");

            fixture.day(2);
            fixture.refresh();
            FeedLedger day2 = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            GrazingStock regrown = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(regrown.stock()) < EPSILON,
                "one cell regrows 0.5 and grazing takes that 0.5, leaving zero: " + regrown);
            helper.assertTrue(Math.abs(day2.grazingSupply() - 0.5D) < EPSILON, "the regrown 0.5 is grazed");
            helper.assertValueEqual(day2.deliveryRequired(), 4, "the facility tops up ceil(4 - 0.5) = 4");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 5, "chest loses four");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void grazingFirstFacilityTopsUpAndShortageOnlyTrimsMainOutput(GameTestHelper helper) {
        List<Block> grass = List.of(Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK,
            Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK,
            Blocks.GRASS_BLOCK);
        Fixture fed = new Fixture(helper, grass, 1, new ItemStack(Items.WHEAT, 16));
        try {
            fed.day(0);
            fed.refresh();
            FeedLedger ledger = fed.presence.ledger(fed.zoneId).orElseThrow();
            helper.assertValueEqual(ledger.grazingCells(), 10, "ten grazing cells give the 0.35 tier");
            helper.assertTrue(Math.abs(ledger.deliveryCoefficient() - 0.35D) < EPSILON, "coefficient is 0.35");
            helper.assertTrue(Math.abs(ledger.grazingSupply() - 2.6D) < EPSILON, "grazing supplies 2.6 first");
            helper.assertValueEqual(ledger.deliveryRequired(), 2, "the facility tops up only the 1.4 remainder");
            helper.assertValueEqual(ledger.delivered(), 2, "the facility draws exactly its requirement");
            helper.assertTrue(Math.abs(ledger.intake() - 4.0D) < EPSILON, "grazing plus delivery feeds the cow");
            helper.assertTrue(ledger.fed(), "the cow is fed");
            helper.assertValueEqual(count(fed.level, fed.chest, Items.WHEAT), 14,
                "facility storage is not over-drawn when grazing leads");
            GrazingStock stock = fed.presence.grazing(fed.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(stock.stock() - 7.4D) < EPSILON,
                "the grass stock loses the 2.6 grazed, not the whole demand: " + stock);
            helper.assertTrue(Math.abs(stock.capacity() - 10.0D) < EPSILON, "ten grass blocks hold ten forage");
        } finally {
            fed.close();
        }

        Fixture thin = new Fixture(helper, grass, 1, new ItemStack(Items.WHEAT, 1));
        try {
            float health = thin.animals.getFirst().getHealth();
            thin.day(0);
            thin.refresh();
            FeedLedger ledger = thin.presence.ledger(thin.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(ledger.grazingSupply() - 2.6D) < EPSILON, "grazing still leads with 2.6");
            helper.assertValueEqual(ledger.deliveryRequired(), 2, "the facility is still asked for two");
            helper.assertValueEqual(ledger.delivered(), 1, "storage can only deliver the one wheat it holds");
            helper.assertTrue(Math.abs(ledger.intake() - 3.6D) < EPSILON, "intake is grazing 2.6 plus delivered 1");
            helper.assertTrue(!ledger.fed(), "the pen stays underfed when both sources fall short");
            helper.assertTrue(Math.abs(ledger.fedRatio() - 0.9D) < EPSILON, "fed ratio is 0.9");
            helper.assertTrue(Math.abs(ledger.shortfall() - 0.4D) < EPSILON, "shortfall is 0.4");
            helper.assertTrue(Math.abs(ledger.outputFactor(FeedConfig.DEFAULT) - 0.925D) < EPSILON,
                "the shortfall only trims the main output: 0.25 + 0.75 x 0.9");
            helper.assertTrue(Math.abs(ledger.grazingDemand() - 2.6D) < EPSILON, "the grazing need is 2.6");
            helper.assertValueEqual(count(thin.level, thin.chest, Items.WHEAT), 0, "the chest is drawn to zero");
            helper.assertTrue(thin.animals.getFirst().isAlive(), "a short day never kills the cow");
            helper.assertTrue(Math.abs(thin.animals.getFirst().getHealth() - health) < 1.0E-6F,
                "a short day never hurts the cow");
            helper.assertTrue(Math.abs(thin.presence.grazing(thin.zoneId).orElseThrow().stock() - 7.4D) < EPSILON,
                "grazing still only takes its 2.6 share");
        } finally {
            thin.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void bothSourcesShortNeverKillSwallowOrGoNegative(GameTestHelper helper) {
        Fixture barren = new Fixture(helper,
            List.of(Blocks.STONE, Blocks.STONE, Blocks.STONE, Blocks.STONE), 2,
            new ItemStack(Items.CARROT, 4), new ItemStack(Items.EGG, 5));
        try {
            float health = barren.animals.getFirst().getHealth();
            barren.day(0);
            barren.refresh();
            FeedLedger ledger = barren.presence.ledger(barren.zoneId).orElseThrow();
            helper.assertValueEqual(ledger.heads(), 2, "two heads are counted");
            helper.assertTrue(Math.abs(ledger.grazingSupply()) < EPSILON, "barren grazing supplies nothing");
            helper.assertValueEqual(ledger.deliveryRequired(), 8, "two cows need eight");
            helper.assertValueEqual(ledger.delivered(), 0, "storage holds no wheat to deliver");
            helper.assertTrue(Math.abs(ledger.intake()) < EPSILON, "no feed means no intake");
            helper.assertTrue(Math.abs(ledger.fedRatio()) < EPSILON, "no feed means zero fed ratio");
            helper.assertTrue(Math.abs(ledger.outputFactor(FeedConfig.DEFAULT) - 0.25D) < EPSILON,
                "the main output rests at the configured floor");
            helper.assertValueEqual(count(barren.level, barren.chest, Items.CARROT), 4,
                "non-feed goods in storage are never swallowed");
            helper.assertValueEqual(count(barren.level, barren.chest, Items.EGG), 5,
                "other goods remain untouched through hunger");
            helper.assertTrue(barren.animals.stream().allMatch(Animal::isAlive), "no animal dies of hunger");
            helper.assertTrue(Math.abs(barren.animals.getFirst().getHealth() - health) < 1.0E-6F,
                "no animal is hurt by hunger");
            GrazingStock empty = barren.presence.grazing(barren.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(empty.stock()) < EPSILON, "forage never goes negative");

            barren.day(1);
            barren.refresh();
            helper.assertTrue(barren.animals.stream().allMatch(Animal::isAlive), "a second hungry day is not fatal");
            helper.assertValueEqual(count(barren.level, barren.chest, Items.EGG), 5, "goods stay through day two");
            helper.assertTrue(Math.abs(barren.presence.grazing(barren.zoneId).orElseThrow().stock()) < EPSILON,
                "an empty grazing parcel stays at zero");
        } finally {
            barren.close();
        }

        Fixture overgrazed = new Fixture(helper,
            List.of(Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.STONE, Blocks.STONE), 2);
        try {
            float health = overgrazed.animals.getFirst().getHealth();
            overgrazed.day(0);
            overgrazed.refresh();
            FeedLedger first = overgrazed.presence.ledger(overgrazed.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(first.grazingSupply() - 2.0D) < EPSILON,
                "two grass cells supply the 2.0 grazing share on day zero");
            helper.assertValueEqual(first.deliveryRequired(), 6, "the facility is asked for ceil(8 - 2) = 6");
            helper.assertValueEqual(first.delivered(), 0, "no storage means no delivery");
            helper.assertTrue(Math.abs(first.intake() - 2.0D) < EPSILON, "intake is only the grazed 2.0");
            helper.assertTrue(Math.abs(first.fedRatio() - 0.25D) < EPSILON, "fed ratio is 2 / 8");
            helper.assertTrue(Math.abs(first.outputFactor(FeedConfig.DEFAULT) - 0.4375D) < EPSILON,
                "shortage trims the main output to 0.4375");
            helper.assertTrue(Math.abs(overgrazed.presence.grazing(overgrazed.zoneId).orElseThrow().stock())
                < EPSILON, "the two cells are grazed down to zero, never below");

            overgrazed.day(1);
            overgrazed.refresh();
            FeedLedger second = overgrazed.presence.ledger(overgrazed.zoneId).orElseThrow();
            GrazingStock regrown = overgrazed.presence.grazing(overgrazed.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(regrown.stock()) < EPSILON,
                "two cells regrow 1.0 and grazing takes it all, leaving zero: " + regrown);
            helper.assertTrue(Math.abs(second.grazingSupply() - 1.0D) < EPSILON,
                "overgrazing lowers grazing supply to the 1.0 regrowth");
            helper.assertValueEqual(second.deliveryRequired(), 7, "the facility must now cover ceil(8 - 1) = 7");
            helper.assertTrue(Math.abs(second.intake() - 1.0D) < EPSILON, "intake follows the lower grazing");
            helper.assertTrue(Math.abs(second.fedRatio() - 0.125D) < EPSILON, "fed ratio is 1 / 8");
            helper.assertTrue(overgrazed.animals.stream().allMatch(Animal::isAlive),
                "overgrazing never kills the herd");
            helper.assertTrue(Math.abs(overgrazed.animals.getFirst().getHealth() - health) < 1.0E-6F,
                "overgrazing never hurts the herd");
        } finally {
            overgrazed.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void forageSurvivesReloadAndSettlesOncePerDay(GameTestHelper helper) {
        List<Block> grass = List.of(Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK,
            Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK,
            Blocks.GRASS_BLOCK);
        Fixture fixture = new Fixture(helper, grass, 1, new ItemStack(Items.WHEAT, 16));
        try {
            fixture.day(0);
            fixture.refresh();
            FeedLedger first = fixture.presence.ledger(fixture.zoneId).orElseThrow();
            GrazingStock settled = fixture.presence.grazing(fixture.zoneId).orElseThrow();
            helper.assertTrue(Math.abs(settled.stock() - 7.4D) < EPSILON, "day zero leaves 7.4 forage");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 14, "day zero draws two");

            PasturePresence reloaded = new PasturePresence(fixture.colony);
            helper.assertValueEqual(reloaded.grazing(fixture.zoneId).orElseThrow(), settled,
                "the forage reading is read back from colony storage");
            helper.assertValueEqual(reloaded.ledger(fixture.zoneId).orElseThrow(), first,
                "the feed ledger is read back unchanged");
            reloaded.refresh(fixture.level.getServer());
            helper.assertValueEqual(reloaded.grazing(fixture.zoneId).orElseThrow(), settled,
                "a reloaded presence does not graze the same day twice");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 14,
                "a reloaded presence does not charge the same day twice");

            fixture.place(fixture.grazingCells.getFirst(), Blocks.STONE);
            reloaded.refresh(fixture.level.getServer());
            helper.assertValueEqual(reloaded.grazing(fixture.zoneId).orElseThrow().cells(), 10,
                "a same-day refresh does not rescan the grazing parcel");

            fixture.day(1);
            reloaded.refresh(fixture.level.getServer());
            GrazingStock next = reloaded.grazing(fixture.zoneId).orElseThrow();
            FeedLedger second = reloaded.ledger(fixture.zoneId).orElseThrow();
            helper.assertValueEqual(next.day(), 1L, "the next game day settles a new forage reading");
            helper.assertValueEqual(next.cells(), 9, "the next day rescans and finds nine grazeable cells");
            helper.assertTrue(Math.abs(next.capacity() - 9.0D) < EPSILON, "nine cells hold nine forage");
            helper.assertTrue(Math.abs(next.stock() - 6.4D) < EPSILON,
                "the lost cell clamps capacity, regrowth fills to 9.0 and grazing takes 2.6: " + next);
            helper.assertTrue(Math.abs(second.grazingSupply() - 2.6D) < EPSILON, "grazing supplies 2.6");
            helper.assertValueEqual(second.delivered(), 2, "the facility still tops up two");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 12, "day one draws two");

            PasturePresence again = new PasturePresence(fixture.colony);
            helper.assertValueEqual(again.grazing(fixture.zoneId).orElseThrow(), next,
                "the next day's forage survives reload as well");
            again.refresh(fixture.level.getServer());
            helper.assertValueEqual(again.grazing(fixture.zoneId).orElseThrow(), next,
                "the reloaded next-day reading is not grazed twice");
            helper.assertValueEqual(count(fixture.level, fixture.chest, Items.WHEAT), 12,
                "the reloaded next-day reading does not charge twice");
        } finally {
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void penCardShowsForageDemandAndGrazeableDays(GameTestHelper helper) {
        List<Block> grass = List.of(Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK,
            Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK,
            Blocks.GRASS_BLOCK);
        Fixture grazed = new Fixture(helper, grass, 1, new ItemStack(Items.WHEAT, 8));
        try {
            grazed.day(0);
            grazed.refresh();
            List<Line> lines = grazed.presence.lines(grazed.held(), grazed.colony.view(grazed.level));
            Set<String> keys = lineKeys(lines);
            for (String expected : List.of("folkways_vanilla.pasture.feed.forage",
                    "folkways_vanilla.pasture.feed.grazing.need",
                    "folkways_vanilla.pasture.feed.grazing.days")) {
                helper.assertTrue(keys.contains(expected), "the pen card shows " + expected + ", got " + keys);
            }
            TranslatableContents forage = contents(lines, "folkways_vanilla.pasture.feed.forage");
            helper.assertValueEqual(forage.getArgs()[0], "7.40", "forage stock on the card");
            helper.assertValueEqual(forage.getArgs()[1], "10.00", "forage capacity on the card");
            helper.assertValueEqual(forage.getArgs()[2], 10, "grazeable cells on the card");
            TranslatableContents need = contents(lines, "folkways_vanilla.pasture.feed.grazing.need");
            helper.assertValueEqual(need.getArgs()[0], "2.60", "daily grazing need on the card");
            TranslatableContents days = contents(lines, "folkways_vanilla.pasture.feed.grazing.days");
            helper.assertValueEqual(days.getArgs()[0], 2, "7.40 forage covers 2 days of 2.60 grazing need");
        } finally {
            grazed.close();
        }

        Fixture confined = new Fixture(helper, List.of(), 1, new ItemStack(Items.WHEAT, 8));
        try {
            confined.day(0);
            confined.refresh();
            List<Line> lines = confined.presence.lines(confined.held(), confined.colony.view(confined.level));
            Set<String> keys = lineKeys(lines);
            helper.assertTrue(keys.contains("folkways_vanilla.pasture.feed.grazing.days.none"),
                "a pen with no grazing parcel needs no grazing: " + keys);
            helper.assertTrue(!keys.contains("folkways_vanilla.pasture.feed.grazing.days"),
                "a pen with no grazing parcel shows no grazeable days count");
            TranslatableContents forage = contents(lines, "folkways_vanilla.pasture.feed.forage");
            helper.assertValueEqual(forage.getArgs()[0], "0.00", "no grazing parcel means no forage stock");
            helper.assertValueEqual(forage.getArgs()[1], "0.00", "no grazing parcel means no forage capacity");
            helper.assertValueEqual(forage.getArgs()[2], 0, "no grazing parcel means no grazeable cells");
            TranslatableContents need = contents(lines, "folkways_vanilla.pasture.feed.grazing.need");
            helper.assertValueEqual(need.getArgs()[0], "0.00", "no grazing parcel means no grazing need");
        } finally {
            confined.close();
        }
        helper.succeed();
    }

    private static TranslatableContents contents(List<Line> lines, String key) {
        for (Line line : lines) {
            if (line instanceof Line.Text text
                    && text.component().getContents() instanceof TranslatableContents translated
                    && translated.getKey().equals(key)) {
                return translated;
            }
        }
        throw new AssertionError("the pen card shows " + key + ", got " + lineKeys(lines));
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
        final List<BlockPos> grazingCells = new ArrayList<>();
        final List<Animal> animals = new ArrayList<>();

        Fixture(GameTestHelper helper, List<Block> grazingBlocks, int cowCount, ItemStack... chestFill) {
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
            for (int index = 0; index < grazingBlocks.size(); index++) {
                BlockPos at = origin.offset(3 + index, 0, 0).immutable();
                prepareFloor(at);
                level.setBlockAndUpdate(at, grazingBlocks.get(index).defaultBlockState());
                grazing.add(at);
                cells.add(at);
                grazingCells.add(at);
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

        private void prepareFloor(BlockPos at) {
            level.setBlockAndUpdate(at, Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(at.above(2), Blocks.AIR.defaultBlockState());
        }

        void place(BlockPos at, Block block) {
            level.setBlockAndUpdate(at, block.defaultBlockState());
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
