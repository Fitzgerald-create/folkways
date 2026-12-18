package io.github.izakyl.folkways.core.feed.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.base.persist.Reader;
import java.util.List;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class FeedLedgerTest {

    private static final ResourceLocation COW = ResourceLocation.withDefaultNamespace("cow");

    private static DietProfile cowDiet() {
        return new DietProfile(ResourceLocation.fromNamespaceAndPath("folkways_test", "cow"),
            Optional.of(COW), false, List.of(FeedSelector.parse("minecraft:wheat")), 4.0D);
    }

    @Test
    public void demandSplitsGrazingAndFacilityShares() {
        FeedConfig config = FeedConfig.DEFAULT;
        FeedLedger.Demand confined = FeedLedger.demand(cowDiet(), 2, 0, config);
        assertEquals(8.0D, confined.dailyDemand(), 1.0E-9D);
        assertEquals(1.0D, confined.deliveryCoefficient(), 1.0E-9D);
        assertEquals(0.0D, confined.grazingSupply(), 1.0E-9D);
        assertEquals(8, confined.deliveryRequired());

        FeedLedger.Demand grazed = FeedLedger.demand(cowDiet(), 2, 8, config);
        assertEquals(0.55D, grazed.deliveryCoefficient(), 1.0E-9D);
        assertEquals(3.6D, grazed.grazingSupply(), 1.0E-9D);
        assertEquals(5, grazed.deliveryRequired());
        assertTrue(grazed.deliveryRequired() < confined.deliveryRequired());

        FeedLedger.Demand empty = FeedLedger.demand(cowDiet(), 0, 12, config);
        assertEquals(0.0D, empty.dailyDemand(), 1.0E-9D);
        assertEquals(1.0D, empty.deliveryCoefficient(), 1.0E-9D);
        assertEquals(0, empty.deliveryRequired());
    }

    @Test
    public void settledLedgerRecordsIntakeAndShortfallWithoutNegatives() {
        FeedConfig config = FeedConfig.DEFAULT;
        FeedLedger fed = FeedLedger.settle(3L, COW, 2, 8, cowDiet(), config, 5);
        assertEquals(5, fed.delivered());
        assertEquals(8.0D, fed.intake(), 1.0E-9D);
        assertEquals(1.0D, fed.fedRatio(), 1.0E-9D);
        assertTrue(fed.fed());
        assertEquals(0.0D, fed.shortfall(), 1.0E-9D);
        assertEquals(1.0D, fed.outputFactor(config), 1.0E-9D);

        // Over-delivery never counts more than the day's requirement.
        FeedLedger over = FeedLedger.settle(3L, COW, 2, 8, cowDiet(), config, 99);
        assertEquals(5, over.delivered());
        assertEquals(8.0D, over.intake(), 1.0E-9D);

        FeedLedger short_ = FeedLedger.settle(3L, COW, 2, 8, cowDiet(), config, 2);
        assertEquals(2, short_.delivered());
        assertEquals(5.6D, short_.intake(), 1.0E-9D);
        assertEquals(0.7D, short_.fedRatio(), 1.0E-9D);
        assertFalse(short_.fed());
        assertEquals(2.4D, short_.shortfall(), 1.0E-9D);
        assertEquals(0.775D, short_.outputFactor(config), 1.0E-9D);

        FeedLedger starved = FeedLedger.settle(3L, COW, 2, 0, cowDiet(), config, -4);
        assertEquals(0, starved.delivered());
        assertEquals(0.0D, starved.intake(), 1.0E-9D);
        assertEquals(0.0D, starved.fedRatio(), 1.0E-9D);
        assertEquals(8.0D, starved.shortfall(), 1.0E-9D);
        assertEquals(0.25D, starved.outputFactor(config), 1.0E-9D);
    }

    @Test
    public void ledgerRoundTripsThroughPersistence() {
        FeedLedger original = FeedLedger.settle(7L, COW, 3, 12, cowDiet(), FeedConfig.DEFAULT, 4);
        CompoundTag saved = original.save();
        Optional<FeedLedger> loaded = FeedLedger.load(Reader.of(saved));
        assertTrue(loaded.isPresent());
        assertEquals(original, loaded.get());

        CompoundTag broken = original.save();
        broken.remove("intake");
        assertTrue(FeedLedger.load(Reader.of(broken)).isEmpty());
        CompoundTag negative = original.save();
        negative.putInt("heads", -1);
        assertTrue(FeedLedger.load(Reader.of(negative)).isEmpty());
    }

    @Test
    public void ratioToleranceTreatsTinyRoundingLossAsFed() {
        FeedConfig config = FeedConfig.DEFAULT;
        FeedLedger almost = new FeedLedger(1L, COW, 1, 0, 4.0D, 1.0D, 0.0D, 4, 4,
            4.0D - 1.0E-10D, (4.0D - 1.0E-10D) / 4.0D);
        assertTrue(almost.fed());
        assertEquals(1.0D, almost.outputFactor(config), 1.0E-9D);
    }
}
