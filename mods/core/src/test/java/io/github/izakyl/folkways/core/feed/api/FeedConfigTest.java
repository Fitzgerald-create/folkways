package io.github.izakyl.folkways.core.feed.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;
import org.junit.Test;

public final class FeedConfigTest {

    @Test
    public void defaultTiersLowerDeliveryAsGrazingGrows() {
        FeedConfig config = FeedConfig.DEFAULT;
        assertEquals(1.0D, config.deliveryCoefficient(0, 1), 1.0E-9D);
        assertEquals(1.0D, config.deliveryCoefficient(1.99D), 1.0E-9D);
        assertEquals(0.75D, config.deliveryCoefficient(2, 1), 1.0E-9D);
        assertEquals(0.75D, config.deliveryCoefficient(3.9D), 1.0E-9D);
        assertEquals(0.55D, config.deliveryCoefficient(4, 1), 1.0E-9D);
        assertEquals(0.55D, config.deliveryCoefficient(8, 2), 1.0E-9D);
        assertEquals(0.35D, config.deliveryCoefficient(8, 1), 1.0E-9D);
        assertEquals(0.35D, config.deliveryCoefficient(64, 2), 1.0E-9D);
        assertEquals(1.0D, config.deliveryCoefficient(10, 0), 1.0E-9D);
        assertEquals(1.0D, config.deliveryCoefficient(-5, 1), 1.0E-9D);
    }

    @Test
    public void shortageFactorRunsFromFloorToFull() {
        FeedConfig config = FeedConfig.DEFAULT;
        assertEquals(1.0D, config.outputFactor(1.0D), 1.0E-9D);
        assertEquals(1.0D, config.outputFactor(2.0D), 1.0E-9D);
        assertEquals(0.25D, config.outputFactor(0.0D), 1.0E-9D);
        assertEquals(0.625D, config.outputFactor(0.5D), 1.0E-9D);
        assertEquals(0.25D, config.outputFactor(Double.NaN), 1.0E-9D);
        FeedConfig flat = new FeedConfig(List.of(new FeedConfig.Tier(0, 1.0D)), 0.0D);
        assertEquals(0.5D, flat.outputFactor(0.5D), 1.0E-9D);
        FeedConfig never = new FeedConfig(List.of(new FeedConfig.Tier(0, 1.0D)), 1.0D);
        assertEquals(1.0D, never.outputFactor(0.0D), 1.0E-9D);
    }

    @Test
    public void rejectsInvalidTierTablesAndFloors() {
        assertThrows(IllegalArgumentException.class, () -> new FeedConfig(List.of(), 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(1.0D, 1.0D)), 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(0.0D, 1.0D), new FeedConfig.Tier(0.0D, 0.5D)), 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(0.0D, 0.5D), new FeedConfig.Tier(2.0D, 0.75D)), 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(-1.0D, 1.0D)), 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(0.0D, 0.0D)), 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(0.0D, 1.1D)), 0.25D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(0.0D, 1.0D)), -0.01D));
        assertThrows(IllegalArgumentException.class,
            () -> new FeedConfig(List.of(new FeedConfig.Tier(0.0D, 1.0D)), 1.01D));
    }
}
