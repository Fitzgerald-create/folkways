package io.github.izakyl.folkways.core.feed.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.base.persist.Reader;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public final class GrazingFeedTest {

    private static final ResourceLocation COW = ResourceLocation.withDefaultNamespace("cow");

    @BeforeClass
    public static void bootstrap() {
        FeedTestSupport.bootstrap();
    }

    @AfterClass
    public static void reset() {
        FeedProfiles.reload(FeedTestSupport.manager(Map.of()));
    }

    private static DietProfile cowDiet() {
        return new DietProfile(ResourceLocation.fromNamespaceAndPath("folkways_test", "cow"),
            Optional.of(COW), false, List.of(FeedSelector.parse("minecraft:wheat")), 4.0D);
    }

    @Test
    public void forageTagIsTheSharedGrazeableBlockTag() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "grazeable"),
            FeedTags.GRAZEABLE.location());
        assertEquals(net.minecraft.core.registries.Registries.BLOCK, FeedTags.GRAZEABLE.registry());
    }

    @Test
    public void forageConfigDefaultsAndValidation() {
        assertEquals(1.0D, FeedConfig.DEFAULT.forage().capacityPerCell(), 1.0E-9D);
        assertEquals(0.5D, FeedConfig.DEFAULT.forage().regrowthPerCellPerDay(), 1.0E-9D);
        FeedConfig twoArg = new FeedConfig(List.of(new FeedConfig.Tier(0.0D, 1.0D)), 0.25D);
        assertEquals(FeedConfig.Forage.DEFAULT, twoArg.forage());
        assertThrows(IllegalArgumentException.class, () -> new FeedConfig.Forage(0.0D, 0.5D));
        assertThrows(IllegalArgumentException.class, () -> new FeedConfig.Forage(-1.0D, 0.5D));
        assertThrows(IllegalArgumentException.class, () -> new FeedConfig.Forage(Double.NaN, 0.5D));
        assertThrows(IllegalArgumentException.class, () -> new FeedConfig.Forage(1.0D, -0.1D));
        assertThrows(IllegalArgumentException.class, () -> new FeedConfig.Forage(1.0D, Double.POSITIVE_INFINITY));
    }

    @Test
    public void configFileForageIsParsedAndValidated() {
        FeedConfig parsed = FeedProfiles.parseConfig("folkways_test:config.json", FeedTestSupport.json("""
            {"schema_version": 1, "shortage_output_floor": 0.25,
             "delivery_coefficients": [{"min_grazing_cells_per_head": 0.0, "coefficient": 1.0}],
             "forage": {"capacity_per_cell": 2.5, "regrowth_per_cell_per_day": 0.75}}
            """));
        assertEquals(2.5D, parsed.forage().capacityPerCell(), 1.0E-9D);
        assertEquals(0.75D, parsed.forage().regrowthPerCellPerDay(), 1.0E-9D);

        FeedConfig withoutForage = FeedProfiles.parseConfig("folkways_test:config.json", FeedTestSupport.json("""
            {"schema_version": 1, "shortage_output_floor": 0.25,
             "delivery_coefficients": [{"min_grazing_cells_per_head": 0.0, "coefficient": 1.0}]}
            """));
        assertEquals(FeedConfig.Forage.DEFAULT, withoutForage.forage());

        assertThrows(IllegalArgumentException.class, () -> FeedProfiles.parseConfig("folkways_test:config.json",
            FeedTestSupport.json("""
                {"shortage_output_floor": 0.25,
                 "delivery_coefficients": [{"min_grazing_cells_per_head": 0.0, "coefficient": 1.0}],
                 "forage": 1.0}
                """)));
        assertThrows(IllegalArgumentException.class, () -> FeedProfiles.parseConfig("folkways_test:config.json",
            FeedTestSupport.json("""
                {"shortage_output_floor": 0.25,
                 "delivery_coefficients": [{"min_grazing_cells_per_head": 0.0, "coefficient": 1.0}],
                 "forage": {"capacity_per_cell": 1.0}}
                """)));
        assertThrows(IllegalArgumentException.class, () -> FeedProfiles.parseConfig("folkways_test:config.json",
            FeedTestSupport.json("""
                {"shortage_output_floor": 0.25,
                 "delivery_coefficients": [{"min_grazing_cells_per_head": 0.0, "coefficient": 1.0}],
                 "forage": {"capacity_per_cell": 1.0, "regrowth_per_cell_per_day": 0.5, "extra": 1.0}}
                """)));
        assertThrows(IllegalArgumentException.class, () -> FeedProfiles.parseConfig("folkways_test:config.json",
            FeedTestSupport.json("""
                {"shortage_output_floor": 0.25,
                 "delivery_coefficients": [{"min_grazing_cells_per_head": 0.0, "coefficient": 1.0}],
                 "forage": {"capacity_per_cell": -1.0, "regrowth_per_cell_per_day": 0.5}}
                """)));
    }

    @Test
    public void grazingStockStartsFullGrowsBackAndNeverGoesNegative() {
        GrazingStock full = GrazingStock.full(0L, 4, 1.0D);
        assertEquals(0L, full.day());
        assertEquals(4, full.cells());
        assertEquals(4.0D, full.capacity(), 1.0E-9D);
        assertEquals(4.0D, full.stock(), 1.0E-9D);

        GrazingStock grazed = full.consume(0L, 1.8D);
        assertEquals(2.2D, grazed.stock(), 1.0E-9D);
        assertEquals(4.0D, grazed.capacity(), 1.0E-9D);

        GrazingStock recovered = grazed.recover(1L, 0.5D);
        assertEquals(1L, recovered.day());
        assertEquals(4.0D, recovered.stock(), 1.0E-9D);

        GrazingStock dry = full.consume(0L, 99.0D);
        assertEquals(0.0D, dry.stock(), 1.0E-9D);
        assertEquals(0.0D, dry.consume(1L, 1.0D).stock(), 1.0E-9D);
        assertEquals(4.0D, full.consume(0L, -3.0D).stock(), 1.0E-9D);

        GrazingStock slow = new GrazingStock(0L, 2, 0.0D, 2.0D).recover(1L, 0.5D);
        assertEquals(1.0D, slow.stock(), 1.0E-9D);
        GrazingStock capped = new GrazingStock(0L, 2, 1.75D, 2.0D).recover(1L, 0.5D);
        assertEquals(2.0D, capped.stock(), 1.0E-9D);
        assertEquals(0.0D, new GrazingStock(0L, 2, 0.0D, 2.0D).recover(1L, 0.0D).stock(), 1.0E-9D);
        assertEquals(0.0D, GrazingStock.full(0L, 0, 1.0D).stock(), 1.0E-9D);
    }

    @Test
    public void grazingStockResizeStartsNewCellsFullAndClampsLostCells() {
        GrazingStock partial = new GrazingStock(3L, 4, 1.0D, 4.0D);
        GrazingStock grown = partial.resized(8, 1.0D);
        assertEquals(8, grown.cells());
        assertEquals(8.0D, grown.capacity(), 1.0E-9D);
        assertEquals(5.0D, grown.stock(), 1.0E-9D);

        GrazingStock shrunk = partial.resized(2, 1.0D);
        assertEquals(2, shrunk.cells());
        assertEquals(2.0D, shrunk.capacity(), 1.0E-9D);
        assertEquals(1.0D, shrunk.stock(), 1.0E-9D);

        GrazingStock fewer = GrazingStock.full(0L, 4, 1.0D).resized(2, 1.0D);
        assertEquals(2.0D, fewer.stock(), 1.0E-9D);

        GrazingStock empty = partial.resized(0, 1.0D);
        assertEquals(0.0D, empty.capacity(), 1.0E-9D);
        assertEquals(0.0D, empty.stock(), 1.0E-9D);
    }

    @Test
    public void daysCoveredByForageFollowTheDailyNeed() {
        GrazingStock stock = new GrazingStock(0L, 10, 7.4D, 10.0D);
        assertEquals(2, stock.days(2.6D));
        assertEquals(0, stock.days(7.5D));
        assertEquals(7, stock.days(1.0D));
        assertEquals(-1, stock.days(0.0D));
        assertEquals(-1, stock.days(-3.0D));
        assertEquals(-1, stock.days(Double.NaN));
    }

    @Test
    public void grazingStockRoundTripsAndRejectsInvalidValues() {
        GrazingStock original = new GrazingStock(6L, 5, 1.25D, 5.0D);
        CompoundTag saved = original.save();
        Optional<GrazingStock> loaded = GrazingStock.load(Reader.of(saved));
        assertTrue(loaded.isPresent());
        assertEquals(original, loaded.get());

        CompoundTag missing = original.save();
        missing.remove("stock");
        assertTrue(GrazingStock.load(Reader.of(missing)).isEmpty());
        CompoundTag over = original.save();
        over.putDouble("stock", 6.0D);
        assertTrue(GrazingStock.load(Reader.of(over)).isEmpty());
        CompoundTag negative = original.save();
        negative.putInt("cells", -1);
        assertTrue(GrazingStock.load(Reader.of(negative)).isEmpty());

        assertThrows(IllegalArgumentException.class, () -> new GrazingStock(0L, -1, 0.0D, 0.0D));
        assertThrows(IllegalArgumentException.class, () -> new GrazingStock(0L, 1, -1.0D, 1.0D));
        assertThrows(IllegalArgumentException.class, () -> new GrazingStock(0L, 1, 0.0D, -1.0D));
        assertThrows(IllegalArgumentException.class, () -> new GrazingStock(0L, 1, 2.0D, 1.0D));
        assertThrows(IllegalArgumentException.class, () -> new GrazingStock(0L, 1, Double.NaN, 1.0D));
    }

    @Test
    public void grazingComesFirstAndFacilityTopsUpTheRest() {
        FeedConfig config = FeedConfig.DEFAULT;
        FeedLedger.Demand generous = FeedLedger.demand(cowDiet(), 1, 10, config, 100.0D);
        assertEquals(0.35D, generous.deliveryCoefficient(), 1.0E-9D);
        assertEquals(2.6D, generous.grazingSupply(), 1.0E-9D);
        assertEquals(2, generous.deliveryRequired());
        assertEquals(generous, FeedLedger.demand(cowDiet(), 1, 10, config));

        FeedLedger.Demand partly = FeedLedger.demand(cowDiet(), 1, 10, config, 1.2D);
        assertEquals(1.2D, partly.grazingSupply(), 1.0E-9D);
        assertEquals(3, partly.deliveryRequired());

        FeedLedger.Demand none = FeedLedger.demand(cowDiet(), 1, 10, config, 0.0D);
        assertEquals(0.0D, none.grazingSupply(), 1.0E-9D);
        assertEquals(4, none.deliveryRequired());

        assertEquals(4, FeedLedger.demand(cowDiet(), 1, 10, config, -5.0D).deliveryRequired());
        FeedLedger.Demand unknown = FeedLedger.demand(cowDiet(), 1, 10, config, Double.NaN);
        assertEquals(0.0D, unknown.grazingSupply(), 1.0E-9D);
        assertEquals(4, unknown.deliveryRequired());

        FeedLedger.Demand confined = FeedLedger.demand(cowDiet(), 1, 0, config, 100.0D);
        assertEquals(0.0D, confined.grazingSupply(), 1.0E-9D);
        assertEquals(4, confined.deliveryRequired());

        FeedLedger.Demand zeroHeads = FeedLedger.demand(cowDiet(), 0, 10, config, 5.0D);
        assertEquals(0.0D, zeroHeads.grazingSupply(), 1.0E-9D);
        assertEquals(0, zeroHeads.deliveryRequired());
    }

    @Test
    public void settleWithForageNeverOverdrawsGrazingOrDelivery() {
        FeedConfig config = FeedConfig.DEFAULT;
        FeedLedger fed = FeedLedger.settle(5L, COW, 1, 10, cowDiet(), config, FeedDraw.ordinary(2), 10.0D);
        assertEquals(2.6D, fed.grazingSupply(), 1.0E-9D);
        assertEquals(2, fed.delivered());
        assertEquals(4.0D, fed.intake(), 1.0E-9D);
        assertTrue(fed.fed());
        assertEquals(2.6D, fed.grazingDemand(), 1.0E-9D);

        FeedLedger shortGrass = FeedLedger.settle(5L, COW, 1, 10, cowDiet(), config, FeedDraw.ordinary(1), 1.2D);
        assertEquals(1.2D, shortGrass.grazingSupply(), 1.0E-9D);
        assertEquals(3, shortGrass.deliveryRequired());
        assertEquals(1, shortGrass.delivered());
        assertEquals(2.2D, shortGrass.intake(), 1.0E-9D);
        assertEquals(0.55D, shortGrass.fedRatio(), 1.0E-9D);
        assertEquals(0.6625D, shortGrass.outputFactor(config), 1.0E-9D);
        assertEquals(1.8D, shortGrass.shortfall(), 1.0E-9D);
        assertFalse(shortGrass.fed());

        FeedLedger starved = FeedLedger.settle(5L, COW, 1, 10, cowDiet(), config, FeedDraw.EMPTY, 0.0D);
        assertEquals(0.0D, starved.grazingSupply(), 1.0E-9D);
        assertEquals(4, starved.deliveryRequired());
        assertEquals(0.0D, starved.intake(), 1.0E-9D);
        assertEquals(0.25D, starved.outputFactor(config), 1.0E-9D);

        FeedLedger lush = FeedLedger.settle(5L, COW, 1, 10, cowDiet(), config, FeedDraw.EMPTY, 1000.0D);
        assertEquals(2.6D, lush.grazingSupply(), 1.0E-9D);
        assertEquals(0, lush.delivered());
    }
}
