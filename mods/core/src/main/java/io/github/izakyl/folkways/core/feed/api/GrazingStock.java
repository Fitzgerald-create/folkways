package io.github.izakyl.folkways.core.feed.api;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;

/**
 * The forage on hand in one pasture zone's grazing parcels: how many grazeable cells were found, the forage they
 * hold and how much of it is left, plus the game day this reading belongs to.
 */
public record GrazingStock(long day, int cells, double stock, double capacity) {

    public static final double EPSILON = 1.0E-9D;

    public GrazingStock {
        if (cells < 0) {
            throw new IllegalArgumentException("grazeable cells must not be negative");
        }
        if (!Double.isFinite(stock) || stock < 0.0D || !Double.isFinite(capacity) || capacity < 0.0D) {
            throw new IllegalArgumentException("forage amounts must be finite and non-negative");
        }
        if (stock > capacity + EPSILON) {
            throw new IllegalArgumentException("forage stock must not exceed the grazing capacity");
        }
        stock = Math.min(stock, capacity);
    }

    /** A newly scanned grazing area starts with every grazeable cell at full forage. */
    public static GrazingStock full(long day, int cells, double capacityPerCell) {
        int count = Math.max(0, cells);
        double capacity = Math.max(0.0D, count * capacityPerCell);
        return new GrazingStock(day, count, capacity, capacity);
    }

    /**
     * Resizes the area to a fresh scan: newly grazeable cells start full and cells lost take no stock with them, so
     * the stock always stays within the new capacity.
     */
    public GrazingStock resized(int scanned, double capacityPerCell) {
        int count = Math.max(0, scanned);
        double next = Math.max(0.0D, count * capacityPerCell);
        double adjusted = Math.min(next, stock + Math.max(0.0D, next - capacity));
        return new GrazingStock(day, count, adjusted, next);
    }

    /** One game day's regrowth: bounded by the room left under capacity and by the cells' daily regrowth. */
    public GrazingStock recover(long today, double regrowthPerCellPerDay) {
        double room = Math.max(0.0D, capacity - stock);
        double gain = Math.min(room, Math.max(0.0D, regrowthPerCellPerDay) * cells);
        return new GrazingStock(today, cells, Math.min(capacity, stock + gain), capacity);
    }

    /** Takes the day's grazed forage, never more than what is on hand, and moves the record to {@code today}. */
    public GrazingStock consume(long today, double grazed) {
        double used = Math.min(stock, Math.max(0.0D, grazed));
        return new GrazingStock(today, cells, stock - used, capacity);
    }

    /** Whole days the stock covers the daily grazing need; {@code -1} when there is no need to cover. */
    public int days(double dailyNeed) {
        if (!Double.isFinite(dailyNeed) || dailyNeed <= EPSILON) {
            return -1;
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.floor(stock / dailyNeed + EPSILON));
    }

    public CompoundTag save() {
        return Writer.of()
            .longValue("day", day)
            .integer("cells", cells)
            .doubleValue("stock", stock)
            .doubleValue("capacity", capacity)
            .tag();
    }

    public static Optional<GrazingStock> load(Reader reader) {
        Optional<Long> day = reader.longValue("day");
        Optional<Integer> cells = reader.integer("cells");
        Optional<Double> stock = reader.doubleValue("stock");
        Optional<Double> capacity = reader.doubleValue("capacity");
        if (day.isEmpty() || cells.isEmpty() || stock.isEmpty() || capacity.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new GrazingStock(day.get(), cells.get(), stock.get(), capacity.get()));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
